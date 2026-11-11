package com.billingprototype;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;

/**
 * P5-R10 库存决策数学：服务水平 Z 值、三种安全库存模型、补货点、包装取整。
 * 所有方法为纯函数；算法假设与回退在方法注释中说明。
 */
final class DecisionMath {
    private DecisionMath() {}

    /** 支持的服务水平（演示口径）。 */
    static final double[] SERVICE_LEVELS = {0.90, 0.95, 0.975, 0.99};

    /** Acklam 逆正态近似，相对误差 < 1.15e-9。 */
    static double z(double serviceLevel) {
        if (!(serviceLevel > 0 && serviceLevel < 1)) {
            throw new IllegalArgumentException("服务水平必须在 0 与 1 之间。");
        }
        double p = serviceLevel;
        double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
                3.754408661907416e+00};
        double plow = 0.02425, phigh = 1 - plow;
        if (p < plow) {
            double q = Math.sqrt(-2 * Math.log(p));
            return (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1);
        }
        if (p > phigh) {
            double q = Math.sqrt(-2 * Math.log(1 - p));
            return -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1);
        }
        double q = p - 0.5, r = q * q;
        return (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q
                / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1);
    }

    static double mean(int[] series) {
        if (series.length == 0) return 0;
        double sum = 0;
        for (int value : series) sum += value;
        return sum / series.length;
    }

    static double mean(double[] series) {
        if (series.length == 0) return 0;
        double sum = 0;
        for (double value : series) sum += value;
        return sum / series.length;
    }

    /** 样本标准差（n−1）；样本少于 2 返回 0。 */
    static double stddev(int[] series) {
        if (series.length < 2) return 0;
        double mean = mean(series);
        double sum = 0;
        for (int value : series) sum += (value - mean) * (value - mean);
        return Math.sqrt(sum / (series.length - 1));
    }

    static int nonZero(int[] series) {
        int count = 0;
        for (int value : series) if (value > 0) count++;
        return count;
    }

    static int sum(int[] series) {
        int total = 0;
        for (int value : series) total += value;
        return total;
    }

    record SafetyStockResult(String model, double serviceLevel, double z, double meanDaily,
                             double sigmaDaily, int leadDays, double leadSigma, int suggested,
                             int sampleDays, int nonZeroDays, boolean sufficient, String note) {}

    /**
     * 模型 A：固定安全库存（样本不足或人工指定）。
     * 模型 B：SS = Z·σd·√L（提前期稳定假设）。
     * 模型 C：SS = Z·√(L·σd² + d̄²·σL²)（需求与提前期独立波动假设）。
     * 样本规则：有效天数 < 28 或非零需求天数 < 10 时回退模型 A（固定 20 件），
     * 并在 note 中明示；不使用缺货截断修正（原型不模拟缺货损失）。
     */
    static SafetyStockResult safetyStock(int[] demand, double serviceLevel, int leadDays,
                                         double leadSigma, Integer fixedValue) {
        int sample = demand.length;
        int active = nonZero(demand);
        boolean sufficient = sample >= 28 && active >= 10;
        double z = z(serviceLevel);
        double mean = mean(demand);
        double sigma = stddev(demand);
        if (!sufficient || fixedValue != null) {
            int suggested = fixedValue != null ? fixedValue : 20;
            return new SafetyStockResult("A · 固定安全库存", serviceLevel, z, mean, sigma,
                    leadDays, leadSigma, suggested, sample, active, sufficient,
                    fixedValue != null ? "人工指定固定值。" : "样本不足（有效 " + active + " 天），回退固定值 20。");
        }
        double variance;
        String model;
        if (leadSigma <= 0.0001) {
            variance = leadDays * sigma * sigma;
            model = "B · 需求波动";
        } else {
            variance = leadDays * sigma * sigma + mean * mean * leadSigma * leadSigma;
            model = "C · 需求与提前期共同波动";
        }
        int suggested = (int) Math.ceil(z * Math.sqrt(Math.max(0, variance)));
        return new SafetyStockResult(model, serviceLevel, z, mean, sigma, leadDays, leadSigma,
                Math.max(0, suggested), sample, active, true,
                "样本 " + sample + " 天，非零 " + active + " 天；按日需求与提前期标准差计算。");
    }

    /** 补货点 ROP = 日均需求 × 提前期 + 安全库存。 */
    static int reorderPoint(double meanDaily, int leadDays, int safetyStock) {
        return (int) Math.ceil(Math.max(0, meanDaily) * Math.max(0, leadDays)) + Math.max(0, safetyStock);
    }

    /** 建议采购量 = 目标库存 − 库存位置，按包装倍数向上取整并满足 MOQ；不为负。 */
    static int purchaseQuantity(int targetLevel, int inventoryPosition, int moq, int pack) {
        int needed = Math.max(0, targetLevel - inventoryPosition);
        if (needed == 0) return 0;
        int multiple = Math.max(1, pack);
        int rounded = (int) Math.ceil(needed / (double) multiple) * multiple;
        if (rounded < Math.max(1, moq)) rounded = (int) Math.ceil(Math.max(1, moq) / (double) multiple) * multiple;
        return rounded;
    }

    static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    static String join(int[] series) {
        return Arrays.toString(series);
    }
}

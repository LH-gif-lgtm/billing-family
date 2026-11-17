package com.billingmodern.inventory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * V4.7 异常识别引擎：区分 真实异常 / 季节性波动 / 数据录入错误 / 数据不足，
 * 每条异常给出 类型、发现时间、涉及商品/仓库、异常数据、判断依据、严重程度。
 * 不把单纯偏离均值当作经营风险。
 */
public final class AnomalyEngine {
    private AnomalyEngine() {}

    public static final String VERSION = "V47-1";

    public enum Classification { REAL_ANOMALY, SEASONAL_PATTERN, DATA_ERROR, INSUFFICIENT_DATA }

    public record Anomaly(String id, String sku, String warehouse, String type,
                          Classification classification, String severity, String evidence,
                          String basis, LocalDate detectedOn, String handled) {}

    public static List<Anomaly> detect(InventoryIntelligence.Input input,
                                       DecisionFacts.Facts facts, ParameterGovernance.Pack pack,
                                       LocalDate today) {
        var anomalies = new ArrayList<Anomaly>();
        String key = input.sku() + "@" + input.warehouse();
        int[] series = input.history();
        int n = series.length;

        // 数据录入错误优先：负库存 / 库存与流水不一致
        if (input.onHand() < 0) {
            anomalies.add(new Anomaly("AN-DATA-NEG-" + key, input.sku(), input.warehouse(),
                    "DATA_NEGATIVE_STOCK", Classification.DATA_ERROR, "紧急",
                    "在库 " + input.onHand() + " 件 < 0", "库存数量为负属于数据录入错误，需先修复数据",
                    today, "未处理"));
        }
        if (!facts.ledgerConsistent()) {
            anomalies.add(new Anomaly("AN-DATA-MISMATCH-" + key, input.sku(), input.warehouse(),
                    "DATA_LEDGER_MISMATCH", Classification.DATA_ERROR, "重要",
                    "库存与流水/成本池不一致", "库存与流水不一致说明存在未过账或重复流水，先对账再决策",
                    today, "未处理"));
        }

        // 数据不足：序列覆盖不足 / 供应商交货统计缺失
        if (facts.expectedDays() > 0 && facts.coverageRatio() < DecisionFacts.COVERAGE_THRESHOLD) {
            anomalies.add(new Anomaly("AN-DATA-COVERAGE-" + key, input.sku(), input.warehouse(),
                    "DATA_SERIES_INCOMPLETE", Classification.INSUFFICIENT_DATA, "提示",
                    "序列覆盖 " + String.format(Locale.ROOT, "%.0f%%", facts.coverageRatio() * 100)
                            + "（" + facts.coveredDays() + "/" + facts.expectedDays() + " 天）",
                    "覆盖不足时缺记录日不能解释为真实零销量；补齐数据前预测保守",
                    today, "未处理"));
        }
        if (facts.supplierLeadMean() == null) {
            anomalies.add(new Anomaly("AN-PARAM-LEAD-" + key, input.sku(), input.warehouse(),
                    "LEAD_TIME_UNKNOWN", Classification.INSUFFICIENT_DATA, "提示",
                    "供应商交货统计缺失", "提前期来自参数 " + pack.version()
                            + "（参数不足），交货异常检测不可用",
                    today, "未处理"));
        } else if (facts.supplierLeadSigma() != null && facts.supplierLeadMean() > 0
                && facts.supplierLeadSigma() / facts.supplierLeadMean() > 0.5) {
            anomalies.add(new Anomaly("AN-LEAD-CV-" + key, input.sku(), input.warehouse(),
                    "LEAD_TIME_ANOMALY", Classification.REAL_ANOMALY, "重要",
                    "交货波动 σ/均值 = " + String.format(Locale.ROOT, "%.2f",
                            facts.supplierLeadSigma() / facts.supplierLeadMean()),
                    "供应商交货波动超过均值 50%，补货到货时间不可靠", today, "未处理"));
        }

        // 突增/骤降：近 7 天 vs 前 28 天日均
        if (n >= 35) {
            int recent = InventoryIntelligence.sum(range(series, n - 7, n));
            int prior = InventoryIntelligence.sum(range(series, n - 35, n - 7));
            double priorDaily = prior / 28.0;
            if (priorDaily >= 0.5) {
                double ratio = (recent / 7.0) / priorDaily;
                if (ratio >= 3) {
                    anomalies.add(new Anomaly("AN-SPIKE-" + key, input.sku(), input.warehouse(),
                            "DEMAND_SPIKE", isWeeklyCycle(series) ? Classification.SEASONAL_PATTERN
                                    : Classification.REAL_ANOMALY,
                            ratio >= 5 ? "重要" : "一般",
                            "近 7 天 " + recent + " 件 vs 前 28 天日均 " + String.format(Locale.ROOT, "%.2f", priorDaily)
                                    + "（" + String.format(Locale.ROOT, "%.1f×", ratio) + "）",
                            "近周需求 ≥ 前 28 天日均 3 倍" + (isWeeklyCycle(series)
                                    ? "，且与周内模式一致 → 判定季节性波动" : "，与周内模式不符 → 判定真实异常"),
                            today, "未处理"));
                } else if (ratio <= 1.0 / 3) {
                    anomalies.add(new Anomaly("AN-DROP-" + key, input.sku(), input.warehouse(),
                            "DEMAND_DROP", Classification.REAL_ANOMALY, "一般",
                            "近 7 天 " + recent + " 件 vs 前 28 天日均 " + String.format(Locale.ROOT, "%.2f", priorDaily)
                                    + "（" + String.format(Locale.ROOT, "%.1f×", ratio) + "）",
                            "近周需求 ≤ 前 28 天日均 1/3，且周内模式不能解释 → 判定真实骤降",
                            today, "未处理"));
                }
            }
        }

        // 长期零销量（呆滞）
        int zeroThreshold = (int) Math.round(pack.get("anomaly.long.zero.days"));
        if (facts.daysSinceLastSale() != null && facts.daysSinceLastSale() >= zeroThreshold
                && input.onHand() > 0) {
            anomalies.add(new Anomaly("AN-ZERO-" + key, input.sku(), input.warehouse(),
                    "LONG_ZERO_DEMAND", Classification.REAL_ANOMALY,
                    input.onHand() >= 30 ? "重要" : "一般",
                    "距最后销售 " + facts.daysSinceLastSale() + " 天，仍有库存 " + input.onHand() + " 件",
                    "无销售天数 ≥ " + zeroThreshold + " 天（参数 " + pack.version() + "）",
                    today, "未处理"));
        }

        // 成本异常：最近采购价 vs 当前单位成本 ±25%
        if (facts.lastPurchaseUnitCost() != null && input.unitCost() != null
                && input.unitCost().signum() > 0) {
            double change = facts.lastPurchaseUnitCost().subtract(input.unitCost()).abs()
                    .divide(input.unitCost(), 4, java.math.RoundingMode.HALF_UP).doubleValue();
            if (change > 0.25) {
                anomalies.add(new Anomaly("AN-COST-" + key, input.sku(), input.warehouse(),
                        "COST_ANOMALY", Classification.REAL_ANOMALY, "提示",
                        "最近采购价 " + facts.lastPurchaseUnitCost().toPlainString() + " vs 当前单位成本 "
                                + input.unitCost().toPlainString(),
                        "采购订单价与成本池差异 > 25%，复核价格录入或成本计算", today, "未处理"));
            }
        }
        return anomalies;
    }

    /** 周内模式：历史非零需求集中在固定 weekday 模式（简化：同模 7 槽位占非零量 ≥ 80%）。 */
    private static boolean isWeeklyCycle(int[] series) {
        long[] slots = new long[7];
        long total = 0;
        for (int t = 0; t < series.length; t++) {
            slots[t % 7] += series[t];
            total += series[t];
        }
        if (total == 0) return false;
        long max = 0, second = 0;
        for (long slot : slots) {
            if (slot > max) { second = max; max = slot; } else if (slot > second) second = slot;
        }
        return max >= total * 0.8 && second < total * 0.1;
    }

    private static int[] range(int[] series, int from, int to) {
        return java.util.Arrays.copyOfRange(series, Math.max(0, from), Math.min(series.length, to));
    }
}

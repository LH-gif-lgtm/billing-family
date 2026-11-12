package com.billingprototype;

import com.billingmodern.inventory.InventoryIntelligence;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * R12-02b：原型安全库存 API 保留为兼容代理，全部委托共享 InventoryIntelligence；
 * 本类不再维护独立公式。
 */
final class DecisionMath {
    private DecisionMath() {}

    static final double[] SERVICE_LEVELS = InventoryIntelligence.SERVICE_LEVELS;

    static double z(double serviceLevel) {
        return InventoryIntelligence.z(serviceLevel);
    }

    static double mean(int[] series) { return InventoryIntelligence.mean(series); }
    static double mean(double[] series) { return InventoryIntelligence.mean(series); }
    static double stddev(int[] series) { return InventoryIntelligence.stddev(series); }
    static int nonZero(int[] series) { return InventoryIntelligence.nonZero(series); }
    static int sum(int[] series) { return InventoryIntelligence.sum(series); }

    record SafetyStockResult(String model, double serviceLevel, double z, double meanDaily,
                             double sigmaDaily, int leadDays, double leadSigma, int suggested,
                             int sampleDays, int nonZeroDays, boolean sufficient, String note) {}

    static SafetyStockResult safetyStock(int[] demand, double serviceLevel, int leadDays,
                                         double leadSigma, Integer fixedValue) {
        var shared = InventoryIntelligence.safety(demand, serviceLevel, leadDays, leadSigma);
        return new SafetyStockResult(shared.model(), serviceLevel, shared.z(), shared.mean(),
                shared.sigma(), leadDays, leadSigma,
                fixedValue != null ? fixedValue : shared.suggested(), demand.length,
                InventoryIntelligence.nonZero(demand), shared.sufficient(),
                fixedValue != null ? "人工指定固定值。" : shared.note());
    }

    static int reorderPoint(double meanDaily, int leadDays, int safetyStock) {
        return InventoryIntelligence.reorderPoint(meanDaily, leadDays, safetyStock);
    }

    static int purchaseQuantity(int targetLevel, int inventoryPosition, int moq, int pack) {
        return InventoryIntelligence.purchaseQuantity(targetLevel, inventoryPosition, moq, pack);
    }

    static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    static String join(int[] series) { return java.util.Arrays.toString(series); }
}

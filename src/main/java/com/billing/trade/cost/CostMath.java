package com.billing.trade.cost;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 成本整数运算：金额到分、数量 4 位、单价 6 位；所有除法显式 HALF_UP。 */
public final class CostMath {

    private static final BigDecimal HUNDRED_MILLION = BigDecimal.valueOf(100_000_000L);

    private CostMath() {
    }

    /** 金额分 / 数量（4 位）→ 单价（6 位）：amountMinor * 1e8 / quantityScaled。 */
    public static long unitCostScaled(long amountMinor, long quantityScaled) {
        if (quantityScaled <= 0) {
            throw new IllegalArgumentException("数量必须大于 0");
        }
        return BigDecimal.valueOf(amountMinor).multiply(HUNDRED_MILLION)
                .divide(BigDecimal.valueOf(quantityScaled), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    /** 按数量比例分摊金额；调用方负责“最后一次取剩余全额”。 */
    public static long allocate(long amountMinor, long totalQuantityScaled,
                                long takeQuantityScaled) {
        if (totalQuantityScaled <= 0 || takeQuantityScaled <= 0
                || takeQuantityScaled > totalQuantityScaled) {
            throw new IllegalArgumentException("分摊数量不合法");
        }
        if (takeQuantityScaled == totalQuantityScaled) {
            return amountMinor;
        }
        return BigDecimal.valueOf(amountMinor)
                .multiply(BigDecimal.valueOf(takeQuantityScaled))
                .divide(BigDecimal.valueOf(totalQuantityScaled), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    /** 按单价计算指定数量金额；最后一次由调用方用剩余额覆盖。 */
    public static long amountAtUnitCost(long unitCostScaled, long quantityScaled) {
        if (quantityScaled <= 0) {
            throw new IllegalArgumentException("数量必须大于 0");
        }
        return BigDecimal.valueOf(unitCostScaled)
                .multiply(BigDecimal.valueOf(quantityScaled))
                .divide(HUNDRED_MILLION, 0, RoundingMode.HALF_UP)
                .longValueExact();
    }
}

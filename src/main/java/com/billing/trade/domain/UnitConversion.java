package com.billing.trade.domain;

/**
 * 单位间固定换算：1 from = numerator / denominator to。
 *
 * <p>用有理数而不是浮点/六位小数，避免“1 箱 = 12 瓶”“1 打 = 12 个”这类整数换算在往返中丢精度。
 */
public record UnitConversion(
        long id,
        long fromUnitId,
        long toUnitId,
        long numerator,
        long denominator) {

    /** 将 from 单位的数量换算为 to 单位的数量；舍入方式必须由调用方显式指定。 */
    public Quantity convert(Quantity quantity, java.math.RoundingMode rounding) {
        if (quantity == null) {
            throw new IllegalArgumentException("数量不能为空");
        }
        if (rounding == null) {
            throw new IllegalArgumentException("舍入方式不能为空");
        }
        java.math.BigDecimal result = quantity.toDecimal()
                .multiply(java.math.BigDecimal.valueOf(numerator))
                .divide(java.math.BigDecimal.valueOf(denominator),
                        Quantity.SCALE, rounding);
        return Quantity.of(result);
    }
}

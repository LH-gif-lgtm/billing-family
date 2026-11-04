package com.billing.trade.domain;

import com.billing.domain.DomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 单价（六位小数，不允许负数）。
 *
 * <p>商贸单价常出现 44.8946 这类四位以上小数；用六位可以覆盖采购/销售/成本单价，
 * 同时避免把单价和金额混成同一个类型。金额 = 单价 × 数量，舍入方式由调用方显式指定。
 */
public final class UnitPrice implements Comparable<UnitPrice> {

    public static final int SCALE = 6;
    public static final long MAX_SCALED = 99_999_999_999_999L;
    public static final UnitPrice ZERO = new UnitPrice(0L);

    private static final BigDecimal SCALED_FACTOR = BigDecimal.TEN.pow(SCALE);

    private final long scaled;

    private UnitPrice(long scaled) {
        this.scaled = scaled;
    }

    public static UnitPrice ofScaled(long scaled) {
        if (scaled < 0) {
            throw new DomainException("单价不能为负数");
        }
        if (scaled > MAX_SCALED) {
            throw new DomainException("单价超出可表示范围");
        }
        return new UnitPrice(scaled);
    }

    public static UnitPrice of(BigDecimal value) {
        Objects.requireNonNull(value, "单价不能为空");
        if (value.signum() < 0) {
            throw new DomainException("单价不能为负数");
        }
        if (value.stripTrailingZeros().scale() > SCALE) {
            throw new DomainException(String.format("单价最多六位小数（当前 %s）",
                    value.toPlainString()));
        }
        try {
            BigDecimal scaledValue = value.setScale(SCALE, RoundingMode.UNNECESSARY)
                    .multiply(SCALED_FACTOR);
            return ofScaled(scaledValue.longValueExact());
        } catch (ArithmeticException ex) {
            throw new DomainException("单价超出可表示范围：" + value.toPlainString());
        }
    }

    public static UnitPrice of(String value) {
        if (value == null || value.isBlank()) {
            throw new DomainException("请输入单价");
        }
        try {
            return of(new BigDecimal(value.strip()));
        } catch (NumberFormatException ex) {
            throw new DomainException("无法识别单价：" + value.strip());
        }
    }

    public long toScaled() {
        return scaled;
    }

    public BigDecimal toDecimal() {
        return BigDecimal.valueOf(scaled).scaleByPowerOfTen(-SCALE);
    }

    /**
     * 计算行金额：单价 × 数量，结果按指定舍入方式保留两位小数。
     *
     * <p>舍入方式是显式参数，避免“默认 HALF_UP”悄悄进入成本/税额计算。
     */
    public TradeAmount multiply(Quantity quantity, RoundingMode rounding) {
        Objects.requireNonNull(quantity, "数量不能为空");
        Objects.requireNonNull(rounding, "舍入方式不能为空");
        BigDecimal product = toDecimal().multiply(quantity.toDecimal());
        return TradeAmount.ofYuan(product.setScale(TradeAmount.SCALE, rounding));
    }

    @Override
    public int compareTo(UnitPrice other) {
        return Long.compare(scaled, other.scaled);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof UnitPrice price && scaled == price.scaled;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(scaled);
    }

    @Override
    public String toString() {
        return toDecimal().stripTrailingZeros().toPlainString();
    }
}

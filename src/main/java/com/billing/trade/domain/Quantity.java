package com.billing.trade.domain;

import com.billing.domain.DomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 数量（四位小数，可正可负）。
 *
 * <p>正负号表达库存方向或退货；具体方向由单据类型和库存流水决定，不把“数量必须为正”
 * 写死在类型里，否则退货、红冲、盘点差异都无法表达。
 */
public final class Quantity implements Comparable<Quantity> {

    public static final int SCALE = 4;
    public static final long MAX_SCALED = 999_999_999_999L;
    public static final Quantity ZERO = new Quantity(0L);

    private static final BigDecimal SCALED_FACTOR = BigDecimal.TEN.pow(SCALE);

    private final long scaled;

    private Quantity(long scaled) {
        this.scaled = scaled;
    }

    public static Quantity ofScaled(long scaled) {
        if (scaled < -MAX_SCALED || scaled > MAX_SCALED) {
            throw new DomainException("数量超出可表示范围");
        }
        return new Quantity(scaled);
    }

    public static Quantity of(BigDecimal value) {
        Objects.requireNonNull(value, "数量不能为空");
        if (value.stripTrailingZeros().scale() > SCALE) {
            throw new DomainException(String.format("数量最多四位小数（当前 %s）",
                    value.toPlainString()));
        }
        try {
            BigDecimal scaledValue = value.setScale(SCALE, RoundingMode.UNNECESSARY)
                    .multiply(SCALED_FACTOR);
            return ofScaled(scaledValue.longValueExact());
        } catch (ArithmeticException ex) {
            throw new DomainException("数量超出可表示范围：" + value.toPlainString());
        }
    }

    public static Quantity of(String value) {
        if (value == null || value.isBlank()) {
            throw new DomainException("请输入数量");
        }
        try {
            return of(new BigDecimal(value.strip()));
        } catch (NumberFormatException ex) {
            throw new DomainException("无法识别数量：" + value.strip());
        }
    }

    public long toScaled() {
        return scaled;
    }

    public BigDecimal toDecimal() {
        return BigDecimal.valueOf(scaled).scaleByPowerOfTen(-SCALE);
    }

    public Quantity add(Quantity other) {
        Objects.requireNonNull(other);
        try {
            return ofScaled(Math.addExact(scaled, other.scaled));
        } catch (ArithmeticException ex) {
            throw new DomainException("数量相加溢出");
        }
    }

    public Quantity subtract(Quantity other) {
        Objects.requireNonNull(other);
        try {
            return ofScaled(Math.subtractExact(scaled, other.scaled));
        } catch (ArithmeticException ex) {
            throw new DomainException("数量相减溢出");
        }
    }

    public Quantity negate() {
        try {
            return ofScaled(Math.negateExact(scaled));
        } catch (ArithmeticException ex) {
            throw new DomainException("数量取反溢出");
        }
    }

    public Quantity abs() {
        return scaled < 0 ? negate() : this;
    }

    public boolean isZero() {
        return scaled == 0;
    }

    public boolean isPositive() {
        return scaled > 0;
    }

    public boolean isNegative() {
        return scaled < 0;
    }

    @Override
    public int compareTo(Quantity other) {
        return Long.compare(scaled, other.scaled);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Quantity quantity && scaled == quantity.scaled;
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

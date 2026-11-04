package com.billing.trade.domain;

import com.billing.domain.DomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 商贸金额（ signed，两位小数）。
 *
 * <p>家庭账本的 {@link com.billing.domain.Money} 刻意只允许正数，因为收支方向由账单类型表达；
 * 商贸单据需要负数（退货、红冲、折扣、往来冲销），因此单独定义本类型，而不是放宽 Money 的约束。
 *
 * <p>内部仍以整数“分”保存，避免 {@code BigDecimal.equals} 受 scale 影响，也避免二进制浮点。
 * 超过两位小数一律报错，不做静默舍入；乘法舍入必须由调用方显式传 {@link RoundingMode}。
 */
public final class TradeAmount implements Comparable<TradeAmount> {

    public static final int SCALE = 2;
    public static final long MAX_MINOR = 99_999_999_999_999L;
    public static final TradeAmount ZERO = new TradeAmount(0L);

    private static final BigDecimal MINOR_FACTOR = BigDecimal.TEN.pow(SCALE);

    private final long minor;

    private TradeAmount(long minor) {
        this.minor = minor;
    }

    public static TradeAmount ofMinor(long minor) {
        if (minor < -MAX_MINOR || minor > MAX_MINOR) {
            throw new DomainException("商贸金额超出可表示范围");
        }
        return new TradeAmount(minor);
    }

    public static TradeAmount ofYuan(BigDecimal yuan) {
        Objects.requireNonNull(yuan, "金额不能为空");
        BigDecimal stripped = yuan.stripTrailingZeros();
        if (stripped.scale() > SCALE) {
            throw new DomainException(String.format("商贸金额最多两位小数（当前 %s）",
                    yuan.toPlainString()));
        }
        try {
            BigDecimal scaled = yuan.setScale(SCALE, RoundingMode.UNNECESSARY);
            return ofMinor(scaled.multiply(MINOR_FACTOR).longValueExact());
        } catch (ArithmeticException ex) {
            throw new DomainException("商贸金额超出可表示范围：" + yuan.toPlainString());
        }
    }

    public static TradeAmount ofYuan(String yuan) {
        if (yuan == null || yuan.isBlank()) {
            throw new DomainException("请输入商贸金额");
        }
        try {
            return ofYuan(new BigDecimal(yuan.strip()));
        } catch (NumberFormatException ex) {
            throw new DomainException("无法识别商贸金额：" + yuan.strip());
        }
    }

    public long toMinor() {
        return minor;
    }

    public BigDecimal toYuan() {
        return BigDecimal.valueOf(minor).scaleByPowerOfTen(-SCALE);
    }

    public String toPlainString() {
        return toYuan().setScale(SCALE, RoundingMode.UNNECESSARY).toPlainString();
    }

    public TradeAmount add(TradeAmount other) {
        Objects.requireNonNull(other);
        try {
            return ofMinor(Math.addExact(minor, other.minor));
        } catch (ArithmeticException ex) {
            throw new DomainException("商贸金额相加溢出");
        }
    }

    public TradeAmount subtract(TradeAmount other) {
        Objects.requireNonNull(other);
        try {
            return ofMinor(Math.subtractExact(minor, other.minor));
        } catch (ArithmeticException ex) {
            throw new DomainException("商贸金额相减溢出");
        }
    }

    public TradeAmount negate() {
        try {
            return ofMinor(Math.negateExact(minor));
        } catch (ArithmeticException ex) {
            throw new DomainException("商贸金额取反溢出");
        }
    }

    public TradeAmount abs() {
        return minor < 0 ? negate() : this;
    }

    public boolean isZero() {
        return minor == 0;
    }

    public boolean isPositive() {
        return minor > 0;
    }

    public boolean isNegative() {
        return minor < 0;
    }

    @Override
    public int compareTo(TradeAmount other) {
        return Long.compare(minor, other.minor);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TradeAmount amount && minor == amount.minor;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(minor);
    }

    @Override
    public String toString() {
        return toPlainString();
    }
}

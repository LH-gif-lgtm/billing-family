package com.billing.intelligence.support;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Integer-safe robust statistics used by local finance algorithms. */
public final class RobustStatistics {
    private RobustStatistics() { }

    public static long median(List<Long> values) {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("不能计算空样本的中位数");
        }
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int middle = sorted.size() / 2;
        if ((sorted.size() & 1) == 1) {
            return sorted.get(middle);
        }
        long lower = sorted.get(middle - 1);
        long upper = sorted.get(middle);
        return lower + (upper - lower) / 2;
    }

    /** Nearest-rank percentile; deterministic for small household samples. */
    public static long percentile(List<Long> values, int percent) {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("不能计算空样本的分位数");
        }
        if (percent < 0 || percent > 100) {
            throw new IllegalArgumentException("分位数必须在 0 到 100 之间");
        }
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        long rankNumerator = (long) percent * sorted.size() + 99L;
        int rank = Math.max(1, (int) (rankNumerator / 100L));
        return sorted.get(rank - 1);
    }

    public static long medianAbsoluteDeviation(List<Long> values, long median) {
        List<Long> deviations = values.stream()
                .map(value -> absoluteDifference(value, median))
                .toList();
        return median(deviations);
    }

    public static int scaledRatio(long numerator, long denominator, int scale) {
        if (denominator <= 0 || numerator < 0 || scale < 0) {
            return 0;
        }
        BigInteger result = BigInteger.valueOf(numerator)
                .multiply(BigInteger.valueOf(scale))
                .divide(BigInteger.valueOf(denominator));
        return result.min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
    }

    /**
     * Signed ratio in fixed-point scale: the sign of the numerator is preserved,
     * the denominator must already be positive. Truncates toward zero
     * (the same convention as {@link #scaledRatio} for non-negative inputs).
     */
    public static int signedScaledRatio(long numerator, long denominator, int scale) {
        if (denominator <= 0 || scale < 0) {
            return 0;
        }
        if (numerator == 0) {
            return 0;
        }
        BigInteger result = BigInteger.valueOf(numerator)
                .multiply(BigInteger.valueOf(scale))
                .divide(BigInteger.valueOf(denominator));
        return result.min(BigInteger.valueOf(Integer.MAX_VALUE))
                .max(BigInteger.valueOf(Integer.MIN_VALUE))
                .intValue();
    }

    /** Robust Z value multiplied by 100. */
    public static int robustZHundredths(long value, long median, long deviation) {
        if (deviation <= 0) {
            return 0;
        }
        long distance = absoluteDifference(value, median);
        BigInteger result = BigInteger.valueOf(distance)
                .multiply(BigInteger.valueOf(6_745L))
                .divide(BigInteger.valueOf(deviation).multiply(BigInteger.valueOf(100L)));
        return result.min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
    }

    public static long safeMultiply(long value, int multiplier) {
        try {
            return Math.multiplyExact(value, multiplier);
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    public static long safeIqrFence(long upperQuartile, long interquartileRange) {
        BigInteger fence = BigInteger.valueOf(upperQuartile)
                .add(BigInteger.valueOf(interquartileRange).multiply(BigInteger.valueOf(3L))
                        .divide(BigInteger.valueOf(2L)));
        return fence.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }

    private static long absoluteDifference(long left, long right) {
        BigInteger difference = BigInteger.valueOf(left).subtract(BigInteger.valueOf(right)).abs();
        return difference.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }
}

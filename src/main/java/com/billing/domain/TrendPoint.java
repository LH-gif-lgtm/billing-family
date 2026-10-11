package com.billing.domain;

/**
 * 趋势图上的一个点（一天或一个月）。
 *
 * <p>趋势点的金额单位是"分"（{@link Money}），图表需要的 {@code double} 只在界面层转换一次
 * （JavaFX 的图表 API 只接受 double）——领域里始终保持整数分，因此"N 个点的和等于区间合计"
 * 这条断言可以精确成立，不会因为浮点求和而差几分钱。
 */
public record TrendPoint(String label, Money income, Money expense) {

    public static TrendPoint of(String label, Money income, Money expense) {
        return new TrendPoint(label, income, expense);
    }

    public static TrendPoint empty(String label) {
        return new TrendPoint(label, Money.ZERO, Money.ZERO);
    }

    /** 该点的结余。 */
    public Money net() {
        return income.subtract(expense);
    }

    public boolean isEmpty() {
        return income.isZero() && expense.isZero();
    }
}

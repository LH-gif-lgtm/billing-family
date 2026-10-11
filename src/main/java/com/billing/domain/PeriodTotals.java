package com.billing.domain;

/**
 * 一段时间的收支合计（统计口径，INV-5）。
 *
 * <p>它<b>只表示"收入与支出"</b>，因此转账与「余额调整」不会出现在这里——不是被过滤掉了，
 * 而是它们本来就不属于这个概念。要看账户资金的完整变化，请用 {@link AccountStat}
 * 或 {@code BalanceBreakdown}：那里才有转入转出与调整。
 *
 * <p>把"结余"做成派生方法而不是一个字段：结余永远是收入减支出，
 * 存成字段就多了一个可能与两个来源不一致的数字。
 */
public record PeriodTotals(Money income, Money expense, long incomeCount, long expenseCount) {

    public static final PeriodTotals EMPTY = new PeriodTotals(Money.ZERO, Money.ZERO, 0, 0);

    public PeriodTotals {
        java.util.Objects.requireNonNull(income, "收入不能为空");
        java.util.Objects.requireNonNull(expense, "支出不能为空");
    }

    /** 结余（收入 − 支出），可能为负。 */
    public Money net() {
        return income.subtract(expense);
    }

    public long totalCount() {
        return incomeCount + expenseCount;
    }

    public boolean isEmpty() {
        return incomeCount == 0 && expenseCount == 0;
    }

    /** 结余文案（负数时说明"支出比收入多"，而不是只给一个负号）。 */
    public String netText() {
        Money net = net();
        return net.isNegative()
                ? "支出比收入多 " + net.abs().format()
                : "结余 " + net.format();
    }

    public PeriodTotals plus(PeriodTotals other) {
        return new PeriodTotals(income.add(other.income), expense.add(other.expense),
                incomeCount + other.incomeCount, expenseCount + other.expenseCount);
    }
}

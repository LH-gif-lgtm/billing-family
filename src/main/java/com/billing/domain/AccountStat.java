package com.billing.domain;

/**
 * 某个账户在一段时间里的资金变化（账户报表的一行）。
 *
 * <p>与 {@link PeriodTotals} 的区别是这里<b>包含转账与余额调整</b>——账户报表回答的问题是
 * "我的钱去哪了"，因此转账进出与对账差额都必须在场；而收报表只回答"挣了多少、花了多少"。
 * 两者回答不同的问题，所以是两个类型而不是一个类型加开关（INV-5 的界面体现）。
 */
public record AccountStat(
        long accountId,
        String name,
        AccountType type,
        Money balance,
        Money income,
        Money expense,
        Money transferIn,
        Money transferOut,
        Money adjustment,
        long txnCount) {

    /** 期初 → 期末的净变化：收入 − 支出 + 转入 − 转出 + 调整。 */
    public Money netChange() {
        return income.subtract(expense).add(transferIn).subtract(transferOut).add(adjustment);
    }

    /** 期初余额（由当前余额反推，用于报表里"期初 → 期末"的展示）。 */
    public Money openingBalance() {
        return balance.subtract(netChange());
    }

    /** 是否有过任何资金活动（没有活动的账户在报表里也应当显示为 0，而不是消失）。 */
    public boolean hasActivity() {
        return txnCount > 0;
    }
}

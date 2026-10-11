package com.billing.domain;

/**
 * 某个成员在一段时间里的收支（BR-606：支出、收入、结余、占比）。
 *
 * <p>金额恒为正，方向由字段名表达。未指定成员的账单归入 {@code memberId == null} 的一组，
 * 在报表里显示为"未指定"——不伪造一个默认成员，也不把这些账单悄悄丢掉：
 * 它们加起来往往是一笔不小的数目，丢掉会让"成员支出合计"对不上总支出。
 */
public record MemberStat(Long memberId, String name, Money income, Money expense, long count) {

    /** 结余（收入 − 支出）。 */
    public Money net() {
        return income.subtract(expense);
    }

    /** 是否为"未指定成员"那一组。 */
    public boolean isUnspecified() {
        return memberId == null;
    }

    /** 支出占全部成员支出的比例（万分比整数）。 */
    public long expenseShareBasisPoints(Money total) {
        return Money.shareBasisPoints(expense, total);
    }

    /** 支出占比的百分数（四舍五入到整数）。 */
    public int expenseSharePercent(Money total) {
        return Money.sharePercent(expense, total);
    }
}

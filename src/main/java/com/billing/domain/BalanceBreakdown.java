package com.billing.domain;

/**
 * 账户余额的构成分解（BR-412）—— 用户能自己核对"这个数字是怎么来的"。
 *
 * <p>六项之和必须等于账户余额，这正是 INV-1（余额可解释）在界面上的体现：
 * <pre>
 *   余额 = 初始余额 + 收入 − 支出 + 转入 − 转出 + 余额调整净额
 * </pre>
 * 之所以单独列出"余额调整净额"，是因为它不是收入也不是支出（默认不计入收支统计），
 * 混进收入/支出里会让用户以为"这个月赚了很多"。
 *
 * @param initialMinor      初始余额（分）
 * @param incomeMinor       收入合计（分）
 * @param expenseMinor      支出合计（分）
 * @param transferInMinor   转入合计（分）
 * @param transferOutMinor  转出合计（分）
 * @param adjustmentMinor   余额调整净额（分，可正可负）
 * @param cachedBalanceMinor 数据库中的缓存余额（分）
 */
public record BalanceBreakdown(
        long initialMinor,
        long incomeMinor,
        long expenseMinor,
        long transferInMinor,
        long transferOutMinor,
        long adjustmentMinor,
        long cachedBalanceMinor) {

    /** 按公式重算出的余额（分）。 */
    public long computedBalanceMinor() {
        return initialMinor + incomeMinor - expenseMinor + transferInMinor - transferOutMinor
                + adjustmentMinor;
    }

    /** 缓存余额与重算结果是否一致；不一致说明缓存被破坏，需要修复（G-18）。 */
    public boolean isConsistent() {
        return cachedBalanceMinor == computedBalanceMinor();
    }

    /** 差额（重算 − 缓存）；非 0 时界面提示"数据需要修复"。 */
    public long discrepancyMinor() {
        return computedBalanceMinor() - cachedBalanceMinor();
    }

    public Money initial() {
        return Money.ofMinor(initialMinor);
    }

    public Money income() {
        return Money.ofMinor(incomeMinor);
    }

    public Money expense() {
        return Money.ofMinor(expenseMinor);
    }

    public Money transferIn() {
        return Money.ofMinor(transferInMinor);
    }

    public Money transferOut() {
        return Money.ofMinor(transferOutMinor);
    }

    public Money adjustment() {
        return Money.ofMinor(adjustmentMinor);
    }

    public Money computedBalance() {
        return Money.ofMinor(computedBalanceMinor());
    }

    public Money cachedBalance() {
        return Money.ofMinor(cachedBalanceMinor);
    }
}

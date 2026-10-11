package com.billing.domain;

/**
 * 余额效应：一笔账单对某个账户余额的影响，单位"分"。
 *
 * <p>它是 {@code account.balance_minor} 唯一的变更依据（见 {@link LedgerEffects}）。
 * 做成显式值对象而不是"在 Service 里直接加减"，是为了让余额变化可被<b>测试与审计</b>：
 * 新建 = 应用 {@code effects}；修改 = 应用差值；作废 = 应用取反。
 *
 * @param accountId  受影响的账户
 * @param deltaMinor 对该账户余额的增量（正=增加，负=减少），单位分
 */
public record BalanceEffect(long accountId, long deltaMinor) {

    public boolean isZero() {
        return deltaMinor == 0;
    }

    public BalanceEffect negated() {
        return new BalanceEffect(accountId, Math.negateExact(deltaMinor));
    }

    /** 便于日志与测试阅读：{@code 账户3 -6800 分}。 */
    @Override
    public String toString() {
        return String.format("账户%d %s%d 分", accountId, deltaMinor >= 0 ? "+" : "", deltaMinor);
    }
}

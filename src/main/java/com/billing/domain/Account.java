package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 账户（对应表 {@code account}）。
 *
 * <p><b>{@code balanceMinor} 是缓存列，不是真相</b>：真相是"流水重算"（视图
 * {@code v_account_ledger_balance}，见 INV-1）。缓存存在的唯一理由是列表与总览的读取性能，
 * 它由 {@link LedgerEffects} 推导的效应在事务内同步维护，并且可以被体检发现差异、被修复。
 *
 * <p>因此本记录里没有"直接设置余额"的常规入口：{@link #withBalance} 仅供"余额重算修复"这类
 * 维护路径使用，并在调用处必须写审计（G-18/G-19）。
 */
public record Account(
        Long id,
        String name,
        AccountType type,
        Money initialBalanceMinor,
        Money balanceMinor,
        ActiveStatus status,
        int sortOrder,
        String remark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public Account {
        Objects.requireNonNull(name, "账户名称不能为空");
        Objects.requireNonNull(type, "账户类型不能为空");
        Objects.requireNonNull(initialBalanceMinor, "初始余额不能为空");
        Objects.requireNonNull(balanceMinor, "当前余额不能为空");
        Objects.requireNonNull(status, "账户状态不能为空");
    }

    /** 新建账户（初始余额即当前余额）。 */
    public static Account create(String name, AccountType type, Money initialBalance) {
        return new Account(null, name, type, initialBalance, initialBalance, ActiveStatus.ACTIVE,
                0, null, null, null);
    }

    public boolean isActive() {
        return status.isActive();
    }

    /** 账户是否可用于新记账（停用账户不可选，G-25）。 */
    public boolean isSelectable() {
        return isActive();
    }

    /**
     * 是否允许修改初始余额（BR-405）：仅当账户还没有任何账单时。
     *
     * @param hasTransactions 该账户是否已有账单（由调用方查询后传入，避免领域对象依赖仓储）
     */
    public boolean canChangeInitialBalance(boolean hasTransactions) {
        return !hasTransactions;
    }

    /**
     * 生成"余额调整"所需的差额（BR-404）：实际余额 − 系统余额。
     *
     * <p>返回 0 表示无需调整。刻意返回差额而不是"新余额"，是为了让后续走"生成余额调整账单"
     * 的路径——余额永远由流水推导，而不是被直接赋值。
     */
    public Money adjustmentDelta(Money actualBalance) {
        return actualBalance.subtract(balanceMinor);
    }

    public Account withName(String newName) {
        return new Account(id, newName, type, initialBalanceMinor, balanceMinor, status, sortOrder,
                remark, createdAt, updatedAt);
    }

    public Account withStatus(ActiveStatus newStatus) {
        return new Account(id, name, type, initialBalanceMinor, balanceMinor, newStatus, sortOrder,
                remark, createdAt, updatedAt);
    }

    public Account withInitialBalance(Money newInitialBalance) {
        return new Account(id, name, type, newInitialBalance, balanceMinor, status, sortOrder,
                remark, createdAt, updatedAt);
    }

    public Account withBalance(Money newBalance) {
        return new Account(id, name, type, initialBalanceMinor, newBalance, status, sortOrder,
                remark, createdAt, updatedAt);
    }

    /** 按效应调整余额（唯一常规的余额变更方式）。 */
    public Account applyDelta(long deltaMinor) {
        Money magnitude = Money.ofMinor(Math.abs(deltaMinor));
        Money updated = deltaMinor < 0 ? balanceMinor.subtract(magnitude) : balanceMinor.add(magnitude);
        return withBalance(updated.requireWithinBalanceLimit());
    }
}

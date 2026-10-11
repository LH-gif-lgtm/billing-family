package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 账单（对应表 {@code txn}）—— 全系统最核心的实体。
 *
 * <p><b>转账只有一行记录</b>：{@code accountId} 是转出账户、{@code targetAccountId} 是转入账户、
 * {@code categoryId} 必须为空（见 docs/V1_FROZEN_SPEC.md §2.3）。因此不存在"只有转出没有转入"
 * 这种中间状态——它不是被校验拦住的，而是根本无法被表达。
 *
 * <p>金额一律用 {@link Money}（内部为整数分）；时间精度为秒；作废信息与状态必须成对出现
 * （数据库 CHECK 与触发器同样强制这一点）。
 */
public record Txn(
        Long id,
        TxnType txnType,
        Money amountMinor,
        long accountId,
        Long targetAccountId,
        Long categoryId,
        Long memberId,
        LocalDateTime txnTime,
        String remark,
        TxnStatus status,
        String voidReason,
        LocalDateTime voidedAt,
        TxnSource source,
        Long importBatchId,
        String submitToken,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public Txn {
        Objects.requireNonNull(txnType, "账单类型不能为空");
        Objects.requireNonNull(amountMinor, "金额不能为空");
        Objects.requireNonNull(txnTime, "账单时间不能为空");
        Objects.requireNonNull(status, "账单状态不能为空");
        Objects.requireNonNull(source, "账单来源不能为空");
    }

    // =====================================================================
    // 构造入口（按类型给出合理默认：正常状态、手动来源、时间戳为当下）
    // =====================================================================

    /** 一笔支出。 */
    public static Txn expense(Money amount, long accountId, long categoryId, LocalDateTime txnTime) {
        return new Txn(null, TxnType.EXPENSE, amount, accountId, null, categoryId, null,
                txnTime, null, TxnStatus.NORMAL, null, null, TxnSource.MANUAL, null, null,
                null, null);
    }

    /** 一笔收入。 */
    public static Txn income(Money amount, long accountId, long categoryId, LocalDateTime txnTime) {
        return new Txn(null, TxnType.INCOME, amount, accountId, null, categoryId, null,
                txnTime, null, TxnStatus.NORMAL, null, null, TxnSource.MANUAL, null, null,
                null, null);
    }

    /** 一笔转账（转出 → 转入）。 */
    public static Txn transfer(Money amount, long fromAccountId, long toAccountId,
                               LocalDateTime txnTime) {
        return new Txn(null, TxnType.TRANSFER, amount, fromAccountId, toAccountId, null, null,
                txnTime, null, TxnStatus.NORMAL, null, null, TxnSource.MANUAL, null, null,
                null, null);
    }

    // =====================================================================
    // 派生查询
    // =====================================================================

    public boolean isTransfer() {
        return txnType == TxnType.TRANSFER;
    }

    public boolean isVoid() {
        return status == TxnStatus.VOID;
    }

    public boolean isNormal() {
        return status == TxnStatus.NORMAL;
    }

    /** 是否计入收支统计（转账与「余额调整」类账单由调用方结合分类另行排除）。 */
    public boolean countsAsIncomeOrExpense() {
        return isNormal() && txnType.isIncomeOrExpense();
    }

    /**
     * 转账的转入账户 id；非转账调用即报错。
     *
     * <p>用"报错"而不是"返回 null"，是为了让"忘了判断类型"这类错误立刻暴露，
     * 而不是在下游变成一个难查的空指针。
     */
    public long requireTargetAccountId() {
        if (targetAccountId == null) {
            throw new DomainException("这不是一笔转账，没有转入账户");
        }
        return targetAccountId;
    }

    /** 带符号金额（分）：收入为 +，支出为 −，转账为 0（转账不产生收支）。 */
    public long signedAmountMinor() {
        return switch (txnType) {
            case INCOME -> amountMinor.toMinor();
            case EXPENSE -> -amountMinor.toMinor();
            case TRANSFER -> 0L;
        };
    }

    /**
     * 账户流水展示用：把一笔账单换算成"该账户视角下的带符号金额"（分）。
     *
     * <p>收入 +、支出 −；转账在转出账户视角为 −、在转入账户视角为 +，
     * 与 {@link LedgerEffects} 的余额影响一致（同一个事实不出现两种算法）。
     */
    public long signedAmountMinorFor(long forAccountId) {
        return switch (txnType) {
            case INCOME -> forAccountId == accountId ? amountMinor.toMinor() : 0L;
            case EXPENSE -> forAccountId == accountId ? -amountMinor.toMinor() : 0L;
            case TRANSFER -> forAccountId == accountId ? -amountMinor.toMinor()
                    : forAccountId == requireTargetAccountId() ? amountMinor.toMinor() : 0L;
        };
    }

    // =====================================================================
    // 变更副本（供"修改账单"路径构造新值；不修改原对象，便于审计 before/after）
    // =====================================================================

    public Txn withAmount(Money newAmount) {
        return new Txn(id, txnType, newAmount, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, status, voidReason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    public Txn withType(TxnType newType) {
        return new Txn(id, newType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, status, voidReason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    public Txn withAccounts(long newAccountId, Long newTargetAccountId) {
        return new Txn(id, txnType, amountMinor, newAccountId, newTargetAccountId, categoryId,
                memberId, txnTime, remark, status, voidReason, voidedAt, source, importBatchId,
                submitToken, createdAt, updatedAt);
    }

    public Txn withCategory(Long newCategoryId) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, newCategoryId, memberId,
                txnTime, remark, status, voidReason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    public Txn withTime(LocalDateTime newTxnTime) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                newTxnTime, remark, status, voidReason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    public Txn withMember(Long newMemberId) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, newMemberId,
                txnTime, remark, status, voidReason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    public Txn withRemark(String newRemark) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, newRemark, status, voidReason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    /** 指定来源（导入、固定账单确认、余额调整等系统生成的账单使用）。 */
    public Txn withSource(TxnSource newSource) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, status, voidReason, voidedAt, newSource, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    /** 关联导入批次（导入来源必须有批次，数据库 CHECK 同样要求）。 */
    public Txn withImportBatch(Long batchId) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, status, voidReason, voidedAt, source, batchId, submitToken,
                createdAt, updatedAt);
    }

    /** 设置幂等令牌（防重复提交，数据库唯一索引兜底）。 */
    public Txn withSubmitToken(String token) {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, status, voidReason, voidedAt, source, importBatchId, token,
                createdAt, updatedAt);
    }

    /** 作废（状态与作废信息必须同时给出，数据库 CHECK 同样要求）。 */
    public Txn voided(String reason, LocalDateTime voidedAt) {
        if (reason == null || reason.isBlank()) {
            throw new DomainException("作废账单必须填写原因");
        }
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, TxnStatus.VOID, reason, voidedAt, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }

    /** 撤销作废（BR-312）：恢复为正常并清空作废信息。 */
    public Txn unvoided() {
        return new Txn(id, txnType, amountMinor, accountId, targetAccountId, categoryId, memberId,
                txnTime, remark, TxnStatus.NORMAL, null, null, source, importBatchId, submitToken,
                createdAt, updatedAt);
    }
}

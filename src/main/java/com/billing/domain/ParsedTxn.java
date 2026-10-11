package com.billing.domain;

import java.time.LocalDateTime;

/**
 * 一行"解析并校验通过、可以直接入库"的账单（导入的中间产物）。
 *
 * <p>与 {@link Txn} 的区别：它还没有 id、没有来源、没有令牌——那些由导入服务在写库时统一补上
 * （来源固定为 {@code IMPORT}，并带上批次号，BR-908）。保留 {@code sourceRowNumber} 是为了
 * 出错时能说清"是文件里的第几行"，而不是一个用户看不懂的内部编号。
 *
 * <p>{@code accountId} 是非空的：映射里指定的默认账户保证了这一点。分类与成员可以为空
 * （收入可以没有分类、账单可以不指定成员）。
 */
public record ParsedTxn(
        int sourceRowNumber,
        TxnType type,
        Money amount,
        long accountId,
        Long categoryId,
        Long memberId,
        LocalDateTime txnTime,
        String remark) {

    public boolean isExpense() {
        return type == TxnType.EXPENSE;
    }

    public boolean isIncome() {
        return type == TxnType.INCOME;
    }

    /** 用于"文件内重复行"比对的键（同日期 + 同类型 + 同金额 + 同账户 + 同备注，BR-909）。 */
    public String duplicateKey() {
        return String.format("%s|%s|%d|%d|%s", txnTime.toLocalDate(), type.dbValue(),
                amount.toMinor(), accountId, remark == null ? "" : remark.strip());
    }

    public String describe() {
        return String.format("%s %s %s", txnTime.toLocalDate(), type.label(), amount.format());
    }
}

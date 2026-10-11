package com.billing.service;

import com.billing.domain.Money;
import com.billing.domain.TxnType;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 记账命令（新建与修改共用）。
 *
 * <p>用一个命令类型承载三种账单，而不是三个各自独立的命令类：三种类型的差异只在
 * {@code targetAccountId}／{@code categoryId} 的有无上，而这些差异已经由数据库 CHECK 与
 * Service 校验统一处理。分成三份会让"校验规则漏改一处"成为常态。
 *
 * <p>{@code confirmed} 字段承载"用户已确认过警示"的语义：第一次提交时它为 false，
 * 服务发现疑似重复/异常金额/异常日期/余额转负时<b>不写库</b>，而是把警示返回给界面；
 * 用户看过之后点"仍然添加"，界面带着 {@code confirmed=true} 再提交一次。
 * 这样做的好处是"提示而不阻断"（G-09/G-11/G-12）在接口层面就是明确的，
 * 而不是靠界面弹窗里的临时状态。
 */
public record TransactionCommand(
        TxnType type,
        Money amount,
        long accountId,
        Long targetAccountId,
        Long categoryId,
        Long memberId,
        LocalDateTime txnTime,
        String remark,
        String submitToken,
        boolean confirmed) {

    /** 一笔支出。 */
    public static TransactionCommand expense(Money amount, long accountId, long categoryId,
                                             LocalDateTime txnTime) {
        return new TransactionCommand(TxnType.EXPENSE, amount, accountId, null, categoryId, null,
                txnTime, null, null, false);
    }

    /** 一笔收入。 */
    public static TransactionCommand income(Money amount, long accountId, long categoryId,
                                            LocalDateTime txnTime) {
        return new TransactionCommand(TxnType.INCOME, amount, accountId, null, categoryId, null,
                txnTime, null, null, false);
    }

    /** 一笔转账。 */
    public static TransactionCommand transfer(Money amount, long fromAccountId, long toAccountId,
                                              LocalDateTime txnTime) {
        return new TransactionCommand(TxnType.TRANSFER, amount, fromAccountId, toAccountId, null,
                null, txnTime, null, null, false);
    }

    public TransactionCommand withMember(Long newMemberId) {
        return new TransactionCommand(type, amount, accountId, targetAccountId, categoryId,
                newMemberId, txnTime, remark, submitToken, confirmed);
    }

    public TransactionCommand withRemark(String newRemark) {
        return new TransactionCommand(type, amount, accountId, targetAccountId, categoryId,
                memberId, txnTime, newRemark, submitToken, confirmed);
    }

    /** 设置幂等令牌（新建时由界面生成一次，重复提交沿用它）。 */
    public TransactionCommand withSubmitToken(String token) {
        return new TransactionCommand(type, amount, accountId, targetAccountId, categoryId,
                memberId, txnTime, remark, token, confirmed);
    }

    /** 标记"用户已确认警示"，用于第二次提交。 */
    public TransactionCommand confirmedByUser() {
        return new TransactionCommand(type, amount, accountId, targetAccountId, categoryId,
                memberId, txnTime, remark, submitToken, true);
    }

    public boolean isTransfer() {
        return type == TxnType.TRANSFER;
    }

    /** 供日志与审计使用的简短描述（不含备注明细，避免把家庭消费写进日志）。 */
    public String describe() {
        return String.format("%s %s 账户%d%s", type == null ? "?" : type.label(),
                amount == null ? "?" : amount.format(), accountId,
                targetAccountId == null ? "" : " → 账户" + targetAccountId);
    }
}

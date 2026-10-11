package com.billing.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 固定账单草稿 / 待确认账单（对应表 {@code recurring_occurrence}）。
 *
 * <p>它是"某条规则的第某期"，而不是一笔账单：{@code status='PENDING'} 时它<b>不影响余额、不进入统计</b>，
 * 只有确认入账后才生成真正的账单（{@code confirmedTxnId}）。
 *
 * <p>金额在生成时<b>冻结</b>（BR-812）：规则后来改了金额，已生成的草稿不受影响——
 * 否则用户对待确认列表里看到金额会"自己变"，那比看到一个偏旧的值更糟。
 *
 * <p>数据库的两条约束是这里的兜底：{@code UNIQUE(rule_id, due_date)} 让重复生成天然幂等（BR-803），
 * {@code UNIQUE(confirmed_txn_id)} 让同一草稿只能确认一次（BR-804）。
 * 即使界面被连点两次，第二笔也写不进去。
 */
public record RecurringOccurrence(
        Long id,
        long ruleId,
        LocalDate dueDate,
        Money amount,
        OccurrenceStatus status,
        Long confirmedTxnId,
        LocalDateTime handledAt,
        String skipReason,
        LocalDateTime createdAt) {

    public RecurringOccurrence {
        Objects.requireNonNull(dueDate, "到期日不能为空");
        Objects.requireNonNull(amount, "金额不能为空");
        Objects.requireNonNull(status, "草稿状态不能为空");
        if (status == OccurrenceStatus.CONFIRMED && confirmedTxnId == null) {
            throw new DomainException("已入账的草稿必须关联账单");
        }
        if (status == OccurrenceStatus.SKIPPED && (skipReason == null || skipReason.isBlank())) {
            throw new DomainException("跳过固定账单必须填写原因");
        }
    }

    /** 待确认草稿（生成时创建）。 */
    public static RecurringOccurrence pending(long ruleId, LocalDate dueDate, Money amount) {
        return new RecurringOccurrence(null, ruleId, dueDate, amount, OccurrenceStatus.PENDING,
                null, null, null, null);
    }

    public boolean isPending() {
        return status == OccurrenceStatus.PENDING;
    }

    public boolean isConfirmed() {
        return status == OccurrenceStatus.CONFIRMED;
    }

    /** 是否逾期未处理（用于界面上标红"已逾期 3 天"）。 */
    public boolean isOverdue(LocalDate today) {
        return isPending() && dueDate.isBefore(today);
    }

    /** 逾期天数（未逾期为 0）。 */
    public long overdueDays(LocalDate today) {
        return isOverdue(today) ? java.time.temporal.ChronoUnit.DAYS.between(dueDate, today) : 0L;
    }

    public RecurringOccurrence withStatus(OccurrenceStatus newStatus, Long txnId,
                                          LocalDateTime handledAt, String reason) {
        return new RecurringOccurrence(id, ruleId, dueDate, amount, newStatus, txnId, handledAt,
                reason, createdAt);
    }

    public RecurringOccurrence withAmount(Money newAmount) {
        return new RecurringOccurrence(id, ruleId, dueDate, newAmount, status, confirmedTxnId,
                handledAt, skipReason, createdAt);
    }
}

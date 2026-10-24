package com.billing.intelligence.model;

import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringStatus;
import com.billing.domain.TxnType;
import java.time.LocalDate;
import java.util.Objects;

/** Authorized fixed-bill projection used only to suppress already-covered suggestions. */
public record AnalysisRecurringRule(long ruleId, long ownerMemberId, TxnType transactionType,
                                    Money amount, long accountId, Long categoryId,
                                    Long rootCategoryId, RecurrenceFrequency frequency,
                                    int intervalCount, LocalDate startDate,
                                    RecurringStatus status, String normalizedRemark) {
    public AnalysisRecurringRule {
        Objects.requireNonNull(transactionType);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(frequency);
        Objects.requireNonNull(startDate);
        Objects.requireNonNull(status);
        normalizedRemark = normalizedRemark == null ? "" : normalizedRemark;
    }
}

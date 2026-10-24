package com.billing.intelligence.model;

import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import java.time.LocalDate;
import java.util.Objects;

/** Authorized rule occurrence; confirmed transaction identifiers require their own permission. */
public record AnalysisOccurrence(long ruleId, LocalDate dueDate, Money amount,
                                 OccurrenceStatus status, Long confirmedTransactionId) {
    public AnalysisOccurrence {
        Objects.requireNonNull(dueDate);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(status);
    }
}

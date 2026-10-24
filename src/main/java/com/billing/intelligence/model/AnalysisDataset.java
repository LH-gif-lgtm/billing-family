package com.billing.intelligence.model;

import com.billing.domain.DateRange;
import java.util.List;
import java.util.Objects;

/** Complete authorized snapshot for one synchronous analysis run. */
public record AnalysisDataset(DateRange requestedRange, DateRange loadedRange,
                              List<AnalysisTransaction> transactions,
                              List<AnalysisRecurringRule> recurringRules) {
    public AnalysisDataset {
        Objects.requireNonNull(requestedRange);
        Objects.requireNonNull(loadedRange);
        transactions = List.copyOf(Objects.requireNonNull(transactions));
        recurringRules = List.copyOf(Objects.requireNonNull(recurringRules));
    }
}

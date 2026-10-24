package com.billing.intelligence.model;

import java.util.List;
import java.util.Objects;

/** One authorized run of the three phase 4B modules. */
public record Phase4BRiskAnalysis(AnalysisResult<AnomalyFinding> anomalies,
                                 AnalysisResult<DuplicateFinding> duplicates,
                                 AnalysisResult<RecurringExpenseFinding> recurringExpenses) {
    public Phase4BRiskAnalysis {
        Objects.requireNonNull(anomalies);
        Objects.requireNonNull(duplicates);
        Objects.requireNonNull(recurringExpenses);
    }

    public List<AnalysisResult<?>> allResults() {
        return List.of(anomalies, duplicates, recurringExpenses);
    }
}

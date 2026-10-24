package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.time.YearMonth;
import java.util.Objects;
import java.util.Optional;

/** A reviewable next-month suggestion; accepting it must use the existing budget service. */
public record BudgetSuggestion(String findingKey, PlanningTarget target, YearMonth targetMonth,
                                Long categoryId, String categoryName, Money suggestedAmount,
                                Money historicalMedian, Money historicalP60,
                                Money fixedExpenseBasis, Optional<Money> existingBudgetAmount,
                                Optional<Money> difference, int observedMonths,
                                int extremeMonthsSuppressed, int coverageBasisPoints,
                                Confidence confidence, String reason, String suggestedAction) {
    public BudgetSuggestion {
        Objects.requireNonNull(findingKey);
        Objects.requireNonNull(target);
        Objects.requireNonNull(targetMonth);
        Objects.requireNonNull(categoryName);
        Objects.requireNonNull(suggestedAmount);
        Objects.requireNonNull(historicalMedian);
        Objects.requireNonNull(historicalP60);
        Objects.requireNonNull(fixedExpenseBasis);
        existingBudgetAmount = Objects.requireNonNull(existingBudgetAmount);
        difference = Objects.requireNonNull(difference);
        Objects.requireNonNull(confidence);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(suggestedAction);
    }

    public boolean isTotal() {
        return categoryId == null;
    }
}

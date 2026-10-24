package com.billing.intelligence.model;

import com.billing.domain.Category;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** One freshly authorized, scope-filtered snapshot for phase 4C pure engines. */
public record PlanningDataset(AnalysisDataset history, List<Category> categories,
                               List<PlanningBudget> budgets, List<PlanningRule> rules,
                               List<AnalysisOccurrence> occurrences, LocalDate asOf,
                               PlanningTarget target, long memberId) {
    public PlanningDataset {
        Objects.requireNonNull(history);
        categories = List.copyOf(categories);
        budgets = List.copyOf(budgets);
        rules = List.copyOf(rules);
        occurrences = List.copyOf(occurrences);
        Objects.requireNonNull(asOf);
        Objects.requireNonNull(target);
    }
}

package com.billing.intelligence.model;

import com.billing.domain.Budget;
import com.billing.domain.DataVisibility;
import java.util.Objects;

public record PlanningBudget(Budget budget, long ownerMemberId, DataVisibility visibility) {
    public PlanningBudget {
        Objects.requireNonNull(budget);
        Objects.requireNonNull(visibility);
    }
}

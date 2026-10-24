package com.billing.intelligence.model;

import com.billing.domain.DataVisibility;
import com.billing.domain.RecurringRule;
import java.util.Objects;

public record PlanningRule(RecurringRule rule, long ownerMemberId, DataVisibility visibility) {
    public PlanningRule {
        Objects.requireNonNull(rule);
        Objects.requireNonNull(visibility);
    }
}

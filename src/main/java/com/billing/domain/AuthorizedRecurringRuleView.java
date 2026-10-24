package com.billing.domain;

import java.util.Objects;

/** Fixed-bill template with the independently assigned resource security owner. */
public record AuthorizedRecurringRuleView(RecurringRule rule, long ownerMemberId,
                                         DataVisibility visibility) {
    public AuthorizedRecurringRuleView {
        Objects.requireNonNull(rule);
        Objects.requireNonNull(visibility);
    }

    public AuthorizedRecurringRuleView(RecurringRule rule, long ownerMemberId) {
        this(rule, ownerMemberId, DataVisibility.PRIVATE);
    }
}

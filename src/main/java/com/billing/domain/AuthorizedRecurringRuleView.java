package com.billing.domain;

import java.util.Objects;

/** Fixed-bill template with the independently assigned resource security owner. */
public record AuthorizedRecurringRuleView(RecurringRule rule, long ownerMemberId) {
    public AuthorizedRecurringRuleView {
        Objects.requireNonNull(rule);
    }
}

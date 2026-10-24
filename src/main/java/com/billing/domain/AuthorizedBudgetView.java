package com.billing.domain;

import java.util.Objects;

/** Budget and its security scope selected together by an authorized query. */
public record AuthorizedBudgetView(Budget budget, long ownerMemberId, DataVisibility visibility) {
    public AuthorizedBudgetView {
        Objects.requireNonNull(budget);
        Objects.requireNonNull(visibility);
    }
}

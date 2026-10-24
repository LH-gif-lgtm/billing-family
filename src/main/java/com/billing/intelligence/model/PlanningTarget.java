package com.billing.intelligence.model;

import com.billing.domain.DataVisibility;

/** Explicit, non-overlapping scopes for family and personal planning. */
public enum PlanningTarget {
    PERSONAL,
    FAMILY;

    public boolean includes(long ownerMemberId, DataVisibility visibility, long memberId) {
        return this == FAMILY ? visibility == DataVisibility.FAMILY
                : ownerMemberId == memberId && visibility != DataVisibility.FAMILY;
    }
}

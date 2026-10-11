package com.billing.domain;

import java.time.LocalDateTime;

public record UserIdentity(long id, long householdId, long memberId, FamilyRole role,
        IdentityStatus status, boolean requiresSetup, LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public boolean canLogin() {
        return status == IdentityStatus.ACTIVE && !requiresSetup;
    }
}

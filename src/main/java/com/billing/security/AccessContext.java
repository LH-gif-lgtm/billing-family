package com.billing.security;

import com.billing.domain.FamilyRole;
import java.time.LocalDateTime;
import java.util.Objects;

public record AccessContext(String sessionId, long identityId, long householdId, long memberId,
        FamilyRole role, LocalDateTime authenticatedAt, LocalDateTime lastVerifiedAt) {

    public AccessContext {
        Objects.requireNonNull(sessionId);
        Objects.requireNonNull(role);
        Objects.requireNonNull(authenticatedAt);
        Objects.requireNonNull(lastVerifiedAt);
    }
}

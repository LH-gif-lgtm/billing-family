package com.billing.security;

import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.SecuredResourceType;
import com.billing.repository.FamilySecurityRepository;
import java.time.Clock;
import java.time.LocalDateTime;

public final class AccessControlService {
    private final FamilySecurityRepository repository;
    private final Clock clock;
    private final AuthenticationService authentication;

    public AccessControlService(FamilySecurityRepository repository, Clock clock,
            AuthenticationService authentication) {
        this.repository = repository;
        this.clock = clock;
        this.authentication = authentication;
    }

    public void requireView(AccessContext context, SecuredResourceType type, long resourceId) {
        authentication.requireActiveSession(context);
        FamilySecurityRepository.ResourceAccess access = repository.access(type, resourceId)
                .orElseThrow(AccessDeniedException::new);
        if (!canView(context, access)) throw new AccessDeniedException();
    }

    public void requireModify(AccessContext context, SecuredResourceType type, long resourceId) {
        authentication.requireActiveSession(context);
        FamilySecurityRepository.ResourceAccess access = repository.access(type, resourceId)
                .orElseThrow(AccessDeniedException::new);
        boolean owner = access.ownerMemberId() == context.memberId();
        boolean adminFamilyData = context.role() == FamilyRole.ADMIN
                && access.visibility() == DataVisibility.FAMILY;
        if (!context.role().canWrite() || (!owner && !adminFamilyData)) throw new AccessDeniedException();
    }

    public boolean canView(AccessContext context, FamilySecurityRepository.ResourceAccess access) {
        if (access.householdId() != context.householdId()) return false;
        if (access.ownerMemberId() == context.memberId()) return true;
        if (access.visibility() == DataVisibility.FAMILY) return true;
        if (access.visibility() == DataVisibility.PERSONAL_SHARED) return context.role() != FamilyRole.GUEST;
        return repository.hasGrant(access.ownerMemberId(), context.identityId(), access.type(),
                access.resourceId(), LocalDateTime.now(clock).withNano(0));
    }

    public void assign(AccessContext context, SecuredResourceType type, long resourceId,
            long ownerMemberId, DataVisibility visibility) {
        authentication.requireRecentVerification(context);
        if (!context.role().canWrite() || (ownerMemberId != context.memberId()
                && context.role() != FamilyRole.ADMIN)) throw new AccessDeniedException();
        repository.saveAccess(type, resourceId, context.householdId(), ownerMemberId, visibility,
                LocalDateTime.now(clock).withNano(0));
    }

    public long grantPrivateAccess(AccessContext owner, long granteeIdentityId,
            SecuredResourceType type, long resourceId) {
        authentication.requireRecentVerification(owner);
        FamilySecurityRepository.ResourceAccess access = repository.access(type, resourceId)
                .orElseThrow(AccessDeniedException::new);
        if (access.ownerMemberId() != owner.memberId()) throw new AccessDeniedException();
        return repository.grant(owner.memberId(), granteeIdentityId, type, resourceId,
                LocalDateTime.now(clock).withNano(0));
    }

    public void revokeGrant(AccessContext owner, long grantId) {
        authentication.requireRecentVerification(owner);
        if (!owner.role().canWrite()) throw new AccessDeniedException();
        repository.revokeGrant(grantId, owner.memberId(), LocalDateTime.now(clock).withNano(0));
    }
}

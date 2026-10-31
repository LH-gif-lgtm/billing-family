package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.FamilyRole;
import com.billing.domain.UserIdentity;
import com.billing.domain.SecuredResourceType;
import com.billing.repository.FamilySecurityRepository;
import com.billing.security.AccessContext;
import com.billing.security.AccessControlService;
import com.billing.security.AuthenticationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Trusted boundary for member administration and explicit privacy grants. */
public final class FamilyCollaborationService {
    private final FamilySecurityRepository repository;
    private final AuthenticationService authentication;
    private final AccessControlService access;
    private final MemberService members;
    private final AuditService audit;
    private final TxManager transactions;
    private final Clock clock;

    public FamilyCollaborationService(FamilySecurityRepository repository,
            AuthenticationService authentication, AccessControlService access,
            MemberService members, AuditService audit, TxManager transactions, Clock clock) {
        this.repository = repository;
        this.authentication = authentication;
        this.access = access;
        this.members = members;
        this.audit = audit;
        this.transactions = transactions;
        this.clock = clock;
    }

    public List<UserIdentity> identities(AccessContext actor) {
        authentication.requireActiveSession(actor);
        return repository.findIdentities().stream()
                .filter(identity -> identity.householdId() == actor.householdId()).toList();
    }

    public long createMember(AccessContext actor, String name, FamilyRole role) {
        authentication.requireAdmin(actor);
        authentication.requireRecentVerification(actor);
        return transactions.inTransaction(() -> {
            long memberId = members.create(name, null);
            long identityId = authentication.registerIdentity(actor, memberId, role);
            audit.success(actor, AuditAction.IDENTITY_CREATE, AuditLog.TargetType.MEMBER, memberId,
                    Map.of("identityId", identityId, "role", role.name()));
            return identityId;
        });
    }

    public void deactivate(AccessContext actor, long identityId) {
        transactions.inTransaction(() -> {
            authentication.deactivate(actor, identityId);
            audit.success(actor, AuditAction.IDENTITY_DEACTIVATE, "IDENTITY", identityId,
                    Map.of("actorIdentityId", actor.identityId()));
            return null;
        });
    }

    public void changeRole(AccessContext actor, long identityId, FamilyRole role) {
        transactions.inTransaction(() -> {
            authentication.changeRole(actor, identityId, role);
            audit.success(actor, AuditAction.IDENTITY_ROLE_CHANGE, "IDENTITY", identityId,
                    Map.of("role", role.name()));
            return null;
        });
    }

    public AccessContext changeOwnCredential(AccessContext actor, char[] currentSecret,
            String newKind, char[] newSecret) {
        return transactions.inTransaction(() -> {
            AccessContext replacement = authentication.changeCredential(actor, currentSecret,
                    newKind, newSecret);
            audit.success(actor, AuditAction.CREDENTIAL_CHANGE, "IDENTITY", actor.identityId(),
                    Map.of("kind", newKind, "otherSessionsRevoked", true));
            return replacement;
        });
    }

    public void resetCredential(AccessContext actor, long identityId) {
        transactions.inTransaction(() -> {
            authentication.resetCredential(actor, identityId);
            audit.success(actor, AuditAction.CREDENTIAL_RESET, "IDENTITY", identityId,
                    Map.of("actorIdentityId", actor.identityId(), "requiresSetup", true,
                            "sessionsRevoked", true));
            return null;
        });
    }

    public List<FamilySecurityRepository.PrivacyGrantRow> grantsOwnedBy(AccessContext actor) {
        authentication.requireActiveSession(actor);
        return repository.activeGrantsOwnedBy(actor.memberId(), now());
    }

    public long grant(AccessContext actor, long granteeIdentityId, SecuredResourceType type,
            long resourceId) {
        return transactions.inTransaction(() -> {
            long id = access.grantPrivateAccess(actor, granteeIdentityId, type, resourceId);
            audit.success(actor, AuditAction.PRIVACY_GRANT, "PRIVACY_GRANT", id,
                    Map.of("granteeIdentityId", granteeIdentityId, "resourceType", type.name(),
                            "resourceId", resourceId));
            return id;
        });
    }

    public void revoke(AccessContext actor, long grantId) {
        transactions.inTransaction(() -> {
            access.revokeGrant(actor, grantId);
            audit.success(actor, AuditAction.PRIVACY_REVOKE, "PRIVACY_GRANT", grantId,
                    Map.of("ownerMemberId", actor.memberId()));
            return null;
        });
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).withNano(0); }
}

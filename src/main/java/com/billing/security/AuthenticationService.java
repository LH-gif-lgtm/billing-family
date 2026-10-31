package com.billing.security;

import com.billing.db.TxManager;
import com.billing.domain.FamilyRole;
import com.billing.domain.IdentityStatus;
import com.billing.domain.UserIdentity;
import com.billing.infra.BusinessException;
import com.billing.repository.FamilySecurityRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;

public final class AuthenticationService {
    private static final int MAX_FAILURES = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(5);
    private static final Duration SESSION_DURATION = Duration.ofHours(12);
    private static final Duration REVERIFY_WINDOW = Duration.ofMinutes(5);
    private final FamilySecurityRepository repository;
    private final TxManager transactions;
    private final PasswordHasher hasher;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public AuthenticationService(FamilySecurityRepository repository, TxManager transactions,
            PasswordHasher hasher, Clock clock) {
        this.repository = repository;
        this.transactions = transactions;
        this.hasher = hasher;
        this.clock = clock;
    }

    public List<UserIdentity> identities() {
        return repository.findIdentities();
    }

    public void initializeCredential(long identityId, String kind, char[] secret) {
        UserIdentity identity = requireIdentity(identityId);
        if (!identity.requiresSetup()) throw new BusinessException("该成员已经完成登录凭据设置。");
        validateSecret(kind, secret);
        PasswordHasher.Hash hash = hasher.create(secret);
        LocalDateTime now = now();
        transactions.inTransaction(() -> {
            repository.saveCredential(identityId, kind, hash.iterations(), hash.salt(), hash.value(), now);
            repository.updateIdentity(identityId, identity.role(), IdentityStatus.ACTIVE, false, now);
            return null;
        });
    }

    public AccessContext authenticate(long identityId, char[] secret) {
        UserIdentity identity = requireIdentity(identityId);
        if (!identity.canLogin()) throw invalidCredentials();
        FamilySecurityRepository.CredentialRow credential = repository.credential(identityId)
                .orElseThrow(this::invalidCredentials);
        LocalDateTime now = now();
        if (credential.lockedUntil() != null && credential.lockedUntil().isAfter(now)) {
            throw new BusinessException("登录尝试过多，请稍后再试。");
        }
        if (!hasher.matches(secret, credential.salt(), credential.hash(), credential.iterations())) {
            int failures = credential.failedAttempts() + 1;
            repository.recordAuthFailure(identityId, failures,
                    failures >= MAX_FAILURES ? now.plus(LOCK_DURATION) : null);
            throw invalidCredentials();
        }
        String sessionId = newSessionId();
        transactions.inTransaction(() -> {
            repository.clearAuthFailures(identityId);
            repository.insertSession(sessionId, identityId, now, now.plus(SESSION_DURATION));
            return null;
        });
        return new AccessContext(sessionId, identity.id(), identity.householdId(), identity.memberId(),
                identity.role(), now, now);
    }

    public AccessContext reverify(AccessContext context, char[] secret) {
        AccessContext verified = authenticate(context.identityId(), secret);
        return new AccessContext(verified.sessionId(), verified.identityId(), verified.householdId(),
                verified.memberId(), verified.role(), context.authenticatedAt(), now());
    }

    /** Changes the current member's credential after verifying the existing secret. */
    public AccessContext changeCredential(AccessContext context, char[] currentSecret,
            String newKind, char[] newSecret) {
        requireActiveSession(context);
        if (currentSecret == null || currentSecret.length == 0) {
            throw new BusinessException("请输入当前 PIN 或密码。");
        }
        validateSecret(newKind, newSecret);
        UserIdentity identity = requireIdentity(context.identityId());
        FamilySecurityRepository.CredentialRow credential = repository.credential(identity.id())
                .orElseThrow(this::invalidCredentials);
        LocalDateTime now = now();
        if (credential.lockedUntil() != null && credential.lockedUntil().isAfter(now)) {
            throw new BusinessException("登录尝试过多，请稍后再试。");
        }
        if (!hasher.matches(currentSecret, credential.salt(), credential.hash(),
                credential.iterations())) {
            int failures = credential.failedAttempts() + 1;
            repository.recordAuthFailure(identity.id(), failures,
                    failures >= MAX_FAILURES ? now.plus(LOCK_DURATION) : null);
            throw new BusinessException("当前 PIN 或密码不正确。");
        }
        if (hasher.matches(newSecret, credential.salt(), credential.hash(),
                credential.iterations())) {
            throw new BusinessException("新 PIN 或密码不能与当前凭据相同。");
        }
        PasswordHasher.Hash hash = hasher.create(newSecret);
        String sessionId = newSessionId();
        transactions.inTransaction(() -> {
            repository.saveCredential(identity.id(), newKind, hash.iterations(), hash.salt(),
                    hash.value(), now);
            repository.revokeSessions(identity.id(), now);
            repository.insertSession(sessionId, identity.id(), now, now.plus(SESSION_DURATION));
            return null;
        });
        return new AccessContext(sessionId, identity.id(), identity.householdId(), identity.memberId(),
                identity.role(), now, now);
    }

    /** Restores another active member to the first-login credential setup state. */
    public void resetCredential(AccessContext actor, long identityId) {
        requireAdmin(actor);
        requireRecentVerification(actor);
        if (actor.identityId() == identityId) {
            throw new BusinessException("不能重置当前登录管理员，请在个人中心修改自己的密码。");
        }
        UserIdentity target = requireIdentity(identityId);
        if (target.householdId() != actor.householdId()) throw new AccessDeniedException();
        if (target.status() == IdentityStatus.INACTIVE) {
            throw new BusinessException("请先启用该成员，再重置登录凭据。");
        }
        LocalDateTime now = now();
        transactions.inTransaction(() -> {
            repository.deleteCredential(identityId);
            repository.updateIdentity(identityId, target.role(), IdentityStatus.ACTIVE, true, now);
            repository.revokeSessions(identityId, now);
            return null;
        });
    }

    public void requireRecentVerification(AccessContext context) {
        if (needsRecentVerification(context)) {
            throw new BusinessException("这项重要操作需要再次验证身份。", "请输入当前成员的PIN或本地密码。");
        }
    }

    /**
     * Returns whether the active session must complete the local credential prompt again.
     * UI flows use this read-only preflight to show the prompt before a protected write,
     * instead of letting the service reject the operation after the user presses Save.
     */
    public boolean needsRecentVerification(AccessContext context) {
        requireActiveSession(context);
        return context.lastVerifiedAt().plus(REVERIFY_WINDOW).isBefore(now());
    }

    public void requireActiveSession(AccessContext context) {
        if (context == null || !repository.isSessionActive(context.sessionId(), context.identityId(), now())) {
            throw new AccessDeniedException();
        }
    }

    public void logout(AccessContext context) {
        if (context != null) repository.revokeSession(context.sessionId(), now());
    }

    public void deactivate(AccessContext actor, long identityId) {
        requireAdmin(actor);
        requireRecentVerification(actor);
        if (actor.identityId() == identityId) throw new BusinessException("不能停用当前登录的管理员。");
        UserIdentity target = requireIdentity(identityId);
        transactions.inTransaction(() -> {
            repository.updateIdentity(identityId, target.role(), IdentityStatus.INACTIVE, false, now());
            repository.revokeSessions(identityId, now());
            return null;
        });
    }

    public long registerIdentity(AccessContext actor, long memberId, FamilyRole role) {
        requireAdmin(actor);
        requireRecentVerification(actor);
        if (repository.findIdentityByMember(memberId).isPresent()) {
            throw new BusinessException("该成员已经有登录身份。");
        }
        return repository.insertIdentity(memberId, role, now());
    }

    public void changeRole(AccessContext actor, long identityId, FamilyRole role) {
        requireAdmin(actor);
        requireRecentVerification(actor);
        UserIdentity target = requireIdentity(identityId);
        if (target.role() == FamilyRole.ADMIN && role != FamilyRole.ADMIN
                && repository.activeAdminCount() <= 1) {
            throw new BusinessException("家庭至少需要保留一位启用中的管理员。");
        }
        transactions.inTransaction(() -> {
            repository.updateIdentity(identityId, role, target.status(), target.requiresSetup(), now());
            // 角色变更后必须吊销目标身份的全部会话（R-P1-1）：AccessContext 里的角色是
            // 登录/再验证时的快照，不吊销会让被降级管理员的旧会话继续通过 requireAdmin，
            // 在剩余会话时效内执行全部特权操作。角色升级同样吊销，规则保持单一。
            repository.revokeSessions(identityId, now());
            return null;
        });
    }

    public void requireAdmin(AccessContext context) {
        if (context.role() != FamilyRole.ADMIN) throw new AccessDeniedException();
    }

    private UserIdentity requireIdentity(long identityId) {
        return repository.findIdentity(identityId).orElseThrow(this::invalidCredentials);
    }

    private void validateSecret(String kind, char[] secret) {
        if (secret == null) throw new BusinessException("请输入PIN或本地密码。");
        if ("PIN".equals(kind)) {
            String value = new String(secret);
            if (!value.matches("[0-9]{4,12}")) throw new BusinessException("PIN必须为4至12位数字。");
        } else if (!"PASSWORD".equals(kind) || secret.length < 8) {
            throw new BusinessException("本地密码至少需要8个字符。");
        }
    }

    private String newSessionId() {
        byte[] bytes = new byte[32]; random.nextBytes(bytes); return HexFormat.of().formatHex(bytes);
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).withNano(0); }
    private BusinessException invalidCredentials() { return new BusinessException("成员或凭据不正确。"); }
}

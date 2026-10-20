package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.IdentityStatus;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.support.DbFixture;
import com.billing.support.TempDb;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FamilySecurityTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-11T12:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    @TempDir Path temp;

    @Test
    void credentialUsesSaltedPbkdf2AndAuthenticates() throws Exception {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
            long identityId = services.authenticationService().identities().get(0).id();
            char[] pin = "482913".toCharArray();
            services.authenticationService().initializeCredential(identityId, "PIN", pin);

            AccessContext context = services.authenticationService().authenticate(identityId, pin);
            assertEquals(FamilyRole.ADMIN, context.role());
            assertNotEquals("482913", new String(Files.readAllBytes(TempDb.paths(temp).databaseFile()),
                    StandardCharsets.ISO_8859_1));
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.authenticationService().authenticate(identityId, "000000".toCharArray()));
        }
    }

    @Test
    void fiveFailuresLockCredential() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
            long id = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(id, "PIN", "482913".toCharArray());
            for (int i = 0; i < 5; i++) assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.authenticationService().authenticate(id, "000000".toCharArray()));
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.authenticationService().authenticate(id, "482913".toCharArray()));
        }
    }

    @Test
    void memberCanChangeCredentialAndOtherSessionsAreRevoked() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp),
                    AppVersion.VERSION, CLOCK);
            long identityId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(identityId, "PIN",
                    "482913".toCharArray());
            AccessContext current = services.authenticationService().authenticate(identityId,
                    "482913".toCharArray());
            AccessContext other = services.authenticationService().authenticate(identityId,
                    "482913".toCharArray());

            AccessContext replacement = services.familyCollaborationService().changeOwnCredential(
                    current, "482913".toCharArray(), "PASSWORD", "new-local-password".toCharArray());

            assertThrows(AccessDeniedException.class,
                    () -> services.authenticationService().requireActiveSession(current));
            assertThrows(AccessDeniedException.class,
                    () -> services.authenticationService().requireActiveSession(other));
            assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(replacement));
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.authenticationService().authenticate(identityId,
                            "482913".toCharArray()));
            assertDoesNotThrow(() -> services.authenticationService().authenticate(identityId,
                    "new-local-password".toCharArray()));
        }
    }

    @Test
    void administratorCanResetAnotherMemberToFirstLoginState() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp),
                    AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN",
                    "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId,
                    "482913".toCharArray());
            long memberId = services.memberService().create("孩子", null);
            long identityId = services.authenticationService().registerIdentity(admin, memberId,
                    FamilyRole.MEMBER);
            services.authenticationService().initializeCredential(identityId, "PIN",
                    "135790".toCharArray());
            AccessContext memberSession = services.authenticationService().authenticate(identityId,
                    "135790".toCharArray());

            services.familyCollaborationService().resetCredential(admin, identityId);

            var reset = services.familySecurity().findIdentity(identityId).orElseThrow();
            assertTrue(reset.requiresSetup());
            assertTrue(services.familySecurity().credential(identityId).isEmpty());
            assertThrows(AccessDeniedException.class,
                    () -> services.authenticationService().requireActiveSession(memberSession));
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.authenticationService().authenticate(identityId,
                            "135790".toCharArray()));
            services.authenticationService().initializeCredential(identityId, "PIN",
                    "246802".toCharArray());
            assertDoesNotThrow(() -> services.authenticationService().authenticate(identityId,
                    "246802".toCharArray()));
        }
    }

    @Test
    void administratorCannotResetOwnCredential() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp),
                    AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN",
                    "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId,
                    "482913".toCharArray());

            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.familyCollaborationService().resetCredential(admin, adminId));
        }
    }

    @Test
    void administratorDoesNotAutomaticallySeePrivateMemberData() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppPaths paths = TempDb.paths(temp);
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
            long memberId = services.memberService().create("家人", null);
            long identityId = services.authenticationService().registerIdentity(admin, memberId, FamilyRole.MEMBER);
            services.authenticationService().initializeCredential(identityId, "PIN", "135790".toCharArray());
            AccessContext member = services.authenticationService().authenticate(identityId, "135790".toCharArray());

            services.accessControlService().assign(member, SecuredResourceType.ACCOUNT, 99,
                    memberId, DataVisibility.PRIVATE);
            assertThrows(AccessDeniedException.class,
                    () -> services.accessControlService().requireView(admin, SecuredResourceType.ACCOUNT, 99));
            long grant = services.accessControlService().grantPrivateAccess(member, adminId,
                    SecuredResourceType.ACCOUNT, 99);
            assertDoesNotThrow(() -> services.accessControlService().requireView(admin,
                    SecuredResourceType.ACCOUNT, 99));
            services.accessControlService().revokeGrant(member, grant);
            assertThrows(AccessDeniedException.class,
                    () -> services.accessControlService().requireView(admin, SecuredResourceType.ACCOUNT, 99));
        }
    }

    @Test
    void deactivationPreservesMemberAndRevokesLogin() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
            long memberId = services.memberService().create("访客", null);
            long guestId = services.authenticationService().registerIdentity(admin, memberId, FamilyRole.GUEST);
            services.authenticationService().initializeCredential(guestId, "PIN", "246802".toCharArray());
            services.authenticationService().deactivate(admin, guestId);

            assertTrue(services.members().findById(memberId).isPresent());
            assertEquals(IdentityStatus.INACTIVE,
                    services.familySecurity().findIdentity(guestId).orElseThrow().status());
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.authenticationService().authenticate(guestId, "246802".toCharArray()));
        }
    }

    @Test
    void authorizedQueryFiltersBeforeMaterializingAndGrantRevocationIsImmediate() throws Exception {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());

            long secondMember = services.memberService().create("家庭成员", null);
            long secondIdentity = services.authenticationService().registerIdentity(admin, secondMember,
                    FamilyRole.MEMBER);
            services.authenticationService().initializeCredential(secondIdentity, "PIN", "135790".toCharArray());
            AccessContext member = services.authenticationService().authenticate(secondIdentity,
                    "135790".toCharArray());

            long account = services.accounts().findAll().get(0).id();
            long category = services.categories().findAll().stream()
                    .filter(item -> item.type() == com.billing.domain.CategoryType.EXPENSE)
                    .filter(item -> item.level() == 2).findFirst().orElseThrow().id();
            DbFixture.insertTxn(database, DbFixture.expense(1000, account, category));
            long privateTxn = DbFixture.lastInsertId(database);
            services.accessControlService().assign(member, SecuredResourceType.TXN, privateTxn,
                    secondMember, DataVisibility.PRIVATE);

            assertEquals(0, services.authorizedFinanceQueries()
                    .searchTransactions(admin, TxnQuery.all()).totalCount());
            long grant = services.accessControlService().grantPrivateAccess(member, adminId,
                    SecuredResourceType.TXN, privateTxn);
            assertEquals(1, services.authorizedFinanceQueries()
                    .searchTransactions(admin, TxnQuery.all()).totalCount());
            services.accessControlService().revokeGrant(member, grant);
            assertEquals(0, services.authorizedFinanceQueries()
                    .searchTransactions(admin, TxnQuery.all()).totalCount());
        }
    }

    @Test
    void switchClearsSensitiveStateAndDeactivatedSessionCannotBeReused() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
            services.securitySession().switchTo(admin);
            java.util.concurrent.atomic.AtomicInteger clears = new java.util.concurrent.atomic.AtomicInteger();
            services.securitySession().onClearSensitiveState(clears::incrementAndGet);
            services.securitySession().logout();
            assertEquals(1, clears.get());
            assertThrows(AccessDeniedException.class,
                    () -> services.authorizedFinanceQueries().countTransactions(admin, TxnQuery.all()));
        }
    }

    @Test
    void highRiskOperationsRequireAdminAndRecentVerification() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
            assertDoesNotThrow(() -> services.privilegedOperations().createBackup(admin, "权限测试"));
            assertDoesNotThrow(() -> services.privilegedOperations()
                    .setDailyBackupEnabled(admin, false));
            assertDoesNotThrow(() -> services.privilegedOperations().auditLogs(admin, 1, 20));

            AccessContext stale = new AccessContext(admin.sessionId(), admin.identityId(), admin.householdId(),
                    admin.memberId(), admin.role(), admin.authenticatedAt(),
                    admin.lastVerifiedAt().minusMinutes(6));
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.privilegedOperations().createBackup(stale, "不应创建"));
            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.privilegedOperations().setDailyBackupEnabled(stale, true));
        }
    }

    @Test
    void uiCanPreflightWhetherAnActiveSessionNeedsReverification() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp),
                    AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN",
                    "482913".toCharArray());
            AccessContext current = services.authenticationService().authenticate(adminId,
                    "482913".toCharArray());
            AccessContext stale = new AccessContext(current.sessionId(), current.identityId(),
                    current.householdId(), current.memberId(), current.role(),
                    current.authenticatedAt(), current.lastVerifiedAt().minusMinutes(6));

            assertFalse(services.authenticationService().needsRecentVerification(current));
            assertTrue(services.authenticationService().needsRecentVerification(stale));
            assertThrows(AccessDeniedException.class,
                    () -> services.authenticationService().needsRecentVerification(null));
        }
    }

    @Test
    void reverifiedSessionReplacesAndRevokesPreviousSession() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp),
                    AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN",
                    "482913".toCharArray());
            AccessContext original = services.authenticationService().authenticate(adminId,
                    "482913".toCharArray());
            services.securitySession().switchTo(original);
            AccessContext verified = services.authenticationService().reverify(original,
                    "482913".toCharArray());
            services.securitySession().adoptReverified(verified);

            assertEquals(verified.sessionId(), services.securitySession().requireCurrent().sessionId());
            assertThrows(AccessDeniedException.class,
                    () -> services.authorizedFinanceQueries().countTransactions(original,
                            TxnQuery.all()));
            assertDoesNotThrow(() -> services.authorizedFinanceQueries()
                    .countTransactions(verified, TxnQuery.all()));
        }
    }

    @Test
    void lastActiveAdministratorCannotBeDemoted() {
        try (Database database = Database.open(TempDb.paths(temp), AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, TempDb.paths(temp),
                    AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(adminId, "PIN",
                    "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId,
                    "482913".toCharArray());

            assertThrows(com.billing.infra.BusinessException.class,
                    () -> services.familyCollaborationService().changeRole(admin, adminId,
                            FamilyRole.MEMBER));
        }
    }
}

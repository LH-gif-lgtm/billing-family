package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Proves the cheap freshness marker observes both SQLite connections and preserves auth checks. */
class Phase4FAnalysisRevisionTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    @TempDir Path temp;

    @Test
    void stableReadsDoNotChangeTheRevisionOrFinancialData() {
        try (Fixture fixture = fixture()) {
            var before = fixture.services.intelligenceService().currentRevision(fixture.admin);
            var after = fixture.services.intelligenceService().currentRevision(fixture.admin);
            assertEquals(before, after, "版本查询自身必须是纯只读");
            assertEquals(0, fixture.services.authorizedFinanceQueries().countTransactions(
                    fixture.admin, TxnQuery.builder().build()));
        }
    }

    @Test
    void ownConnectionWritesChangeTheRevisionWithoutNeedingTransactionCountChanges() {
        try (Fixture fixture = fixture()) {
            var before = fixture.services.intelligenceService().currentRevision(fixture.admin);
            fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "同连接新分类", CategoryType.EXPENSE, null, null));
            var after = fixture.services.intelligenceService().currentRevision(fixture.admin);
            assertNotEquals(before, after);
            assertTrue(after.connectionChanges() > before.connectionChanges());
            assertEquals(0, fixture.services.authorizedFinanceQueries().countTransactions(
                    fixture.admin, TxnQuery.builder().build()));
        }
    }

    @Test
    void committedOtherConnectionWriteChangesExternalVersion() throws Exception {
        try (Fixture fixture = fixture()) {
            long category = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "外连接前名称", CategoryType.EXPENSE, null, null));
            var before = fixture.services.intelligenceService().currentRevision(fixture.admin);
            try (var external = fixture.database.connections().newReadConnection();
                    PreparedStatement update = external.prepareStatement("UPDATE category SET name=? WHERE id=?")) {
                update.setString(1, "外连接后名称");
                update.setLong(2, category);
                assertEquals(1, update.executeUpdate());
            }
            var after = fixture.services.intelligenceService().currentRevision(fixture.admin);
            assertNotEquals(before, after);
            assertNotEquals(before.externalVersion(), after.externalVersion());
            assertEquals(before.connectionChanges(), after.connectionChanges(),
                    "外连接变更不能靠当前连接 total_changes 冒充检测到");
        }
    }

    @Test
    void realGrantRevocationChangesRevisionAndImmediatelyRemovesAuthorizedEvidence() {
        try (Fixture fixture = fixture()) {
            AccessContext owner = member(fixture);
            long account = fixture.services.familyFinanceService().createAccount(owner,
                    new AccountService.CreateCommand("版本授权测试账户", AccountType.CASH,
                            Money.parse("1000"), null), DataVisibility.PRIVATE);
            long category = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "版本授权测试分类", CategoryType.EXPENSE, null, null));
            long txn = fixture.services.familyFinanceService().createTransaction(owner,
                    TransactionCommand.expense(Money.parse("77"), account, category,
                            LocalDateTime.of(2026, 10, 8, 9, 0)).confirmedByUser(), DataVisibility.PRIVATE).txnId();
            assertEquals(0, fixture.services.authorizedFinanceQueries().countTransactions(
                    fixture.admin, TxnQuery.builder().build()), "管理员默认不能读取他人私人交易");
            long grant = fixture.services.accessControlService().grantPrivateAccess(owner,
                    fixture.admin.identityId(), SecuredResourceType.TXN, txn);
            assertEquals(1, fixture.services.authorizedFinanceQueries().countTransactions(
                    fixture.admin, TxnQuery.builder().build()));
            var granted = fixture.services.intelligenceService().currentRevision(fixture.admin);
            fixture.services.accessControlService().revokeGrant(owner, grant);
            assertNotEquals(granted, fixture.services.intelligenceService().currentRevision(fixture.admin));
            assertThrows(AccessDeniedException.class, () -> fixture.services.authorizedFinanceQueries()
                    .transactionDetail(fixture.admin, txn));
            assertEquals(0, fixture.services.authorizedFinanceQueries().countTransactions(
                    fixture.admin, TxnQuery.builder().build()));
        }
    }

    @Test
    void loggedOutOrDeactivatedSessionsCannotReadAFreshnessMarker() {
        try (Fixture fixture = fixture()) {
            AccessContext member = member(fixture);
            fixture.services.intelligenceService().currentRevision(member);
            fixture.services.familyCollaborationService().deactivate(fixture.admin, member.identityId());
            assertThrows(AccessDeniedException.class,
                    () -> fixture.services.intelligenceService().currentRevision(member));
            fixture.services.authenticationService().logout(fixture.admin);
            assertThrows(AccessDeniedException.class,
                    () -> fixture.services.intelligenceService().currentRevision(fixture.admin));
        }
    }

    private AccessContext member(Fixture fixture) {
        long member = fixture.services.memberService().create("版本测试成员", null);
        long identity = fixture.services.authenticationService().registerIdentity(fixture.admin, member, FamilyRole.MEMBER);
        fixture.services.authenticationService().initializeCredential(identity, "PIN", "246810".toCharArray());
        return fixture.services.authenticationService().authenticate(identity, "246810".toCharArray());
    }

    private Fixture fixture() {
        AppPaths paths = TempDb.paths(temp);
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
        long identity = services.authenticationService().identities().getFirst().id();
        services.authenticationService().initializeCredential(identity, "PIN", "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(identity, "482913".toCharArray());
        services.securitySession().switchTo(admin);
        return new Fixture(database, services, admin);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin) implements AutoCloseable {
        @Override public void close() { database.close(); }
    }
}

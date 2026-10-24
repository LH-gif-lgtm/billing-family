package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnType;
import com.billing.intelligence.data.AnalysisDataLimitException;
import com.billing.intelligence.data.AuthorizedAnalysisDataSource;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.Phase4BRiskAnalysis;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IntelligenceAuthorizationTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    @Test
    void privateTransactionsRequireExplicitGrantAndRevocationAppliesOnNextRun() {
        try (Fixture fixture = fixture()) {
            long account = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("私人检测账户", AccountType.CASH,
                            Money.parse("1000"), null), DataVisibility.PRIVATE);
            long category = fixture.services.categories().findAll().stream()
                    .filter(item -> item.type() == CategoryType.EXPENSE && item.level() == 2)
                    .findFirst().orElseThrow().id();
            long first = fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.expense(Money.parse("28.80"), account, category,
                            LocalDateTime.of(2026, 10, 8, 9, 0))
                            .withRemark("测试商户 订单 123456").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();
            long second = fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.expense(Money.parse("28.80"), account, category,
                            LocalDateTime.of(2026, 10, 8, 9, 5))
                            .withRemark("测试商户 订单 654321").confirmedByUser(),
                    DataVisibility.PRIVATE).txnId();
            DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));

            var ownerResult = fixture.services.intelligenceService().analyzeRisks(fixture.member, range);
            var adminBefore = fixture.services.intelligenceService().analyzeRisks(fixture.admin, range);
            assertEquals(1, ownerResult.duplicates().findings().size());
            assertTrue(adminBefore.duplicates().findings().isEmpty(),
                    "管理员不能默认分析其他成员的私人账单");

            fixture.services.securitySession().switchTo(fixture.member);
            AtomicInteger cleared = new AtomicInteger();
            fixture.services.securitySession().onClearSensitiveState(cleared::incrementAndGet);
            fixture.services.securitySession().switchTo(fixture.admin);
            assertEquals(1, cleared.get(), "切换成员必须触发旧身份敏感状态清理");
            var switchedResult = fixture.services.intelligenceService().analyzeRisks(
                    fixture.services.securitySession().requireCurrent(), range);
            assertTrue(switchedResult.duplicates().findings().isEmpty(),
                    "切换成员后必须重新按新身份授权分析，不能复用旧结果");

            long firstGrant = fixture.services.accessControlService().grantPrivateAccess(
                    fixture.member, fixture.admin.identityId(), SecuredResourceType.TXN, first);
            long secondGrant = fixture.services.accessControlService().grantPrivateAccess(
                    fixture.member, fixture.admin.identityId(), SecuredResourceType.TXN, second);
            var adminGranted = fixture.services.intelligenceService().analyzeRisks(fixture.admin, range);
            assertEquals(1, adminGranted.duplicates().findings().size());

            fixture.services.accessControlService().revokeGrant(fixture.member, secondGrant);
            var adminRevoked = fixture.services.intelligenceService().analyzeRisks(fixture.admin, range);
            assertTrue(adminRevoked.duplicates().findings().isEmpty(),
                    "撤销任一关联交易的授权后，不得继续暴露配对或数量");
            fixture.services.accessControlService().revokeGrant(fixture.member, firstGrant);
        }
    }

    @Test
    void logoutAndMemberChangeCannotReusePreviousAnalysisInput() {
        try (Fixture fixture = fixture()) {
            DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
            var before = fixture.services.intelligenceService().analyzeRisks(fixture.member, range);
            assertFalse(before.allResults().stream()
                    .anyMatch(item -> item.status() == AnalysisStatus.NO_PERMISSION));

            fixture.services.authenticationService().logout(fixture.member);
            var after = fixture.services.intelligenceService().analyzeRisks(fixture.member, range);
            assertTrue(after.allResults().stream()
                    .allMatch(item -> item.status() == AnalysisStatus.NO_PERMISSION));
            assertTrue(after.allResults().stream()
                    .allMatch(item -> item.evidence().sampleCount() == 0));

            var admin = fixture.services.intelligenceService().analyzeRisks(fixture.admin, range);
            assertTrue(admin.allResults().stream()
                    .noneMatch(item -> item.status() == AnalysisStatus.NO_PERMISSION));
        }
    }

    @Test
    void deactivatedMemberSessionIsRejectedWithoutLeakingPreviousCounts() {
        try (Fixture fixture = fixture()) {
            DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
            fixture.services.familyCollaborationService().deactivate(fixture.admin,
                    fixture.member.identityId());

            var result = fixture.services.intelligenceService().analyzeRisks(fixture.member, range);

            assertTrue(result.allResults().stream()
                    .allMatch(item -> item.status() == AnalysisStatus.NO_PERMISSION));
            assertTrue(result.allResults().stream()
                    .allMatch(item -> item.evidence().sampleCount() == 0));
        }
    }

    @Test
    void voidedTransactionIsExcludedFromDuplicateAnalysis() {
        try (Fixture fixture = fixture()) {
            long account = fixture.services.familyFinanceService().createAccount(fixture.member,
                    new AccountService.CreateCommand("作废检测账户", AccountType.CASH,
                            Money.parse("1000"), null), DataVisibility.PRIVATE);
            long category = fixture.services.categories().findAll().stream()
                    .filter(item -> item.type() == CategoryType.EXPENSE && item.level() == 2)
                    .findFirst().orElseThrow().id();
            fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.expense(Money.parse("18.80"), account, category,
                            LocalDateTime.of(2026, 10, 9, 9, 0)).withRemark("作废检测")
                            .confirmedByUser(), DataVisibility.PRIVATE);
            long voided = fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.expense(Money.parse("18.80"), account, category,
                            LocalDateTime.of(2026, 10, 9, 9, 2)).withRemark("作废检测")
                            .confirmedByUser(), DataVisibility.PRIVATE).txnId();
            fixture.services.familyFinanceService().voidTransaction(fixture.member, voided,
                    "自动化测试作废");

            var result = fixture.services.intelligenceService().analyzeRisks(fixture.member,
                    DateRange.ofMonth(LocalDate.of(2026, 10, 1)));

            assertTrue(result.duplicates().findings().isEmpty());
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.duplicates().status());
        }
    }

    @Test
    void revokedGrantDuringComputationDiscardsAllFindingsAndCounts() {
        try (Fixture fixture = fixture()) {
            long account = account(fixture, DataVisibility.PRIVATE);
            long first = expense(fixture, account, "28.80", 8, 0, DataVisibility.PRIVATE);
            long second = expense(fixture, account, "28.80", 8, 5, DataVisibility.PRIVATE);
            fixture.services.accessControlService().grantPrivateAccess(fixture.member,
                    fixture.admin.identityId(), SecuredResourceType.TXN, first);
            long grant = fixture.services.accessControlService().grantPrivateAccess(fixture.member,
                    fixture.admin.identityId(), SecuredResourceType.TXN, second);
            var service = serviceWithCompletion(fixture, () -> fixture.services.accessControlService()
                    .revokeGrant(fixture.member, grant));

            assertUnavailable(service.analyzeRisks(fixture.admin, month()), AnalysisStatus.STALE);
        }
    }

    @Test
    void switchingDesktopIdentityDuringComputationDiscardsPreviousIdentityResult() {
        try (Fixture fixture = fixture()) {
            long account = account(fixture, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 0, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 5, DataVisibility.PRIVATE);
            fixture.services.securitySession().switchTo(fixture.member);
            var service = serviceWithCompletion(fixture,
                    () -> fixture.services.securitySession().switchTo(fixture.admin));

            assertUnavailable(service.analyzeRisks(fixture.member, month()), AnalysisStatus.STALE);
        }
    }

    @Test
    void logoutDuringComputationDiscardsPreviousCounts() {
        try (Fixture fixture = fixture()) {
            long account = account(fixture, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 0, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 5, DataVisibility.PRIVATE);
            var service = serviceWithCompletion(fixture,
                    () -> fixture.services.authenticationService().logout(fixture.member));

            assertUnavailable(service.analyzeRisks(fixture.member, month()),
                    AnalysisStatus.NO_PERMISSION);
        }
    }

    @Test
    void deactivationDuringComputationDiscardsPreviousCounts() {
        try (Fixture fixture = fixture()) {
            long account = account(fixture, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 0, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 5, DataVisibility.PRIVATE);
            var service = serviceWithCompletion(fixture,
                    () -> fixture.services.familyCollaborationService().deactivate(fixture.admin,
                            fixture.member.identityId()));

            assertUnavailable(service.analyzeRisks(fixture.member, month()),
                    AnalysisStatus.NO_PERMISSION);
        }
    }

    @Test
    void guestOnlyAnalyzesFamilyVisibilityWhileOrdinaryMemberCanAnalyzePersonalShared() {
        try (Fixture fixture = fixture()) {
            // Shared-account transactions are FAMILY by business rule, so use a private account
            // to exercise each transaction's requested visibility without changing that rule.
            long account = account(fixture, DataVisibility.PRIVATE);
            expense(fixture, account, "10", 8, 0, DataVisibility.FAMILY);
            expense(fixture, account, "10", 8, 5, DataVisibility.FAMILY);
            expense(fixture, account, "20", 9, 0, DataVisibility.PERSONAL_SHARED);
            expense(fixture, account, "20", 9, 5, DataVisibility.PERSONAL_SHARED);
            expense(fixture, account, "30", 10, 0, DataVisibility.PRIVATE);
            expense(fixture, account, "30", 10, 5, DataVisibility.PRIVATE);
            AccessContext guest = register(fixture.services, fixture.admin, "分析访客",
                    FamilyRole.GUEST);
            AccessContext ordinary = register(fixture.services, fixture.admin, "另一普通成员",
                    FamilyRole.MEMBER);

            var guestResult = fixture.services.intelligenceService().analyzeRisks(guest, month());
            var memberResult = fixture.services.intelligenceService().analyzeRisks(ordinary, month());

            assertEquals(1, guestResult.duplicates().findings().size());
            assertEquals(2, guestResult.duplicates().evidence().sampleCount());
            assertEquals(2, memberResult.duplicates().findings().size());
            assertEquals(4, memberResult.duplicates().evidence().sampleCount());
        }
    }

    @Test
    void recurringRuleSecurityOwnerIsIndependentFromLastTemplateMember() {
        try (Fixture fixture = fixture()) {
            long account = account(fixture, DataVisibility.FAMILY);
            long category = category(fixture);
            long rule = fixture.services.familyFinanceService().createRecurringRule(fixture.member,
                    "家庭订阅检测", TxnType.EXPENSE, Money.parse("50"), account, category,
                    RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 7, 1), null,
                    "家庭订阅", DataVisibility.FAMILY);
            fixture.services.familyFinanceService().updateRecurringRule(fixture.admin, rule,
                    "家庭订阅检测", TxnType.EXPENSE, Money.parse("50"), account, category,
                    RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 7, 1), null, "家庭订阅");

            var projection = fixture.services.familyFinanceService()
                    .analysisRecurringRules(fixture.admin).stream()
                    .filter(item -> item.rule().id() == rule).findFirst().orElseThrow();
            var snapshot = dataSource(fixture).load(fixture.admin, month(), month(),
                    EnumSet.of(TxnType.EXPENSE), 10);

            assertEquals(fixture.admin.memberId(), projection.rule().memberId());
            assertEquals(fixture.member.memberId(), projection.ownerMemberId());
            assertEquals(fixture.member.memberId(), snapshot.recurringRules().getFirst().ownerMemberId(),
                    "分析归属必须取 resource_access，不能用最后编辑模板的成员替代安全所有者");
        }
    }

    @Test
    void safetyLimitRejectsCompleteAuthorizedInputRatherThanSilentlyTruncating() {
        try (Fixture fixture = fixture()) {
            long account = account(fixture, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 0, DataVisibility.PRIVATE);
            expense(fixture, account, "28.80", 8, 5, DataVisibility.PRIVATE);

            assertThrows(AnalysisDataLimitException.class,
                    () -> dataSource(fixture).load(fixture.member, month(), month(),
                            EnumSet.of(TxnType.EXPENSE), 1));
        }
    }

    private IntelligenceService serviceWithCompletion(Fixture fixture, Runnable completion) {
        return new IntelligenceService(dataSource(fixture), fixture.services.settings(), CLOCK,
                fixture.services.securitySession(), completion);
    }

    private AuthorizedAnalysisDataSource dataSource(Fixture fixture) {
        return new AuthorizedAnalysisDataSource(fixture.services.authorizedFinanceQueries(),
                fixture.services.familyFinanceService(), fixture.services.categoryService());
    }

    private static void assertUnavailable(Phase4BRiskAnalysis result, AnalysisStatus expected) {
        assertTrue(result.allResults().stream().allMatch(item -> item.status() == expected));
        assertTrue(result.allResults().stream().allMatch(item -> item.findings().isEmpty()
                && item.evidence().sampleCount() == 0
                && item.evidence().transactionIds().isEmpty()
                && item.evidence().recurringRuleIds().isEmpty()));
    }

    private DateRange month() {
        return DateRange.ofMonth(LocalDate.of(2026, 10, 1));
    }

    private long account(Fixture fixture, DataVisibility visibility) {
        return fixture.services.familyFinanceService().createAccount(fixture.member,
                new AccountService.CreateCommand("隔离分析测试账户", AccountType.CASH,
                        Money.parse("1000"), null), visibility);
    }

    private long category(Fixture fixture) {
        return fixture.services.categories().findAll().stream()
                .filter(item -> item.type() == CategoryType.EXPENSE && item.level() == 2)
                .findFirst().orElseThrow().id();
    }

    private long expense(Fixture fixture, long account, String amount, int day, int minute,
            DataVisibility visibility) {
        return fixture.services.familyFinanceService().createTransaction(fixture.member,
                TransactionCommand.expense(Money.parse(amount), account, category(fixture),
                        LocalDateTime.of(2026, 10, day, 9, minute)).withRemark("隔离分析测试商户")
                        .confirmedByUser(), visibility).txnId();
    }

    private AccessContext register(AppServices services, AccessContext admin, String name,
            FamilyRole role) {
        long member = services.memberService().create(name, null);
        long identity = services.authenticationService().registerIdentity(admin, member, role);
        char[] credential = "246801".toCharArray();
        services.authenticationService().initializeCredential(identity, "PIN", credential);
        return services.authenticationService().authenticate(identity, "246801".toCharArray());
    }

    private Fixture fixture() {
        AppPaths paths = TempDb.paths(temp);
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
        long adminId = services.authenticationService().identities().getFirst().id();
        services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(adminId,
                "482913".toCharArray());
        long memberId = services.memberService().create("分析成员", null);
        long identityId = services.authenticationService().registerIdentity(admin, memberId,
                FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identityId, "PIN", "135790".toCharArray());
        AccessContext member = services.authenticationService().authenticate(identityId,
                "135790".toCharArray());
        return new Fixture(database, services, admin, member);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin,
                           AccessContext member) implements AutoCloseable {
        @Override
        public void close() {
            database.close();
        }
    }
}

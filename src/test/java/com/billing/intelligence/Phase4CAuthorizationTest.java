package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.billing.domain.TxnType;
import com.billing.intelligence.data.AuthorizedAnalysisDataSource;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.CategoryRequest;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Phase4CAuthorizationTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final CategoryRequest REQUEST = new CategoryRequest(TxnType.EXPENSE,
            Money.parse("10"), "", "分类预测测试咖啡");
    @TempDir Path temp;
    private int fixtureSequence;
    /** 每次 seed 调用一个序号：账户名必须可预期地唯一（启用中账户名不可重复是生产规则）。 */
    private int seedCallSequence;

    @Test
    void administratorCannotAnalyzeAnotherMembersPrivateHistoryInAnyModule() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            assertAllReady(results(fixture.services.intelligenceService(), fixture.member,
                    PlanningTarget.PERSONAL));
            fixture.services.securitySession().switchTo(fixture.admin);
            assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                    PlanningTarget.PERSONAL));
            assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                    PlanningTarget.FAMILY));
        }
    }

    @Test
    void explicitPrivateGrantsDoNotTurnOtherMembersHistoryIntoPersonalTraining() {
        try (Fixture fixture = fixture()) {
            List<Long> privateIds = seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            grant(fixture, privateIds);
            fixture.services.securitySession().switchTo(fixture.admin);
            assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                    PlanningTarget.PERSONAL));
            assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                    PlanningTarget.FAMILY));
        }
    }

    @Test
    void personalAndFamilyForecastsAndBudgetSuggestionsUseDisjointEvidence() {
        try (Fixture fixture = fixture()) {
            List<Long> personalIds = seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            List<Long> familyIds = seed(fixture, fixture.member, DataVisibility.FAMILY, "30");
            IntelligenceService service = fixture.services.intelligenceService();
            var personalForecast = service.forecastMonth(fixture.member, PlanningTarget.PERSONAL);
            var familyForecast = service.forecastMonth(fixture.member, PlanningTarget.FAMILY);
            var personalBudget = service.suggestBudgets(fixture.member, PlanningTarget.PERSONAL);
            var familyBudget = service.suggestBudgets(fixture.member, PlanningTarget.FAMILY);
            assertAllReady(List.of(personalForecast, familyForecast, personalBudget, familyBudget));
            assertEquals(Money.parse("10"), personalForecast.findings().getFirst().actualExpense());
            assertEquals(Money.parse("30"), familyForecast.findings().getFirst().actualExpense());
            assertIdsWithin(personalForecast, personalIds);
            assertIdsWithin(personalBudget, personalIds);
            assertIdsWithin(familyForecast, familyIds);
            assertIdsWithin(familyBudget, familyIds);
            assertTrue(personalBudget.findings().stream().allMatch(item -> item.target() == PlanningTarget.PERSONAL));
            assertTrue(familyBudget.findings().stream().allMatch(item -> item.target() == PlanningTarget.FAMILY));
        }
    }

    @Test
    void guestCanUseFamilyDictionaryAndPlanningWithoutPrivateOrPersonalSharedEvidence() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            seed(fixture, fixture.member, DataVisibility.PERSONAL_SHARED, "10");
            List<Long> familyIds = seed(fixture, fixture.member, DataVisibility.FAMILY, "10");
            AccessContext guest = register(fixture.services, fixture.admin, "预测访客", FamilyRole.GUEST);
            fixture.services.securitySession().switchTo(guest);
            var family = results(fixture.services.intelligenceService(), guest, PlanningTarget.FAMILY);
            assertAllReady(family);
            family.forEach(result -> assertIdsWithin(result, familyIds));
            assertEquals(familyIds.size(), family.getFirst().evidence().sampleCount());
            var personalForecast = fixture.services.intelligenceService().forecastMonth(guest, PlanningTarget.PERSONAL);
            var personalBudget = fixture.services.intelligenceService().suggestBudgets(guest, PlanningTarget.PERSONAL);
            assertNoEvidence(List.of(personalForecast, personalBudget));
        }
    }

    @Test
    void disablingCategoryImmediatelyRemovesCachedOrPreviouslyRecommendedChoice() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            var before = fixture.services.intelligenceService().recommendCategories(fixture.member, REQUEST);
            assertEquals(AnalysisStatus.READY, before.status());
            assertEquals(fixture.categoryId, before.findings().getFirst().categoryId());
            fixture.services.categoryService().deactivate(fixture.categoryId);
            var after = fixture.services.intelligenceService().recommendCategories(fixture.member, REQUEST);
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, after.status());
            assertTrue(after.findings().isEmpty());
            assertEquals(0, after.evidence().sampleCount());
        }
    }

    @Test
    void disablingCategoryDuringComputationDiscardsTheAlreadyComputedSuggestion() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            IntelligenceService service = withCompletion(fixture,
                    () -> fixture.services.categoryService().deactivate(fixture.categoryId));
            assertUnavailable(service.recommendCategories(fixture.member, REQUEST), AnalysisStatus.STALE);
        }
    }

    @Test
    void revokedPrivateGrantsNeverLeaveOldEvidenceInAnyNewModule() {
        try (Fixture fixture = fixture()) {
            List<Long> privateIds = seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            List<Long> grantIds = grant(fixture, privateIds);
            fixture.services.securitySession().switchTo(fixture.admin);
            assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                    PlanningTarget.PERSONAL));
            grantIds.forEach(id -> fixture.services.accessControlService().revokeGrant(fixture.member, id));
            assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                    PlanningTarget.PERSONAL));
        }
    }

    @Test
    void grantRevokedDuringEachComputationCannotExposeAnExcludedPrivateTransactionOrCount() {
        for (int module = 0; module < 3; module++) {
            try (Fixture fixture = fixture()) {
                List<Long> privateIds = seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
                List<Long> grantIds = grant(fixture, privateIds);
                fixture.services.securitySession().switchTo(fixture.admin);
                assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                        PlanningTarget.PERSONAL));
                IntelligenceService service = withCompletion(fixture, () -> grantIds.forEach(id ->
                        fixture.services.accessControlService().revokeGrant(fixture.member, id)));
                // F strengthens invalidation: any authorization change during a request is STALE,
                // even when the selected personal scope already excludes the granted rows.
                // Keep all zero-evidence checks, and also require that findings are empty.
                assertUnavailable(invoke(service, fixture.admin, module), AnalysisStatus.STALE);
                assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                        PlanningTarget.PERSONAL));
            }
        }
    }

    @Test
    void memberSwitchDuringEachComputationClearsOldSensitiveResult() {
        for (int module = 0; module < 3; module++) {
            try (Fixture fixture = fixture()) {
                seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
                fixture.services.securitySession().switchTo(fixture.member);
                AtomicInteger cleared = new AtomicInteger();
                fixture.services.securitySession().onClearSensitiveState(cleared::incrementAndGet);
                IntelligenceService service = withCompletion(fixture,
                        () -> fixture.services.securitySession().switchTo(fixture.admin));
                assertUnavailable(invoke(service, fixture.member, module), AnalysisStatus.STALE);
                assertEquals(1, cleared.get());
                assertNoEvidence(results(fixture.services.intelligenceService(), fixture.admin,
                        PlanningTarget.PERSONAL));
            }
        }
    }

    @Test
    void logoutDuringEachComputationDiscardsFindingsAndCounts() {
        for (int module = 0; module < 3; module++) {
            try (Fixture fixture = fixture()) {
                seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
                IntelligenceService service = withCompletion(fixture,
                        () -> fixture.services.authenticationService().logout(fixture.member));
                assertUnavailable(invoke(service, fixture.member, module), AnalysisStatus.NO_PERMISSION);
            }
        }
    }

    @Test
    void deactivationDuringEachComputationDiscardsFindingsAndCounts() {
        for (int module = 0; module < 3; module++) {
            try (Fixture fixture = fixture()) {
                seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
                IntelligenceService service = withCompletion(fixture, () -> fixture.services
                        .familyCollaborationService().deactivate(fixture.admin, fixture.member.identityId()));
                assertUnavailable(invoke(service, fixture.member, module), AnalysisStatus.NO_PERMISSION);
            }
        }
    }

    @Test
    void desktopIdentityMismatchRejectsAllThreeEntryPoints() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            fixture.services.securitySession().switchTo(fixture.admin);
            results(fixture.services.intelligenceService(), fixture.member, PlanningTarget.PERSONAL)
                    .forEach(result -> assertUnavailable(result, AnalysisStatus.NO_PERMISSION));
        }
    }

    @Test
    void loggedOutSessionsCannotReusePreviouslyReadyResults() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            assertAllReady(results(fixture.services.intelligenceService(), fixture.member,
                    PlanningTarget.PERSONAL));
            fixture.services.authenticationService().logout(fixture.member);
            results(fixture.services.intelligenceService(), fixture.member, PlanningTarget.PERSONAL)
                    .forEach(result -> assertUnavailable(result, AnalysisStatus.NO_PERMISSION));
        }
    }

    @Test
    void stableFixedClockCallsHaveIdenticalResultsAndDoNotCreateTransactionsOrBudgets() {
        try (Fixture fixture = fixture()) {
            seed(fixture, fixture.member, DataVisibility.PRIVATE, "10");
            long transactionsBefore = fixture.services.categoryService().referenceCount(fixture.categoryId);
            int budgetsBefore = fixture.services.familyFinanceService().analysisBudgets(fixture.member).size();
            var expected = results(fixture.services.intelligenceService(), fixture.member, PlanningTarget.PERSONAL);
            var actual = results(fixture.services.intelligenceService(), fixture.member, PlanningTarget.PERSONAL);
            assertAllReady(actual);
            assertEquals(expected, actual);
            assertEquals(transactionsBefore, fixture.services.categoryService().referenceCount(fixture.categoryId));
            assertEquals(budgetsBefore, fixture.services.familyFinanceService().analysisBudgets(fixture.member).size());
        }
    }

    private List<AnalysisResult<?>> results(IntelligenceService service, AccessContext actor,
            PlanningTarget target) {
        return List.of(service.recommendCategories(actor, REQUEST), service.forecastMonth(actor, target),
                service.suggestBudgets(actor, target));
    }

    private AnalysisResult<?> invoke(IntelligenceService service, AccessContext actor, int module) {
        return switch (module) {
            case 0 -> service.recommendCategories(actor, REQUEST);
            case 1 -> service.forecastMonth(actor, PlanningTarget.PERSONAL);
            case 2 -> service.suggestBudgets(actor, PlanningTarget.PERSONAL);
            default -> throw new IllegalArgumentException("未知测试模块");
        };
    }

    private void assertAllReady(List<? extends AnalysisResult<?>> results) {
        results.forEach(result -> assertEquals(AnalysisStatus.READY, result.status(), result.conclusion()));
    }

    private void assertNoEvidence(List<? extends AnalysisResult<?>> results) {
        results.forEach(result -> {
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status(), result.conclusion());
            assertEquals(0, result.evidence().sampleCount());
            assertTrue(result.evidence().transactionIds().isEmpty());
            assertTrue(result.evidence().recurringRuleIds().isEmpty());
        });
    }

    private void assertUnavailable(AnalysisResult<?> result, AnalysisStatus status) {
        assertEquals(status, result.status(), result.conclusion());
        assertTrue(result.findings().isEmpty());
        assertEquals(0, result.evidence().sampleCount());
        assertTrue(result.evidence().transactionIds().isEmpty());
        assertTrue(result.evidence().recurringRuleIds().isEmpty());
    }

    private void assertIdsWithin(AnalysisResult<?> result, List<Long> permitted) {
        assertFalse(result.evidence().transactionIds().isEmpty());
        assertTrue(Set.copyOf(permitted).containsAll(result.evidence().transactionIds()));
    }

    private IntelligenceService withCompletion(Fixture fixture, Runnable action) {
        return new IntelligenceService(new AuthorizedAnalysisDataSource(
                fixture.services.authorizedFinanceQueries(), fixture.services.familyFinanceService(),
                fixture.services.categoryService()), fixture.services.settings(), CLOCK,
                fixture.services.securitySession(), action);
    }

    private List<Long> grant(Fixture fixture, List<Long> privateIds) {
        return privateIds.stream().map(id -> fixture.services.accessControlService().grantPrivateAccess(
                fixture.member, fixture.admin.identityId(), SecuredResourceType.TXN, id)).toList();
    }

    private List<Long> seed(Fixture fixture, AccessContext owner, DataVisibility visibility, String amount) {
        // 账户名带序号：一个用例会 seed 多次（私人 / 家庭 / 共享各一批），
        // 而启用中账户名唯一是**正确的生产规则**——夹具不能指望用同一个名字反复建账户。
        // 用例断言的是"按交易可见性隔离的证据"，账户各不相同不影响断言。
        seedCallSequence++;
        long account = fixture.services.familyFinanceService().createAccount(owner,
                new AccountService.CreateCommand("预测隔离测试账户-" + seedCallSequence,
                        AccountType.CASH, Money.parse("100000"), null), DataVisibility.PRIVATE);
        List<Long> ids = new ArrayList<>();
        for (int month = 6; month <= 9; month++) {
            for (int day : List.of(8, 25)) {
                ids.add(expense(fixture, owner, account, LocalDateTime.of(2026, month, day, 9, 0),
                        visibility, amount));
            }
        }
        ids.add(expense(fixture, owner, account, LocalDateTime.of(2026, 10, 8, 9, 0), visibility, amount));
        return ids;
    }

    private long expense(Fixture fixture, AccessContext owner, long account, LocalDateTime at,
            DataVisibility visibility, String amount) {
        return fixture.services.familyFinanceService().createTransaction(owner,
                TransactionCommand.expense(Money.parse(amount), account, fixture.categoryId, at)
                        .withRemark(REQUEST.remark()).confirmedByUser(), visibility).txnId();
    }

    private AccessContext register(AppServices services, AccessContext admin, String name, FamilyRole role) {
        long member = services.memberService().create(name, null);
        long identity = services.authenticationService().registerIdentity(admin, member, role);
        services.authenticationService().initializeCredential(identity, "PIN", "246801".toCharArray());
        return services.authenticationService().authenticate(identity, "246801".toCharArray());
    }

    private Fixture fixture() {
        AppPaths paths = TempDb.paths(temp.resolve("case-" + fixtureSequence++));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
        long adminId = services.authenticationService().identities().getFirst().id();
        services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
        services.securitySession().switchTo(admin);
        AccessContext member = register(services, admin, "分类预测测试成员", FamilyRole.MEMBER);
        services.securitySession().switchTo(member);
        long root = services.categoryService().create(new CategoryService.CreateCommand(
                "预测隔离测试分类", CategoryType.EXPENSE, null, null));
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "测试咖啡", CategoryType.EXPENSE, root, null));
        return new Fixture(database, services, admin, member, category);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin,
                           AccessContext member, long categoryId) implements AutoCloseable {
        @Override public void close() { database.close(); }
    }
}

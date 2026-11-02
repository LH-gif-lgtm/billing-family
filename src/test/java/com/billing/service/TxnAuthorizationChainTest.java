package com.billing.service;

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
import com.billing.report.ComparisonMode;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.report.ReportPeriod;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnType;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.ReportCenterViewModel;
import com.billing.ui.viewmodel.TxnListViewModel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 三身份 TXN 授权全链路（合成账本）。
 *
 * <p>覆盖 ADMIN / MEMBER-A / MEMBER-B 的列表、详情、搜索、筛选、报表、CSV 与撤销后失效。
 * 真实 GUI 证据另见 docs/release-readiness/TXN_AUTHORIZATION_ACCEPTANCE.md。
 */
class TxnAuthorizationChainTest {

    @TempDir Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private AccessContext admin;
    private AccessContext memberA;
    private AccessContext memberB;
    private long familyAccount;
    private long memberAPrivate;
    private long memberBPrivate;
    private long adminPrivate;
    private long food;
    private long rent;
    private long aPrivate101;
    private long aPrivate102;
    private long aFamily103;
    private long bPrivate104;
    private long adminPrivate105;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(
                adminIdentity, "PIN", "482913".toCharArray());
        admin = services.authenticationService().authenticate(adminIdentity, "482913".toCharArray());
        services.securitySession().switchTo(admin);

        long aIdentity = services.familyCollaborationService()
                .createMember(admin, "MEMBER-A", FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(aIdentity, "PIN", "246802".toCharArray());
        memberA = services.authenticationService().authenticate(aIdentity, "246802".toCharArray());

        long bIdentity = services.familyCollaborationService()
                .createMember(admin, "MEMBER-B", FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(bIdentity, "PIN", "135724".toCharArray());
        memberB = services.authenticationService().authenticate(bIdentity, "135724".toCharArray());
        A = memberA;
        B = memberB;

        familyAccount = services.familyFinanceService().createAccount(admin,
                new AccountService.CreateCommand("家庭共同账户", AccountType.BANK_CARD,
                        Money.parse("5000.00"), null), DataVisibility.FAMILY);
        adminPrivate = services.familyFinanceService().createAccount(admin,
                new AccountService.CreateCommand("管理员私人账户", AccountType.CASH,
                        Money.parse("1000.00"), null), DataVisibility.PRIVATE);
        memberAPrivate = services.familyFinanceService().createAccount(memberA,
                new AccountService.CreateCommand("MEMBER-A 私人账户", AccountType.CASH,
                        Money.parse("1000.00"), null), DataVisibility.PRIVATE);
        memberBPrivate = services.familyFinanceService().createAccount(memberB,
                new AccountService.CreateCommand("MEMBER-B 私人账户", AccountType.CASH,
                        Money.parse("1000.00"), null), DataVisibility.PRIVATE);

        food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();

        aPrivate101 = services.familyFinanceService().createTransaction(memberA,
                TransactionCommand.expense(Money.parse("123.45"), memberAPrivate, food,
                        LocalDateTime.of(2026, 10, 5, 12, 0))
                        .withRemark("TXN-A-PRIVATE-101").confirmedByUser(),
                DataVisibility.PRIVATE).txnId();
        aPrivate102 = services.familyFinanceService().createTransaction(memberA,
                TransactionCommand.expense(Money.parse("67.89"), memberAPrivate, rent,
                        LocalDateTime.of(2026, 10, 18, 9, 30))
                        .withRemark("TXN-A-PRIVATE-102").confirmedByUser(),
                DataVisibility.PRIVATE).txnId();
        aFamily103 = services.familyFinanceService().createTransaction(memberA,
                TransactionCommand.expense(Money.parse("50.00"), familyAccount, food,
                        LocalDateTime.of(2026, 10, 9, 18, 0))
                        .withRemark("TXN-A-FAMILY-103").confirmedByUser(),
                DataVisibility.FAMILY).txnId();
        bPrivate104 = services.familyFinanceService().createTransaction(memberB,
                TransactionCommand.expense(Money.parse("88.88"), memberBPrivate, food,
                        LocalDateTime.of(2026, 10, 11, 20, 0))
                        .withRemark("TXN-B-PRIVATE-104").confirmedByUser(),
                DataVisibility.PRIVATE).txnId();
        adminPrivate105 = services.familyFinanceService().createTransaction(admin,
                TransactionCommand.expense(Money.parse("99.99"), adminPrivate, rent,
                        LocalDateTime.of(2026, 10, 22, 8, 0))
                        .withRemark("TXN-ADMIN-PRIVATE-105").confirmedByUser(),
                DataVisibility.PRIVATE).txnId();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("无授权：三人各自只能看到自己的私人账单与家庭账单")
    void withoutGrantEachIdentityIsIsolated() {
        assertTrue(visible(A).contains(aPrivate101));
        assertFalse(visible(B).contains(aPrivate101));
        assertFalse(visible(admin).contains(aPrivate101));
        assertTrue(visible(B).contains(aFamily103), "FAMILY 账单所有成员可见");
        assertFalse(visible(B).contains(adminPrivate105), "管理员私人账单对普通成员不可见");
        assertFalse(visible(admin).contains(bPrivate104), "管理员不能读取成员私人账单");

        assertThrows(AccessDeniedException.class,
                () -> services.familyFinanceService().transaction(B, aPrivate101));
        assertThrows(AccessDeniedException.class,
                () -> services.familyFinanceService().transaction(admin, aPrivate101));
    }

    @Test
    @DisplayName("授权后：MEMBER-B 列表/详情/搜索/筛选/报表/CSV 均可用，撤销后立即全部失效")
    void grantThenRevokeCascadesAcrossReadSurfaces() throws Exception {
        long grantId = services.accessControlService().grantPrivateAccess(memberA,
                memberB.identityId(), SecuredResourceType.TXN, aPrivate101);
        services.securitySession().switchTo(memberB);

        assertTrue(visible(B).contains(aPrivate101), "授权后列表可见");
        assertTrue(services.familyFinanceService().transaction(B, aPrivate101)
                .txn().remark().contains("TXN-A-PRIVATE-101"), "详情可见");
        assertTrue(search(B, "TXN-A-PRIVATE-101").contains(aPrivate101), "关键词搜索可见");
        assertTrue(dateFilter(B, LocalDate.of(2026, 10, 5)).contains(aPrivate101), "日期筛选可见");
        assertTrue(typeFilter(B, TxnType.EXPENSE).contains(aPrivate101), "类型筛选可见");
        assertTrue(categoryFilter(B, food).contains(aPrivate101), "分类筛选可见");

        ReportCenterViewModel reports = new ReportCenterViewModel(services.reportQueryService());
        var before = reports.load(B, ReportPeriod.CUSTOM,
                new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
                ComparisonMode.NONE, 10);
        Money beforeExpense = before.summary().data().totals().expense();
        assertTrue(beforeExpense.compareTo(Money.parse("123.45")) >= 0);
        Path csv = services.reportExportService().exportCsv(before, paths.exportDir()).file();
        assertTrue(Files.readString(csv, java.nio.charset.StandardCharsets.UTF_8)
                .contains("123.45"), "CSV 汇总必须包含被授权金额");

        services.accessControlService().revokeGrant(memberA, grantId);
        services.securitySession().notifyPermissionsChanged();

        assertFalse(visible(B).contains(aPrivate101), "撤销后列表立即移除");
        assertThrows(AccessDeniedException.class,
                () -> services.familyFinanceService().transaction(B, aPrivate101));
        assertFalse(search(B, "TXN-A-PRIVATE-101").contains(aPrivate101));
        assertFalse(dateFilter(B, LocalDate.of(2026, 10, 5)).contains(aPrivate101));

        var after = reports.load(B, ReportPeriod.CUSTOM,
                new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
                ComparisonMode.NONE, 10);
        assertEquals(beforeExpense.subtract(Money.parse("123.45")),
                after.summary().data().totals().expense(), "撤销后报表必须恰好减少该账单金额");
        Path csvAfter = services.reportExportService().exportCsv(after, paths.exportDir()).file();
        assertFalse(Files.readString(csvAfter, java.nio.charset.StandardCharsets.UTF_8)
                .contains("123.45"), "撤销后 CSV 汇总不得包含该金额");
    }

    @Test
    @DisplayName("压力：100 次列表刷新、100 次报表页签切换、50 次身份切换、50 次授权撤销、30 次错误重试")
    void repeatedQueriesKeepAuthorizationAndStateStable() {
        java.util.List<Long> durations = new java.util.ArrayList<>();
        try {
            services.securitySession().switchTo(memberB);
            TxnListViewModel list = new TxnListViewModel(services.transactionService(),
                    services.accountService(), services.categoryService(),
                    services.memberService(), services.familyFinanceService(),
                    services.securitySession());
            for (int i = 0; i < 100; i++) {
                long start = System.nanoTime();
                list.reload();
                durations.add(System.nanoTime() - start);
                assertEquals(com.billing.ui.viewmodel.QueryState.SUCCESS, list.state());
                assertFalse(list.rows().isEmpty());
            }
            ReportCenterViewModel reports = new ReportCenterViewModel(services.reportQueryService());
            for (int i = 0; i < 100; i++) {
                reports.loadSummary(memberB, ReportPeriod.CUSTOM,
                        new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
                        ComparisonMode.NONE, 10);
                reports.loadCategories(memberB, ReportPeriod.CUSTOM,
                        new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
                        ComparisonMode.NONE, CategoryType.EXPENSE, 10);
                assertTrue(reports.cachedEntryCount() <= 32, "报表缓存必须有上限");
            }
            for (int i = 0; i < 50; i++) {
                services.securitySession().switchTo(admin);
                assertFalse(visible(admin).contains(aPrivate101));
                services.securitySession().switchTo(memberA);
                assertTrue(visible(memberA).contains(aPrivate101));
                services.securitySession().switchTo(memberB);
                assertFalse(visible(memberB).contains(aPrivate101));
            }
            for (int i = 0; i < 50; i++) {
                long grantId = services.accessControlService().grantPrivateAccess(memberA,
                        memberB.identityId(), SecuredResourceType.TXN, aPrivate101);
                services.securitySession().switchTo(memberB);
                assertTrue(visible(memberB).contains(aPrivate101));
                services.accessControlService().revokeGrant(memberA, grantId);
                services.securitySession().notifyPermissionsChanged();
                assertFalse(visible(memberB).contains(aPrivate101));
                services.securitySession().switchTo(memberA);
            }
            for (int i = 0; i < 30; i++) {
                services.securitySession().switchTo(memberB);
                list.clearForError();
                assertEquals(com.billing.ui.viewmodel.QueryState.ERROR, list.state());
                assertTrue(list.rows().isEmpty());
                list.reload();
                assertEquals(com.billing.ui.viewmodel.QueryState.SUCCESS, list.state());
                assertFalse(list.rows().isEmpty());
            }
        } finally {
            services.securitySession().switchTo(admin);
        }
        java.util.Collections.sort(durations);
        long total = durations.stream().mapToLong(Long::longValue).sum();
        System.out.printf("STRESS listRefresh=100 reportTabs=100 identitySwitch=50 "
                + "grantRevoke=50 errorRetry=30 avgMs=%.2f p95Ms=%.2f maxMs=%.2f peakHeapMb=%d%n",
                total / 1_000_000.0 / durations.size(),
                durations.get((int) Math.ceil(durations.size() * 0.95) - 1) / 1_000_000.0,
                durations.get(durations.size() - 1) / 1_000_000.0,
                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024));
    }

    private java.util.List<Long> visible(AccessContext actor) {
        return services.familyFinanceService().transactions(actor,
                TxnQuery.builder().includeVoided(true).pageSize(500).build()).items().stream()
                .map(view -> view.txn().id()).toList();
    }

    private java.util.List<Long> search(AccessContext actor, String keyword) {
        return services.familyFinanceService().transactions(actor,
                TxnQuery.builder().keyword(keyword).includeVoided(true).pageSize(500).build())
                .items().stream().map(view -> view.txn().id()).toList();
    }

    private java.util.List<Long> dateFilter(AccessContext actor, LocalDate day) {
        return services.familyFinanceService().transactions(actor,
                TxnQuery.builder().dateRange(day, day).includeVoided(true).pageSize(500).build())
                .items().stream().map(view -> view.txn().id()).toList();
    }

    private java.util.List<Long> typeFilter(AccessContext actor, TxnType type) {
        return services.familyFinanceService().transactions(actor,
                TxnQuery.builder().types(java.util.Set.of(type)).includeVoided(true)
                        .pageSize(500).build())
                .items().stream().map(view -> view.txn().id()).toList();
    }

    private java.util.List<Long> categoryFilter(AccessContext actor, long categoryId) {
        return services.familyFinanceService().transactions(actor,
                TxnQuery.builder().categoryId(categoryId).includeVoided(true).pageSize(500).build())
                .items().stream().map(view -> view.txn().id()).toList();
    }

    private AccessContext A;
    private AccessContext B;
}
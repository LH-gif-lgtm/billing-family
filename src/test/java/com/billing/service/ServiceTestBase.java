package com.billing.service;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.db.TxManager;
import com.billing.infra.ErrorCodes;
import com.billing.repository.AccountRepository;
import com.billing.repository.BudgetRepository;
import com.billing.repository.CategoryRepository;
import com.billing.repository.FamilySecurityRepository;
import com.billing.repository.ImportBatchRepository;
import com.billing.repository.ImportProfileRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.RecurringOccurrenceRepository;
import com.billing.repository.RecurringRuleRepository;
import com.billing.repository.StatsQueries;
import com.billing.repository.TxnRepository;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

/**
 * 业务层测试基类：把仓储、事务、审计、设置、快照与各 Service 按生产顺序装配起来。
 *
 * <p>刻意使用与 {@code AppContext} 相同的装配顺序（设置 → 错误编号 → 审计 → 各业务服务），
 * 这样测试里暴露出的循环依赖问题就是生产环境的问题，而不是测试自己编出来的结构。
 */
abstract class ServiceTestBase {

    protected static final Clock TEST_CLOCK = Clock.fixed(
            Instant.parse("2026-09-23T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    protected AppPaths paths;
    protected Database database;
    protected TxManager transactions;
    protected AuditService audit;
    protected AccessContext adminContext;

    /** 当前已登录的管理员上下文：供贯穿 actor 的写方法取操作身份。 */
    protected AccessContext adminActor() {
        return adminContext;
    }
    protected SettingService settings;
    protected ErrorCodes errorCodes;
    protected AccountService accountService;
    protected CategoryService categoryService;
    protected MemberService memberService;
    protected TransactionService transactionService;
    protected BudgetService budgetService;
    protected RecurringService recurringService;
    protected ReportService reportService;
    protected DashboardService dashboardService;
    protected ImportService importService;
    protected ExportService exportService;
    protected FamilyFinanceService familyFinanceService;
    protected ReportQueryService reportQueryService;
    protected HistoricalImportRepairService historicalImportRepairService;
    protected AuthorizedFinanceQueryService authorizedFinanceQueries;

    protected AccountRepository accounts;
    protected CategoryRepository categories;
    protected MemberRepository members;
    protected TxnRepository txns;
    protected BudgetRepository budgets;
    protected RecurringRuleRepository recurringRules;
    protected RecurringOccurrenceRepository recurringOccurrences;
    protected StatsQueries stats;
    protected ImportBatchRepository importBatches;
    protected ImportProfileRepository importProfiles;
    protected FamilySecurityRepository familySecurity;

    protected long cashAccountId;
    protected long bankAccountId;
    protected long foodCategoryId;
    protected long foodParentId;
    protected long salaryCategoryId;
    protected long meId;
    /** 餐饮 → 午餐（与「买菜」同属餐饮，用于验证分类预算含子分类，BR-703）。 */
    protected long lunchCategoryId;
    /** 居住 → 房租（固定账单用例的常用分类）。 */
    protected long rentCategoryId;
    protected long residenceParentId;
    /** 居住 → 水费（同一条规则下对比不同分类）。 */
    protected long waterCategoryId;

    @BeforeEach
    void setUpServices() throws Exception {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        transactions = database.transactions();

        // 刻意复用生产装配（AppServices），而不是在测试里重新 new 一遍：
        // 这样"装配顺序错了"这类问题会在测试阶段暴露，而不是等打包运行才发现。
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, TEST_CLOCK);
        long identity = services.authenticationService().identities().getFirst().id();
        services.authenticationService().initializeCredential(identity, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(
                services.authenticationService().authenticate(identity, "482913".toCharArray()));
        adminContext = services.securitySession().requireCurrent();
        accounts = services.accounts();
        categories = services.categories();
        members = services.members();
        txns = services.txns();
        budgets = services.budgets();
        recurringRules = services.recurringRules();
        recurringOccurrences = services.recurringOccurrences();
        audit = services.audit();
        settings = services.settings();
        errorCodes = services.errorCodes();
        accountService = services.accountService();
        categoryService = services.categoryService();
        memberService = services.memberService();
        transactionService = services.transactionService();
        budgetService = services.budgetService();
        recurringService = services.recurringService();
        reportService = services.reportService();
        dashboardService = services.dashboardService();
        importService = services.importService();
        exportService = services.exportService();
        familyFinanceService = services.familyFinanceService();
        reportQueryService = services.reportQueryService();
        historicalImportRepairService = services.historicalImportRepairService();
        authorizedFinanceQueries = services.authorizedFinanceQueries();
        stats = new StatsQueries(database.connections());
        importBatches = new ImportBatchRepository(database.connections());
        importProfiles = new ImportProfileRepository(database.connections());
        familySecurity = services.familySecurity();

        cashAccountId = accounts.findByName("现金").orElseThrow().id();
        bankAccountId = accounts.insert(com.billing.domain.Account.create("银行卡",
                com.billing.domain.AccountType.BANK_CARD, com.billing.domain.Money.parse("2000")));
        foodParentId = categoryService.resolveByName("餐饮",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        foodCategoryId = categoryService.resolveByName("买菜",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        lunchCategoryId = categoryService.resolveByName("午餐",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        salaryCategoryId = categoryService.resolveByName("工资",
                com.billing.domain.CategoryType.INCOME).orElseThrow().id();
        residenceParentId = categoryService.resolveByName("居住",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        rentCategoryId = categoryService.resolveByName("房租",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        waterCategoryId = categoryService.resolveByName("水费",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        meId = members.findDefault().orElseThrow().id();
    }

    @AfterEach
    void tearDownServices() {
        if (database != null) {
            database.close();
        }
    }
}

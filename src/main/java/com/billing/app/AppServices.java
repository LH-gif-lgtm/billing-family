package com.billing.app;

import com.billing.db.Database;
import com.billing.infra.ErrorCodes;
import com.billing.intelligence.IntelligenceService;
import com.billing.intelligence.data.AuthorizedAnalysisDataSource;
import com.billing.backup.BackupService;
import com.billing.backup.RestoreService;
import com.billing.repository.AccountRepository;
import com.billing.repository.AuthorizedTxnRepository;
import com.billing.repository.AuthorizedFamilyFinanceRepository;
import com.billing.repository.AuditLogRepository;
import com.billing.repository.BackupRecordRepository;
import com.billing.repository.BudgetRepository;
import com.billing.repository.CategoryRepository;
import com.billing.repository.ImportBatchRepository;
import com.billing.repository.ImportProfileRepository;
import com.billing.repository.FamilySecurityRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.RecurringOccurrenceRepository;
import com.billing.repository.RecurringRuleRepository;
import com.billing.repository.SettingRepository;
import com.billing.repository.StatsQueries;
import com.billing.repository.TxnRepository;
import com.billing.service.AccountService;
import com.billing.service.AuthorizedFinanceQueryService;
import com.billing.service.AuthorizedExportService;
import com.billing.service.AuditService;
import com.billing.service.BudgetService;
import com.billing.service.CategoryService;
import com.billing.service.ExportService;
import com.billing.service.ImportService;
import com.billing.service.DashboardService;
import com.billing.service.MemberService;
import com.billing.service.PrivilegedOperationsService;
import com.billing.service.FamilyFinanceService;
import com.billing.service.FamilyCollaborationService;
import com.billing.service.HistoricalImportRepairService;
import com.billing.service.RecurringService;
import com.billing.service.ReportExportService;
import com.billing.service.ReportQueryService;
import com.billing.service.ReportService;
import com.billing.service.SafetySnapshotService;
import com.billing.service.SettingService;
import com.billing.service.TransactionService;
import com.billing.security.AccessControlService;
import com.billing.security.AuthenticationService;
import com.billing.security.PasswordHasher;
import com.billing.security.SecuritySession;
import java.time.Clock;

/**
 * 服务与仓储的装配（唯一装配点的一部分，见 docs/DESIGN.md §3.2）。
 *
 * <p>装配顺序是<b>有依赖方向的</b>，不能随意调换：
 * <pre>
 *   仓储（无依赖）
 *     → 审计（依赖仓储 + 事务）
 *       → 设置（依赖审计：修改设置要留痕）
 *         → 错误编号（依赖设置：高水位存在 app_setting）
 *           → 快照（依赖连接与备份目录）
 *             → 各业务服务（依赖上面全部）
 * </pre>
 * 把顺序写在一处，是因为"谁在谁之前"这件事出错的代价是启动即失败或更隐蔽的初始化序问题；
 * 而测试复用本类，所以这里的装配错误会被测试直接暴露，而不是只在打包后才出现。
 */
public final class AppServices {

    /**
     * 恢复流程需要的运行时配合。
     *
     * <p>{@code reopenConnections} 刻意什么都不做：Windows 上无法在持有句柄时替换数据库文件，
     * 而恢复之后本进程的服务装配已经指向了旧库。与其在运行期做一次高风险的"重建整套装配"，
     * 不如让用户重启一次——界面会在恢复成功后明确提示。
     */
    private static final class AppRestoreTarget implements RestoreService.RestoreTarget {

        private final Database database;

        private AppRestoreTarget(Database database) {
            this.database = database;
        }

        @Override
        public java.nio.file.Path databaseFile() {
            return database.connections().databaseFile();
        }

        @Override
        public void closeConnections() {
            database.close();
        }

        @Override
        public void reopenConnections() {
            // 保持关闭：由界面提示用户重新打开程序（见类注释）
        }
    }

    private final TxnRepository txns;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final MemberRepository members;
    private final BudgetRepository budgets;
    private final RecurringRuleRepository recurringRules;
    private final RecurringOccurrenceRepository recurringOccurrences;
    private final AuditService audit;
    private final SettingService settings;
    private final ErrorCodes errorCodes;
    private final SafetySnapshotService snapshots;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final MemberService memberService;
    private final TransactionService transactionService;
    private final BudgetService budgetService;
    private final RecurringService recurringService;
    private final ReportService reportService;
    private final DashboardService dashboardService;
    private final ImportService importService;
    private final ExportService exportService;
    private final BackupRecordRepository backupRecords;
    private final BackupService backupService;
    private final RestoreService restoreService;
    private final FamilySecurityRepository familySecurity;
    private final AuthenticationService authenticationService;
    private final AccessControlService accessControlService;
    private final AuthorizedFinanceQueryService authorizedFinanceQueries;
    private final SecuritySession securitySession;
    private final PrivilegedOperationsService privilegedOperations;
    private final FamilyFinanceService familyFinanceService;
    private final AuthorizedExportService authorizedExportService;
    private final FamilyCollaborationService familyCollaborationService;
    private final IntelligenceService intelligenceService;
    private final ReportQueryService reportQueryService;
    private final ReportExportService reportExportService;
    private final HistoricalImportRepairService historicalImportRepairService;
    private final Clock clock;

    private AppServices(TxnRepository txns, AccountRepository accounts, CategoryRepository categories,
                        MemberRepository members, BudgetRepository budgets,
                        RecurringRuleRepository recurringRules,
                        RecurringOccurrenceRepository recurringOccurrences, AuditService audit,
                        SettingService settings, ErrorCodes errorCodes, SafetySnapshotService snapshots,
                        AccountService accountService, CategoryService categoryService,
                        MemberService memberService, TransactionService transactionService,
                        BudgetService budgetService, RecurringService recurringService,
                        ReportService reportService, DashboardService dashboardService,
                        ImportService importService, ExportService exportService,
                        BackupRecordRepository backupRecords, BackupService backupService,
                        RestoreService restoreService, FamilySecurityRepository familySecurity,
                        AuthenticationService authenticationService,
                        AccessControlService accessControlService,
                        AuthorizedFinanceQueryService authorizedFinanceQueries,
                        SecuritySession securitySession,
                        PrivilegedOperationsService privilegedOperations,
                        FamilyFinanceService familyFinanceService,
                        AuthorizedExportService authorizedExportService,
                        FamilyCollaborationService familyCollaborationService,
                        IntelligenceService intelligenceService,
                        ReportQueryService reportQueryService,
                        ReportExportService reportExportService,
                        HistoricalImportRepairService historicalImportRepairService, Clock clock) {
        this.txns = txns;
        this.accounts = accounts;
        this.categories = categories;
        this.members = members;
        this.budgets = budgets;
        this.recurringRules = recurringRules;
        this.recurringOccurrences = recurringOccurrences;
        this.audit = audit;
        this.settings = settings;
        this.errorCodes = errorCodes;
        this.snapshots = snapshots;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.transactionService = transactionService;
        this.budgetService = budgetService;
        this.recurringService = recurringService;
        this.reportService = reportService;
        this.dashboardService = dashboardService;
        this.importService = importService;
        this.exportService = exportService;
        this.backupRecords = backupRecords;
        this.backupService = backupService;
        this.restoreService = restoreService;
        this.familySecurity = familySecurity;
        this.authenticationService = authenticationService;
        this.accessControlService = accessControlService;
        this.authorizedFinanceQueries = authorizedFinanceQueries;
        this.securitySession = securitySession;
        this.privilegedOperations = privilegedOperations;
        this.familyFinanceService = familyFinanceService;
        this.authorizedExportService = authorizedExportService;
        this.familyCollaborationService = familyCollaborationService;
        this.intelligenceService = intelligenceService;
        this.reportQueryService = reportQueryService;
        this.reportExportService = reportExportService;
        this.historicalImportRepairService = historicalImportRepairService;
        this.clock = clock;
    }

    /** 按上方的依赖顺序装配全部仓储与服务。 */
    public static AppServices create(Database database, AppPaths paths, String appVersion) {
        return create(database, paths, appVersion, Clock.systemDefaultZone());
    }

    /**
     * 按指定时钟装配全部服务。生产环境使用系统时钟；测试传入固定时钟，避免月初、年末等
     * 边界让同一组业务数据落入不同统计周期。
     */
    public static AppServices create(Database database, AppPaths paths, String appVersion, Clock clock) {
        TxnRepository txns = new TxnRepository(database.connections());
        AccountRepository accounts = new AccountRepository(database.connections());
        CategoryRepository categories = new CategoryRepository(database.connections());
        MemberRepository members = new MemberRepository(database.connections());
        BudgetRepository budgets = new BudgetRepository(database.connections());
        RecurringRuleRepository recurringRules = new RecurringRuleRepository(database.connections());
        RecurringOccurrenceRepository recurringOccurrences =
                new RecurringOccurrenceRepository(database.connections());
        FamilySecurityRepository familySecurity = new FamilySecurityRepository(database.connections());
        AuthenticationService authenticationService = new AuthenticationService(familySecurity,
                database.transactions(), new PasswordHasher(), clock);
        AccessControlService accessControlService = new AccessControlService(familySecurity, clock,
                authenticationService);
        AuthorizedFinanceQueryService authorizedFinanceQueries = new AuthorizedFinanceQueryService(
                new AuthorizedTxnRepository(database.connections()), authenticationService,
                accessControlService, clock);
        SecuritySession securitySession = new SecuritySession(authenticationService);

        AuditService audit = new AuditService(new AuditLogRepository(database.connections()),
                database.transactions(), appVersion);
        SettingService settings = new SettingService(new SettingRepository(database.connections()),
                database.transactions(), audit);
        ErrorCodes errorCodes = new ErrorCodes(settings);
        SafetySnapshotService snapshots = new SafetySnapshotService(database.connections(),
                paths.backupDir(), database.schemaVersion());

        AccountService accountService = new AccountService(accounts, txns, database.transactions(),
                audit, database.integrity(), snapshots);
        CategoryService categoryService = new CategoryService(categories, txns,
                database.transactions(), audit, securitySession, authenticationService);
        MemberService memberService = new MemberService(members, txns, database.transactions(), audit);
        TransactionService transactionService = new TransactionService(txns, accounts, categories,
                members, database.transactions(), audit, settings, snapshots, clock);
        BudgetService budgetService = new BudgetService(budgets, categories, txns,
                database.transactions(), audit, settings);
        // 固定账单依赖记账服务：确认草稿 = 用同一套校验与余额效应生成一笔账单
        RecurringService recurringService = new RecurringService(recurringRules, recurringOccurrences,
                accounts, categories, members, txns, transactionService, database.transactions(),
                audit, settings, clock);

        // 备份与恢复：恢复需要关闭/重开连接，因此通过 RestoreTarget 注入运行时配合
        BackupRecordRepository backupRecords = new BackupRecordRepository(database.connections());
        BackupService backupService = new BackupService(database.connections(), backupRecords, audit,
                settings, paths.backupDir(), database.schemaVersion(), appVersion);
        // F-4：启动装配阶段（JavaFX 尚未启动、登录尚未发生）修复迁移后的备份绝对路径。
        // 只读取备份记录与本地文件、校验 SHA-256 后更新 file_path；不做恢复/删除/读取账本，
        // 因此不需要用户身份，也不会阻塞 FX 线程。正常启动时旧路径已在备份目录内，零工作。
        backupService.reconcileMigratedBackupPaths();
        RestoreService restoreService = new RestoreService(backupService,
                new AppRestoreTarget(database),
                com.billing.security.windows.WindowsSecurity.system(), database.identity());

        // 家庭财务统一门面必须先于导入装配：导入预览需要按 actor 可见账户解析，
        // 不能再用无授权的 AccountRepository.findAll()。
        AuthorizedFamilyFinanceRepository authorizedFamilyFinance =
                new AuthorizedFamilyFinanceRepository(database.connections());
        FamilyFinanceService familyFinanceService = new FamilyFinanceService(
                authorizedFamilyFinance, authorizedFinanceQueries,
                familySecurity, authenticationService, accessControlService, accountService,
                transactionService, budgetService, database.transactions(), clock, audit,
                recurringService, categoryService, memberService);
        // 导入导出：导入依赖记账服务（同一套效应与校验），导出是只读的
        ImportBatchRepository importBatches = new ImportBatchRepository(database.connections());
        ImportService importService = new ImportService(
                importBatches,
                new ImportProfileRepository(database.connections()), txns, categories,
                members, transactionService, database.transactions(), audit, snapshots,
                familyFinanceService, accessControlService, familySecurity, authenticationService,
                clock);
        ExportService exportService = new ExportService(txns);
        PrivilegedOperationsService privilegedOperations = new PrivilegedOperationsService(
                authenticationService, backupService, restoreService, importService, settings, audit);
        AuthorizedExportService authorizedExportService = new AuthorizedExportService(
                authorizedFinanceQueries, exportService);
        FamilyCollaborationService familyCollaborationService = new FamilyCollaborationService(
                familySecurity, authenticationService, accessControlService, memberService, audit,
                database.transactions(), clock);
        IntelligenceService intelligenceService = new IntelligenceService(
                new AuthorizedAnalysisDataSource(authorizedFinanceQueries, familyFinanceService,
                        categoryService), settings, clock, securitySession);
        ReportQueryService reportQueryService = new ReportQueryService(familyFinanceService,
                authorizedFinanceQueries, txns, categoryService, clock);
        ReportExportService reportExportService = new ReportExportService();
        HistoricalImportRepairService historicalImportRepairService =
                new HistoricalImportRepairService(importBatches, txns, familySecurity, members,
                        audit, database.transactions(), snapshots, clock);

        // 报表只看数据、不写数据，依赖上面全部聚合查询能力
        StatsQueries stats = new StatsQueries(database.connections());
        ReportService reportService = new ReportService(stats, categories, accounts, members);
        DashboardService dashboardService = new DashboardService(reportService, txns, accounts,
                recurringService, budgetService);

        return new AppServices(txns, accounts, categories, members, budgets, recurringRules,
                recurringOccurrences, audit, settings, errorCodes, snapshots, accountService,
                categoryService, memberService, transactionService, budgetService, recurringService,
                reportService, dashboardService, importService, exportService, backupRecords,
                backupService, restoreService, familySecurity, authenticationService,
                accessControlService, authorizedFinanceQueries, securitySession, privilegedOperations,
                familyFinanceService, authorizedExportService, familyCollaborationService,
                intelligenceService, reportQueryService, reportExportService,
                historicalImportRepairService, clock);
    }

    public TxnRepository txns() {
        return txns;
    }

    public AccountRepository accounts() {
        return accounts;
    }

    public CategoryRepository categories() {
        return categories;
    }

    public MemberRepository members() {
        return members;
    }

    public AuditService audit() {
        return audit;
    }

    public SettingService settings() {
        return settings;
    }

    public ErrorCodes errorCodes() {
        return errorCodes;
    }

    public SafetySnapshotService snapshots() {
        return snapshots;
    }

    public AccountService accountService() {
        return accountService;
    }

    public CategoryService categoryService() {
        return categoryService;
    }

    public MemberService memberService() {
        return memberService;
    }

    /** 记账业务（支出/收入/转账/修改/作废/余额调整）。 */
    public TransactionService transactionService() {
        return transactionService;
    }

    /** 预算业务（总预算 / 分类预算 / 使用分级）。 */
    public BudgetService budgetService() {
        return budgetService;
    }

    /** 固定账单业务（到期生成待确认草稿、确认入账、跳过）。 */
    public RecurringService recurringService() {
        return recurringService;
    }

    /** 旧报表业务（无 actor）；仅供历史测试/诊断，生产 UI 禁止调用。 */
    @Deprecated(forRemoval = true)
    public ReportService reportService() {
        return reportService;
    }

    /** 旧总览快照（无 actor）；仅供历史测试/诊断，生产 UI 禁止调用。 */
    @Deprecated(forRemoval = true)
    public DashboardService dashboardService() {
        return dashboardService;
    }

    /** 导入业务（解析 → 预览 → 单事务导入 → 批次撤销）。 */
    public ImportService importService() {
        return importService;
    }

    /** 导出业务（CSV 带 BOM / xlsx 流式 / 不覆盖同名文件）。 */
    public ExportService exportService() {
        return exportService;
    }

    /** 备份记录（供界面与测试直接核对登记情况）。 */
    public BackupRecordRepository backupRecords() {
        return backupRecords;
    }

    /** 备份业务（生成 / 校验 / 登记 / 保留策略清理 / 孤儿文件）。 */
    public BackupService backupService() {
        return backupService;
    }

    /** 恢复业务（十步流程 + 三重保护 + 失败自动回滚 + 残留检测）。 */
    public RestoreService restoreService() {
        return restoreService;
    }

    public BudgetRepository budgets() {
        return budgets;
    }

    public RecurringRuleRepository recurringRules() {
        return recurringRules;
    }

    public RecurringOccurrenceRepository recurringOccurrences() {
        return recurringOccurrences;
    }

    public FamilySecurityRepository familySecurity() {
        return familySecurity;
    }

    public AuthenticationService authenticationService() {
        return authenticationService;
    }

    public AccessControlService accessControlService() {
        return accessControlService;
    }

    public AuthorizedFinanceQueryService authorizedFinanceQueries() { return authorizedFinanceQueries; }

    public SecuritySession securitySession() { return securitySession; }

    /** 分析页与固定时钟对齐的「今天」都用它（测试可注入 Clock）。 */
    public Clock clock() { return clock; }

    public PrivilegedOperationsService privilegedOperations() { return privilegedOperations; }

    public FamilyFinanceService familyFinanceService() { return familyFinanceService; }

    public AuthorizedExportService authorizedExportService() { return authorizedExportService; }

    public FamilyCollaborationService familyCollaborationService() {
        return familyCollaborationService;
    }

    /** Phase 4B local-only anomaly, duplicate and recurring-expense analysis. */
    public IntelligenceService intelligenceService() {
        return intelligenceService;
    }

    /** 第五阶段授权专业报表查询门面。 */
    public ReportQueryService reportQueryService() {
        return reportQueryService;
    }

    /** 专业报表导出（只写已授权结果包）。 */
    public ReportExportService reportExportService() {
        return reportExportService;
    }

    /** 历史导入授权诊断与受控修复（离线维护，不依赖当前登录会话）。 */
    public HistoricalImportRepairService historicalImportRepairService() {
        return historicalImportRepairService;
    }
}

package com.billing.cli;

import com.billing.app.AppConfig;
import com.billing.app.AppPaths;
import com.billing.app.AppPathsException;
import com.billing.app.AppVersion;
import com.billing.app.AppServices;
import com.billing.app.SingleInstanceLock;
import com.billing.backup.BackupService;
import com.billing.backup.RestoreService;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.db.ConnectionManager;
import com.billing.db.Database;
import com.billing.db.DbStatistics;
import com.billing.db.IntegrityChecker;
import com.billing.db.OwnershipPolicy;
import com.billing.infra.Logging;
import com.billing.repository.AuditLogRepository;
import com.billing.repository.FamilySecurityRepository;
import com.billing.repository.ImportBatchRepository;
import com.billing.repository.MemberRepository;
import com.billing.repository.TxnRepository;
import com.billing.security.LedgerIdentity;
import com.billing.security.windows.IsolationException;
import com.billing.security.windows.WindowsIsolationGuard;
import com.billing.security.windows.WindowsSecurity;
import com.billing.service.AuditService;
import com.billing.service.HistoricalImportRepairService;
import com.billing.service.LegacyAccessRepairService;
import com.billing.service.SafetySnapshotService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;

/**
 * 无界面的诊断入口（不需要 JavaFX，也不需要图形界面即可排查问题）。
 *
 * <p>用法（在程序目录下执行）：
 * <pre>
 *   java -cp "app/*;billing.jar" com.billing.cli.BillingCli initdb
 *   java -cp ... com.billing.cli.BillingCli check        快速体检
 *   java -cp ... com.billing.cli.BillingCli check --full 完整体检
 *   java -cp ... com.billing.cli.BillingCli stats        账本概况
 *   java -cp ... com.billing.cli.BillingCli backup       手动生成一次快照
 * </pre>
 *
 * <p>存在的意义：当界面打不开、或用户无法描述现象时，支持人员可以用它直接确认
 * "数据库能不能打开、结构对不对、余额是否一致、备份能不能生成"，而不必让用户操作界面。
 *
 * <p>退出码：0 正常；1 发现问题（体检不通过）；2 执行出错。
 *
 * <p>书写约束：每条 SQL 都是就地字面量（不经方法参数传递），与 {@code IntegrityChecker} 一致。
 */
public final class BillingCli {

    private static final int EXIT_OK = 0;
    private static final int EXIT_UNHEALTHY = 1;
    private static final int EXIT_ERROR = 2;
    private static final int EXIT_ALREADY_RUNNING = 3;
    private static final int EXIT_ISOLATION = 5;
    private static final String MIGRATE_CONFIRM_WORD = "迁移";

    private BillingCli() {
    }

    public static void main(String[] args) {
        String command = args.length > 0 ? args[0] : "help";
        boolean full = args.length > 1 && "--full".equals(args[1]);
        AppPaths paths;
        try {
            paths = AppPaths.resolve();
            System.setProperty("jna.tmpdir", paths.tempDir().toString());
            WindowsIsolationGuard.enforce(paths);
            Logging.configure(paths.logDir(), AppConfig.load(paths.configFile()).logLevel());
        } catch (AppPathsException | IsolationException e) {
            System.out.println("数据隔离检查失败：" + e.getMessage());
            System.exit(EXIT_ISOLATION);
            return;
        }

        boolean writeCommand = isWriteCommand(command, args);
        if (writeCommand) {
            Optional<SingleInstanceLock> lock = SingleInstanceLock.tryAcquire(paths.lockFile());
            if (lock.isEmpty()) {
                System.out.println("Billing 已在运行，不能同时执行写操作：" + paths.lockFile());
                System.exit(EXIT_ALREADY_RUNNING);
                return;
            }
            try (SingleInstanceLock ignored = lock.get()) {
                System.exit(runCommand(paths, command, full, args));
            }
            return;
        }
        System.exit(runCommand(paths, command, full, args));
    }

    private static int runCommand(AppPaths paths, String command, boolean full, String[] args) {
        try {
            return switch (command) {
                case "initdb" -> initDatabase(paths);
                case "check" -> checkDatabase(paths, full);
                case "stats" -> printStats(paths);
                case "backup" -> createBackup(paths);
                case "backups" -> listBackups(paths);
                case "restore" -> restoreBackup(paths, args.length > 1 ? args[1] : null);
                case "seed-demo" -> seedDemoData(paths, args.length > 1 && "--force".equals(args[1]));
                case "import-repair" -> repairImportAccess(paths, args);
                case "legacy-access-repair" -> repairLegacyAccess(paths, args);
                case "migrate-legacy" -> migrateLegacy(paths, args);
                default -> printHelp();
            };
        } catch (RuntimeException e) {
            System.out.println("执行失败：" + e.getMessage());
            return EXIT_ERROR;
        }
    }

    /** 只有会写数据库/备份的命令需要单实例锁；只读体检不阻塞 GUI。 */
    private static boolean isWriteCommand(String command, String[] args) {
        return switch (command) {
            case "initdb", "backup", "restore", "seed-demo", "migrate-legacy" -> true;
            case "import-repair", "legacy-access-repair" ->
                    args.length > 1 && "apply".equals(args[1]);
            default -> false;
        };
    }

    private static int printHelp() {
        System.out.println(AppVersion.describe());
        System.out.println();
        System.out.println("可用命令：");
        System.out.println("  initdb          创建或升级数据库结构（含默认账户、成员与设置）");
        System.out.println("  check           快速体检：完整性、外键、余额一致性、结构指纹");
        System.out.println("  check --full    完整体检：额外检查作废/转账/草稿/预算等业务一致性");
        System.out.println("  stats           输出账本概况（账户、分类、成员、账单数量）");
        System.out.println("  backup          立即生成一次一致性快照到备份目录（并登记为可用备份）");
        System.out.println("  backups         列出全部备份及其校验状态");
        System.out.println("  restore <文件>  从指定备份恢复数据库（需输入确认词）；恢复前自动快照，失败自动回滚");
        System.out.println("  seed-demo       往【空账本】写入 8 个月的演示数据（账本非空时拒绝执行）");
        System.out.println("  seed-demo --force  即使账本非空也写入（会与已有数据混在一起，慎用）");
        System.out.println("  import-repair diagnose  只读诊断历史导入账单是否缺少授权");
        System.out.println("  import-repair dry-run   与诊断相同；不写快照、不写审计、不改数据");
        System.out.println("  import-repair apply " + HistoricalImportRepairService.CONFIRM_WORD
                + "  仅修复证据确定的历史导入授权（先自动快照，再单事务写入）");
        System.out.println("  legacy-access-repair diagnose  只读扫描旧版资源缺失授权（不写快照/审计/数据）");
        System.out.println("  legacy-access-repair dry-run   与诊断相同");
        System.out.println("  legacy-access-repair apply <成员ID> <FAMILY|PRIVATE> "
                + LegacyAccessRepairService.CONFIRM_WORD
                + "  显式确认 owner 后补写缺失授权");
        System.out.println("  migrate-legacy <源数据库> " + MIGRATE_CONFIRM_WORD
                + "  受控迁移历史 UNKNOWN_OWNER 数据库（复制而非移动，源文件保留）");
        return EXIT_OK;
    }

    /**
     * 受控迁移历史数据库：复制到当前用户数据根，校验后写所有权标记；源文件保留。
     *
     * <p>安全约束：源文件与源目录必须已通过 owner/ACL/reparse 校验（只有当前用户/SYSTEM/
     * Administrators 可访问）。如果源仍在共享目录，命令会拒绝，要求先由可信人员收紧权限。
     */
    private static int migrateLegacy(AppPaths paths, String[] args) {
        if (args.length < 3 || !MIGRATE_CONFIRM_WORD.equals(args[2])) {
            System.out.println("用法：migrate-legacy <源数据库> " + MIGRATE_CONFIRM_WORD);
            System.out.println("该命令只复制并校验历史数据库，不移动、不删除源文件。");
            return EXIT_ERROR;
        }
        Path source = Path.of(args[1]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(source)) {
            System.out.println("源数据库不存在或不是普通文件：" + source);
            return EXIT_ERROR;
        }
        if (!source.equals(paths.databaseFile())
                && Files.exists(paths.databaseFile(), LinkOption.NOFOLLOW_LINKS)) {
            System.out.println("目标位置已存在数据库，拒绝覆盖：" + paths.databaseFile());
            return EXIT_ERROR;
        }

        WindowsSecurity security = WindowsSecurity.system();
        String sid = security.currentUserSid();
        try {
            WindowsIsolationGuard.validatePath(source, security);
            WindowsIsolationGuard.validatePath(source.getParent(), security);
        } catch (IsolationException e) {
            System.out.println("源数据库不满足安全迁移条件：" + e.getMessage());
            System.out.println("请先把源数据库复制/移动到当前用户私有目录，并确保其他用户不能访问。");
            return EXIT_ISOLATION;
        }

        Path target = paths.databaseFile();
        try {
            Files.copy(source, target);
            try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                    AppVersion.VERSION, sid, OwnershipPolicy.ADOPT_LEGACY)) {
                WindowsIsolationGuard.validateLedgerFiles(paths, security);
                IntegrityChecker.Report report = database.integrity().quickCheck();
                if (!report.integrityOk()) {
                    throw new IllegalStateException("迁移后的数据库完整性检查未通过："
                            + String.join("；", report.integrityMessages()));
                }
                LedgerIdentity identity = database.identity();
                System.out.println("迁移完成（源文件保留）：" + source);
                System.out.println("新数据目录：" + paths.dataDir());
                System.out.println("owner SID：" + identity.ownerSid());
                System.out.println("database UUID：" + identity.databaseUuid());
                System.out.println("数据库版本：v" + identity.databaseVersion());
                System.out.println(report.summary());
            }
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            deleteQuietly(target);
            deleteQuietly(paths.dataDir().resolve("billing.db-wal"));
            deleteQuietly(paths.dataDir().resolve("billing.db-shm"));
            System.out.println("迁移失败，已清理目标副本；源文件未修改：" + e.getMessage());
            return EXIT_ERROR;
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // 清理失败保留现场，源文件不受影响
        }
    }

    /**
     * 写入演示数据（见 {@link DemoDataSeeder}）。
     *
     * <p>刻意做成"默认拒绝 + 显式 --force"：演示数据是用来试界面的，一旦混进真实账本，
     * 用户就得自己从几百笔假账里把它们挑出来删——那比"命令没执行成功"糟得多。
     */
    private static int seedDemoData(AppPaths paths, boolean force) {
        System.out.println("数据目录：" + paths.dataDir());
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            String summary = DemoDataSeeder.seed(database, paths, force);
            System.out.println(summary);
            System.out.println();
            System.out.println("打开程序即可看到这些数据；图表、预算进度、待确认草稿都会有内容。");
            System.out.println("想清空重来：关闭程序后删除 " + paths.databaseFile()
                    + "（连同同目录的 -wal / -shm），下次启动会重新建一个空账本。");
            return EXIT_OK;
        }
    }

    private static int initDatabase(AppPaths paths) {
        System.out.println("数据目录：" + paths.dataDir());
        System.out.println("数据库：  " + paths.databaseFile());
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            System.out.println("结构版本：v" + database.schemaVersion());
            if (database.migration().isFreshDatabase()) {
                System.out.println("已新建数据库（应用版本：" + database.migration().appliedVersions() + "）");
            } else if (database.migration().isNoOp()) {
                System.out.println("结构已是最新，无需变更");
            } else {
                System.out.println("已升级：v" + database.migration().fromVersion()
                        + " → v" + database.migration().toVersion());
                if (database.migration().preMigrationBackup() != null) {
                    System.out.println("迁移前备份：" + database.migration().preMigrationBackup());
                }
            }
            if (database.firstRunPerformed()) {
                System.out.println("已完成首次运行初始化（默认账户「现金」、默认成员「我」）");
            }
            return EXIT_OK;
        }
    }

    private static int checkDatabase(AppPaths paths, boolean full) {
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            IntegrityChecker.Report report = full ? database.integrity().fullCheck()
                    : database.integrity().quickCheck();
            System.out.println("检查方式：" + report.mode());
            System.out.println("结构统计：表 " + report.profile().tables()
                    + " / 索引 " + report.profile().indexes()
                    + " / 触发器 " + report.profile().triggers()
                    + " / 视图 " + report.profile().views());
            System.out.println("结构指纹：" + (report.fingerprintMatches() ? "与记录一致" : "与记录不一致"));
            System.out.println(report.summary());
            for (String issue : report.issues()) {
                System.out.println("  - " + issue);
            }
            return report.isHealthy() ? EXIT_OK : EXIT_UNHEALTHY;
        }
    }

    /**
     * 历史导入授权诊断/修复。
     *
     * <p>刻意不经过 {@link AppServices}：诊断必须是只读的，而服务装配会在启动时做备份路径
     * 迁移修复。这里只构造本命令需要的仓储，避免“只想看看”却产生额外写入。
     *
     * <p>修复没有当前登录身份可用，因此审计归属为 {@code local}；这是本地离线维护命令，
     * 不是界面里的普通用户操作。修复对象仍只按历史审计与账户授权确定，不默认管理员。
     */
    private static int repairImportAccess(AppPaths paths, String[] args) {
        String mode = args.length > 1 ? args[1] : "diagnose";
        if (!"diagnose".equals(mode) && !"dry-run".equals(mode) && !"apply".equals(mode)) {
            System.out.println("未知的 import-repair 子命令：" + mode);
            return printHelp();
        }
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AuditService audit = new AuditService(
                    new AuditLogRepository(database.connections()), database.transactions(),
                    AppVersion.VERSION);
            HistoricalImportRepairService service = new HistoricalImportRepairService(
                    new ImportBatchRepository(database.connections()),
                    new TxnRepository(database.connections()),
                    new FamilySecurityRepository(database.connections()),
                    new MemberRepository(database.connections()), audit, database.transactions(),
                    new SafetySnapshotService(database.connections(), paths.backupDir(),
                            database.schemaVersion()),
                    java.time.Clock.systemDefaultZone());

            if ("apply".equals(mode)) {
                String confirmation = args.length > 2 ? args[2] : "";
                HistoricalImportRepairService.RepairResult result = service.repair(confirmation);
                System.out.println(result.message());
                if (result.snapshot() != null) {
                    System.out.println("修复前快照：" + result.snapshot());
                }
                System.out.println("修复后：" + result.remaining().describe());
                printRepairRows(result.remaining());
                return result.ambiguousRemaining() == 0 ? EXIT_OK : EXIT_UNHEALTHY;
            }

            HistoricalImportRepairService.Diagnosis diagnosis = service.diagnose();
            System.out.println(("dry-run".equals(mode) ? "只读预演（不会写入）：" : "只读诊断：")
                    + diagnosis.describe());
            printRepairRows(diagnosis);
            return diagnosis.ambiguous() == 0 ? EXIT_OK : EXIT_UNHEALTHY;
        }
    }

    private static void printRepairRows(HistoricalImportRepairService.Diagnosis diagnosis) {
        int shown = 0;
        for (HistoricalImportRepairService.Row row : diagnosis.rows()) {
            if (shown++ >= 200) {
                System.out.println("  … 其余 " + (diagnosis.rows().size() - 200) + " 条未在终端展开");
                break;
            }
            System.out.printf("  #%d 批次 %d《%s》 %s %s  %s%n",
                    row.txnId(), row.batchId(), row.fileName(),
                    com.billing.domain.Money.ofMinor(row.amountMinor()).format(),
                    row.txnStatus(),
                    row.repairable()
                            ? "可修复 → 成员 " + row.ownerMemberId() + " / " + row.visibility()
                                    + "（" + row.reason() + "）"
                            : "需人工 → " + row.reason());
        }
    }

    /** 旧版资源授权缺口诊断/受控修复。 */
    private static int repairLegacyAccess(AppPaths paths, String[] args) {
        String mode = args.length > 1 ? args[1] : "diagnose";
        if (!"diagnose".equals(mode) && !"dry-run".equals(mode) && !"apply".equals(mode)) {
            System.out.println("未知的 legacy-access-repair 子命令：" + mode);
            return printHelp();
        }
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AuditService audit = new AuditService(
                    new AuditLogRepository(database.connections()), database.transactions(),
                    AppVersion.VERSION);
            LegacyAccessRepairService service = new LegacyAccessRepairService(
                    database.connections(), database.transactions(),
                    new MemberRepository(database.connections()), audit,
                    new SafetySnapshotService(database.connections(), paths.backupDir(),
                            database.schemaVersion()),
                    java.time.Clock.systemDefaultZone());
            if ("apply".equals(mode)) {
                if (args.length < 5) {
                    System.out.println("用法：legacy-access-repair apply <成员ID> <FAMILY|PRIVATE> "
                            + LegacyAccessRepairService.CONFIRM_WORD);
                    return EXIT_ERROR;
                }
                long ownerMemberId;
                com.billing.domain.DataVisibility visibility;
                try {
                    ownerMemberId = Long.parseLong(args[2]);
                    visibility = com.billing.domain.DataVisibility.valueOf(args[3]);
                } catch (RuntimeException invalidArgument) {
                    System.out.println("成员ID 或可见性参数无效。可见性只能是 FAMILY 或 PRIVATE。");
                    return EXIT_ERROR;
                }
                LegacyAccessRepairService.RepairResult result = service.repair(
                        ownerMemberId, visibility, args[4]);
                System.out.println(result.message());
                if (result.snapshot() != null) {
                    System.out.println("修复前快照：" + result.snapshot());
                }
                printLegacyRows(result.remaining());
                return result.remaining().totalMissing() == 0 ? EXIT_OK : EXIT_UNHEALTHY;
            }
            LegacyAccessRepairService.Diagnosis diagnosis = service.diagnose();
            System.out.println(("dry-run".equals(mode) ? "只读预演（不会写入）：" : "只读诊断：")
                    + diagnosis.describe());
            printLegacyRows(diagnosis);
            return diagnosis.totalMissing() == 0 ? EXIT_OK : EXIT_UNHEALTHY;
        }
    }

    private static void printLegacyRows(LegacyAccessRepairService.Diagnosis diagnosis) {
        int shown = 0;
        for (LegacyAccessRepairService.Row row : diagnosis.rows()) {
            if (shown++ >= 200) {
                System.out.println("  … 其余 " + (diagnosis.rows().size() - 200) + " 条未在终端展开");
                break;
            }
            System.out.printf("  %s #%d《%s》 %s  %s%n", row.type(), row.id(), row.label(),
                    row.kind(),
                    row.suggestedOwnerMemberId() == null ? row.reason()
                            : row.reason() + "（建议成员 " + row.suggestedOwnerMemberId() + "）");
        }
    }

    private static int printStats(AppPaths paths) {        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            ConnectionManager connections = database.connections();
            System.out.println("数据库文件：" + paths.databaseFile());
            System.out.println("文件大小：  " + (connections.databaseSizeBytes() / 1024) + " KB");
            System.out.println("结构版本：  v" + database.schemaVersion());
            System.out.println("账户数量：  " + DbStatistics.accountCount(connections));
            System.out.println("启用账户：  " + DbStatistics.activeAccountCount(connections));
            System.out.println("分类数量：  " + DbStatistics.categoryCount(connections));
            System.out.println("成员数量：  " + DbStatistics.memberCount(connections));
            System.out.println("账单总数：  " + DbStatistics.transactionCount(connections));
            System.out.println("其中作废：  " + DbStatistics.voidTransactionCount(connections));
            System.out.println("备份记录：  " + DbStatistics.backupRecordCount(connections));
            return EXIT_OK;
        }
    }

    /**
     * 立即备份（走完整的备份管理：命名、校验、登记、保留策略清理）。
     *
     * <p>命令行与界面走同一条路径，因此"命令行备份出来的东西"和"界面备份出来的东西"
     * 在备份列表里长得一模一样，也都能被清理策略与恢复流程正确处理。
     */
    private static int createBackup(AppPaths paths) {
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            BackupRecord record = services.backupService().backup(null, BackupType.MANUAL, "CLI", "命令行备份");
            System.out.println("备份已生成：" + record.filePath());
            System.out.println("文件大小：  " + (safeSize(Path.of(record.filePath())) / 1024) + " KB");
            System.out.println("账单笔数：  " + record.txnCount());
            System.out.println("校验状态：  " + record.status().label());
            return EXIT_OK;
        }
    }

    /** 列出备份及其状态（命令行也能一眼看出"有没有可用的备份"）。 */
    private static int listBackups(AppPaths paths) {
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            List<BackupRecord> records = services.backupService().list();
            if (records.isEmpty()) {
                System.out.println("还没有任何备份。可以用 `backup` 生成一份。");
                return EXIT_OK;
            }
            System.out.printf("共 %d 份备份（备份目录：%s）%n", records.size(), paths.backupDir());
            for (BackupRecord record : records) {
                System.out.printf("  %-46s %-14s %-8s %5d 笔  %s%n",
                        record.fileName(), record.backupType().label(), record.status().label(),
                        record.txnCount(), record.fileSizeText());
            }
            services.backupService().orphanFiles().forEach(file ->
                    System.out.println("  （未纳入管理）" + file.getFileName()));
            return EXIT_OK;
        }
    }

    /**
     * 从备份恢复数据库（命令行入口）。
     *
     * <p>与界面同一套流程：预快照 → 关闭连接 → 保留旧库 → 复制备份 → 校验 → 余额核对 → 失败回滚。
     * 确认词通过标准输入读取，无法从管道读到时明确报错而不是默认继续——这个操作不能有"默认"。
     */
    private static int restoreBackup(AppPaths paths, String fileName) {
        if (fileName == null || fileName.isBlank()) {
            System.out.println("用法：restore <备份文件名>");
            System.out.println("请先用 `backups` 查看可用的备份及其文件名。");
            return EXIT_ERROR;
        }
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        try {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            String requested = Path.of(fileName).getFileName().toString();
            BackupRecord record = services.backupService().list().stream()
                    .filter(item -> item.fileName().equals(requested))
                    .findFirst()
                    .orElseThrow(() -> new com.billing.infra.BusinessException(
                            "找不到这份备份：" + requested, "请先用 `backups` 查看可用备份。"));
            System.out.printf("即将用 %s（%d 笔账单）替换当前数据库。%n",
                    record.fileName(), record.txnCount());
            System.out.print("请输入「" + RestoreService.CONFIRM_WORD + "」两个字以继续：");
            String typed = readLineQuietly();
            if (typed == null || !RestoreService.CONFIRM_WORD.equals(typed.strip())) {
                System.out.println();
                System.out.println("确认词不正确，已取消。数据没有被修改。");
                return EXIT_ERROR;
            }
            RestoreService.RestoreResult result = services.restoreService().restore(null, record.id(), typed);
            for (String step : result.steps()) {
                System.out.println("  · " + step);
            }
            System.out.println("恢复完成：" + result.describe());
            return EXIT_OK;
        } finally {
            database.close();
        }
    }

    /** 读一行输入（读不到时返回 null，而不是抛异常中断恢复判断）。 */
    private static String readLineQuietly() {
        try {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
            return reader.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static long safeSize(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }
}

package com.billing;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppPathsException;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.db.DbStatistics;
import com.billing.db.IntegrityChecker;
import com.billing.app.StartupMessages;
import com.billing.infra.Logging;
import com.billing.security.windows.IsolationException;
import com.billing.security.windows.WindowsIsolationGuard;
import com.billing.security.windows.WindowsSecurity;
import java.nio.file.Files;
import java.util.Optional;
import javafx.application.Application;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 程序入口。
 *
 * <p><b>为什么 main() 放在这个类里而不是 {@code BillingApplication}</b>：
 * jpackage 与"非模块化启动"场景下，入口类若直接继承 {@code javafx.application.Application}，
 * 会遇到 "JavaFX runtime components are missing" 的经典问题。因此入口类只做启动编排，
 * 不继承 Application（见 docs/DESIGN.md §14）。
 *
 * <p><b>启动顺序是硬约束</b>（docs/DESIGN.md §6.9）：目录解析 → 日志初始化 → 单实例锁 →
 * 装配 AppContext → 启动 JavaFX。日志必须先于任何 logger 创建（否则会写到错误目录）。
 */
public final class Launcher {

    /** 已被其他实例占用时的退出码，便于外部脚本区分"正常退出"与"重复启动"。 */
    private static final int EXIT_ALREADY_RUNNING = 2;

    /** 数据隔离检查失败时的退出码。 */
    private static final int EXIT_ISOLATION_FAILED = 5;

    private Launcher() {
    }

    public static void main(String[] args) {
        try {
            bootstrap(args);
        } catch (Throwable fatal) {
            reportFatal(fatal);
        }
    }

    private static void bootstrap(String[] args) {
        // ① 目录布局：固定 %LOCALAPPDATA%\Billing，绝不使用程序目录作为数据目录
        AppPaths paths;
        try {
            paths = AppPaths.resolve();
            // JNA 本地库解压到当前用户的 Billing\temp，不落到程序目录或共享目录。
            System.setProperty("jna.tmpdir", paths.tempDir().toString());
            // ② Windows SID / ACL / owner / reparse 守卫：失败即阻断，不打开账本
            WindowsIsolationGuard.enforce(paths);
        } catch (AppPathsException | IsolationException failure) {
            reportIsolationFailure(failure);
            return;
        }

        // 旧布局：只提示，不自动迁移；避免“新目录空库”让用户误以为数据丢失
        if (paths.legacyDatabase().isPresent() && !Files.exists(paths.databaseFile())) {
            reportIsolationFailure(new IsolationException(
                    "检测到旧版账本：" + paths.legacyDatabase().get()
                            + "。新版本固定使用 " + paths.userRoot()
                            + "；为避免误建空账本，普通启动不会自动迁移。"
                            + "请先备份，再使用受控迁移命令 migrate-legacy 完成迁移。"));
            return;
        }

        // ③ 日志：必须在第一次 getLogger 之前完成配置
        AppConfig config = AppConfig.load(paths.configFile());
        Logging.configure(paths.logDir(), config.logLevel());

        Logger log = LoggerFactory.getLogger(Launcher.class);
        log.info("========== {} 启动 ==========", AppVersion.describe());
        log.info("系统: {} {} | Java: {} | 编码: {}",
                System.getProperty("os.name"), System.getProperty("os.version"),
                System.getProperty("java.version"), System.getProperty("file.encoding"));
        log.info("程序目录: {}", paths.installDir());
        log.info("用户数据根: {}", paths.userRoot());
        log.info("数据目录: {}", paths.dataDir());
        log.info("备份目录: {}", paths.backupDir());
        log.info("日志目录: {}", paths.logDir());
        log.info("配置文件: {}", paths.configFile());
        for (String warning : paths.warnings()) {
            log.warn("环境提示: {}", warning);
        }

        // ④ 单实例锁：拿不到锁就提示并退出，绝不双开写库（G-37）
        Optional<SingleInstanceLock> lock = SingleInstanceLock.tryAcquire(paths.lockFile());
        if (lock.isEmpty()) {
            log.warn("检测到已有实例在运行（锁文件 {}），本次启动只做提示后退出", paths.lockFile());
            AppContext.install(AppContext.alreadyRunning(paths, config));
            Application.launch(BillingApplication.class, args);
            return;
        }
        log.info("已取得单实例锁: {}", paths.lockFile());

        // ⑤ 数据库：连接 → 所有权标记校验 → 迁移（空库建库）→ 首次运行初始化
        //    任何失败都不允许继续启动（G-36），由界面弹出阻断式提示并给出处置建议
        Database database;
        try {
            // V6.0-A：先处理未完成恢复/恢复残留；主库缺失但有 .replaced_ 时失败关闭，绝不建空账本。
            var recovery = com.billing.backup.RestoreRecoveryGuard.enforce(
                    paths.databaseFile(), AppVersion.SCHEMA_VERSION);
            if (recovery.action() != com.billing.backup.RestoreRecoveryGuard.Action.NORMAL) {
                log.warn("恢复守卫：{}", recovery.message());
                StartupMessages.add("数据恢复检查：" + recovery.message());
            }
            database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        } catch (RuntimeException failure) {
            log.error("数据库不可用，已停止启动", failure);
            lock.get().close();
            AppContext.install(AppContext.databaseFailure(paths, config, failure));
            Application.launch(BillingApplication.class, args);
            return;
        }

        // ⑥ 打开后再次校验 DB/WAL/SHM 的 ACL/owner；失败必须关闭连接并阻断
        try {
            WindowsIsolationGuard.validateLedgerFiles(paths, WindowsSecurity.system());
        } catch (IsolationException failure) {
            log.error("账本文件隔离校验失败，已停止启动", failure);
            database.close();
            lock.get().close();
            reportIsolationFailure(failure);
            return;
        }

        // ⑦ 启动时的快速体检：文件级损坏立即阻断；业务层问题记录后由界面提示
        IntegrityChecker.Report report = database.integrity().quickCheck();
        if (!report.integrityOk()) {
            log.error("快速完整性检查未通过，已停止启动：{}", report.issues());
            database.close();
            lock.get().close();
            AppContext.install(AppContext.databaseFailure(paths, config,
                    new DbException(String.join("；", report.integrityMessages()))));
            Application.launch(BillingApplication.class, args);
            return;
        }
        if (!report.isHealthy()) {
            log.warn("数据体检发现 {} 项需要关注的问题（不阻断启动）：{}",
                    report.issues().size(), report.issues());
            for (String issue : report.issues()) {
                log.warn("  - {}", issue);
            }
        }

        log.info("数据库就绪：schema v{}，账单 {} 笔", database.schemaVersion(),
                DbStatistics.transactionCount(database.connections()));

        // ⑥ 装配仓储与服务（顺序见 AppServices 类注释）
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        log.info("服务已就绪：账户 {} 个、分类 {} 条、成员 {} 位",
                DbStatistics.accountCount(database.connections()),
                DbStatistics.categoryCount(database.connections()),
                DbStatistics.memberCount(database.connections()));
        AppContext.install(AppContext.normal(paths, config, lock.get(), database, services));

        // ⑦ 启动时的数据安全动作（DESIGN §6.9 第 7~8 步）
        runStartupSafetyChecks(services);

        // ⑧ 启动界面
        Application.launch(BillingApplication.class, args);
    }

    /**
     * 启动阶段的数据安全检查：自动备份、时间异常告警、恢复残留提示（G-14 / E-32）。
     *
     * <p>三件事都<b>不影响启动</b>：备份失败只记日志并提示，绝不因为"备份不了"就不让用户记账——
     * 那会把一个可恢复的问题变成"软件用不了"。但时间异常与恢复残留必须让用户看到，
     * 因为它们的后果是"你看到的数据可能不是你以为的那一份"。
     */
    private static void runStartupSafetyChecks(AppServices services) {
        Logger log = LoggerFactory.getLogger(Launcher.class);
        try {
            services.backupService().runStartupBackupIfNeeded(java.time.LocalDateTime.now())
                    .ifPresent(record -> StartupMessages.add(
                            String.format("已完成启动自动备份：%s（%s，%d 笔账单）",
                                    record.fileName(), record.fileSizeText(), record.txnCount())));
        } catch (RuntimeException failure) {
            log.warn("启动自动备份失败（不影响使用）：{}", failure.toString());
            StartupMessages.add("启动自动备份没有成功（不影响记账）：" + failure.getMessage()
                    + "。可以到「数据安全」手动备份一次看看。");
        }
        try {
            services.backupService().detectClockSkew(java.time.LocalDateTime.now())
                    .ifPresent(StartupMessages::add);
        } catch (RuntimeException failure) {
            log.debug("时间异常检测失败：{}", failure.toString());
        }
        try {
            services.restoreService().detectResidueNotice().ifPresent(StartupMessages::add);
        } catch (RuntimeException failure) {
            log.debug("恢复残留检测失败：{}", failure.toString());
        }
    }

    /**
     * 数据隔离/路径校验失败：不写日志、不打开账本，用原生对话框给出可操作原因。
     *
     * <p>此时日志目录本身可能尚未通过 ACL 校验，因此刻意不初始化 Logback，避免把日志写进
     * 一个不可信目录。
     */
    private static void reportIsolationFailure(Throwable failure) {
        failure.printStackTrace();
        // 自动冒烟运行没有人能点对话框；直接以隔离失败退出码结束，避免测试永久挂起。
        if (com.billing.ui.shell.SmokeMode.enabled()) {
            System.exit(EXIT_ISOLATION_FAILED);
            return;
        }
        try {
            String message = "Billing 未打开账本：Windows 用户数据隔离检查未通过。\n\n"
                    + failure.getMessage()
                    + "\n\n数据没有被修改。请检查：\n"
                    + "1. 数据目录必须是当前 Windows 用户的 %LOCALAPPDATA%\\Billing；\n"
                    + "2. 目录 owner/ACL 只能包含当前用户、SYSTEM、Administrators；\n"
                    + "3. 不要使用共享目录、公共目录、网络盘或 junction/symlink；\n"
                    + "4. data.dir 只能指向当前用户数据根内部。\n\n"
                    + "如为历史账本，请使用受控迁移命令 migrate-legacy。";
            javax.swing.JOptionPane.showMessageDialog(null, message,
                    "Billing 数据隔离检查失败", javax.swing.JOptionPane.ERROR_MESSAGE);
        } catch (Throwable ignored) {
            // 连对话框都弹不出来时，stderr 已经输出了堆栈
        }
        System.exit(EXIT_ISOLATION_FAILED);
    }

    /**
     * 启动阶段发生不可恢复错误时的兜底。
     *
     * <p>此时日志系统可能还没就绪、JavaFX 尚未启动，因此：先尝试重置日志并记录完整堆栈，
     * 再尽力弹出一个原生提示框告知用户日志位置。绝不让用户面对"双击没反应"。
     */
    private static void reportFatal(Throwable fatal) {
        fatal.printStackTrace();
        try {
            Logger log = LoggerFactory.getLogger(Launcher.class);
            log.error("启动失败", fatal);
        } catch (Throwable ignored) {
            // 日志系统不可用时只能依赖 stderr
        }
        showNativeFatalDialog(fatal);
    }

    private static void showNativeFatalDialog(Throwable fatal) {
        // 说明：此处刻意使用 Swing 的 JOptionPane。原因是这一分支发生时 JavaFX 工具箱尚未启动，
        // 而"双击后毫无反应"是最糟的用户体验。这是启动兜底诊断，不参与任何业务逻辑。
        try {
            String message = "Billing 启动失败，数据没有被修改。\n\n"
                    + fatal.getClass().getSimpleName() + ": " + fatal.getMessage()
                    + "\n\n请把上述信息与 logs 目录中的日志一起提供，以便定位问题。";
            javax.swing.JOptionPane.showMessageDialog(null, message,
                    "Billing 启动失败", javax.swing.JOptionPane.ERROR_MESSAGE);
        } catch (Throwable ignored) {
            // 连对话框都弹不出来时，stderr 已经输出了堆栈
        }
        System.exit(EXIT_ALREADY_RUNNING + 1);
    }
}

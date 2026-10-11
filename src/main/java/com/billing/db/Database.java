package com.billing.db;

import com.billing.app.AppPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 数据库门面：把"打开 → 迁移 → 首次初始化"这条固定顺序封装成一次调用。
 *
 * <p>调用方（界面、诊断 CLI、测试）只需 {@link #open} 一次，就得到一个结构已是最新、
 * 具备完整约束与种子数据的数据库。顺序不可调换：
 * <ol>
 *   <li>打开连接并施加 PRAGMA（外键、WAL、忙等、事务模式）；</li>
 *   <li>迁移到本程序支持的结构版本（空库则建库；版本过高则拒绝启动）；</li>
 *   <li>首次运行初始化（默认账户、默认成员、默认设置）。</li>
 * </ol>
 *
 * <p>完整性检查不在此自动执行——启动时的 quick_check 由启动流程按需调用，
 * 因为"检查失败后该做什么"需要用户决策（G-36），不适合埋在 open 里。
 */
public final class Database implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(Database.class);

    private final ConnectionManager connections;
    private final TxManager transactions;
    private final Migrator migrator;
    private final IntegrityChecker integrityChecker;
    private final Migrator.MigrationResult migrationResult;
    private final boolean firstRunPerformed;

    private Database(ConnectionManager connections, TxManager transactions, Migrator migrator,
                     IntegrityChecker integrityChecker, Migrator.MigrationResult migrationResult,
                     boolean firstRunPerformed) {
        this.connections = connections;
        this.transactions = transactions;
        this.migrator = migrator;
        this.integrityChecker = integrityChecker;
        this.migrationResult = migrationResult;
        this.firstRunPerformed = firstRunPerformed;
    }

    /**
     * 打开并准备数据库。
     *
     * @param paths                  目录布局（数据库文件、备份目录）
     * @param supportedSchemaVersion 本程序支持的最高结构版本（见 {@code AppVersion.SCHEMA_VERSION}）
     * @param appVersion             程序版本（写入 schema_version 便于排查）
     * @throws DbException 无法打开、版本过高、脚本指纹不符或迁移失败
     */
    public static Database open(AppPaths paths, int supportedSchemaVersion, String appVersion) {
        ConnectionManager connections = ConnectionManager.open(paths.databaseFile());
        try {
            TxManager transactions = new TxManager(connections);
            Migrator migrator = new Migrator(connections, transactions, paths.backupDir(),
                    supportedSchemaVersion, appVersion);
            Migrator.MigrationResult result = migrator.migrate();
            boolean firstRun = new FirstRunInitializer(connections, transactions).initializeIfNeeded();
            IntegrityChecker integrityChecker = new IntegrityChecker(connections);
            return new Database(connections, transactions, migrator, integrityChecker, result, firstRun);
        } catch (RuntimeException failure) {
            // 打开过程中失败必须归还连接，否则文件锁与 WAL 会留在进程里
            connections.close();
            throw failure;
        }
    }

    public ConnectionManager connections() {
        return connections;
    }

    public TxManager transactions() {
        return transactions;
    }

    public Migrator migrator() {
        return migrator;
    }

    public IntegrityChecker integrity() {
        return integrityChecker;
    }

    /** 本次打开时执行的迁移结果。 */
    public Migrator.MigrationResult migration() {
        return migrationResult;
    }

    /** 本次打开是否执行了首次运行初始化。 */
    public boolean firstRunPerformed() {
        return firstRunPerformed;
    }

    /** 当前结构版本。 */
    public int schemaVersion() {
        return migrator.currentSchemaVersion();
    }

    @Override
    public void close() {
        connections.close();
        log.info("数据库已关闭");
    }
}

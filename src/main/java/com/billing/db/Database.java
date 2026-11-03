package com.billing.db;

import com.billing.app.AppPaths;
import com.billing.security.LedgerIdentity;
import com.billing.security.LedgerOwnershipException;
import com.billing.security.OwnershipMismatchException;
import com.billing.security.UnknownOwnerException;
import com.billing.security.windows.WindowsSecurity;
import java.util.Optional;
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
    private final LedgerIdentity identity;

    private Database(ConnectionManager connections, TxManager transactions, Migrator migrator,
                     IntegrityChecker integrityChecker, Migrator.MigrationResult migrationResult,
                     boolean firstRunPerformed, LedgerIdentity identity) {
        this.connections = connections;
        this.transactions = transactions;
        this.migrator = migrator;
        this.integrityChecker = integrityChecker;
        this.migrationResult = migrationResult;
        this.firstRunPerformed = firstRunPerformed;
        this.identity = identity;
    }

    /**
     * 打开并准备数据库。使用当前 Windows 用户 SID 和严格所有权策略。
     *
     * @param paths                  目录布局（数据库文件、备份目录）
     * @param supportedSchemaVersion 本程序支持的最高结构版本（见 {@code AppVersion.SCHEMA_VERSION}）
     * @param appVersion             程序版本（写入 schema_version 便于排查）
     * @throws DbException 无法打开、版本过高、脚本指纹不符或迁移失败
     * @throws LedgerOwnershipException 所有权标记缺失/不匹配
     */
    public static Database open(AppPaths paths, int supportedSchemaVersion, String appVersion) {
        return open(paths, supportedSchemaVersion, appVersion,
                WindowsSecurity.system().currentUserSid(), OwnershipPolicy.STRICT);
    }

    /**
     * 可注入 owner SID / 策略的入口（测试与受控迁移）。
     *
     * <p>STRICT：已有数据库没有标记时在迁移前直接阻断，绝不自动认领；标记 SID 不匹配也阻断。
     * ADOPT_LEGACY：仅当调用方已确认源文件 owner == ownerSid 时使用；仍拒绝覆盖已有标记。
     */
    public static Database open(AppPaths paths, int supportedSchemaVersion, String appVersion,
                                String ownerSid, OwnershipPolicy policy) {
        if (ownerSid == null || ownerSid.isBlank()) {
            throw new LedgerOwnershipException("无法取得当前 Windows 用户 SID，拒绝打开账本");
        }
        ConnectionManager connections = ConnectionManager.open(paths.databaseFile());
        try {
            TxManager transactions = new TxManager(connections);
            Migrator migrator = new Migrator(connections, transactions, paths.backupDir(),
                    supportedSchemaVersion, appVersion);

            int existingVersion = migrator.currentSchemaVersion();
            Optional<LedgerIdentity> beforeMigration = existingVersion > 0
                    ? LedgerOwnershipStore.read(connections) : Optional.empty();
            if (beforeMigration.isPresent()) {
                LedgerIdentity existing = beforeMigration.get();
                if (!existing.ownerSid().equalsIgnoreCase(ownerSid)) {
                    throw new OwnershipMismatchException("数据库属于另一个 Windows 用户（owner SID "
                            + existing.ownerSid() + "），当前用户为 " + ownerSid
                            + "。拒绝打开；如确需迁移，请使用受控迁移流程。");
                }
                if (existing.databaseVersion() > supportedSchemaVersion) {
                    throw new LedgerOwnershipException("数据库标记版本 " + existing.databaseVersion()
                            + " 高于本程序支持的 schema v" + supportedSchemaVersion
                            + "，拒绝打开。");
                }
            } else if (existingVersion > 0 && policy == OwnershipPolicy.STRICT) {
                throw new UnknownOwnerException("检测到历史数据库没有所有权标记（UNKNOWN_OWNER）。"
                        + "为保护数据，普通启动不会自动认领或迁移。请使用 BillingCli migrate-legacy "
                        + "完成受控迁移。");
            }

            Migrator.MigrationResult result = migrator.migrate();
            boolean firstRun;
            LedgerIdentity identity;
            Optional<LedgerIdentity> afterMigration = LedgerOwnershipStore.read(connections);
            if (result.isFreshDatabase()) {
                if (afterMigration.isPresent()) {
                    throw new LedgerOwnershipException("新数据库意外存在所有权标记，拒绝继续");
                }
                firstRun = new FirstRunInitializer(connections, transactions, ownerSid,
                        supportedSchemaVersion).initializeIfNeeded();
                identity = LedgerOwnershipStore.read(connections).orElseThrow(
                        () -> new LedgerOwnershipException(
                                "首次初始化后仍未写入所有权标记，拒绝打开数据库"));
            } else if (afterMigration.isEmpty()) {
                if (policy != OwnershipPolicy.ADOPT_LEGACY) {
                    throw new UnknownOwnerException("历史数据库缺少所有权标记（UNKNOWN_OWNER），"
                            + "普通启动拒绝自动认领。");
                }
                identity = LedgerOwnershipStore.adoptLegacy(connections, transactions, ownerSid,
                        supportedSchemaVersion);
                firstRun = false;
            } else {
                identity = afterMigration.get();
                if (!identity.ownerSid().equalsIgnoreCase(ownerSid)) {
                    throw new OwnershipMismatchException("数据库所有权 SID 与当前用户不匹配，拒绝打开。");
                }
                firstRun = false;
                if (identity.databaseVersion() != supportedSchemaVersion) {
                    LedgerOwnershipStore.updateDatabaseVersion(connections, transactions,
                            supportedSchemaVersion);
                    identity = new LedgerIdentity(identity.ownerSid(), identity.databaseUuid(),
                            identity.createdAt(), supportedSchemaVersion);
                }
            }
            IntegrityChecker integrityChecker = new IntegrityChecker(connections);
            return new Database(connections, transactions, migrator, integrityChecker, result,
                    firstRun, identity);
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

    /** 账本所有权标记（owner SID、UUID、创建时间、数据库版本）。 */
    public LedgerIdentity identity() {
        return identity;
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

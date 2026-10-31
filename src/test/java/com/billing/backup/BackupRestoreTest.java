package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.ConnectionManager;
import com.billing.db.Database;
import com.billing.domain.AuditAction;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupStatus;
import com.billing.domain.BackupType;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.infra.BusinessException;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.security.AccessContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 备份与恢复测试（TEST_PLAN §5.5 的 T-Bak-01~06 与 T-Rst-01~04）。
 *
 * <h2>本类守的三条底线</h2>
 * <ol>
 *   <li><b>没有校验通过的备份不算备份</b>（G-35）：生成后必须能独立打开、quick_check 通过，
 *       否则宁可不要这份文件，也不能让它出现在"可恢复"列表里；</li>
 *   <li><b>清理绝不误删</b>（G-34）：手工备份与升级前备份永远不自动清理，
 *       而且删之前要确认路径、类型、保留份数六条都满足；</li>
 *   <li><b>恢复失败必须回到操作前</b>（G-33）：注入失败后，数据库仍是操作前那一份。</li>
 * </ol>
 */
class BackupRestoreTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;

    private AccessContext admin() {
        return services.securitySession().requireCurrent();
    }
    private long cashId;
    private long foodId;
    private long salaryId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN", "808080".toCharArray());
        services.securitySession().switchTo(
                services.authenticationService().authenticate(adminIdentity, "808080".toCharArray()));
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        salaryId = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        spend("68", LocalDate.of(2026, 9, 15));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= T-Bak-01/03/05：生成与校验 =================

    @Test
    @DisplayName("T-Bak-01（G-32/G-35）：备份生成后立即登记、校验通过、可独立打开")
    void backupIsVerifiedAndRegistered() throws Exception {
        BackupRecord record = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", "测试备份");

        assertTrue(record.canRestore(), "刚生成的备份必须是可用状态");
        assertEquals(BackupStatus.VALID, record.status());
        assertTrue(record.integrityOk());
        assertEquals(1, record.txnCount(), "备份里应当有 1 笔账单");
        assertEquals(1, record.accountCount());
        assertEquals(AppVersion.SCHEMA_VERSION, record.schemaVersion());
        assertNotNull(record.sha256(), "指纹应当算出来");
        assertTrue(record.fileSize() > 0);
        assertTrue(record.fileName().matches("backup_\\d{4}-\\d{2}-\\d{2}_\\d{6}_MANUAL\\.db"),
                record.fileName());

        // 备份产物可以独立打开（不依赖当前连接）
        DbSnapshot.Verification verification = DbSnapshot.verify(Path.of(record.filePath()));
        assertTrue(verification.integrityOk(), verification.message());
        assertEquals(1, verification.txnCount());

        assertEquals(1, services.audit().query(null, null, AuditAction.BACKUP_CREATE, null, null,
                1, 10).totalCount());
    }

    @Test
    @DisplayName("阶段一验收：收入、支出和转账在备份恢复后数量与余额一致")
    void fullLedgerRoundTripPreservesTransactionsAndBalances() throws Exception {
        LocalDate day = LocalDate.of(2026, 9, 16);
        long bankId = services.accounts().insert(com.billing.domain.Account.create("测试银行卡",
                com.billing.domain.AccountType.BANK_CARD, Money.ZERO));
        services.transactionService().create(admin(), TransactionCommand
                .income(Money.parse("1000"), cashId, salaryId, day.atTime(9, 0))
                .confirmedByUser());
        services.transactionService().create(admin(), TransactionCommand
                .transfer(Money.parse("200"), cashId, bankId, day.atTime(10, 0))
                .confirmedByUser());
        BackupRecord backup = services.backupService().backup(admin(), 
                BackupType.MANUAL, "PHASE1_TEST", "三类交易恢复验证");

        spend("99", day.plusDays(1));
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        RestoreService.RestoreResult result = restore.restore(admin(),
                backup.id(), RestoreService.CONFIRM_WORD);

        assertEquals(3, result.txnCount());
        try (ConnectionManager check = ConnectionManager.open(paths.dataDir().resolve("billing.db"))) {
            assertEquals(3, countTxns(check));
            assertEquals(73_200L, accountBalance(check, cashId));
            assertEquals(20_000L, accountBalance(check, bankId));
        }
    }

    @Test
    @DisplayName("T-Bak-05：同一天多次启动只产生一份每日备份（按时间差判断）")
    void dailyBackupIsDeduplicated() {
        // 基准取"真实当前时间"：备份记录的 created_at 是真实时间，
        // 只有基准与它一致时，"距上次备份多久"的计算才有意义（生产里两者本来就是同一个时钟）
        LocalDateTime now = LocalDateTime.now();

        assertTrue(services.backupService().runStartupBackupIfNeeded(now).isPresent(),
                "第一次应当备份（此前从未备份过）");
        assertTrue(services.backupService().runStartupBackupIfNeeded(now.plusHours(2)).isEmpty(),
                "同一天第二次启动不应当再备份");
        assertTrue(services.backupService().runStartupBackupIfNeeded(now.plusHours(23)).isEmpty(),
                "不足 24 小时不备份");
        assertTrue(services.backupService().runStartupBackupIfNeeded(now.plusHours(25)).isPresent(),
                "超过 24 小时应当再备份一次");

        assertEquals(2, services.backupService().list().size());
    }

    @Test
    @DisplayName("T-Bak-06（G-14）：系统时间回拨时给出告警，但仍然正常备份")
    void clockSkewIsDetectedButDoesNotBlockBackup() {
        // 基准取真实当前时间：备份记录的 created_at 是真实时钟，硬编码一个"看起来正常"的时刻
        // (例如今天 09:00) 会在真实时间走过它之后变成"时间早于上次备份"——测试就假失败了。
        // 这条用例最初就是这么写的，直到某天下午跑构建才暴露。
        LocalDateTime now = LocalDateTime.now();
        services.backupService().runStartupBackupIfNeeded(now);
        // 用"之后一分钟"检查：备份记录的创建时刻可能比 now 晚几毫秒，那是正常现象
        assertTrue(services.backupService().detectClockSkew(now.plusMinutes(1)).isEmpty(),
                "时间正常时不告警");

        LocalDateTime rolledBack = now.minusDays(3);

        java.util.Optional<String> warning = services.backupService().detectClockSkew(rolledBack);
        assertTrue(warning.isPresent(), "时间早于上次备份时应当告警");
        assertTrue(warning.get().contains("系统时间"), warning.get());
        assertTrue(services.backupService().runStartupBackupIfNeeded(rolledBack).isEmpty(),
                "时间回拨后按时间差判断 → 视为'刚备份过'，不重复备份（这是正确行为）");
    }

    @Test
    @DisplayName("关闭每日备份开关后启动不再自动备份")
    void dailyBackupCanBeDisabled() {
        services.settings().setBoolean("backup.daily.enabled", false);

        assertTrue(services.backupService().runStartupBackupIfNeeded(LocalDateTime.now()).isEmpty());
        assertEquals(0, services.backupService().list().size());
    }

    // ================= T-Bak-02：清理六条件 =================

    @Test
    @DisplayName("T-Bak-02（G-34）：清理只动可清理类型，手工备份与升级前备份永不删")
    void cleanupRespectsSixConditions() throws Exception {
        // 先插一条"路径在备份目录之外"的记录（它不在最近 N 份里，因此能走到路径检查那一步）
        Path outsider = Files.writeString(temp.resolve("unrelated.db"), "not a database");
        Path outsideDir = Files.createDirectories(temp.resolve("outside"));
        Path outsideFile = Files.write(outsideDir.resolve("backup_2026-01-01_000000_AUTO_DAILY.db"),
                new byte[] {1, 2, 3});
        services.backupRecords().insert(BackupRecord.valid("backup_2026-01-01_000000_AUTO_DAILY.db",
                outsideFile.toAbsolutePath().toString(), 3, null, BackupType.AUTO_DAILY, "TEST",
                1, "test", 0, 0, LocalDateTime.now(), "路径在备份目录之外"));

        // 手工备份、升级前备份 + 一批自动备份
        BackupRecord manual = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        BackupRecord migration = services.backupService().backup(admin(), BackupType.PRE_MIGRATION, "TEST", null);
        services.settings().setInt("backup.keep.auto", 2);
        for (int index = 0; index < 5; index++) {
            services.backupService().backup(admin(), BackupType.AUTO_DAILY, "TEST", null);
        }

        BackupService.CleanupResult result = services.backupService().cleanup(admin());

        assertTrue(Files.exists(Path.of(manual.filePath())), "手工备份永不清理");
        assertTrue(Files.exists(Path.of(migration.filePath())), "升级前备份永不清理");
        assertTrue(Files.exists(outsider), "与备份无关的文件不受影响");
        assertTrue(Files.exists(outsideFile), "路径不在备份目录内的记录不删（防符号链接与 .. 跳出）");
        // 自动备份只保留最近 2 份（另外 1 条是那条"路径越界"的记录，它不在保留窗口内但也没被删）
        assertEquals(2, services.backupRecords().countByType(BackupType.AUTO_DAILY) - 1,
                "自动备份应当只保留 2 份");
        assertEquals(1, services.backupRecords().countByType(BackupType.MANUAL));
        assertEquals(1, services.backupRecords().countByType(BackupType.PRE_MIGRATION));
        assertTrue(result.deleted().size() >= 0 && result.describe() != null);
        // 清理是在每次备份之后跑的（§4.2 第 8 步），因此"总共删了几份"要看审计而不是最后一次调用的返回值
        long deletedTotal = services.audit().query(null, null, AuditAction.BACKUP_DELETE, null, null,
                1, 50).totalCount();
        assertEquals(3L, deletedTotal, "5 份自动备份里应当删掉 3 份");
    }

    @Test
    @DisplayName("T-Bak-02b（G-34）：当前数据库文件永远不在清理范围内")
    void cleanupNeverTouchesTheLiveDatabase() {
        Path live = paths.dataDir().resolve("billing.db");
        assertTrue(Files.exists(live));

        services.backupService().cleanup(admin());

        assertTrue(Files.exists(live), "当前数据库文件必须还在");
    }

    @Test
    @DisplayName("T-Bak-03（G-35）：被人为改坏的备份会被标为损坏，不出现在可恢复列表")
    void corruptedBackupIsMarked() throws Exception {
        BackupRecord record = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        // 破坏文件内容（写一段不是 SQLite 的字节）
        Files.write(Path.of(record.filePath()), "这不是一个数据库".getBytes("UTF-8"));

        BackupRecord rechecked = services.backupService().reverify(admin(), 
                services.backupService().requireRecord(record.id()).orElseThrow());

        assertEquals(BackupStatus.CORRUPT, rechecked.status());
        assertFalse(rechecked.canRestore());
        assertThrows(RuntimeException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(1, services.audit().query(null, null, AuditAction.BACKUP_VERIFY, null, null,
                1, 10).totalCount(), "校验失败要留痕");
    }

    @Test
    @DisplayName("T-Bak-03b：文件被手工删除时列表显示「文件缺失」并写回状态")
    void missingFileIsDetected() throws Exception {
        BackupRecord record = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        Files.delete(Path.of(record.filePath()));

        List<BackupRecord> listed = services.backupService().list();

        assertEquals(BackupStatus.MISSING, listed.get(0).status());
        assertEquals(BackupStatus.MISSING,
                services.backupService().requireRecord(record.id()).orElseThrow().status());
    }

    @Test
    @DisplayName("T-Bak-04：备份产物可独立打开，孤儿文件只展示不自动删除")
    void orphanFilesAreShownButNeverDeleted() throws Exception {
        // 先把 WAL 里的内容合并回主库再复制：
        // 直接 copy 一个正在使用的 WAL 模式数据库，拿到的可能是一个不完整的副本
        // （项目做备份时用 VACUUM INTO 而不是复制文件，正是这个原因）。
        // 这条测试模拟的是"用户手工拷进来一个可用的账本副本"，因此夹具必须是真正可用的。
        database.connections().checkpointTruncate();
        Path orphan = Files.copy(paths.dataDir().resolve("billing.db"),
                paths.backupDir().resolve("backup_2026-01-01_000000_MANUAL.db"));

        List<Path> orphans = services.backupService().orphanFiles();
        assertEquals(1, orphans.size());
        assertEquals(orphan.getFileName(), orphans.get(0).getFileName());

        services.backupService().cleanup(admin());

        assertTrue(Files.exists(orphan), "孤儿文件必须留着——它可能是用户手工拷进来的备份");

        // 用户主动"纳入管理"后，它就有了记录并被校验
        BackupRecord adopted = services.backupService().adoptOrphan(orphan, BackupType.MANUAL);
        assertTrue(adopted.canRestore());
        assertTrue(services.backupService().orphanFiles().isEmpty());
    }

    @Test
    @DisplayName("备份目录不可用时明确报错（不静默失败）")
    void backupFailsClearlyWhenDirectoryUnusable() throws Exception {
        Path fileInsteadOfDir = Files.writeString(temp.resolve("not-a-dir"), "x");
        BackupService broken = new BackupService(database.connections(),
                services.backupRecords(), services.audit(), services.settings(),
                fileInsteadOfDir.resolve("backup"), AppVersion.SCHEMA_VERSION, AppVersion.VERSION);

        assertThrows(RuntimeException.class,
                () -> broken.backup(admin(), BackupType.MANUAL, "TEST", null));

        // 失败也要留痕（否则"我设了自动备份却一次都没成功"无从发现）
        assertTrue(services.backupRecords().countByStatus(BackupStatus.FAILED) >= 1);
    }

    // ================= T-Rst-01/02：恢复与回滚 =================

    @Test
    @DisplayName("T-Rst-01（G-33）：恢复后账单数与余额回到备份时点，操作前的库被保留")
    void restoreReturnsToTheBackupPoint() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", "恢复点");
        spend("99", LocalDate.of(2026, 9, 16));
        assertEquals(2, txnCount(), "恢复前有 2 笔");

        TestRestoreTarget target = new TestRestoreTarget(database, paths);
        RestoreService restore = new RestoreService(services.backupService(), target);

        RestoreService.RestoreResult result = restore.restore(admin(), backup.id(), RestoreService.CONFIRM_WORD);

        assertEquals(1L, result.txnCount(), "恢复到备份时点的 1 笔账单");
        assertTrue(target.closed, "恢复必须关闭连接（Windows 上不关就换不了文件）");
        assertTrue(Files.exists(paths.dataDir().resolve(result.replacedFileName())),
                "操作前的数据库必须保留为 .replaced_ 文件");
        assertTrue(Files.exists(result.preRestoreSnapshot()), "恢复前快照必须在");
        assertEquals(1L, auditCountInRestoredDatabase(AuditAction.RESTORE),
                "恢复动作应当被记录在恢复后的库里");

        // 恢复后的库确实是备份时点的那一份（用独立连接核对）
        try (ConnectionManager check = ConnectionManager.open(paths.dataDir().resolve("billing.db"))) {
            assertEquals(1L, countTxns(check));
        }
        Path resolved = paths.dataDir().resolve("billing.db");
        assertEquals(2L, countTxnsIn(Path.of(newestReplaced())),
                "被替换下来的旧库里有 2 笔账单（它就是恢复前的数据）");
        assertNotNull(resolved);
    }

    @Test
    @DisplayName("T-Rst-01b（G-33）：确认词不对时直接拒绝，不做任何文件操作")
    void restoreRequiresConfirmationWord() {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));

        for (String wrong : new String[] {null, "", "  ", "确定", "restore"}) {
            BusinessException failure = assertThrows(BusinessException.class,
                    () -> restore.restore(admin(), backup.id(), wrong));
            assertTrue(failure.getMessage().contains(RestoreService.CONFIRM_WORD), failure.getMessage());
        }
        assertTrue(Files.exists(paths.dataDir().resolve("billing.db")));
    }

    @Test
    @DisplayName("T-Rst-02（G-33）：恢复中途失败时自动回滚，数据库仍是操作前那一份")
    void restoreRollsBackOnFailure() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("77", LocalDate.of(2026, 9, 17));
        long before = txnCount();
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        // 把备份文件内容换成垃圾：复制过去之后校验必然失败 → 触发自动回滚
        Files.write(Path.of(backup.filePath()), "坏掉的备份".getBytes("UTF-8"));
        services.backupService().reverify(admin(), 
                services.backupService().requireRecord(backup.id()).orElseThrow());

        BusinessException failure = assertThrows(BusinessException.class, () -> restore.restore(admin(), 
                backup.id(), RestoreService.CONFIRM_WORD));

        assertTrue(failure.getMessage().contains("回滚") || failure.getMessage().contains("状态"),
                failure.getMessage());
        // 关键断言：数据库文件还在，并且是操作前那一份（2 笔账单）
        Path live = paths.dataDir().resolve("billing.db");
        assertTrue(Files.exists(live));
        try (ConnectionManager check = ConnectionManager.open(live)) {
            assertEquals(before, countTxns(check), "回滚后应当看到操作前的数据");
        }
        assertEquals(0, restore.findReplacedResidue().size(),
                "回滚完成后不应留下 .replaced_ 残留");
    }

    @Test
    @DisplayName("T-Rst-02b（G-33）：备份不可用时拒绝恢复（不做无谓的文件操作）")
    void restoreRefusesInvalidBackup() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        Files.delete(Path.of(backup.filePath()));
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));

        assertThrows(BusinessException.class,
                () -> restore.restore(admin(), backup.id(), RestoreService.CONFIRM_WORD));

        assertTrue(Files.exists(paths.dataDir().resolve("billing.db")));
    }

    @Test
    @DisplayName("T-Rst-03（E-32）：残留检测与「回滚到操作前」")
    void residueIsDetectedAndCanBeRolledBack() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("88", LocalDate.of(2026, 9, 18));
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        RestoreService.RestoreResult result = restore.restore(admin(), backup.id(), RestoreService.CONFIRM_WORD);

        assertTrue(restore.detectResidueNotice().isPresent(), "有残留时必须提示");
        assertEquals(1, restore.findReplacedResidue().size());

        // 恢复会关闭数据库（Windows 上不关就换不了文件），因此"回滚到操作前"必须在下一次启动后进行。
        // 这里就按用户的实际流程走：重启程序 → 在数据安全页点回滚。
        restartDatabase();
        RestoreService afterRestart = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        assertEquals(1, afterRestart.findReplacedResidue().size(), "重启后仍能发现残留");

        RestoreService.RestoreResult rolledBack = afterRestart.rollbackToReplaced(admin(),
                result.replacedFileName(), RestoreService.CONFIRM_WORD);

        try (ConnectionManager check = ConnectionManager.open(paths.dataDir().resolve("billing.db"))) {
            assertEquals(2L, countTxns(check), "回滚后应当看到恢复前的 2 笔账单");
        }
        assertNotNull(rolledBack);
    }

    /**
     * 模拟"重启程序"：用同一个数据目录重新打开数据库并重建服务装配。
     *
     * <p>恢复流程本身就这么要求——它关闭连接之后，本进程的装配已经指向旧库了。
     */
    private void restartDatabase() {
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        // 恢复流程会吊销全部旧会话：模拟"重启后重新登录管理员"再继续受影响的后继操作
        // （凭据沿用夹具的 808080，不能重复 initializeCredential——那会因"已完成设置"被拒）
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(adminIdentity, "808080".toCharArray()));
    }

    @Test
    @DisplayName("T-Rst-04：恢复旧 schema 的备份时会记录版本（迁移由启动流程负责）")
    void restoreRecordsSchemaVersion() {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));

        RestoreService.RestoreResult result = restore.restore(admin(), backup.id(), RestoreService.CONFIRM_WORD);

        assertEquals(AppVersion.SCHEMA_VERSION, result.schemaVersion());
        assertEquals(7, result.steps().size(), "七步都要有记录：" + result.steps());
        assertTrue(result.steps().get(0).contains("恢复前快照"), result.steps().get(0));
        assertTrue(result.steps().stream().anyMatch(step -> step.contains("完整性检查")),
                "必须记录完整性检查：" + result.steps());
        assertTrue(result.steps().stream().anyMatch(step -> step.contains("余额一致性")),
                "必须记录余额核对：" + result.steps());
        assertTrue(result.describe().contains("已从"), result.describe());
    }

    // ================= 夹具与工具 =================

    /** 测试用的恢复目标：真的关闭连接（与生产一致），但"重开"由测试自己决定怎么核对。 */
    private static final class TestRestoreTarget implements RestoreService.RestoreTarget {

        private final Database database;
        private final AppPaths paths;
        private boolean closed;

        private TestRestoreTarget(Database database, AppPaths paths) {
            this.database = database;
            this.paths = paths;
        }

        @Override
        public Path databaseFile() {
            return paths.dataDir().resolve("billing.db");
        }

        @Override
        public void closeConnections() {
            database.close();
            closed = true;
        }

        @Override
        public void reopenConnections() {
            // 刻意什么都不做：与生产一致（恢复后由用户重启程序）
        }
    }

    private void spend(String amount, LocalDate day) {
        services.transactionService().create(admin(), TransactionCommand
                .expense(Money.parse(amount), cashId, foodId, day.atTime(12, 0))
                .withRemark("测试").confirmedByUser());
    }

    private long txnCount() {
        return services.txns().count(TxnQuery.builder().build());
    }

    private static long countTxns(ConnectionManager manager) {
        try (PreparedStatement ps = manager.writeConnection().prepareStatement("SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static long accountBalance(ConnectionManager manager, long accountId) {
        try (PreparedStatement ps = manager.writeConnection().prepareStatement(
                "SELECT balance_minor FROM account WHERE id = ?")) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : Long.MIN_VALUE;
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static long countTxnsIn(Path file) {
        try (ConnectionManager manager = ConnectionManager.open(file)) {
            return countTxns(manager);
        }
    }

    private long auditCountInRestoredDatabase(AuditAction action) {
        try (ConnectionManager manager = ConnectionManager.open(paths.dataDir().resolve("billing.db"))) {
            String sql = "SELECT COUNT(*) FROM audit_log WHERE action = ?";
            try (PreparedStatement ps = manager.writeConnection().prepareStatement(sql)) {
                ps.setString(1, action.dbValue());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getLong(1) : 0;
                }
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private String newestReplaced() {
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        List<Path> residue = restore.findReplacedResidue();
        return residue.isEmpty() ? "" : residue.get(0).toString();
    }

    @Test
    @DisplayName("T-Bak-02c（G-34 条件 6）：保留份数调到 0 时，**最近一次成功备份仍然留下**")
    void cleanupAlwaysKeepsTheLatestSuccessfulBackup() {
        // 这一条钉住的是"六个清理条件"里的第 6 条。
        // 原实现只写了一句 records.findLatestSuccessTime() 就把返回值丢掉——条件本身没实现，
        // 于是把保留份数调小到 0 时，连最新那份成功备份都会被删掉，
        // 而它正是"出事时唯一能回去的地方"，也是启动备份判断的依据。
        services.settings().setInt("backup.keep.auto", 0);
        BackupRecord first = services.backupService().backup(admin(), BackupType.AUTO_DAILY, "TEST", null);
        BackupRecord latest = services.backupService().backup(admin(), BackupType.AUTO_DAILY, "TEST", null);

        services.backupService().cleanup(admin());

        assertTrue(Files.exists(Path.of(latest.filePath())),
                "最近一次成功备份必须留下（保留份数为 0 也不行）");
        assertTrue(services.backupRecords().findAll().stream()
                        .anyMatch(record -> record.id() != null
                                && record.id().equals(latest.id())
                                && record.status() == BackupStatus.VALID),
                "最近一次成功备份的记录也不能被删掉——启动备份要靠它判断时间");
        // 另一份（非最新）在保留份数为 0 时应当被清掉，否则这条测试等于没测到清理本身
        assertFalse(Files.exists(Path.of(first.filePath())),
                "非最新的那份在保留份数为 0 时应当被清理，否则说明清理根本没跑");
    }

    @Test
    @DisplayName("T-Bak-04b：损坏的文件不能「纳入管理」——没通过校验的备份不允许被标成可用")
    void adoptOrphanRefusesFilesThatFailVerification() throws Exception {
        // DbSnapshot 的底线：没有通过校验的备份不允许被标记为可用
        // （"备份文件打不开"是最糟的发现时机）。
        // 原实现虽然校验了，但记录是用硬编码 integrityOk=true 的工厂造的——
        // 坏文件会以"可用"身份出现在列表里，还会把"最近一次成功备份"的时间顶掉。
        Path broken = Files.write(paths.backupDir().resolve("backup_2026-01-01_000000_MANUAL.db"),
                "这不是一个数据库文件".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        com.billing.infra.BusinessException refused = assertThrows(
                com.billing.infra.BusinessException.class,
                () -> services.backupService().adoptOrphan(broken, BackupType.MANUAL));

        assertTrue(refused.userMessage().contains("不是一个可用的账本备份"),
                refused.userMessage());
        assertTrue(services.backupRecords().findAll().stream()
                        .noneMatch(record -> record.fileName().equals(broken.getFileName().toString())),
                "被拒绝的文件不该留下任何备份记录");
        assertTrue(Files.exists(broken), "被拒绝的文件本身不动它（可能还要用户自己去确认）");
    }
}

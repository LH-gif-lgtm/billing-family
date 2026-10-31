package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.ConnectionManager;
import com.billing.db.Database;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.infra.BusinessException;
import com.billing.security.AccessContext;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R-P2-3 / R-P2-5 路径边界定向回归（PRIV-PATH-SECURITY-01 实施轮）。
 *
 * <p>修复前的事实：{@code adoptOrphan} 与 {@code restore} 的来源路径无服务层目录校验——
 * 绝对路径、{@code ..} 穿越、被篡改的 backup_record.file_path 都能被接受；
 * 目录外"内容完整的合法 Billing 库"仅凭完整性 + 余额核对即可通过恢复。
 *
 * <p>修复承诺（方案 A，分入口校验）：认领只接受备份目录内的孤儿文件；普通恢复的
 * 记录路径必须真实位于备份目录内（真实路径比较，junction/symlink 逃逸同样被拒）；
 * 合法 {@code .replaced_} 回滚通道保持可用（回滚来源在数据目录，独立验证）。
 */
class PathBoundarySecurityTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long cashId;
    private long foodId;
    private Path outsideDir;

    @BeforeEach
    void setUp() throws Exception {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN", "808080".toCharArray());
        services.securitySession().switchTo(
                services.authenticationService().authenticate(adminIdentity, "808080".toCharArray()));
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
        spend("68", LocalDate.of(2026, 9, 15));
        outsideDir = Files.createDirectories(temp.resolve("outside"));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private AccessContext admin() {
        return services.securitySession().requireCurrent();
    }

    private void spend(String amount, LocalDate day) {
        services.transactionService().create(admin(), TransactionCommand
                .expense(Money.parse(amount), cashId, foodId, day.atTime(12, 0))
                .withRemark("测试").confirmedByUser());
    }

    /** 在备份目录外放一份"内容合法的 Billing 库"（独立完整账本，建库 + 首次初始化）。 */
    private Path createOutsideLedger(String fileName) throws Exception {
        Path home = Files.createDirectories(outsideDir.resolve(fileName + "-home"));
        AppPaths outsidePaths = TempDb.paths(home);
        try (Database outside = Database.open(outsidePaths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            // 建库 + 首次初始化即为合法 Billing 数据库（默认账户/分类，零账单）
        }
        Path created = outsidePaths.dataDir().resolve("billing.db");
        return Files.move(created, outsideDir.resolve(fileName));
    }

    /** 直接篡改 backup_record 的 file_path（威胁模型：记录可被编辑——与 deleteManually 注释一致）。 */
    private void tamperRecordPath(long recordId, String newPath) throws Exception {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "UPDATE backup_record SET file_path = ? WHERE id = ?")) {
            ps.setString(1, newPath);
            ps.setLong(2, recordId);
            assertEquals(1, ps.executeUpdate(), "篡改记录路径的夹具必须命中一行");
        }
    }

    private long liveTxnCount() {
        try (ConnectionManager manager = ConnectionManager.open(paths.dataDir().resolve("billing.db"));
             PreparedStatement ps = manager.writeConnection().prepareStatement("SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int liveRestoreRows() {
        try (ConnectionManager manager = ConnectionManager.open(paths.dataDir().resolve("billing.db"));
             PreparedStatement ps = manager.writeConnection().prepareStatement(
                     "SELECT COUNT(*) FROM audit_log WHERE action = 'RESTORE'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int registeredRecordsFor(String fileName) {
        List<BackupRecord> matches = services.backupRecords().findAll().stream()
                .filter(record -> record.fileName().equals(fileName))
                .toList();
        return matches.size();
    }

    // ============ R-P2-3：孤立备份认领（adoptOrphan） ============

    @Test
    @DisplayName("R-P2-3 红测①：认领拒绝备份目录外的绝对路径")
    void adoptOrphanRejectsAbsolutePathOutsideBackupDir() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        Path outside = Files.copy(Path.of(backup.filePath()), outsideDir.resolve("evil.db"));

        BusinessException rejected = assertThrows(BusinessException.class,
                () -> services.backupService().adoptOrphan(outside, BackupType.MANUAL));

        assertTrue(rejected.getMessage().contains("备份目录"), rejected.getMessage());
        assertEquals(0, registeredRecordsFor("evil.db"), "越界文件不得留下备份登记");
        assertTrue(Files.exists(outside), "被拒绝的文件本身不动");
    }

    @Test
    @DisplayName("R-P2-3 红测②：认领拒绝 .. 穿越路径")
    void adoptOrphanRejectsDotDotTraversal() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        Path outside = Files.copy(Path.of(backup.filePath()), outsideDir.resolve("evil.db"));
        // backupDir = <temp>/prog/backup，两级 ".." 才到 <temp>/outside
        Path traversal = paths.backupDir().toAbsolutePath()
                .resolve("..").resolve("..").resolve("outside").resolve("evil.db");

        BusinessException rejected = assertThrows(BusinessException.class,
                () -> services.backupService().adoptOrphan(traversal, BackupType.MANUAL));
        String verifyDetail = DbSnapshot.verify(traversal).message();

        assertTrue(rejected.getMessage().contains("备份目录"),
                "修复后必须是目录边界拒绝而非内容校验拒绝：" + rejected.getMessage()
                        + " / verify=" + verifyDetail);
        assertEquals(0, registeredRecordsFor("evil.db"));
    }

    @Test
    @DisplayName("R-P2-3 红测③：目录外合法 Billing 库不得仅凭内容完整被认领")
    void adoptOrphanRejectsValidLedgerOutside() throws Exception {
        Path outsideLedger = createOutsideLedger("backup_2026-10-31_120000_MANUAL.db");

        BusinessException rejected = assertThrows(BusinessException.class,
                () -> services.backupService().adoptOrphan(outsideLedger, BackupType.MANUAL));

        assertTrue(rejected.getMessage().contains("备份目录"), rejected.getMessage());
        assertEquals(0, registeredRecordsFor(outsideLedger.getFileName().toString()));
    }

    @Test
    @DisplayName("R-P2-3 绿测：备份目录内的合法孤儿文件仍可认领")
    void adoptOrphanStillAcceptsLegitimateOrphanInsideBackupDir() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        // 模拟"登记被删但文件还在"的孤儿：文件在备份目录内、名字符合规范
        Path orphan = paths.backupDir().resolve("backup_2026-01-01_000000_MANUAL.db");
        Files.copy(Path.of(backup.filePath()), orphan);

        BackupRecord adopted = services.backupService().adoptOrphan(orphan, BackupType.MANUAL);

        assertTrue(adopted.id() != null && adopted.id() > 0, "目录内合法孤儿必须仍可认领");
        assertEquals(1, registeredRecordsFor(orphan.getFileName().toString()));
    }

    @Test
    @DisplayName("Windows 专项绿测：目录内含空格与中文的文件名不误伤（路径校验按真实路径比较）")
    void adoptOrphanAcceptsChineseAndSpaceNamesInsideBackupDir() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        Path orphan = paths.backupDir().resolve("备份 测试 2026.db");
        Files.copy(Path.of(backup.filePath()), orphan);

        BackupRecord adopted = assertDoesNotThrow(() ->
                services.backupService().adoptOrphan(orphan, BackupType.MANUAL),
                "目录内含空格/中文名的合法文件不得被路径校验误拒");

        assertTrue(adopted.id() != null && adopted.id() > 0);
        assertEquals(1, registeredRecordsFor(orphan.getFileName().toString()));
    }

    // ============ R-P2-5：恢复来源（restore） ============

    @Test
    @DisplayName("R-P2-5 红测④：恢复拒绝被篡改为目录外绝对路径的记录")
    void restoreRejectsTamperedAbsolutePathOutside() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("99", LocalDate.of(2026, 9, 16));
        Path outsideLedger = createOutsideLedger("tampered.db");
        tamperRecordPath(backup.id(), outsideLedger.toAbsolutePath().toString());

        BusinessException rejected = assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(backup.id()));

        assertTrue(rejected.getMessage().contains("备份目录"), rejected.getMessage());
        assertEquals(2L, liveTxnCount(), "拒绝后当前账本保持 2 笔");
        assertEquals(0, liveRestoreRows(), "不得产生 RESTORE 成功审计");
    }

    @Test
    @DisplayName("R-P2-5 红测⑤：恢复拒绝包含 .. 穿越的记录路径")
    void restoreRejectsDotDotTraversalRecord() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("99", LocalDate.of(2026, 9, 16));
        createOutsideLedger("traversal.db");
        // backupDir = <temp>/prog/backup，两级 ".." 到 <temp>/outside
        String traversalPath = paths.backupDir().toAbsolutePath()
                + "\\..\\..\\outside\\traversal.db";
        tamperRecordPath(backup.id(), traversalPath);

        BusinessException rejected = assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(backup.id()));

        assertTrue(rejected.getMessage().contains("备份目录"), rejected.getMessage());
        assertEquals(2L, liveTxnCount());
        assertEquals(0, liveRestoreRows());
    }

    @Test
    @DisplayName("R-P2-5 红测⑥：目录外合法 Billing 库不得仅凭内容完整通过恢复")
    void restoreRejectsOutsideLedgerDespiteIntegrity() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("99", LocalDate.of(2026, 9, 16));
        Path outsideLedger = createOutsideLedger("consistent.db");
        tamperRecordPath(backup.id(), outsideLedger.toAbsolutePath().toString());
        RestoreService restore = new RestoreService(services.backupService(), new TestRestoreTarget());

        // 修复前：来源被复制到库位且完整性/余额校验通过（越界接受）；修复后：路径校验在任何文件替换前拒绝
        assertThrows(BusinessException.class,
                () -> restore.restore(admin(), backup.id(), RestoreService.CONFIRM_WORD));

        assertEquals(2L, liveTxnCount(), "当前账本不得被目录外来源替换");
        assertTrue(Files.exists(paths.dataDir().resolve("billing.db")));
    }

    // ============ Windows 专项（检查点 E） ============

    @Test
    @DisplayName("Windows 专项：记录路径大小写变化不得误伤（canonical 归一后仍接受）")
    void caseVariantOfBackupDirIsStillAccepted() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        String dir = paths.backupDir().toAbsolutePath().toString();
        int lastSeparator = dir.lastIndexOf(File.separatorChar);
        String variant = dir.substring(0, lastSeparator + 1)
                + dir.substring(lastSeparator + 1).toUpperCase()
                + File.separatorChar
                + Path.of(backup.filePath()).getFileName();
        tamperRecordPath(backup.id(), variant);

        // 大小写不同的同目录路径经真实路径归一后指向同一文件：不得被新校验误拒
        assertDoesNotThrow(() -> services.backupService().requireValidRecord(backup.id()),
                "大小写变体应被 canonical 归一接受：" + variant);
        assertEquals(backup.id(), services.backupService().requireValidRecord(backup.id()).id());
    }

    @Test
    @DisplayName("Windows 专项：认领经目录 junction 指向目录外的文件被拒绝（mklink /J 无需特权）")
    void adoptOrphanRejectsDirectoryJunctionEscapingBackupDir() throws Exception {
        // junction 目标目录内放一份合法 Billing 库：内容校验会通过，只有路径校验能拦住
        Path junctionTarget = Files.createDirectories(outsideDir.resolve("junction-target"));
        AppPaths targetPaths = TempDb.paths(junctionTarget.resolve("home"));
        try (Database outside = Database.open(targetPaths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            // 建库 + 首次初始化即为合法 Billing 库
        }
        Path ledger = Files.move(targetPaths.dataDir().resolve("billing.db"),
                junctionTarget.resolve("backup_2026-02-02_000000_MANUAL.db"));

        // 目录 junction 无需特权（与符号链接不同），是 Windows 上真实的逃逸向量
        Path junction = paths.backupDir().resolve("junction-out");
        Process mklink = new ProcessBuilder("cmd", "/c", "mklink", "/J",
                junction.toString(), junctionTarget.toString()).start();
        if (mklink.waitFor() != 0) {
            System.out.println("[未实测] 当前环境无法创建目录 junction——转人工实机验收");
            return;
        }

        try {
            Path throughJunction = junction.resolve(ledger.getFileName());
            BusinessException rejected = assertThrows(BusinessException.class,
                    () -> services.backupService().adoptOrphan(throughJunction, BackupType.MANUAL));
            String verifyDetail = DbSnapshot.verify(throughJunction).message();
            assertTrue(rejected.getMessage().contains("备份目录"),
                    "junction 逃逸必须被目录校验拒绝：" + rejected.getMessage()
                            + " / verify=" + verifyDetail);
            assertEquals(0, registeredRecordsFor(ledger.getFileName().toString()));
        } finally {
            Files.deleteIfExists(junction);
        }
    }

    /** 测试用恢复目标：真的关闭连接（与生产一致），重开由用户重启完成。 */
    private final class TestRestoreTarget implements RestoreService.RestoreTarget {

        @Override
        public Path databaseFile() {
            return paths.dataDir().resolve("billing.db");
        }

        @Override
        public void closeConnections() {
            database.close();
        }

        @Override
        public void reopenConnections() {
            // 与生产一致：恢复后由用户重启程序
        }
    }
}

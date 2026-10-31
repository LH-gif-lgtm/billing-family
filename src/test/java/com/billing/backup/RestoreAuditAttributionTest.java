package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R-P1-2 定向回归（特权安全审查报告 R-P1-2）：RESTORE 成功审计行必须归属实际执行者。
 *
 * <p>修复前的事实：{@code RestoreService.writeRestoreAudit} 使用无 actor 的旧签名，
 * 恢复后的库里 RESTORE 行 operator = {@code local}——最危险的特权操作没有操作者归属。
 * 修复后：恢复成功审计使用入口授权的同一个 {@code AccessContext}，operator =
 * {@code identity:<adminIdentityId>}；该行仍然写入恢复后的库（文件级恢复的固有语义）。
 */
class RestoreAuditAttributionTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long cashId;
    private long foodId;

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
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
        spend("68", LocalDate.of(2026, 9, 15));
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
            // 与生产一致：恢复后由用户重启程序
        }
    }

    private static List<String> auditOperatorsIn(Path dbFile, String actionDbValue) {
        List<String> operators = new ArrayList<>();
        try (ConnectionManager manager = ConnectionManager.open(dbFile);
             PreparedStatement ps = manager.writeConnection().prepareStatement(
                     "SELECT operator FROM audit_log WHERE action = ? ORDER BY id")) {
            ps.setString(1, actionDbValue);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    operators.add(rs.getString(1));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return operators;
    }

    private static long countTxnsIn(Path dbFile) {
        try (ConnectionManager manager = ConnectionManager.open(dbFile);
             PreparedStatement ps = manager.writeConnection().prepareStatement("SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("R-P1-2：恢复后的 RESTORE 审计行 operator = identity:<管理员>")
    void restoreAuditRowCarriesAdminIdentity() throws Exception {
        long adminIdentityId = admin().identityId();
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", "恢复点");
        spend("99", LocalDate.of(2026, 9, 16));

        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        RestoreService.RestoreResult result = restore.restore(admin(), backup.id(),
                RestoreService.CONFIRM_WORD);

        // 恢复后的业务数据回到备份时点
        assertEquals(1L, countTxnsIn(paths.dataDir().resolve("billing.db")), "恢复到备份时点的 1 笔账单");
        // RESTORE 行必须归属实际执行者
        List<String> operators = auditOperatorsIn(paths.dataDir().resolve("billing.db"), "RESTORE");
        assertEquals(1, operators.size(), "恢复后的库应恰好一条 RESTORE 行");
        assertEquals("identity:" + adminIdentityId, operators.get(0),
                "RESTORE 行 operator 必须是执行恢复的管理员（R-P1-2）");
        assertTrue(result.txnCount() == 1L);
    }

    @Test
    @DisplayName("PRE_RESTORE 快照的审计行留在被替换的旧库里，且归属管理员（既有设计不变）")
    void preRestoreAuditStaysInReplacedDatabase() throws Exception {
        long adminIdentityId = admin().identityId();
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("55", LocalDate.of(2026, 9, 15));
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        RestoreService.RestoreResult result = restore.restore(admin(), backup.id(),
                RestoreService.CONFIRM_WORD);

        Path replaced = paths.dataDir().resolve(result.replacedFileName());
        assertTrue(Files.exists(replaced), "操作前的库必须保留为 .replaced_ 文件");
        List<String> operators = auditOperatorsIn(replaced, "BACKUP_CREATE");
        assertTrue(operators.contains("identity:" + adminIdentityId),
                "PRE_RESTORE 快照的 BACKUP_CREATE 行应归属管理员："
                        + operators + "（动作共 " + operators.size() + " 行）");
        assertEquals(2L, countTxnsIn(replaced), "旧库保存恢复前的 2 笔账单");
    }

    @Test
    @DisplayName("恢复失败不产生虚假的 RESTORE 成功审计行")
    void failedRestoreLeavesNoFalseSuccessRow() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("77", LocalDate.of(2026, 9, 17));
        // 把备份文件换成垃圾内容并重新体检：恢复会在完整性检查一步失败并自动回滚
        Files.write(Path.of(backup.filePath()), "坏掉的备份".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        services.backupService().reverify(admin(),
                services.backupService().requireRecord(backup.id()).orElseThrow());
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));

        assertThrows(BusinessException.class,
                () -> restore.restore(admin(), backup.id(), RestoreService.CONFIRM_WORD));

        assertEquals(0, auditOperatorsIn(paths.dataDir().resolve("billing.db"), "RESTORE").size(),
                "恢复失败（已自动回滚）不得在原库留下 RESTORE 成功行");
        assertEquals(2L, countTxnsIn(paths.dataDir().resolve("billing.db")), "回滚后数据仍是操作前的 2 笔");
    }

    @Test
    @DisplayName("R-P1-2：回滚恢复的 RESTORE 行同样归属管理员")
    void rollbackRestoreAlsoAttributed() throws Exception {
        BackupRecord backup = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", null);
        spend("88", LocalDate.of(2026, 9, 18));
        RestoreService restore = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));
        RestoreService.RestoreResult first = restore.restore(admin(), backup.id(),
                RestoreService.CONFIRM_WORD);

        // 恢复会关闭连接：按用户真实流程"重启"后再回滚
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.securitySession().switchTo(
                services.authenticationService().authenticate(adminIdentity, "808080".toCharArray()));
        RestoreService afterRestart = new RestoreService(services.backupService(),
                new TestRestoreTarget(database, paths));

        afterRestart.rollbackToReplaced(admin(), first.replacedFileName(), RestoreService.CONFIRM_WORD);

        List<String> operators = auditOperatorsIn(paths.dataDir().resolve("billing.db"), "RESTORE");
        assertEquals(1, operators.size(), "回滚完成后，当前库应恰好一条 RESTORE 行（本次回滚的）");
        assertEquals("identity:" + adminIdentity, operators.get(0),
                "回滚恢复的 RESTORE 行 operator 必须是执行者（R-P1-2）");
        assertEquals(2L, countTxnsIn(paths.dataDir().resolve("billing.db")), "回滚后回到恢复前的 2 笔账单");
    }
}

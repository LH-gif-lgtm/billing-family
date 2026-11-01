package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.domain.BackupType;
import com.billing.domain.FamilyRole;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.DataSafetyViewModel;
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
 * R-P2-6 定向回归：成员切换会话吊销（D1）与后台任务身份绑定（D2）。
 *
 * <p>红测复现（修复前）：切换成员后（switchTo 不吊销会话），被捕获的管理员旧上下文
 * 仍能通过全部特权守卫并执行操作（S10-01 createBackup 实测放行）——身份漂移。
 *
 * <p>修复承诺：switchAndRevoke = 切换 + 按 sessionId 精确吊销发起者会话；F1（切换失败）
 * 不吊销；F2（吊销失败）先回滚到 previous，回滚失败则 fail-closed（current=null）；
 * 旧上下文在切换后被服务层确定性拒绝（零副作用）；D2 的 actor 由调用方捕获显式传入。
 */
class SessionRaceSecurityTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AppPaths paths;
    private AccessContext admin;      // A
    private AccessContext member;     // B
    private AccessContext admin2;     // C（第二管理员，供回滚验证）
    private long adminIdentity;
    private long registeredBackupId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN", "135791".toCharArray());
        admin = services.authenticationService().authenticate(adminIdentity, "135791".toCharArray());
        services.securitySession().switchTo(admin);
        member = contextForNewMember("竞测成员B", FamilyRole.MEMBER, "246824");
        admin2 = contextForNewMember("竞测管理员C", FamilyRole.ADMIN, "456456");

        services.transactionService().create(admin, com.billing.service.TransactionCommand
                .expense(com.billing.domain.Money.parse("10.00"), cashId(),
                        services.categoryService().resolveByName("买菜", com.billing.domain.CategoryType.EXPENSE)
                                .orElseThrow().id(),
                        LocalDate.now().atTime(9, 0)).withRemark("夹具").confirmedByUser());
        var fixtureRecord = services.backupService().backup(admin, BackupType.MANUAL, "GUARD", "夹具");
        registeredBackupId = fixtureRecord.id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private AccessContext contextForNewMember(String name, FamilyRole role, String pin) {
        long memberId = services.familyCollaborationService().createMember(admin, name, role);
        services.authenticationService().initializeCredential(memberId, "PIN", pin.toCharArray());
        return services.authenticationService().authenticate(memberId, pin.toCharArray());
    }

    private long cashId() {
        return services.accounts().findByName("现金").orElseThrow().id();
    }

    // ==== 工具 ====

    private List<org.junit.jupiter.api.function.Executable> privilegedProbes(AccessContext actor) {
        var ops = services.privilegedOperations();
        List<org.junit.jupiter.api.function.Executable> probes = new ArrayList<>();
        probes.add(() -> ops.createBackup(actor, "S10 探针"));
        probes.add(() -> ops.restore(actor, registeredBackupId,
                com.billing.backup.RestoreService.CONFIRM_WORD));
        probes.add(() -> ops.rollbackRestore(actor, "billing.db.replaced_20990101000000",
                com.billing.backup.RestoreService.CONFIRM_WORD));
        probes.add(() -> ops.verifyBackups(actor));
        probes.add(() -> ops.cleanupBackups(actor));
        probes.add(() -> ops.deleteBackup(actor, 999_999L, "S10 探针"));
        probes.add(() -> ops.adoptBackup(actor,
                paths.backupDir().resolve("backup_s10_probe.db"), BackupType.MANUAL));
        probes.add(() -> ops.executeImport(actor, null, null));
        probes.add(() -> ops.undoImport(actor, 999_999L, "S10 探针"));
        probes.add(() -> ops.setDailyBackupEnabled(actor, false));
        return probes;
    }

    private static final List<String> OPERATION_NAMES = List.of(
            "createBackup", "restore", "rollbackRestore", "verifyBackups", "cleanupBackups",
            "deleteBackup", "adoptBackup", "executeImport", "undoImport", "setDailyBackupEnabled");

    /** 六类副作用快照。 */
    private record Snapshot(long txns, long backupRecords, int backupFiles, long importBatches,
                            boolean dailyEnabled, long successAudits) {
    }

    private Snapshot snapshot() {
        return new Snapshot(txnCount(), backupRecordCount(), backupFileCount(),
                importBatch(), services.settings().getBoolean("backup.daily.enabled", true),
                successCount());
    }

    private long txnCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long backupRecordCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM backup_record");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long importBatch() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM import_batch");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long successCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM audit_log WHERE result = ?")) {
            ps.setString(1, "SUCCESS");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int backupFileCount() {
        try (var stream = Files.list(paths.backupDir())) {
            return (int) stream.filter(Files::isRegularFile).count();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> sessionStates(long identityId) {
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT revoked_at IS NULL FROM auth_session WHERE identity_id = ?")) {
            ps.setLong(1, identityId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(rs.getBoolean(1) ? "ACTIVE" : "REVOKED");
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return rows;
    }

    // ==== S10 十格：切换后旧上下文被全部拒绝 ====

    @Test
    @DisplayName("S10 十格：switchAndRevoke 后 A 的旧上下文对十个特权操作全部被拒绝且零副作用")
    void capturedAdminContextRejectedAfterSwitchAndRevoke() {
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);

        var probes = privilegedProbes(admin);
        Snapshot before = snapshot();
        for (int i = 0; i < probes.size(); i++) {
            var probe = probes.get(i);
            assertThrows(AccessDeniedException.class, probe,
                    "S10-" + String.format("%02d", i + 1) + " " + OPERATION_NAMES.get(i)
                            + "：切换后旧上下文必须被拒绝");
        }
        assertEquals(before, snapshot(), "S10 十格拒绝后六类副作用必须零变化");
        assertEquals(member.identityId(), services.securitySession().currentOrNull().identityId(),
                "当前身份应为 B");
    }

    // ==== D1 语义 ====

    @Test
    @DisplayName("D1：切换后发起者会话精确吊销、目标有效、同身份其他会话不受影响")
    void switchRevokesOnlyInitiatorSession() {
        AccessContext adminExtra = services.authenticationService()
                .authenticate(adminIdentity, "135791".toCharArray()); // A 的第二个独立会话
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);

        assertEquals("REVOKED", sessionStates(adminIdentity).stream()
                        .filter("REVOKED"::equals).findFirst().orElse(null),
                "A 的发起者会话必须被吊销");
        assertTrue(sessionStates(adminIdentity).contains("ACTIVE"),
                "A 的另一个独立会话不得被误吊销：" + sessionStates(adminIdentity));
        assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(member),
                "B 的新会话必须有效");
        assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(adminExtra),
                "A 的其他会话仍有效（多会话语义）");
        assertEquals(member.identityId(), services.securitySession().currentOrNull().identityId());
    }

    @Test
    @DisplayName("F1：switchTo(next) 失败时发起者会话不被吊销、current 不变")
    void failedSwitchKeepsInitiatorSession() {
        long ghostIdentity = services.familyCollaborationService()
                .createMember(admin, "未初始化凭据成员", FamilyRole.MEMBER);
        // 未认证的伪造上下文（会话不存在）→ switchTo 在会话校验处失败
        AccessContext ghost = new AccessContext("no-such-session", ghostIdentity,
                admin.householdId(), 999_999L, FamilyRole.MEMBER, admin.authenticatedAt(),
                admin.lastVerifiedAt());

        assertThrows(AccessDeniedException.class,
                () -> services.securitySession().switchAndRevoke(
                        services.authenticationService()::logout, ghost));

        assertEquals(admin.identityId(), services.securitySession().currentOrNull().identityId(),
                "切换失败后 current 必须保持 A");
        assertTrue(sessionStates(adminIdentity).contains("ACTIVE"), "F1 不得吊销 A 的会话");
        assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(admin));
    }

    @Test
    @DisplayName("F2 阶梯：吊销失败 → 回滚到 previous（A 恢复为当前身份，A 会话仍有效）")
    void revokeFailureRollsBackToPrevious() {
        assertThrows(DbException.class, () -> services.securitySession().switchAndRevoke(
                ctx -> {
                    throw new DbException("注入：吊销失败");
                }, member));

        assertEquals(admin.identityId(), services.securitySession().currentOrNull().identityId(),
                "吊销失败后必须回滚到 previous（A）");
        assertTrue(sessionStates(adminIdentity).contains("ACTIVE"),
                "A 的会话未被吊销（吊销本身失败）");
        assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(admin),
                "回滚后的 A 上下文仍有效（UI 与 DB 一致）");
        // 本可执行——但回滚后的 A 即当前身份，语义一致
        assertDoesNotThrow(() -> services.privilegedOperations().createBackup(admin, "回滚后操作"));
    }

    @Test
    @DisplayName("F2 终态：吊销失败 + 回滚失败 → fail-closed（current=null，需重新登录）")
    void revokeAndRollbackFailureFailsClosed() {
        // 先吊销 A 的会话，使回滚 switchTo(previous) 无法通过校验
        services.authenticationService().logout(admin);

        assertThrows(DbException.class, () -> services.securitySession().switchAndRevoke(
                ctx -> {
                    throw new DbException("注入：吊销失败");
                }, member));

        assertNull(services.securitySession().currentOrNull(),
                "回滚失败必须 fail-closed：无当前身份");
        assertThrows(AccessDeniedException.class,
                () -> services.securitySession().requireCurrent(),
                "fail-closed 后任何 requireCurrent 必须拒绝");
    }

    @Test
    @DisplayName("D1 一致性：吊销成功后 reverify 旧上下文必须重新输入凭据（无法无验证恢复权限）")
    void revokedContextCannotReverifySilently() {
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);
        assertThrows(AccessDeniedException.class,
                () -> services.authenticationService().requireActiveSession(admin),
                "被吊销的旧上下文不得通过会话校验");
    }

    // ==== D2：显式 actor 绑定 ====

    @Test
    @DisplayName("D2：VM 显式 actor —— 切换后捕获的 A 上下文写开关被拒绝（不得以 B 执行）")
    void vmUsesCapturedActorNotCurrentSession() {
        DataSafetyViewModel vm = new DataSafetyViewModel(
                services.backupService(), services.restoreService(), services.accountService(),
                services.settings(), paths.dataDir(), paths.backupDir(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);

        // 模拟"排队任务携带切换前捕获的 A actor，在切换后出队执行"
        Snapshot before = snapshot();
        assertThrows(AccessDeniedException.class,
                () -> vm.setDailyBackupEnabled(admin, false),
                "D2：以捕获的已吊销 A actor 执行必须被拒绝");
        assertEquals(before, snapshot(), "拒绝后六类副作用必须零变化");
    }

    @Test
    @DisplayName("D2：VM 合法写入归属显式传入的 actor（identity:<A>）")
    void vmAttributesExplicitActor() {
        DataSafetyViewModel vm = new DataSafetyViewModel(
                services.backupService(), services.restoreService(), services.accountService(),
                services.settings(), paths.dataDir(), paths.backupDir(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());

        vm.setDailyBackupEnabled(admin, false);

        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT operator FROM audit_log WHERE action = ? AND after_json LIKE ? ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, "SETTING_UPDATE");
            ps.setString(2, "%backup.daily.enabled%");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next() && ("identity:" + adminIdentity).equals(rs.getString(1)),
                        "D2：SETTING_UPDATE 必须归属显式传入的 A");
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("F-1：导入撤销以切换前的已吊销 A actor 执行被拒绝且零副作用")
    void importUndoWithCapturedRevokedActorRejected() {
        var importVm = new com.billing.ui.viewmodel.ImportExportViewModel(
                services.importService(), services.exportService(), services.accountService(),
                services.categoryService(), services.authorizedExportService(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());
        services.securitySession().switchAndRevoke(services.authenticationService()::logout, member);

        Snapshot before = snapshot();
        assertThrows(AccessDeniedException.class,
                () -> importVm.undo(admin, 999_999L, "F-1 探针"),
                "F-1：已吊销的捕获 actor 不得执行导入撤销");
        assertEquals(before, snapshot(), "F-1 拒绝后六类副作用必须零变化");
    }

    @Test
    @DisplayName("F-1：成员 B 的 actor 经导入撤销被拒绝（服务层 authorize 不被绕过）")
    void importUndoWithMemberActorRejected() {
        var importVm = new com.billing.ui.viewmodel.ImportExportViewModel(
                services.importService(), services.exportService(), services.accountService(),
                services.categoryService(), services.authorizedExportService(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());
        assertThrows(AccessDeniedException.class,
                () -> importVm.undo(member, 999_999L, "F-1 探针"));
    }

    @Test
    @DisplayName("D2：成员 B 的 actor 经 VM 写入被拒绝（服务层 authorize 不被绕过）")
    void vmRejectsMemberActor() {
        DataSafetyViewModel vm = new DataSafetyViewModel(
                services.backupService(), services.restoreService(), services.accountService(),
                services.settings(), paths.dataDir(), paths.backupDir(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());
        assertThrows(AccessDeniedException.class,
                () -> vm.setDailyBackupEnabled(member, false));
    }
}

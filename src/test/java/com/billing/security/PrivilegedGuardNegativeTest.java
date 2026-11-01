package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.BackupType;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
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
 * R-P2-8 特权守卫负例矩阵（PRIV-GUARD-NEGATIVE-01 实施轮）。
 *
 * <p>覆盖：十个高风险操作 × S2–S9 八种未授权状态 = 80 格负例断言，每格附带六类副作用
 * 快照比对（账单 / 备份登记 / 备份文件清单 / 导入批次 / 每日开关值 / SUCCESS 审计计数）。
 * 设计依据：{@code authorize()} 是每个特权方法的第一条语句——负例探针只需合法形参，
 * 拒绝发生在任何业务与文件操作之前。
 *
 * <p>状态构造：S2 = 登录时快照的二次验证超过 5 分钟；S5 = null 上下文；S6 = 会话行
 * {@code expires_at} 篡改为创建时刻（参数绑定 SQL，合成库）；S7 = {@code logout} 吊销；
 * S8 = 成员停用（停用吊销会话）；S9 = 管理员降级（R-P1-1 修复后降级吊销会话）。
 * S10（切换后旧上下文）移交 R-P2-6，不在本矩阵。auditLogs（管理员只读）单独核查。
 */
class PrivilegedGuardNegativeTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AppPaths paths;
    private AccessContext admin;              // A：管理员
    private AccessContext member;             // B：普通成员（S3）
    private AccessContext guest;              // D：访客（S4）
    private AccessContext deactivatedMember;  // M：停用成员的旧上下文（S8）
    private AccessContext demotedAdmin;       // C：被降级管理员的旧上下文（S9）
    private long adminIdentity;
    private long registeredBackupId;

    /** 六类副作用快照（equals 比对）。 */
    private record SideEffects(long txns, long backupRecords, long backupFiles, long importBatches,
                               boolean dailyEnabled, long successAudits) {
    }

    @BeforeEach
    void setUp() throws Exception {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN", "135791".toCharArray());
        admin = services.authenticationService().authenticate(adminIdentity, "135791".toCharArray());
        services.securitySession().switchTo(admin);
        member = contextForNewMember("负例成员B", FamilyRole.MEMBER, "246824");
        guest = contextForNewMember("负例访客D", FamilyRole.GUEST, "369369");

        // S9 夹具：第二管理员 C 建立真实会话后由 A 降级（R-P1-1：降级吊销其全部会话）
        long secondAdmin = services.familyCollaborationService()
                .createMember(admin, "负例第二管理员C", FamilyRole.ADMIN);
        services.authenticationService().initializeCredential(secondAdmin, "PIN", "456456".toCharArray());
        demotedAdmin = services.authenticationService().authenticate(secondAdmin, "456456".toCharArray());
        services.securitySession().switchTo(admin);
        services.familyCollaborationService().changeRole(admin, secondAdmin, FamilyRole.MEMBER);

        // S8 夹具：成员 M 建立真实会话后由 A 停用（停用吊销其全部会话）
        long deactivatedId = services.familyCollaborationService()
                .createMember(admin, "负例停用成员M", FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(deactivatedId, "PIN", "789789".toCharArray());
        deactivatedMember = services.authenticationService()
                .authenticate(deactivatedId, "789789".toCharArray());
        services.securitySession().switchTo(admin);
        services.familyCollaborationService().deactivate(admin, deactivatedId);

        // 恢复操作需要一份合法登记备份（在备份目录内，通过 R-P2-5 校验）
        services.securitySession().switchTo(admin);
        services.transactionService().create(admin, com.billing.service.TransactionCommand
                .expense(com.billing.domain.Money.parse("10.00"), cashId(),
                        services.categoryService().resolveByName("买菜", com.billing.domain.CategoryType.EXPENSE)
                                .orElseThrow().id(),
                        LocalDate.now().atTime(9, 0)).withRemark("夹具").confirmedByUser());
        var fixtureRecord = services.backupService().backup(admin(), BackupType.MANUAL, "GUARD", "守卫夹具");
        registeredBackupId = fixtureRecord.id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ==== 夹具辅助 ====

    private AccessContext admin() {
        return services.securitySession().requireCurrent();
    }

    private AccessContext contextForNewMember(String name, FamilyRole role, String pin) {
        long memberId = services.familyCollaborationService().createMember(admin(), name, role);
        services.authenticationService().initializeCredential(memberId, "PIN", pin.toCharArray());
        return services.authenticationService().authenticate(memberId, pin.toCharArray());
    }

    private long cashId() {
        return services.accounts().findByName("现金").orElseThrow().id();
    }

    // ==== 状态构造与预期 ====

    private enum State {
        S2, S3, S4, S5, S6, S7, S8, S9
    }

    private void prepare(State state) {
        switch (state) {
            case S2 -> services.securitySession().switchTo(staleContext());
            case S3 -> services.securitySession().switchTo(member);
            case S4 -> services.securitySession().switchTo(guest);
            case S5 -> {
                /* null 上下文：无需切换 */
            }
            case S6 -> expireAdminSessionRow();
            case S7 -> services.authenticationService().logout(admin);
            // S8/S9 的上下文已失效（停用/降级吊销），不能经过 switchTo 的会话校验——
            // 探针直接把它们作为参数传入特权入口，这正是要验证的拒绝路径
            case S8, S9 -> {
            }
        }
    }

    private AccessContext contextFor(State state) {
        return switch (state) {
            case S2 -> staleContext();
            case S3 -> member;
            case S4 -> guest;
            case S5 -> null;
            case S6 -> admin;
            case S7 -> admin;
            case S8 -> deactivatedMember;
            case S9 -> demotedAdmin;
        };
    }

    private Class<? extends Exception> expectedFor(State state) {
        return state == State.S2 ? com.billing.infra.BusinessException.class
                : AccessDeniedException.class;
    }

    private AccessContext staleContext() {
        return new AccessContext(admin.sessionId(), admin.identityId(), admin.householdId(),
                admin.memberId(), admin.role(), admin.authenticatedAt(),
                admin.lastVerifiedAt().minusMinutes(6));
    }

    private void expireAdminSessionRow() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "UPDATE auth_session SET expires_at = created_at WHERE identity_id = ?")) {
            ps.setLong(1, adminIdentity);
            assertTrue(ps.executeUpdate() >= 1, "会话行篡改夹具必须命中");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ==== 副作用快照（SQL 常量内联 + 参数绑定） ====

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

    private long importBatchCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM import_batch");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private long successAuditCount() {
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

    private SideEffects snapshot() {
        return new SideEffects(txnCount(), backupRecordCount(), backupFileCount(),
                importBatchCount(), services.settings().getBoolean("backup.daily.enabled", true),
                successAuditCount());
    }

    /** 负例统一断言：拒绝 + 六类副作用零变化。 */
    private void assertGuardRejects(String opName, State state, Runnable probe) {
        prepare(state);
        SideEffects before = snapshot();
        if (state == State.S2) {
            assertThrows(BusinessException.class, probe::run,
                    opName + " / " + state + "：未完成二次验证的管理员必须被拒绝");
        } else {
            assertThrows(AccessDeniedException.class, probe::run,
                    opName + " / " + state + "：未授权上下文必须被拒绝");
        }
        assertEquals(before, snapshot(), opName + " / " + state + "：拒绝后六类副作用必须零变化");
    }

    // ==== 十个操作的探针表（守卫先行，形参可为占位值） ====

    private Runnable probeFor(String op, AccessContext actor) {
        var ops = services.privilegedOperations();
        return switch (op) {
            case "createBackup" -> () -> ops.createBackup(actor, "负例探针");
            case "restore" -> () -> ops.restore(actor, registeredBackupId,
                    com.billing.backup.RestoreService.CONFIRM_WORD);
            case "rollbackRestore" -> () -> ops.rollbackRestore(actor,
                    "billing.db.replaced_20990101000000",
                    com.billing.backup.RestoreService.CONFIRM_WORD);
            case "verifyBackups" -> () -> ops.verifyBackups(actor);
            case "cleanupBackups" -> () -> ops.cleanupBackups(actor);
            case "deleteBackup" -> () -> ops.deleteBackup(actor, 999_999L, "负例探针");
            case "adoptBackup" -> () -> ops.adoptBackup(actor,
                    paths.backupDir().resolve("backup_probe.db"), BackupType.MANUAL);
            case "executeImport" -> () -> ops.executeImport(actor, null, null);
            case "undoImport" -> () -> ops.undoImport(actor, 999_999L, "负例探针");
            case "setDailyBackupEnabled" -> () -> ops.setDailyBackupEnabled(actor, false);
            default -> throw new IllegalArgumentException(op);
        };
    }

    private static final List<String> OPERATIONS = List.of(
            "createBackup", "restore", "rollbackRestore", "verifyBackups", "cleanupBackups",
            "deleteBackup", "adoptBackup", "executeImport", "undoImport", "setDailyBackupEnabled");

    private static final List<State> NEGATIVE_STATES = List.of(
            State.S2, State.S3, State.S4, State.S5, State.S6, State.S7, State.S8, State.S9);

    // ==== 十个操作 × 8 状态（80 格） ====

    @Test
    @DisplayName("守卫矩阵：createBackup × S2–S9 全部拒绝且零副作用")
    void createBackupGuardMatrix() {
        runMatrix("createBackup");
    }

    @Test
    @DisplayName("守卫矩阵：restore × S2–S9 全部拒绝且零副作用")
    void restoreGuardMatrix() {
        runMatrix("restore");
    }

    @Test
    @DisplayName("守卫矩阵：rollbackRestore × S2–S9 全部拒绝且零副作用")
    void rollbackRestoreGuardMatrix() {
        runMatrix("rollbackRestore");
    }

    @Test
    @DisplayName("守卫矩阵：verifyBackups × S2–S9 全部拒绝且零副作用")
    void verifyBackupsGuardMatrix() {
        runMatrix("verifyBackups");
    }

    @Test
    @DisplayName("守卫矩阵：cleanupBackups × S2–S9 全部拒绝且零副作用")
    void cleanupBackupsGuardMatrix() {
        runMatrix("cleanupBackups");
    }

    @Test
    @DisplayName("守卫矩阵：deleteBackup × S2–S9 全部拒绝且零副作用")
    void deleteBackupGuardMatrix() {
        runMatrix("deleteBackup");
    }

    @Test
    @DisplayName("守卫矩阵：adoptBackup × S2–S9 全部拒绝且零副作用")
    void adoptBackupGuardMatrix() {
        runMatrix("adoptBackup");
    }

    @Test
    @DisplayName("守卫矩阵：executeImport × S2–S9 全部拒绝且零副作用")
    void executeImportGuardMatrix() {
        runMatrix("executeImport");
    }

    @Test
    @DisplayName("守卫矩阵：undoImport × S2–S9 全部拒绝且零副作用")
    void undoImportGuardMatrix() {
        runMatrix("undoImport");
    }

    @Test
    @DisplayName("守卫矩阵：setDailyBackupEnabled × S2–S9 全部拒绝且零副作用")
    void setDailyBackupEnabledGuardMatrix() {
        runMatrix("setDailyBackupEnabled");
    }

    private void runMatrix(String op) {
        for (State state : NEGATIVE_STATES) {
            // 每个状态独立准备；S5 无上下文；S6/S7/S8/S9 的上下文失效态在 prepare 内建立
            assertGuardRejects(op, state, probeFor(op, contextFor(state)));
        }
        // 矩阵执行完毕：管理员重新登录后必须仍可正常操作（负例不得破坏后续可用性）
        services.securitySession().switchTo(
                services.authenticationService().authenticate(adminIdentity, "135791".toCharArray()));
        assertDoesNotThrow(() -> services.privilegedOperations().createBackup(admin(), "矩阵后冒烟"),
                op + "：负例矩阵不得破坏管理员后续正常操作");
    }

    // ==== 正向冒烟 + auditLogs 独立核查 ====

    @Test
    @DisplayName("正向冒烟：管理员 createBackup 正常（夹具有效性对照）")
    void adminCreateBackupStillWorks() {
        var handle = services.backupService().backup(admin(), BackupType.MANUAL, "TEST", "正向冒烟");
        assertTrue(handle.id() > 0);
    }

    @Test
    @DisplayName("auditLogs 独立核查：管理员可读，B/D/无会话/过期/吊销拒绝（无二次验证要求，设计口径）")
    void auditLogsGuardMatrix() {
        var ops = services.privilegedOperations();
        assertDoesNotThrow(() -> ops.auditLogs(admin(), 1, 20), "管理员只读读取必须可用");
        for (State state : List.of(State.S3, State.S4, State.S5, State.S6, State.S7)) {
            prepare(state);
            AccessContext actor = contextFor(state);
            assertThrows(AccessDeniedException.class, () -> ops.auditLogs(actor, 1, 20),
                    "auditLogs / " + state + "：非管理员或无效会话必须被拒绝");
        }
    }
}

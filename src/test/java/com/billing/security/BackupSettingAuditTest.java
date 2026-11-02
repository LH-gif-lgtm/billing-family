package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.ui.viewmodel.DataSafetyViewModel;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * AUDIT-BACKUP-SETTING-P2 定向回归：每日备份开关的审计归属与服务层守卫。
 *
 * <p>修复前的事实（红测复现）：① 特权入口写开关的 SETTING_UPDATE 行 operator = local
 * （actor 在 SettingService 边界丢失，R-P2-4）；② 数据安全页 VM 直接调
 * {@code settings.setBoolean}，完全绕过 {@code authorize()}——B/D 甚至吊销会话都能改写
 * （发现 B）。
 *
 * <p>修复承诺：特权入口与 VM 家庭分支的开关写入 operator = {@code identity:<adminId>}；
 * VM 路径经 {@code authorize()} 强制 admin + 二次验证；旧签名（外观键/保留份数/错误编号）
 * 保持 local；启动自动备份系统路径保持 local；历史审计行不动。
 */
class BackupSettingAuditTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AccessContext admin;   // A
    private AccessContext member;  // B
    private AccessContext guest;   // D
    private long adminIdentity;
    private DataSafetyViewModel dataSafetyVm;

    @BeforeEach
    void setUp() {
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN", "135791".toCharArray());
        admin = services.authenticationService().authenticate(adminIdentity, "135791".toCharArray());
        services.securitySession().switchTo(admin);
        long memberId = services.familyCollaborationService().createMember(admin, "审计成员B", FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(memberId, "PIN", "246824".toCharArray());
        member = services.authenticationService().authenticate(memberId, "246824".toCharArray());
        long guestId = services.familyCollaborationService().createMember(admin, "审计访客D", FamilyRole.GUEST);
        services.authenticationService().initializeCredential(guestId, "PIN", "369369".toCharArray());
        guest = services.authenticationService().authenticate(guestId, "369369".toCharArray());
        services.securitySession().switchTo(admin);

        dataSafetyVm = new DataSafetyViewModel(
                services.backupService(), services.restoreService(), services.accountService(),
                services.settings(), paths.dataDir(), paths.backupDir(),
                services.privilegedOperations(), services.familyFinanceService(),
                services.securitySession());
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    /** 最近一条"每日备份开关"SETTING_UPDATE 行的 operator（无行时为空串）。 */
    private String lastToggleOperator() {
        List<String> operators = new ArrayList<>();
        String likePattern = "%backup.daily.enabled%";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT operator FROM audit_log WHERE action = ? AND after_json LIKE ? ORDER BY id")) {
            ps.setString(1, "SETTING_UPDATE");
            ps.setString(2, likePattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    operators.add(rs.getString(1));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return operators.isEmpty() ? "" : operators.get(operators.size() - 1);
    }

    private int toggleRowCount() {
        String likePattern = "%backup.daily.enabled%";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM audit_log WHERE action = ? AND after_json LIKE ?")) {
            ps.setString(1, "SETTING_UPDATE");
            ps.setString(2, likePattern);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean dailyEnabled() {
        return services.settings().getBoolean("backup.daily.enabled", true);
    }

    private String lastOperatorOfAction(String actionDbValue, String likePattern) {
        List<String> operators = new ArrayList<>();
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT operator FROM audit_log WHERE action = ? AND after_json LIKE ? ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, actionDbValue);
            ps.setString(2, likePattern);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    operators.add(rs.getString(1));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return operators.isEmpty() ? "" : operators.get(0);
    }

    // ============ B1：审计归属（修复前 operator = local） ============

    @Test
    @DisplayName("恢复成功后不能在已关闭数据库上 reload（否则用户看到假失败）")
    void restoreReturnsWithoutReloadingClosedDatabase() {
        BackupRecord record = services.backupService().backup(admin, BackupType.MANUAL,
                "TEST", "恢复后 reload 回归");
        var result = dataSafetyVm.restore(admin, record.id(), "恢复");
        assertEquals(record.txnCount(), result.txnCount(),
                "恢复成功应返回结果，而不是抛出“数据库连接已关闭”");
    }

    @Test
    @DisplayName("B1-①：A 经特权服务开启每日备份，operator = identity:<A>")
    void privilegedEnableByAdminIsAttributed() {
        services.privilegedOperations().setDailyBackupEnabled(admin, true);
        assertTrue(dailyEnabled());
        assertEquals("identity:" + adminIdentity, lastToggleOperator(),
                "开启开关的审计行必须归属管理员（R-P2-4）");
    }

    @Test
    @DisplayName("B1-②：A 经特权服务关闭每日备份，operator = identity:<A>")
    void privilegedDisableByAdminIsAttributed() {
        services.privilegedOperations().setDailyBackupEnabled(admin, false);
        assertTrue(!dailyEnabled());
        assertEquals("identity:" + adminIdentity, lastToggleOperator(),
                "关闭开关的审计行必须归属管理员（R-P2-4）");
    }

    @Test
    @DisplayName("B1-③：A 经数据安全页 VM 写入，operator = identity:<A>")
    void dataSafetyVmToggleByAdminIsAttributed() {
        services.securitySession().switchTo(admin);
        dataSafetyVm.setDailyBackupEnabled(admin, true);
        assertEquals("identity:" + adminIdentity, lastToggleOperator(),
                "数据安全页开关（家庭模式）必须归属当前管理员");
    }

    // ============ B2：数据安全页守卫（修复前完全绕过） ============

    @Test
    @DisplayName("B2-④：普通成员 B 经 VM 修改被拒绝，设置值不变、无成功审计")
    void memberViaDataSafetyVmRejected() {
        services.securitySession().switchTo(member);
        assertThrows(AccessDeniedException.class, () -> dataSafetyVm.setDailyBackupEnabled(member, false),
                "成员 B 不得修改每日备份开关（发现 B）");
        assertTrue(dailyEnabled(), "设置值必须保持不变");
        assertEquals("", lastToggleOperator(), "被拒绝的操作不得留下成功审计行");
    }

    @Test
    @DisplayName("B2-⑤：访客 D 经 VM 修改被拒绝")
    void guestViaDataSafetyVmRejected() {
        services.securitySession().switchTo(guest);
        assertThrows(AccessDeniedException.class, () -> dataSafetyVm.setDailyBackupEnabled(guest, false),
                "访客 D 不得修改每日备份开关（发现 B）");
        assertTrue(dailyEnabled());
        assertEquals("", lastToggleOperator());
    }

    @Test
    @DisplayName("B2-⑥：二次验证过期（>5 分钟）的管理员经 VM 修改被拒绝")
    void staleVerificationAdminViaDataSafetyVmRejected() {
        AccessContext stale = new AccessContext(admin.sessionId(), admin.identityId(),
                admin.householdId(), admin.memberId(), admin.role(), admin.authenticatedAt(),
                admin.lastVerifiedAt().minusMinutes(6));
        services.securitySession().switchTo(stale);
        assertThrows(BusinessException.class, () -> dataSafetyVm.setDailyBackupEnabled(stale, false),
                "二次验证过期的管理员必须先完成再验证（authorize 语义）");
        assertTrue(dailyEnabled());
        assertEquals("", lastToggleOperator());
    }

    @Test
    @DisplayName("B2-⑦：会话被吊销后经 VM 修改被拒绝")
    void revokedSessionViaDataSafetyVmRejected() {
        services.authenticationService().logout(admin);
        assertThrows(AccessDeniedException.class, () -> dataSafetyVm.setDailyBackupEnabled(admin, true),
                "吊销会话不得经数据安全页写入设置");
        assertTrue(dailyEnabled());
        assertEquals("", lastToggleOperator());
    }

    // ============ 兼容绿测（修复前后都必须通过） ============

    @Test
    @DisplayName("兼容：外观键旧签名保持 local 归属")
    void appearanceSettingStaysLocal() {
        services.settings().set("ui.theme", "dark", "STRING", null);
        assertEquals("local", lastOperatorOfAction("SETTING_UPDATE", "%ui.theme%"),
                "旧签名外观键写入保持 local（兼容不回归）");
    }

    @Test
    @DisplayName("兼容：备份保留份数 setInt 旧签名保持 local 归属")
    void keepCountSettingStaysLocal() {
        services.settings().setInt("backup.keep.auto", 5);
        assertEquals("local", lastOperatorOfAction("SETTING_UPDATE", "%backup.keep.auto%"),
                "旧签名保留份数写入保持 local（兼容不回归）");
    }

    @Test
    @DisplayName("兼容：错误编号高水位写入不产生 SETTING_UPDATE 审计行")
    void errorCodeSequenceWritesNoSettingAudit() {
        int before = toggleRowCount();
        services.settings().saveSequence(2026, 7);
        assertEquals(before, toggleRowCount(), "错误编号高水位不产生开关审计行");
    }

    @Test
    @DisplayName("兼容：无变化写入保持现有审计语义（无条件写行）")
    void noChangeWriteStillAudited() {
        services.privilegedOperations().setDailyBackupEnabled(admin, true);
        services.privilegedOperations().setDailyBackupEnabled(admin, true);
        assertEquals(2, toggleRowCount(), "无变化写入保持现状：仍然写审计行（before=after 可见）");
    }

    @Test
    @DisplayName("兼容：启动自动备份系统路径保持 local 归属（双路径不回归）")
    void startupBackupPathStaysLocal() throws Exception {
        services.privilegedOperations().setDailyBackupEnabled(admin, true);
        var record = services.backupService().runStartupBackupIfNeeded(LocalDateTime.now());
        assertTrue(record.isPresent(), "开关开启后启动检查应生成自动备份");
        // 新鲜合成账本中该启动备份是唯一 BACKUP_CREATE 行，无需 payload 过滤
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT operator FROM audit_log WHERE action = ? ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, "BACKUP_CREATE");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next() && "local".equals(rs.getString(1)),
                        "启动自动备份（系统路径）保持 local（双路径不回归）");
            }
        }
    }
}

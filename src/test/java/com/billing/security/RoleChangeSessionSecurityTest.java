package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R-P1-1 定向回归（特权安全审查报告 R-P1-1）：管理员被降级后，其已登录会话必须立即失效。
 *
 * <p>修复前的事实：{@code AccessContext.role()} 是登录/再验证时的快照，而
 * {@code AuthenticationService.changeRole} 只改角色不吊销会话——被降级管理员的旧上下文
 * 仍能通过 {@code requireAdmin}，在剩余会话时效内执行全部特权操作。
 *
 * <p>修复承诺：角色变更与目标身份全部会话吊销在<b>同一事务</b>内；重登录/再验证只能取得
 * 新角色；失败的角色变更不吊销任何会话；其他家庭成员的会话不受影响；末位管理员保护不回归。
 */
class RoleChangeSessionSecurityTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AccessContext admin;        // A：管理员
    private AccessContext secondAdmin;  // C：第二管理员
    private AccessContext member;       // B：普通成员
    private long secondAdminIdentity;
    private final char[] secondAdminPin = "246824".toCharArray();
    private long memberIdentity;

    @BeforeEach
    void setUp() {
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "135791".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "135791".toCharArray());
        services.securitySession().switchTo(admin);

        secondAdminIdentity = services.familyCollaborationService()
                .createMember(admin, "审计第二管理员C", FamilyRole.ADMIN);
        services.authenticationService()
                .initializeCredential(secondAdminIdentity, "PIN", secondAdminPin);
        secondAdmin = services.authenticationService()
                .authenticate(secondAdminIdentity, secondAdminPin);

        memberIdentity = services.familyCollaborationService()
                .createMember(admin, "审计成员B", FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(memberIdentity, "PIN", "369369".toCharArray());
        member = services.authenticationService().authenticate(memberIdentity, "369369".toCharArray());

        services.securitySession().switchTo(admin);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private List<String> sessionRows(long identityId) {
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

    @Test
    @DisplayName("降级前：第二管理员的特权操作有效")
    void secondAdminPrivilegeWorksBeforeDemotion() {
        assertDoesNotThrow(() -> services.privilegedOperations().createBackup(secondAdmin, "降级前"));
    }

    @Test
    @DisplayName("降级后：旧会话立即失效（requireActiveSession 拒绝）")
    void oldSessionFailsRequireActiveSessionAfterDemotion() {
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        List<String> rows = sessionRows(secondAdminIdentity);
        assertTrue(rows.stream().noneMatch("ACTIVE"::equals),
                "降级后 auth_session 不应残留有效会话：" + rows);
        assertThrows(AccessDeniedException.class,
                () -> services.authenticationService().requireActiveSession(secondAdmin),
                "被降级管理员的旧上下文不得通过会话校验");
    }

    @Test
    @DisplayName("降级后：旧会话不能执行高风险特权操作")
    void oldSessionCannotExecutePrivilegedOpsAfterDemotion() {
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        assertThrows(AccessDeniedException.class,
                () -> services.privilegedOperations().createBackup(secondAdmin, "降级后不应创建"),
                "被降级管理员的旧上下文不得通过特权入口");
        assertThrows(AccessDeniedException.class,
                () -> services.privilegedOperations().setDailyBackupEnabled(secondAdmin, false));
    }

    @Test
    @DisplayName("重新登录后：只能取得新角色（成员），特权入口按非管理员拒绝")
    void reloginGetsNewRoleOnly() {
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        AccessContext fresh = services.authenticationService()
                .authenticate(secondAdminIdentity, secondAdminPin);
        assertEquals(FamilyRole.MEMBER, fresh.role(), "重登录必须取得降级后的新角色");
        assertThrows(AccessDeniedException.class,
                () -> services.privilegedOperations().createBackup(fresh, "非管理员"));
    }

    @Test
    @DisplayName("重新验证不能恢复旧管理员权限（再验证读取的是当前角色）")
    void reverifyCannotRestoreAdminPrivilege() {
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        AccessContext reverified = services.authenticationService()
                .reverify(secondAdmin, secondAdminPin);
        assertEquals(FamilyRole.MEMBER, reverified.role(), "再验证后的角色必须是当前角色");
        assertThrows(AccessDeniedException.class, () -> services.authenticationService().requireAdmin(reverified));
    }

    @Test
    @DisplayName("目标身份的多个会话在降级后全部失效")
    void everySessionOfDemotedAdminIsRevoked() {
        AccessContext secondSession = services.authenticationService()
                .authenticate(secondAdminIdentity, secondAdminPin);
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        assertThrows(AccessDeniedException.class,
                () -> services.authenticationService().requireActiveSession(secondAdmin));
        assertThrows(AccessDeniedException.class,
                () -> services.authenticationService().requireActiveSession(secondSession));
        assertTrue(sessionRows(secondAdminIdentity).stream().noneMatch("ACTIVE"::equals),
                "全部会话都应被吊销：" + sessionRows(secondAdminIdentity));
    }

    @Test
    @DisplayName("失败的角色变更（末位管理员）不吊销任何会话")
    void failedRoleChangeDoesNotRevokeSessions() {
        // 让 A 尝试把自己降级：A 是仅剩的管理员 → 末位保护拒绝，事务回滚，会话必须原样保留
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        com.billing.infra.BusinessException rejected = assertThrows(
                com.billing.infra.BusinessException.class,
                () -> services.familyCollaborationService().changeRole(admin, admin.identityId(),
                        FamilyRole.MEMBER));
        assertTrue(rejected.getMessage().contains("至少需要保留一位"), rejected.getMessage());
        assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(admin),
                "失败的角色变更不得吊销发起者会话");
        assertDoesNotThrow(() -> services.privilegedOperations().createBackup(admin, "失败变更后仍可用"));
    }

    @Test
    @DisplayName("末位管理员保护不回归（FamilySecurityTest 同款规则在新路径下成立）")
    void lastAdminProtectionStillWorks() {
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        assertEquals(1, countActiveAdmins(), "此时只剩 A 一位管理员");
        assertThrows(com.billing.infra.BusinessException.class,
                () -> services.authenticationService().changeRole(admin, admin.identityId(),
                        FamilyRole.MEMBER));
        assertEquals("ADMIN", identityRole(admin.identityId()), "末位管理员角色不得被降级");
    }

    private String identityRole(long identityId) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT role FROM user_identity WHERE id = ?")) {
            ps.setLong(1, identityId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("其他家庭成员的会话不受降级影响（不错误吊销）")
    void otherMembersSessionsAreNotAffected() {
        services.familyCollaborationService().changeRole(admin, secondAdminIdentity, FamilyRole.MEMBER);
        assertDoesNotThrow(() -> services.authenticationService().requireActiveSession(member),
                "成员 B 的会话与 C 的降级无关，不得被波及");
    }

    private int countActiveAdmins() {
        List<String> roles = new ArrayList<>();
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT role FROM user_identity WHERE status = 'ACTIVE'")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    roles.add(rs.getString(1));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        assertEquals(3, roles.size(), "夹具应有三个身份");
        return (int) roles.stream().filter("ADMIN"::equals).count();
    }
}

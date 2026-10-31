package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.support.TempDb;
import com.billing.service.TransactionCommand;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * AUDIT-OPERATOR-P1 回归：审计行必须归属到通过守卫校验的操作身份。
 *
 * <p>operator 口径：成员操作 = {@code identity:<identityId>}（id 来自通过守卫校验的
 * AccessContext，随调用链显式传入，不从线程/当前会话推断）；无成员身份的系统操作
 * （启动自动备份等）= {@code local}。历史 local 行保持原样。
 */
class AuditIdentityTest {

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private AccessContext admin;
    private AccessContext member;

    @BeforeEach
    void setUp() {
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "135791".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "135791".toCharArray());
        services.securitySession().switchTo(admin);
        long memberId = services.memberService().create("审计测试成员", null);
        long identityId = services.authenticationService().registerIdentity(
                services.securitySession().currentOrNull(), memberId, FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identityId, "PIN", "246824".toCharArray());
        member = services.authenticationService().authenticate(identityId, "246824".toCharArray());
        services.securitySession().switchTo(admin);
        services.familyFinanceService().createAccount(admin, new AccountService.CreateCommand(
                "审计家庭卡", AccountType.BANK_CARD, Money.parse("5000"), null),
                com.billing.domain.DataVisibility.FAMILY);
        services.categoryService().create(new CategoryService.CreateCommand(
                "审计测试分类", CategoryType.EXPENSE, null, null));
        services.securitySession().switchTo(admin);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private List<String> auditOperators() {
        List<String> out = new ArrayList<>();
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT operator FROM audit_log ORDER BY id")) {
            try (var rows = ps.executeQuery()) {
                while (rows.next()) {
                    out.add(rows.getString(1));
                }
            }
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return out;
    }

    private String lastAuditOperator() {
        List<String> all = auditOperators();
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    private long createFamilyTxnAs(AccessContext actor) {
        // 家庭可见账户与分类：成员对其有写权限（现金默认账户是管理员私人资源）
        long familyAccountId = services.accounts().findByName("审计家庭卡").orElseThrow().id();
        long categoryId = services.categoryService().listAll().stream()
                .filter(c -> c.type() == CategoryType.EXPENSE && "审计测试分类".equals(c.name()))
                .findFirst().orElseThrow().id();
        return services.familyFinanceService().createTransaction(actor,
                TransactionCommand.expense(Money.parse("10.00"), familyAccountId, categoryId,
                                LocalDate.now().atTime(9, 0))
                        .withRemark("审计归属测试").confirmedByUser(),
                com.billing.domain.DataVisibility.FAMILY).txnId();
    }

    @Test
    @DisplayName("管理员合法写入：审计 operator 为 identity:<管理员>")
    void adminWriteIsAttributedToAdminIdentity() {
        int auditRowsBefore = auditOperators().size();
        createFamilyTxnAs(admin);
        assertEquals(auditRowsBefore + 1, auditOperators().size());
        assertEquals("identity:" + admin.identityId(), lastAuditOperator());
    }

    @Test
    @DisplayName("普通成员合法写入：审计 operator 为 identity:<成员>")
    void memberWriteIsAttributedToMemberIdentity() {
        services.securitySession().switchTo(member);
        createFamilyTxnAs(member);
        assertEquals("identity:" + member.identityId(), lastAuditOperator());
    }

    @Test
    @DisplayName("A/B 身份切换后，各自写入的审计归属不串号")
    void writesAfterIdentitySwitchAreAttributedCorrectly() {
        createFamilyTxnAs(admin);
        services.securitySession().switchTo(member);
        createFamilyTxnAs(member);
        List<String> tail = auditOperators().subList(auditOperators().size() - 2,
                auditOperators().size());
        assertEquals("identity:" + admin.identityId(), tail.get(0));
        assertEquals("identity:" + member.identityId(), tail.get(1));
    }

    @Test
    @DisplayName("分类父子联动产生的多条审计全部归属实际操作者")
    void parentChildCategoryAuditsShareTheSameOperator() {
        long rootId = services.categoryService().create(new CategoryService.CreateCommand(
                "审计父类", CategoryType.EXPENSE, null, null));
        services.categoryService().create(new CategoryService.CreateCommand(
                "审计子类", CategoryType.EXPENSE, rootId, null));
        int affected = services.categoryService().deactivate(rootId);
        assertEquals(2, affected);
        List<String> tail = auditOperators().subList(auditOperators().size() - 2,
                auditOperators().size());
        assertTrue(tail.stream().allMatch(op -> op.equals("identity:" + admin.identityId())),
                "停用父类与子类的两条审计应归属同一操作者：" + tail);
    }

    @Test
    @DisplayName("会话被吊销后写入被拒，不产生 SUCCESS 审计行")
    void revokedSessionWriteProducesNoSuccessAudit() {
        int successRowsBefore = auditOperators().size();
        services.authenticationService().logout(admin);
        assertThrows(AccessDeniedException.class, () -> createFamilyTxnAs(admin));
        assertEquals(successRowsBefore, auditOperators().size(), "拒绝路径不得产生新审计行");
    }

    @Test
    @DisplayName("成员停用后旧身份写入被拒")
    void disabledMemberWriteIsRejected() {
        services.securitySession().switchTo(member);
        services.securitySession().switchTo(admin);
        services.familyCollaborationService().deactivate(admin, member.identityId());
        assertThrows(Exception.class, () -> createFamilyTxnAs(member),
                "已停用成员的旧上下文不得继续写入");
    }

    @Test
    @DisplayName("业务回滚时 SUCCESS 审计一并回滚（BR-1010 语义保持）")
    void auditRollsWithBusinessTransaction() {
        int rowsBefore = auditOperators().size();
        // 删除不存在的账户会触发业务异常并回滚——审计不得留下成功记录
        assertThrows(Exception.class, () -> services.familyFinanceService()
                .deleteEmptyAccount(admin, 999999L));
        assertEquals(rowsBefore, auditOperators().size());
    }

    @Test
    @DisplayName("operator 不包含敏感凭据内容")
    void operatorCarriesNoSecrets() {
        createFamilyTxnAs(admin);
        for (String op : auditOperators()) {
            assertFalse(op.contains("PIN"), op);
            assertFalse(op.toLowerCase().contains("hash"), op);
            assertFalse(op.toLowerCase().contains("token"), op);
            assertFalse(op.length() > 64, "operator 过长疑似夹带敏感内容：" + op);
        }
    }
}

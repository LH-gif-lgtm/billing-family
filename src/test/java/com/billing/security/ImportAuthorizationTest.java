package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.ColumnMapping;
import com.billing.domain.DataVisibility;
import com.billing.domain.ImportPreview;
import com.billing.domain.Money;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnView;
import com.billing.service.AccountService;
import com.billing.support.TempDb;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * P5-0 导入资源边界回归。
 *
 * <p>这里刻意同时检查“导入预览解析到哪个账户”和“导入后授权查询是否可见”：
 * 只看无过滤的 {@code TxnRepository} 会漏掉资源归属缺失，只看预览会漏掉写入阶段绕过。
 */
class ImportAuthorizationTest {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-11-01T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    @Test
    void adminFileCannotLandInAnotherMembersPrivateAccount() throws Exception {
        try (Fixture fixture = fixture()) {
            long privateId = fixture.services.familyFinanceService().createAccount(
                    fixture.member,
                    new AccountService.CreateCommand("成员私房钱", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.PRIVATE);
            Path file = csv("""
                    日期,金额,账户,分类
                    2026-11-01,100.00,成员私房钱,买菜
                    """);

            ImportPreview preview = fixture.services.importService().preview(
                    fixture.admin, file, mapping(fixture.cashId, fixture.foodId), 0);

            assertTrue(preview.canImport(), "可见账户回退后仍应可导入");
            assertEquals(fixture.cashId, preview.importableRows().get(0).accountId(),
                    "管理员不能通过文件账户列解析到成员 PRIVATE 账户");
            assertTrue(preview.warnings().stream()
                            .anyMatch(issue -> issue.message().contains("找不到可用账户")),
                    "应明确提示账户不可用并回退到默认账户：" + preview.issues());

            long before = fixture.services.accounts().findById(privateId).orElseThrow()
                    .balanceMinor().toMinor();
            fixture.services.privilegedOperations().executeImport(fixture.admin, preview, null);

            assertEquals(before, fixture.services.accounts().findById(privateId).orElseThrow()
                            .balanceMinor().toMinor(),
                    "成员 PRIVATE 账户余额不得被管理员导入改变");
            List<TxnView> visible = fixture.services.familyFinanceService()
                    .transactions(fixture.admin, TxnQuery.all()).items();
            assertEquals(1, visible.size(), "导入账单必须出现在管理员授权查询中");
            assertEquals(fixture.cashId, visible.get(0).txn().accountId());
        }
    }

    @Test
    void importedFamilyAccountTxnGetsFamilyAccess() throws Exception {
        try (Fixture fixture = fixture()) {
            long familyId = fixture.services.familyFinanceService().createAccount(
                    fixture.admin,
                    new AccountService.CreateCommand("家庭钱包", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.FAMILY);
            Path file = csv("""
                    日期,金额,账户,分类
                    2026-11-01,88.00,家庭钱包,买菜
                    """);

            ImportPreview preview = fixture.services.importService().preview(
                    fixture.admin, file, mapping(fixture.cashId, fixture.foodId), 0);
            assertEquals(familyId, preview.importableRows().get(0).accountId());
            fixture.services.privilegedOperations().executeImport(fixture.admin, preview, null);

            TxnView imported = fixture.services.familyFinanceService()
                    .transactions(fixture.admin, TxnQuery.all()).items().get(0);
            var access = fixture.services.familySecurity()
                    .access(SecuredResourceType.TXN, imported.txn().id()).orElseThrow();
            assertEquals(DataVisibility.FAMILY, access.visibility(),
                    "家庭账户上的导入账单必须是家庭可见，而不是无归属");
            assertEquals(1, fixture.services.familyFinanceService()
                    .transactions(fixture.member, TxnQuery.all()).totalCount(),
                    "家庭公开账单应能被其他家庭成员看到");
        }
    }

    @Test
    void importedPrivateAccountTxnIsVisibleOnlyToOwner() throws Exception {
        try (Fixture fixture = fixture()) {
            long privateId = fixture.services.familyFinanceService().createAccount(
                    fixture.admin,
                    new AccountService.CreateCommand("管理员私房钱", AccountType.CASH,
                            Money.ZERO, null),
                    DataVisibility.PRIVATE);
            Path file = csv("""
                    日期,金额,账户,分类
                    2026-11-01,66.00,管理员私房钱,买菜
                    """);

            ImportPreview preview = fixture.services.importService().preview(
                    fixture.admin, file, mapping(fixture.cashId, fixture.foodId), 0);
            assertEquals(privateId, preview.importableRows().get(0).accountId());
            fixture.services.privilegedOperations().executeImport(fixture.admin, preview, null);

            TxnView imported = fixture.services.familyFinanceService()
                    .transactions(fixture.admin, TxnQuery.all()).items().get(0);
            var access = fixture.services.familySecurity()
                    .access(SecuredResourceType.TXN, imported.txn().id()).orElseThrow();
            assertEquals(DataVisibility.PRIVATE, access.visibility());
            assertEquals(fixture.admin.memberId(), access.ownerMemberId());
            assertEquals(0, fixture.services.familyFinanceService()
                    .transactions(fixture.member, TxnQuery.all()).totalCount(),
                    "管理员 PRIVATE 账单不能被普通成员看到");
        }
    }

    @Test
    void ordinaryMemberCannotUsePrivilegedImport() throws Exception {
        try (Fixture fixture = fixture()) {
            long familyId = fixture.services.familyFinanceService().createAccount(
                    fixture.admin,
                    new AccountService.CreateCommand("家庭钱包", AccountType.CASH, Money.ZERO, null),
                    DataVisibility.FAMILY);
            Path file = csv("""
                    日期,金额,账户,分类
                    2026-11-01,50.00,家庭钱包,买菜
                    """);
            ImportPreview preview = fixture.services.importService().preview(
                    fixture.admin, file, mapping(fixture.cashId, fixture.foodId), 0);
            assertNotNull(preview);
            assertTrue(familyId > 0);

            assertThrows(AccessDeniedException.class,
                    () -> fixture.services.privilegedOperations()
                            .executeImport(fixture.member, preview, null));
        }
    }

    private ColumnMapping mapping(long defaultAccountId, long categoryId) {
        return new ColumnMapping(0, 0, 1, null, null,
                ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, null, 2, 3, null, null,
                null, defaultAccountId, categoryId, null);
    }

    private Path csv(String text) throws Exception {
        Path file = temp.resolve("import_" + System.nanoTime() + ".csv");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    private Fixture fixture() {
        AppPaths paths = TempDb.paths(temp);
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN",
                "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(adminIdentity,
                "482913".toCharArray());
        long memberId = services.memberService().create("家庭成员", null);
        long memberIdentity = services.authenticationService()
                .registerIdentity(admin, memberId, com.billing.domain.FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(memberIdentity, "PIN",
                "135790".toCharArray());
        AccessContext member = services.authenticationService().authenticate(memberIdentity,
                "135790".toCharArray());

        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        long foodId = services.categoryService().resolveByName("买菜",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        return new Fixture(database, services, admin, member, cashId, foodId);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin,
                           AccessContext member, long cashId, long foodId) implements AutoCloseable {
        @Override
        public void close() {
            database.close();
        }
    }
}

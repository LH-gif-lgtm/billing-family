package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.support.DbFixture;
import com.billing.support.DbStats;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/**
 * 数据库层约束与触发器的拒绝行为测试。
 *
 * <p>本类把设计阶段的 30 项实测（docs/DDL_VALIDATION_REPORT.md）复刻为正式回归测试
 * （T-DB-03 ~ T-DB-19、T-Del-01）。这些约束是"转账不可能半笔""金额必须为正""作废必须
 * 带原因"等不变量的<b>数据库层保障</b>，一旦被破坏，程序不会有任何异常，只会悄悄写坏账本，
 * 因此必须由测试守住。
 *
 * <p>断言纪律（来自 BUG-001 的教训）：<b>断言具体的错误信息</b>，不能只断言"抛异常"。
 * 设计阶段正是因为只看"是否抛异常"，让一个用错 OLD/NEW 的触发器假通过了。
 */
class DbConstraintsTest {

    @TempDir
    Path temp;

    private Database database;
    private long cashAccountId;
    private long bankAccountId;
    private long buyCategoryId;
    private long salaryCategoryId;

    @BeforeEach
    void setUp() throws SQLException {
        database = TempDb.freshDatabase(temp);
        cashAccountId = DbFixture.accountIdByName(database, "现金");
        bankAccountId = DbFixture.insertAccount(database, "银行卡", "BANK_CARD", 200_000);
        buyCategoryId = DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE");
        salaryCategoryId = DbFixture.categoryIdByNameAndType(database, "工资", "INCOME");
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    /** 断言操作被数据库拒绝，并校验错误信息确实指向预期原因。 */
    private void assertRejected(String what, Executable action, String... expectedMessageParts) {
        SQLException failure = assertThrows(SQLException.class, action,
                what + "：本应被数据库拒绝，却执行成功了");
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        for (String part : expectedMessageParts) {
            assertTrue(message.contains(part),
                    what + "：错误信息应包含「" + part + "」，实际为：" + message);
        }
    }

    // ================= INV-3 财务记录不可物理删除 =================

    @Test
    @DisplayName("T-Del-01：DELETE 被触发器拒绝（按 id 删除）")
    void physicalDeleteByIdIsRejected() throws SQLException {
        DbFixture.insertTxn(database, DbFixture.expense(6800, cashAccountId, buyCategoryId));
        long txnId = DbFixture.lastInsertId(database);

        assertRejected("按 id 删除账单",
                () -> DbFixture.deleteTxnById(database, txnId),
                "财务记录禁止物理删除");
        assertEquals(1, DbStats.txnCount(database));
    }

    @Test
    @DisplayName("T-Del-01：无条件 DELETE 也被拒绝（触发器对每一行生效）")
    void physicalDeleteAllIsRejected() throws SQLException {
        DbFixture.insertTxn(database, DbFixture.expense(6800, cashAccountId, buyCategoryId));
        DbFixture.insertTxn(database, DbFixture.income(500_000, cashAccountId, salaryCategoryId));

        assertRejected("无条件删除全部账单",
                () -> DbFixture.deleteAllTransactions(database),
                "财务记录禁止物理删除");
        assertEquals(2, DbStats.txnCount(database));
    }

    // ================= 金额约束 =================

    @Test
    @DisplayName("T-DB-03：金额为 0 / 负数 / 超上限 全部被拒绝")
    void amountRangeIsEnforced() {
        assertRejected("金额=0",
                () -> DbFixture.insertTxn(database, DbFixture.expense(0, cashAccountId, buyCategoryId)),
                "CHECK constraint failed", "amount_minor");
        assertRejected("金额为负",
                () -> DbFixture.insertTxn(database, DbFixture.expense(-1, cashAccountId, buyCategoryId)),
                "CHECK constraint failed", "amount_minor");
        assertRejected("金额超上限",
                () -> DbFixture.insertTxn(database, DbFixture.expense(10_000_000_000L, cashAccountId, buyCategoryId)),
                "CHECK constraint failed", "amount_minor");
    }

    // ================= 转账字段一致性（INV-2 的结构性保障） =================

    @Test
    @DisplayName("T-DB-04：转账带分类 / 缺转入账户 / 转入转出同一账户 全部被拒绝")
    void transferFieldCombinationsAreEnforced() {
        assertRejected("转账带分类",
                () -> DbFixture.insertTxn(database, DbFixture.transfer(500, cashAccountId, bankAccountId)
                        .withCategory(buyCategoryId)),
                "账单类型与分类类型不一致");
        assertRejected("转账缺转入账户",
                () -> DbFixture.insertTxn(database, DbFixture.transfer(500, cashAccountId, null)),
                "CHECK constraint failed", "TRANSFER");
        assertRejected("转账转入转出同账户",
                () -> DbFixture.insertTxn(database, DbFixture.transfer(500, cashAccountId, cashAccountId)),
                "CHECK constraint failed", "account_id");
    }

    @Test
    @DisplayName("T-DB-05：非转账缺分类 / 非转账带转入账户 全部被拒绝")
    void nonTransferFieldCombinationsAreEnforced() {
        assertRejected("支出缺分类",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, null)),
                "CHECK constraint failed", "category_id");
        assertRejected("支出带转入账户",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, buyCategoryId)
                        .withTargetAccount(bankAccountId)),
                "CHECK constraint failed", "target_account_id");
    }

    @Test
    @DisplayName("T-DB-06：账单类型必须与分类类型一致（触发器）")
    void categoryTypeMustMatchTxnType() {
        assertRejected("支出使用收入类分类",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, salaryCategoryId)),
                "账单类型与分类类型不一致");
        assertRejected("收入使用支出类分类",
                () -> DbFixture.insertTxn(database, DbFixture.income(500, cashAccountId, buyCategoryId)),
                "账单类型与分类类型不一致");
    }

    // ================= 作废一致性 =================

    @Test
    @DisplayName("T-DB-07：作废缺原因/时间被拒；未作废却带作废信息被拒")
    void voidConsistencyIsEnforced() throws SQLException {
        assertRejected("作废但无原因",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, buyCategoryId)
                        .withStatus("VOID")),
                "CHECK constraint failed", "void_reason");
        assertRejected("未作废却带作废原因",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, buyCategoryId)
                        .withVoidReason("记错了")),
                "CHECK constraint failed", "void_reason");
    }

    @Test
    @DisplayName("T-DB-17：已作废账单的金额不可修改（触发器）")
    void voidedTxnAmountIsImmutable() throws SQLException {
        DbFixture.insertTxn(database, DbFixture.expense(6800, cashAccountId, buyCategoryId));
        long txnId = DbFixture.lastInsertId(database);
        DbFixture.voidTxn(database, txnId, "记错了");

        assertRejected("修改已作废账单的金额",
                () -> DbFixture.setTxnAmount(database, txnId, 9999),
                "已作废的账单不可修改");
        assertEquals(1, DbStats.voidTxnCount(database));
    }

    // ================= 时间与来源 =================

    @Test
    @DisplayName("T-DB-08：时间格式非法被拒绝（GLOB 约束）")
    void timeFormatIsEnforced() {
        assertRejected("时间用斜杠分隔",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, buyCategoryId)
                        .withTime("2026/09/23 10:00")),
                "CHECK constraint failed", "txn_time");
        assertRejected("时间缺秒",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, buyCategoryId)
                        .withTime("2026-09-23 10:00")),
                "CHECK constraint failed", "txn_time");
    }

    @Test
    @DisplayName("T-DB-09：来源为 IMPORT 却没有批次号被拒绝")
    void importSourceRequiresBatch() {
        assertRejected("IMPORT 来源无批次",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, cashAccountId, buyCategoryId)
                        .withSource("IMPORT")),
                "CHECK constraint failed", "import_batch_id");
    }

    @Test
    @DisplayName("T-DB-10：备注超过 200 字被拒绝")
    void remarkLengthIsEnforced() {
        String tooLong = "备".repeat(201);
        assertRejected("备注超长",
                () -> DbFixture.insertTxnWithRemark(database,
                        DbFixture.expense(500, cashAccountId, buyCategoryId), tooLong),
                "CHECK constraint failed", "remark");
    }

    // ================= 外键 =================

    @Test
    @DisplayName("T-DB-19：引用不存在的账户被拒绝（外键生效）")
    void foreignKeysAreEnforced() {
        assertRejected("引用不存在的账户",
                () -> DbFixture.insertTxn(database, DbFixture.expense(500, 999_999, buyCategoryId)),
                "FOREIGN KEY constraint failed");
    }

    // ================= 分类约束 =================

    @Test
    @DisplayName("T-DB-11：三级分类与跨类型子分类被拒绝（触发器）")
    void categoryHierarchyIsEnforced() throws SQLException {
        long firstLevel = DbFixture.insertCategory(database, "自定义一级", "EXPENSE", null, 1);
        long secondLevel = DbFixture.insertCategory(database, "自定义二级", "EXPENSE", (int) firstLevel, 2);

        assertRejected("三级分类",
                () -> DbFixture.insertCategory(database, "三级", "EXPENSE", (int) secondLevel, 2),
                "分类最多两级");
        assertRejected("子分类跨类型",
                () -> DbFixture.insertCategory(database, "错类型", "INCOME", (int) firstLevel, 2),
                "子分类的收支类型必须与父分类一致");
    }

    @Test
    @DisplayName("T-DB-12：同父同类型分类重名被拒绝")
    void duplicateCategoryNameIsRejected() throws SQLException {
        long parent = DbFixture.insertCategory(database, "自定义A", "EXPENSE", null, 1);
        DbFixture.insertCategory(database, "重复名", "EXPENSE", (int) parent, 2);

        assertRejected("同父同名分类",
                () -> DbFixture.insertCategory(database, "重复名", "EXPENSE", (int) parent, 2),
                "UNIQUE constraint failed");
    }

    @Test
    @DisplayName("T-DB-12：重复的启用中账户名被拒绝；停用后的同名账户可以重建")
    void duplicateActiveAccountNameIsRejected() throws SQLException {
        assertRejected("重复启用账户名",
                () -> DbFixture.insertAccount(database, "银行卡", "OTHER", 0),
                "UNIQUE constraint failed");

        DbFixture.setAccountStatus(database, bankAccountId, "INACTIVE");
        long replacement = DbFixture.insertAccount(database, "银行卡", "BANK_CARD", 0);
        assertTrue(replacement > 0, "停用后应允许重建同名账户");
    }

    @Test
    @DisplayName("T-DB-12：第二个默认成员被拒绝")
    void secondDefaultMemberIsRejected() {
        assertRejected("第二个默认成员",
                () -> DbFixture.insertMember(database, "妈妈", 1),
                "UNIQUE constraint failed");
    }

    // ================= 预算约束 =================

    @Test
    @DisplayName("T-DB-13：同月总预算唯一、同月同分类预算唯一（部分唯一索引绕过 NULL 陷阱）")
    void budgetUniquenessIsEnforced() throws SQLException {
        DbFixture.insertBudget(database, "MONTH", "2026-09", null, 500_000);

        assertRejected("同月第二条总预算",
                () -> DbFixture.insertBudget(database, "MONTH", "2026-09", null, 600_000),
                "UNIQUE constraint failed");

        DbFixture.insertBudget(database, "MONTH", "2026-09", buyCategoryId, 150_000);
        assertRejected("同月同分类重复预算",
                () -> DbFixture.insertBudget(database, "MONTH", "2026-09", buyCategoryId, 200_000),
                "UNIQUE constraint failed");
    }

    @Test
    @DisplayName("T-DB-14：预算提醒阈值必须递增")
    void budgetThresholdsMustIncrease() {
        assertRejected("阈值顺序错误（120/100/80）",
                () -> DbFixture.insertBudgetWithThresholds(database, "YEAR", "2026", null,
                        100_000, 120, 100, 80),
                "CHECK constraint failed");
    }

    @Test
    @DisplayName("预算周期键格式必须与周期类型匹配")
    void budgetPeriodKeyFormatIsEnforced() {
        assertRejected("月度预算用了年度键",
                () -> DbFixture.insertBudget(database, "MONTH", "2026", null, 100_000),
                "CHECK constraint failed");
    }

    // ================= 账户保护 =================

    @Test
    @DisplayName("T-DB-16：停用最后一个启用账户被拒绝")
    void cannotDeactivateLastActiveAccount() throws SQLException {
        DbFixture.setAccountStatus(database, cashAccountId, "INACTIVE");

        assertRejected("停用最后一个启用账户",
                () -> DbFixture.setAccountStatus(database, bankAccountId, "INACTIVE"),
                "至少需要保留一个启用中的账户");
        assertEquals(1, DbStats.activeAccountCount(database));
    }

    @Test
    @DisplayName("T-DB-15：删除有账单引用的账户被拒绝（触发器必须用 OLD，见 BUG-001）")
    void cannotDeleteAccountReferencedByTransactions() throws SQLException {
        DbFixture.insertTxn(database, DbFixture.expense(6800, cashAccountId, buyCategoryId));

        assertRejected("删除有账单的账户",
                () -> DbFixture.deleteAccountById(database, cashAccountId),
                "该账户已有账单记录");
        assertEquals(2, DbStats.accountCount(database));
    }

    // ================= 防重复提交 =================

    @Test
    @DisplayName("T-Txn-08：重复的提交令牌被唯一索引拒绝（跨行）")
    void duplicateSubmitTokenIsRejected() throws SQLException {
        DbFixture.insertTxn(database, DbFixture.expense(100, cashAccountId, buyCategoryId));
        long first = DbFixture.lastInsertId(database);
        DbFixture.insertTxn(database, DbFixture.expense(100, cashAccountId, buyCategoryId));
        long second = DbFixture.lastInsertId(database);

        DbFixture.setSubmitToken(database, first, "token-1");
        assertRejected("把 A 行的令牌写到 B 行",
                () -> DbFixture.setSubmitToken(database, second, "token-1"),
                "UNIQUE constraint failed");
    }

    @Test
    @DisplayName("同一令牌写回同一行不是冲突（幂等重放不会误报）")
    void sameTokenOnSameRowIsAllowed() throws SQLException {
        DbFixture.insertTxn(database, DbFixture.expense(100, cashAccountId, buyCategoryId));
        long txnId = DbFixture.lastInsertId(database);

        DbFixture.setSubmitToken(database, txnId, "token-2");
        DbFixture.setSubmitToken(database, txnId, "token-2");

        assertEquals(1, DbStats.txnCount(database));
    }
}

package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.support.DbFixture;
import com.billing.support.DbStats;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 数据体检测试（INV-1 与"约束静默失效"的检测能力）。
 *
 * <p>体检的价值在于发现 {@code quick_check} 发现不了的问题：
 * 文件层完好但余额被改坏、或某个安全触发器被删除导致约束悄悄失效。
 */
class IntegrityCheckerTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("全新数据库：体检通过、结构指纹与记录一致、无余额差异")
    void freshDatabaseIsHealthy() {
        try (Database database = TempDb.freshDatabase(temp)) {
            IntegrityChecker.Report report = database.integrity().fullCheck();

            assertTrue(report.isHealthy(), "全新数据库不应有问题：" + report.issues());
            assertTrue(report.integrityOk());
            assertTrue(report.fingerprintMatches(), "结构指纹应与迁移时记录的一致");
            assertTrue(report.foreignKeyIssues().isEmpty());
            assertTrue(report.balanceIssues().isEmpty());
            assertEquals(13, report.profile().tables());
            assertEquals(8, report.profile().triggers());
            assertEquals(2, report.profile().views());
            assertEquals(0, DbStats.balanceDiscrepancyCount(database));
        }
    }

    @Test
    @DisplayName("余额被改坏：体检必须报出差异，并指出是哪个账户")
    void tamperedBalanceIsDetected() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long accountId = DbFixture.accountIdByName(database, "现金");
            // 模拟"缓存列被外部改坏"：直接改余额，不动流水
            DbFixture.setCachedBalance(database, accountId, 123_456);

            IntegrityChecker.Report report = database.integrity().quickCheck();

            assertFalse(report.isHealthy());
            assertEquals(1, report.balanceIssues().size());
            IntegrityChecker.BalanceDiscrepancy issue = report.balanceIssues().get(0);
            assertEquals(accountId, issue.accountId());
            assertEquals(123_456, issue.cachedMinor(), "缓存余额应为被改坏后的值");
            assertEquals(0, issue.computedMinor(), "流水重算应为 0（没有任何账单）");
            // 视图定义的差异 = 重算 − 缓存，因此"缓存被改大"时差异为负
            assertEquals(-123_456, issue.discrepancyMinor());
            assertTrue(report.summary().contains("1"));
        }
    }

    @Test
    @DisplayName("安全触发器被删除：结构指纹不匹配，体检必须报出（约束静默失效的探测）")
    void droppedTriggerIsDetected() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            dropNoDeleteTrigger(database);
            // 触发器没了，物理删除会成功——这正是最危险的静默失效
            DbFixture.insertTxn(database, DbFixture.expense(100,
                    DbFixture.accountIdByName(database, "现金"),
                    DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE")));
            DbFixture.deleteAllTransactions(database);
            assertEquals(0, DbStats.txnCount(database));

            IntegrityChecker.Report report = database.integrity().quickCheck();

            assertFalse(report.fingerprintMatches(), "结构指纹应被发现与记录不一致");
            assertFalse(report.isHealthy());
            assertTrue(report.issues().stream().anyMatch(i -> i.contains("结构")),
                    "必须提示结构不一致：" + report.issues());
            assertEquals(7, report.profile().triggers(), "实际触发器数应少一个");
        }
    }

    private void dropNoDeleteTrigger(Database database) throws SQLException {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "DROP TRIGGER trg_txn_no_delete")) {
            ps.executeUpdate();
        }
    }

    @Test
    @DisplayName("作废字段不自洽：数据库层直接拦住（CHECK 约束），因此不会污染账本")
    void inconsistentVoidFieldsAreDetected() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long accountId = DbFixture.accountIdByName(database, "现金");
            long categoryId = DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE");
            DbFixture.insertTxn(database, DbFixture.expense(100, accountId, categoryId));
            long txnId = DbFixture.lastInsertId(database);
            // 同步缓存余额，使账本处于自洽状态（否则会另外触发余额一致性告警）
            DbFixture.setCachedBalance(database, accountId, -100);

            // 绕过 Service 直接写库：只改状态不写原因
            boolean rejected;
            try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                    "UPDATE txn SET status = 'VOID' WHERE id = ?")) {
                ps.setLong(1, txnId);
                ps.execute();
                rejected = false;
            } catch (SQLException expected) {
                rejected = true;
                assertTrue(expected.getMessage().contains("CHECK constraint failed"),
                        "作废必须带原因与时间：" + expected.getMessage());
            }

            assertTrue(rejected, "数据库层必须拦住这一写入");
            assertTrue(database.integrity().fullCheck().isHealthy(),
                    "被拦住的非法写入不应留下任何痕迹");
        }
    }

    @Test
    @DisplayName("快速体检与完整体检返回不同的检查方式标识")
    void reportsModeName() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertEquals("quick_check", database.integrity().quickCheck().mode());
            assertEquals("integrity_check", database.integrity().fullCheck().mode());
        }
    }
}

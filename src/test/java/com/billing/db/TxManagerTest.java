package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.support.DbFixture;
import com.billing.support.DbStats;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 事务模板测试（G-28 / G-29 的基础设施保障）。
 *
 * <p>要点：失败必须整体回滚、嵌套调用必须复用外层事务（否则"记账 + 写审计"这类组合会出现
 * 半提交）、回滚后原异常必须继续向上抛（不允许被吞掉）。
 */
class TxManagerTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("提交：事务内的写入生效")
    void commitsOnSuccess() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long before = DbStats.accountCount(database);
            Long newId = database.transactions().inTransaction(
                    () -> insertAccountQuietly(database, "微信", "WECHAT"));

            assertTrue(newId != null && newId > 0);
            assertEquals(before + 1, DbStats.accountCount(database));
        }
    }

    private Long insertAccountQuietly(Database database, String name, String type) {
        try {
            return DbFixture.insertAccount(database, name, type, 0);
        } catch (SQLException e) {
            throw new DbException("插入账户失败：" + e.getMessage(), e);
        }
    }

    @Test
    @DisplayName("回滚：事务内抛异常时所有写入都不生效，且异常继续向上抛")
    void rollsBackOnFailure() {
        try (Database database = TempDb.freshDatabase(temp)) {
            long before = DbStats.accountCount(database);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> database.transactions().inTransaction(() -> {
                        insertAccountQuietly(database, "微信", "WECHAT");
                        insertAccountQuietly(database, "支付宝", "ALIPAY");
                        throw new IllegalStateException("模拟第二步失败");
                    }));

            assertEquals("模拟第二步失败", failure.getMessage(), "原异常必须继续向上抛");
            assertEquals(before, DbStats.accountCount(database), "失败的转账/记账不得留下半条数据");
        }
    }

    @Test
    @DisplayName("嵌套：内层失败会让外层一起回滚（复合操作是一个原子单元）")
    void nestedFailureRollsBackOuter() {
        try (Database database = TempDb.freshDatabase(temp)) {
            long before = DbStats.accountCount(database);

            assertThrows(IllegalStateException.class, () -> database.transactions().inTransaction(() -> {
                insertAccountQuietly(database, "微信", "WECHAT");
                // 内层调用（例如"写审计"或"更新余额"）失败
                database.transactions().inTransaction(() -> {
                    insertAccountQuietly(database, "支付宝", "ALIPAY");
                    throw new IllegalStateException("内层失败");
                });
                return null;
            }));

            assertEquals(before, DbStats.accountCount(database), "外层已写入的部分也必须回滚");
        }
    }

    @Test
    @DisplayName("嵌套：内层不开启新事务，成功时整体一起提交")
    void nestedSuccessCommitsTogether() {
        try (Database database = TempDb.freshDatabase(temp)) {
            long before = DbStats.accountCount(database);

            database.transactions().inTransaction(() -> {
                insertAccountQuietly(database, "微信", "WECHAT");
                database.transactions().inTransaction(() -> {
                    insertAccountQuietly(database, "支付宝", "ALIPAY");
                    return null;
                });
                assertTrue(database.transactions().inTransaction(), "内层应看到自己处于事务中");
                return null;
            });

            assertFalse(database.transactions().inTransaction());
            assertEquals(before + 2, DbStats.accountCount(database));
        }
    }

    @Test
    @DisplayName("事务标志：事务外为 false，事务内为 true")
    void reportsTransactionState() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertFalse(database.transactions().inTransaction());
            database.transactions().inTransaction(() -> {
                assertTrue(database.transactions().inTransaction());
                return null;
            });
            assertFalse(database.transactions().inTransaction());
        }
    }
}

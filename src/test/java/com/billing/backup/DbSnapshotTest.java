package com.billing.backup;

import com.billing.app.AppVersion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.support.DbFixture;
import com.billing.support.DbStats;
import com.billing.support.TempDb;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 一致性快照测试（备份可信度的地基）。
 *
 * <p>要点：快照必须是<b>可独立打开、经过校验、且与源库解耦</b>的完整数据库；
 * 校验不通过的产物宁可删除也不能留下——"备份文件打不开"是最糟的发现时机。
 */
class DbSnapshotTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("快照生成成功：文件存在、可独立打开、版本与账单数一致")
    void createsVerifiableSnapshot() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long accountId = DbFixture.accountIdByName(database, "现金");
            long categoryId = DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE");
            DbFixture.insertTxn(database, DbFixture.expense(6800, accountId, categoryId));
            DbFixture.insertTxn(database, DbFixture.income(500_000, accountId,
                    DbFixture.categoryIdByNameAndType(database, "工资", "INCOME")));

            Path snapshot = DbSnapshot.create(database.connections(),
                    TempDb.paths(temp).backupDir(), "MANUAL", database.schemaVersion());

            assertTrue(Files.isRegularFile(snapshot));
            assertTrue(snapshot.getFileName().toString().startsWith("backup_"));
            assertTrue(snapshot.getFileName().toString().endsWith("_MANUAL.db"));

            DbSnapshot.Verification verification = DbSnapshot.verify(snapshot);
            assertTrue(verification.integrityOk(), verification.message());
            assertEquals(AppVersion.SCHEMA_VERSION, verification.schemaVersion());
            assertEquals(2, verification.txnCount());
            assertEquals(DbStats.schemaObjectCount(database) > 0, verification.sizeBytes() > 0);
        }
    }

    @Test
    @DisplayName("快照与源库解耦：源库后续变化不影响已生成的快照")
    void snapshotIsIndependentOfSource() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            long accountId = DbFixture.accountIdByName(database, "现金");
            long categoryId = DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE");
            DbFixture.insertTxn(database, DbFixture.expense(6800, accountId, categoryId));

            Path snapshot = DbSnapshot.create(database.connections(),
                    TempDb.paths(temp).backupDir(), "PRE_OPERATION", 1);

            DbFixture.insertTxn(database, DbFixture.expense(9900, accountId, categoryId));
            DbFixture.insertTxn(database, DbFixture.expense(1200, accountId, categoryId));

            assertEquals(3, DbStats.txnCount(database));
            assertEquals(1, DbSnapshot.verify(snapshot).txnCount(), "快照应保持生成时的状态");
        }
    }

    @Test
    @DisplayName("快照包含完整结构（可用它恢复出可用的数据库）")
    void snapshotContainsFullSchema() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            Path snapshot = DbSnapshot.create(database.connections(),
                    TempDb.paths(temp).backupDir(), "PRE_MIGRATION", 1);

            try (java.sql.Connection restored = java.sql.DriverManager.getConnection(
                    "jdbc:sqlite:" + snapshot.toAbsolutePath());
                 java.sql.PreparedStatement ps = restored.prepareStatement(
                         "SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name NOT LIKE 'sqlite_%'");
                 java.sql.ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(8, rs.getInt(1), "快照应包含全部触发器");
            } catch (SQLException e) {
                throw new DbException("无法检查快照结构：" + e.getMessage(), e);
            }
        }
    }

    @Test
    @DisplayName("校验一个不存在的文件：返回失败而不是抛异常")
    void verifyMissingFileFailsSafely() {
        DbSnapshot.Verification verification = DbSnapshot.verify(temp.resolve("并不存在.db"));

        assertFalse(verification.integrityOk());
        assertTrue(verification.message().contains("文件不存在"));
    }

    @Test
    @DisplayName("校验一个非数据库文件：返回失败（不会误判为可用备份）")
    void verifyNonDatabaseFileFailsSafely() throws java.io.IOException {
        Path junk = temp.resolve("junk.db");
        Files.writeString(junk, "这不是数据库");

        DbSnapshot.Verification verification = DbSnapshot.verify(junk);

        assertFalse(verification.integrityOk());
        assertFalse(verification.message().isBlank());
    }

    @Test
    @DisplayName("备份文件名带类型后缀与时间戳，便于人工识别与保留策略匹配")
    void backupFileNaming() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            Path backupDir = TempDb.paths(temp).backupDir();

            Path daily = DbSnapshot.create(database.connections(), backupDir, "AUTO_DAILY", 1);

            String name = daily.getFileName().toString();
            assertTrue(name.matches("backup_\\d{4}-\\d{2}-\\d{2}_\\d{6}_AUTO_DAILY\\.db"),
                    "文件名必须匹配保留策略使用的模式，实际为：" + name);
            assertEquals(1, Files.list(backupDir).count());
        } catch (java.io.IOException e) {
            throw new DbException("列目录失败：" + e.getMessage(), e);
        }
    }
}

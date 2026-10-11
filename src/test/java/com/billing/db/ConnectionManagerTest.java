package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 连接层 PRAGMA 测试（T-DB-20）。
 *
 * <p>SQLite 默认<b>关闭</b>外键约束，而 {@code foreign_keys}、{@code busy_timeout}、
 * {@code synchronous} 都是每连接生效的。漏设一次，全部外键与"有账单的账户禁止删除"的
 * 兜底就形同虚设，且程序不会有任何异常——只会在很久以后以数据错误暴露。因此这里逐个读回校验。
 */
class ConnectionManagerTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("T-DB-20：写连接的 PRAGMA 全部生效")
    void writeConnectionPragmas() throws SQLException {
        AppPaths paths = TempDb.paths(temp);
        try (ConnectionManager connections = ConnectionManager.open(paths.databaseFile())) {
            try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                    "PRAGMA journal_mode")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("wal", rs.getString(1).toLowerCase());
                }
            }
            try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                    "PRAGMA foreign_keys")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1), "外键必须开启，否则约束全部失效");
                }
            }
            try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                    "PRAGMA busy_timeout")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(5000, rs.getInt(1));
                }
            }
            try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                    "PRAGMA synchronous")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(2, rs.getInt(1), "synchronous=FULL（2）才能在断电后保住已提交数据");
                }
            }
        }
    }

    @Test
    @DisplayName("短读连接同样带上关键 PRAGMA（读路径也不能失去外键与 WAL 语义）")
    void readConnectionPragmas() throws SQLException {
        AppPaths paths = TempDb.paths(temp);
        try (ConnectionManager connections = ConnectionManager.open(paths.databaseFile());
             Connection reader = connections.newReadConnection();
             PreparedStatement ps = reader.prepareStatement("PRAGMA foreign_keys");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
            assertNotNull(connections.databaseFile());
        }
    }

    @Test
    @DisplayName("目录不存在时明确报错，而不是创建一个位置奇怪的文件")
    void missingDirectoryFailsLoudly() {
        Path missing = temp.resolve("不存在").resolve("数据").resolve("billing.db");
        DbException failure = assertThrows(DbException.class, () -> ConnectionManager.open(missing));
        assertTrue(failure.getMessage().contains("目录"));
    }

    @Test
    @DisplayName("关闭后再取连接会明确报错（避免使用已释放资源）")
    void closedManagerRefusesConnection() {
        AppPaths paths = TempDb.paths(temp);
        ConnectionManager connections = ConnectionManager.open(paths.databaseFile());
        connections.close();

        assertThrows(DbException.class, connections::writeConnection);
    }
}

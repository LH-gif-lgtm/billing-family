package com.billing.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppVersion;
import com.billing.infra.Formatters;
import com.billing.support.DbStats;
import com.billing.support.TempDb;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.ResultSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 迁移器测试（覆盖 docs/DATABASE_DESIGN.md §6 的五条不可违反规则）。
 */
class MigratorTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("空库：建库成功并记录 schema 版本")
    void freshDatabaseIsMigrated() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertEquals(AppVersion.SCHEMA_VERSION, database.schemaVersion());
            assertTrue(database.migration().isFreshDatabase(), "空库应执行建库迁移");
            assertEquals(0, database.migration().fromVersion());
            assertEquals(AppVersion.SCHEMA_VERSION, database.migration().toVersion());
        }
    }

    @Test
    @DisplayName("幂等：再次打开不做任何变更，也不重复初始化")
    void migrationIsIdempotent() {
        try (Database first = TempDb.freshDatabase(temp)) {
            assertEquals(AppVersion.SCHEMA_VERSION, first.schemaVersion());
            assertEquals(66, DbStats.categoryCount(first));
        }
        try (Database second = TempDb.freshDatabase(temp)) {
            assertTrue(second.migration().isNoOp(), "已是最新版本时不应再执行迁移");
            assertFalse(second.firstRunPerformed(), "首次初始化不应重复执行");
            assertEquals(66, DbStats.categoryCount(second), "分类种子不应重复插入");
            assertEquals(1, DbStats.accountCount(second), "默认账户不应重复创建");
        }
    }

    @Test
    @DisplayName("规则 1：数据库版本高于程序版本时拒绝打开（绝不降级写坏数据）")
    void refusesDowngrade() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            insertFutureVersionRow(database);
        }
        DbException failure = assertThrows(DbException.class, () -> TempDb.freshDatabase(temp));
        assertTrue(failure.getMessage().contains("更新版本"),
                "必须明确告知用户使用较新版本：" + failure.getMessage());
        assertTrue(failure.getMessage().contains("不启动"));
    }

    private void insertFutureVersionRow(Database database) throws SQLException {
        String insertSql = "INSERT INTO schema_version(version, description, script_name, checksum, applied_at, app_version, execution_ms) VALUES(?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setInt(1, 99);
            ps.setString(2, "未来版本");
            ps.setString(3, "V99__future.sql");
            ps.setString(4, "0000");
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setString(6, "9.9.9");
            ps.setLong(7, 0);
            ps.executeUpdate();
        }
    }

    @Test
    @DisplayName("规则 4：脚本内容指纹被钉住——资源真的变了会立即失败并给出应填的值")
    void bundledScriptChecksumMatchesResource() throws IOException {
        for (Migrator.ScriptRef script : Migrator.bundledScripts()) {
            String content = readResource(script.resourcePath());
            assertEquals(script.sha256(), SchemaFingerprint.sha256(content),
                    "迁移脚本 " + script.fileName() + " 的内容已变化。若是有意修改，请更新 Migrator 中 SCRIPTS 的 SHA-256 为："
                            + SchemaFingerprint.sha256(content));
        }
    }

    @Test
    @DisplayName("版本清单连续递增，且与程序声明的结构版本一致")
    void scriptListIsSane() {
        assertFalse(Migrator.bundledScripts().isEmpty());
        int expected = 1;
        for (Migrator.ScriptRef script : Migrator.bundledScripts()) {
            assertEquals(expected, script.version(), "迁移版本必须从 1 开始连续递增");
            expected++;
            assertTrue(script.resourcePath().startsWith("/db/migration/"));
            assertTrue(script.fileName().endsWith(".sql"));
            assertEquals(64, script.sha256().length(), "SHA-256 应为 64 位十六进制");
        }
        assertEquals(Migrator.highestBundledVersion(), Migrator.bundledScripts().size());
        assertEquals(AppVersion.SCHEMA_VERSION, Migrator.highestBundledVersion(),
                "程序支持的结构版本必须等于已发布的最高迁移版本");
    }

    @Test
    @DisplayName("首次运行初始化：默认账户、默认成员、默认设置项齐备")
    void firstRunCreatesDefaults() {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertTrue(database.firstRunPerformed());
            assertEquals(1, DbStats.accountCount(database));
            assertEquals(1, DbStats.memberCount(database));
            assertEquals(1, DbStats.accountCountByName(database, "现金"));
            assertEquals(1, DbStats.activeAccountCount(database));
            assertEquals(1, DbStats.defaultMemberCount(database));
            assertTrue(DbStats.settingCount(database) >= 15, "默认设置项应齐备");
        }
    }

    @Test
    @DisplayName("V1旧账本升级到V2时保留数据并按原成员私有回填")
    void v1LedgerUpgradePreservesDataAndUsesPrivateOwnership() throws SQLException {
        var paths = TempDb.paths(temp);
        try (Database v1 = Database.open(paths, 1, "1.0.0")) {
            try (PreparedStatement ps = v1.connections().writeConnection().prepareStatement(
                    "INSERT INTO txn(txn_type,amount_minor,account_id,category_id,member_id,txn_time,remark,status,source,created_at,updated_at) "
                            + "SELECT 'EXPENSE',1234,a.id,c.id,m.id,'2026-10-01 12:00:00','legacy','NORMAL','MANUAL','2026-10-01 12:00:00','2026-10-01 12:00:00' "
                            + "FROM account a,category c,member m WHERE c.name='买菜' LIMIT 1")) {
                ps.executeUpdate();
            }
        }

        try (Database v2 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(1, scalar(v2, "SELECT COUNT(*) FROM txn"));
            assertEquals(1, scalar(v2, "SELECT COUNT(*) FROM user_identity WHERE role='ADMIN' AND requires_setup=1"));
            assertEquals(1, scalar(v2, "SELECT COUNT(*) FROM resource_access WHERE resource_type='TXN' AND visibility='PRIVATE'"));
            assertTrue(v2.migration().preMigrationBackup() != null
                    && java.nio.file.Files.exists(v2.migration().preMigrationBackup()));
        }
    }

    private long scalar(Database database, String sql) throws SQLException {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        }
    }

    private String readResource(String path) throws IOException {
        try (InputStream in = getClass().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("缺少资源：" + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

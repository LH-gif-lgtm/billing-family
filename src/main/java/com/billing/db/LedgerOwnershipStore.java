package com.billing.db;

import com.billing.infra.Formatters;
import com.billing.security.LedgerIdentity;
import com.billing.security.LedgerOwnershipException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 读写 {@code app_setting} 中的账本所有权标记。
 *
 * <p>全部 SQL 使用就地字面量 + 参数绑定；不拼接用户输入。标记只在首次初始化事务或
 * 受控迁移事务内写入，不会在普通启动时自动补写。
 */
public final class LedgerOwnershipStore {

    public static final String KEY_OWNER_SID = "security.owner_sid";
    public static final String KEY_DATABASE_UUID = "security.database_uuid";
    public static final String KEY_CREATED_AT = "security.created_at";
    public static final String KEY_DATABASE_VERSION = "security.database_version";

    private LedgerOwnershipStore() {
    }

    /** 读取完整标记；四个键都不存在时返回 empty，部分存在/格式非法时抛异常。 */
    public static Optional<LedgerIdentity> read(ConnectionManager connections) {
        return read(connections.writeConnection());
    }

    /** 从已有连接读取（备份校验等只读场景使用）。 */
    public static Optional<LedgerIdentity> read(Connection connection) {
        Map<String, String> values = new LinkedHashMap<>();
        putIfPresent(values, connection, KEY_OWNER_SID);
        putIfPresent(values, connection, KEY_DATABASE_UUID);
        putIfPresent(values, connection, KEY_CREATED_AT);
        putIfPresent(values, connection, KEY_DATABASE_VERSION);
        return fromValues(values);
    }

    /**
     * 仅当 app_setting 表存在时读取；老库/非 Billing 数据库返回 empty。
     *
     * <p>用于备份校验：缺少标记应作为“legacy/无标记”结果返回，而不是把整个备份判为损坏。
     */
    public static Optional<LedgerIdentity> readIfTableExists(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'app_setting'");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getInt(1) == 0) {
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("检查 app_setting 表失败：" + e.getMessage(), e);
        }
        return read(connection);
    }

    private static void putIfPresent(Map<String, String> values, Connection connection,
                                     String key) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT value FROM app_setting WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    values.put(key, rs.getString(1));
                }
            }
        } catch (SQLException e) {
            throw new DbException("读取账本所有权标记失败：" + e.getMessage(), e);
        }
    }

    static Optional<LedgerIdentity> fromValues(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return Optional.empty();
        }
        String owner = values.get(KEY_OWNER_SID);
        String uuid = values.get(KEY_DATABASE_UUID);
        String created = values.get(KEY_CREATED_AT);
        String version = values.get(KEY_DATABASE_VERSION);
        if (owner == null || owner.isBlank() || uuid == null || uuid.isBlank()
                || created == null || created.isBlank() || version == null || version.isBlank()) {
            throw new LedgerOwnershipException("账本所有权标记不完整，拒绝打开数据库。"
                    + "请联系管理员使用受控迁移流程。");
        }
        try {
            UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            throw new LedgerOwnershipException("账本 UUID 格式非法，拒绝打开数据库。", e);
        }
        int dbVersion;
        try {
            dbVersion = Integer.parseInt(version.strip());
        } catch (NumberFormatException e) {
            throw new LedgerOwnershipException("账本 database_version 格式非法，拒绝打开数据库。", e);
        }
        try {
            return Optional.of(new LedgerIdentity(owner.strip(), uuid.strip(), created.strip(),
                    dbVersion));
        } catch (IllegalArgumentException e) {
            throw new LedgerOwnershipException("账本所有权标记非法：" + e.getMessage(), e);
        }
    }

    /** 在首次初始化事务内写入标记；不允许覆盖已有标记。 */
    public static LedgerIdentity initialize(Connection connection, String ownerSid, int dbVersion) {
        String uuid = UUID.randomUUID().toString();
        String created = Instant.now().toString();
        String now = Formatters.toDb(Formatters.now());
        insert(connection, KEY_OWNER_SID, ownerSid, now);
        insert(connection, KEY_DATABASE_UUID, uuid, now);
        insert(connection, KEY_CREATED_AT, created, now);
        insert(connection, KEY_DATABASE_VERSION, Integer.toString(dbVersion), now);
        return new LedgerIdentity(ownerSid, uuid, created, dbVersion);
    }

    /**
     * 受控迁移：为已验证 owner 的旧库补写标记。调用方必须先确认源文件 owner SID == 当前 SID。
     */
    public static LedgerIdentity adoptLegacy(ConnectionManager connections, TxManager transactions,
                                             String ownerSid, int dbVersion) {
        return transactions.inTransaction(() -> {
            if (read(connections).isPresent()) {
                throw new LedgerOwnershipException("数据库已经存在所有权标记，拒绝重复认领。");
            }
            return initialize(connections.writeConnection(), ownerSid, dbVersion);
        });
    }

    /** 迁移后同步标记中的结构版本；只更新版本值，不改变 owner/UUID。 */
    public static void updateDatabaseVersion(ConnectionManager connections, TxManager transactions,
                                             int dbVersion) {
        transactions.inTransaction(() -> {
            Connection connection = connections.writeConnection();
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE app_setting SET value = ?, updated_at = ? WHERE key = ? AND value <> ?")) {
                ps.setString(1, Integer.toString(dbVersion));
                ps.setString(2, Formatters.toDb(Formatters.now()));
                ps.setString(3, KEY_DATABASE_VERSION);
                ps.setString(4, Integer.toString(dbVersion));
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new DbException("更新账本 database_version 失败：" + e.getMessage(), e);
            }
            return null;
        });
    }

    private static void insert(Connection connection, String key, String value, String now) {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO app_setting(key, value, value_type, updated_at, remark) VALUES(?,?,?,?,?)")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setString(3, "STRING");
            ps.setString(4, now);
            ps.setString(5, "账本所有权标记（由首次初始化写入，禁止手动修改）");
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入账本所有权标记失败（" + key + "）：" + e.getMessage(), e);
        }
    }
}

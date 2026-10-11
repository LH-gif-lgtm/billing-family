package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 应用设置数据访问（{@code app_setting} 键值表）。
 *
 * <p>键值表看起来"用不着单独一层"，但它仍然是数据访问：SQL 只允许出现在 {@code repository/}
 * 与 {@code db/}（架构测试 T-Arch-03），服务层一旦自己写下第一句 SQL，分层就开始侵蚀。
 *
 * <p>写入使用 SQLite 的 UPSERT（{@code ON CONFLICT ... DO UPDATE}）单语句完成"插入或更新"：
 * 先查再改的两步写法在并发与异常下会留下"查到了、没改成"的中间状态，而单语句不存在这种可能。
 */
public final class SettingRepository {

    private final ConnectionManager connections;

    public SettingRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 读取一个设置值；不存在时返回空。 */
    public Optional<String> find(String key) {
        String querySql = "SELECT value FROM app_setting WHERE key = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取设置失败：" + e.getMessage(), e);
        }
    }

    /** 全部设置（按键排序），供设置页展示。 */
    public Map<String, String> findAll() {
        String querySql = "SELECT key, value FROM app_setting ORDER BY key";
        Map<String, String> settings = new LinkedHashMap<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                settings.put(rs.getString(1), rs.getString(2));
            }
            return settings;
        } catch (SQLException e) {
            throw new DbException("读取设置失败：" + e.getMessage(), e);
        }
    }

    /** 写入或更新（单语句 UPSERT）。remark 为 null 时保留原备注。 */
    public void upsert(String key, String value, String valueType, String remark) {
        String upsertSql = "INSERT INTO app_setting(key, value, value_type, updated_at, remark) VALUES(?,?,?,?,?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, value_type = excluded.value_type, updated_at = excluded.updated_at, remark = IFNULL(excluded.remark, app_setting.remark)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(upsertSql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setString(3, valueType == null ? "STRING" : valueType);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setString(5, remark);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("保存设置失败：" + e.getMessage() + "。数据没有被修改。", e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM app_setting";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("统计设置项失败：" + e.getMessage(), e);
        }
    }
}

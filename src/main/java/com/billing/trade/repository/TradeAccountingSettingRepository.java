package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/** 会计设置（工作流模式、政策版本等）。 */
public final class TradeAccountingSettingRepository {

    private final ConnectionManager connections;

    public TradeAccountingSettingRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public Optional<String> get(String key) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT setting_value FROM biz_accounting_setting WHERE setting_key=?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取会计设置失败：" + e.getMessage(), e);
        }
    }

    public void set(String key, String value) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_accounting_setting(setting_key,setting_value,updated_at) VALUES(?,?,?) ON CONFLICT(setting_key) DO UPDATE SET setting_value=excluded.setting_value,updated_at=excluded.updated_at")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入会计设置失败：" + e.getMessage(), e);
        }
    }
}

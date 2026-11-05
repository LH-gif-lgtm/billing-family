package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** TEST_CHART_V1 科目访问；正式科目仍待客户确认。 */
public final class TradeAccountRepository {

    private final ConnectionManager connections;

    public TradeAccountRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public Optional<Account> findByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,account_type,normal_side,active FROM biz_account WHERE code=? AND active=1")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取会计科目失败：" + e.getMessage(), e);
        }
    }

    public List<Account> findAll() {
        List<Account> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,account_type,normal_side,active FROM biz_account ORDER BY code");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(map(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取会计科目失败：" + e.getMessage(), e);
        }
    }

    private Account map(ResultSet rs) throws SQLException {
        return new Account(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getString("account_type"), rs.getString("normal_side"),
                rs.getInt("active") == 1);
    }

    public record Account(long id, String code, String name, String accountType,
                          String normalSide, boolean active) {
    }
}

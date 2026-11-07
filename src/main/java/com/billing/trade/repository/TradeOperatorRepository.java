package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.security.TradeOperator;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/** 商贸操作员与权限访问。写操作由 Service 事务包裹；本类不 commit。 */
public final class TradeOperatorRepository {

    private final ConnectionManager connections;

    public TradeOperatorRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(String code, String name, Long identityId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_operator(code,name,identity_id,status,created_at,updated_at) VALUES(?,?,?, 'ACTIVE', ?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, name);
            if (identityId == null) {
                ps.setNull(3, java.sql.Types.INTEGER);
            } else {
                ps.setLong(3, identityId);
            }
            String now = Formatters.toDb(Formatters.now());
            ps.setString(4, now);
            ps.setString(5, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("新增商贸操作员失败：" + e.getMessage(), e);
        }
    }

    public Optional<TradeOperator> findById(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,identity_id,status FROM biz_operator WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取商贸操作员失败：" + e.getMessage(), e);
        }
    }

    public Optional<TradeOperator> findByIdentityId(long identityId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,identity_id,status FROM biz_operator WHERE identity_id=? LIMIT 1")) {
            ps.setLong(1, identityId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取商贸操作员绑定失败：" + e.getMessage(), e);
        }
    }

    public java.util.List<TradeOperator> listAll() {
        java.util.List<TradeOperator> result = new java.util.ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,identity_id,status FROM biz_operator ORDER BY code")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
        } catch (SQLException e) {
            throw new DbException("列出商贸操作员失败：" + e.getMessage(), e);
        }
        return result;
    }

    public Optional<TradeOperator> findByCode(String code) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,identity_id,status FROM biz_operator WHERE code=?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取商贸操作员失败：" + e.getMessage(), e);
        }
    }

    public void grant(long operatorId, TradeModule module, TradeOperation operation, boolean allowed) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_operator_permission(operator_id,module,operation,allowed,updated_at) VALUES(?,?,?,?,?) ON CONFLICT(operator_id,module,operation) DO UPDATE SET allowed=excluded.allowed,updated_at=excluded.updated_at")) {
            ps.setLong(1, operatorId);
            ps.setString(2, module.name());
            ps.setString(3, operation.name());
            ps.setInt(4, allowed ? 1 : 0);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入商贸权限失败：" + e.getMessage(), e);
        }
    }

    public boolean hasPermission(long operatorId, TradeModule module, TradeOperation operation) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT allowed FROM biz_operator_permission WHERE operator_id=? AND module=? AND operation=?")) {
            ps.setLong(1, operatorId);
            ps.setString(2, module.name());
            ps.setString(3, operation.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        } catch (SQLException e) {
            throw new DbException("读取商贸权限失败：" + e.getMessage(), e);
        }
    }

    public Set<String> permissions(long operatorId) {
        Set<String> result = new LinkedHashSet<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT module || ':' || operation FROM biz_operator_permission WHERE operator_id=? AND allowed=1 ORDER BY module,operation")) {
            ps.setLong(1, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出商贸权限失败：" + e.getMessage(), e);
        }
    }

    private TradeOperator map(ResultSet rs) throws SQLException {
        long identity = rs.getLong("identity_id");
        Long identityId = rs.wasNull() ? null : identity;
        return new TradeOperator(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                identityId, rs.getString("status"));
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }
}

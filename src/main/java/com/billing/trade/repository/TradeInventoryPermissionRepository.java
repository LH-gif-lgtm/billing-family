package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.trade.security.InventoryAction;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Uses existing module permissions plus explicit warehouse scope. Never commits. */
public final class TradeInventoryPermissionRepository {
    private final ConnectionManager connections;

    public TradeInventoryPermissionRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public boolean hasAction(long operatorId, InventoryAction action) {
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT allowed FROM biz_operator_permission WHERE operator_id=? AND module='INVENTORY' AND operation=?")) {
            ps.setLong(1, operatorId);
            ps.setString(2, action.name());
            try (var rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) == 1; }
        } catch (SQLException e) { throw new DbException("读取库存功能权限失败", e); }
    }

    public boolean hasWarehouse(long operatorId, long warehouseId, InventoryAction action) {
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT p.allowed FROM biz_operator_warehouse_permission p JOIN biz_warehouse w ON w.id=p.warehouse_id WHERE p.operator_id=? AND p.warehouse_id=? AND p.operation=? AND w.code<>'SYS-TRANSIT' AND (?=0 OR w.status='ACTIVE')")) {
            ps.setLong(1, operatorId);
            ps.setLong(2, warehouseId);
            ps.setString(3, action.name());
            ps.setInt(4, action.writes() ? 1 : 0);
            try (var rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) == 1; }
        } catch (SQLException e) { throw new DbException("读取仓库授权失败", e); }
    }

    public List<Long> warehouses(long operatorId, InventoryAction action) {
        List<Long> ids = new ArrayList<>();
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT p.warehouse_id FROM biz_operator_warehouse_permission p JOIN biz_warehouse w ON w.id=p.warehouse_id WHERE p.operator_id=? AND p.operation=? AND p.allowed=1 AND w.code<>'SYS-TRANSIT' AND (?=0 OR w.status='ACTIVE') ORDER BY p.warehouse_id")) {
            ps.setLong(1, operatorId);
            ps.setString(2, action.name());
            ps.setInt(3, action.writes() ? 1 : 0);
            try (var rs = ps.executeQuery()) { while (rs.next()) { ids.add(rs.getLong(1)); } }
            return List.copyOf(ids);
        } catch (SQLException e) { throw new DbException("读取仓库范围失败", e); }
    }

    public void setAction(long operatorId, InventoryAction action, boolean allowed) {
        try (var ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_operator_permission(operator_id,module,operation,allowed,updated_at) VALUES(?,'INVENTORY',?,?,?) ON CONFLICT(operator_id,module,operation) DO UPDATE SET allowed=excluded.allowed,updated_at=excluded.updated_at")) {
            ps.setLong(1, operatorId);
            ps.setString(2, action.name());
            ps.setInt(3, allowed ? 1 : 0);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) { throw new DbException("保存库存功能权限失败", e); }
    }

    public void setWarehouse(long operatorId, long warehouseId, InventoryAction action, boolean allowed) {
        try (var ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_operator_warehouse_permission(operator_id,warehouse_id,operation,allowed,updated_at) VALUES(?,?,?,?,?) ON CONFLICT(operator_id,warehouse_id,operation) DO UPDATE SET allowed=excluded.allowed,updated_at=excluded.updated_at")) {
            ps.setLong(1, operatorId);
            ps.setLong(2, warehouseId);
            ps.setString(3, action.name());
            ps.setInt(4, allowed ? 1 : 0);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) { throw new DbException("保存仓库授权失败", e); }
    }
}

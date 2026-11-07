package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 采购/销售订单、订单行与履约关联。订单本身不改变库存。 */
public final class TradeOrderRepository {

    private final ConnectionManager connections;

    public TradeOrderRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertOrder(String orderNo, String orderType, long partyId, long warehouseId,
                            LocalDate orderDate, long totalAmountMinor, long operatorId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_order(order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,created_at,updated_at) VALUES(?,?,?,?, 'DRAFT', ?,?,?,?,?)")) {
            ps.setString(1, orderNo);
            ps.setString(2, orderType);
            ps.setLong(3, partyId);
            ps.setLong(4, warehouseId);
            ps.setString(5, Formatters.toDb(orderDate));
            ps.setLong(6, totalAmountMinor);
            ps.setLong(7, operatorId);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入订单失败：" + e.getMessage(), e);
        }
    }

    public long insertLine(long orderId, int lineNo, long skuId, long unitId,
                           long conversionNumerator, long conversionDenominator,
                           long orderedQuantityScaled, long unitPriceScaled, long amountMinor,
                           int taxRateBp, String description) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_order_line(order_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,ordered_quantity_scaled,fulfilled_quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot,created_at) VALUES(?,?,?,?,?,?,?,0,?,?,?,?,?)")) {
            ps.setLong(1, orderId);
            ps.setInt(2, lineNo);
            ps.setLong(3, skuId);
            ps.setLong(4, unitId);
            ps.setLong(5, conversionNumerator);
            ps.setLong(6, conversionDenominator);
            ps.setLong(7, orderedQuantityScaled);
            ps.setLong(8, unitPriceScaled);
            ps.setLong(9, amountMinor);
            ps.setInt(10, taxRateBp);
            if (description == null) {
                ps.setNull(11, java.sql.Types.VARCHAR);
            } else {
                ps.setString(11, description);
            }
            ps.setString(12, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入订单行失败：" + e.getMessage(), e);
        }
    }

    public Optional<Order> find(long orderId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,submitted_by,approved_by,approved_at FROM biz_order WHERE id=?")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapOrder(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取订单失败：" + e.getMessage(), e);
        }
    }

    public List<Order> listRecent(int limit) {
        List<Order> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT id,order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,submitted_by,approved_by,approved_at FROM biz_order ORDER BY order_date DESC,id DESC LIMIT ?")) {
            ps.setInt(1, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapOrder(rs));
                }
            }
        } catch (SQLException e) {
            throw new DbException("列出订单失败：" + e.getMessage(), e);
        }
        return result;
    }

    public List<OrderLine> lines(long orderId) {
        List<OrderLine> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,order_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,ordered_quantity_scaled,fulfilled_quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot FROM biz_order_line WHERE order_id=? ORDER BY line_no")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapLine(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取订单行失败：" + e.getMessage(), e);
        }
    }

    public Optional<OrderLine> findLine(long orderLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,order_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,ordered_quantity_scaled,fulfilled_quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot FROM biz_order_line WHERE id=?")) {
            ps.setLong(1, orderLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapLine(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取订单行失败：" + e.getMessage(), e);
        }
    }

    public void submit(long orderId, long operatorId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order SET submitted_by=?,submitted_at=?,updated_at=? "
                        + "WHERE id=? AND status='DRAFT' AND submitted_by IS NULL")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, operatorId);
            ps.setString(2, now);
            ps.setString(3, now);
            ps.setLong(4, orderId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("订单当前状态不允许提交。");
            }
        } catch (SQLException e) {
            throw new DbException("提交订单失败：" + e.getMessage(), e);
        }
    }

    public void approve(long orderId, long operatorId, String note) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT operator_id,submitted_by,status FROM biz_order WHERE id=?")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new BusinessException("订单不存在。");
                }
                long creator = rs.getLong("operator_id");
                long submitted = rs.getLong("submitted_by");
                String status = rs.getString("status");
                if (!"DRAFT".equals(status)) {
                    throw new BusinessException("只有草稿订单可以审核。");
                }
                if (rs.wasNull() || submitted == 0) {
                    throw new BusinessException("订单尚未提交审核。");
                }
                if (operatorId == creator || operatorId == submitted) {
                    throw new BusinessException("审核人不能与制单人或提交人相同。");
                }
            }
        } catch (SQLException e) {
            throw new DbException("读取订单审核信息失败：" + e.getMessage(), e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order SET status='APPROVED',approved_by=?,approved_at=?,approval_note=?,updated_at=? "
                        + "WHERE id=? AND status='DRAFT'")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, operatorId);
            ps.setString(2, now);
            if (note == null) {
                ps.setNull(3, java.sql.Types.VARCHAR);
            } else {
                ps.setString(3, note);
            }
            ps.setString(4, now);
            ps.setLong(5, orderId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("订单审核失败。");
            }
        } catch (SQLException e) {
            throw new DbException("审核订单失败：" + e.getMessage(), e);
        }
    }

    public void approve(long orderId) {
        updateStatus(orderId, "APPROVED", "DRAFT");
    }

    public void cancel(long orderId) {
        updateStatus(orderId, "CANCELLED", "DRAFT");
    }

    public void close(long orderId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order SET status='CLOSED',updated_at=? WHERE id=? AND status IN ('APPROVED','PARTIAL')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, orderId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("订单当前状态不允许关闭。");
            }
        } catch (SQLException e) {
            throw new DbException("关闭订单失败：" + e.getMessage(), e);
        }
    }

    /** 履约一行；数量不得超过未履约数量。 */
    public void fulfill(long orderLineId, long documentId, long documentLineId,
                        long quantityScaled) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order_line SET fulfilled_quantity_scaled=fulfilled_quantity_scaled+? WHERE id=? AND fulfilled_quantity_scaled+?<=ordered_quantity_scaled")) {
            ps.setLong(1, quantityScaled);
            ps.setLong(2, orderLineId);
            ps.setLong(3, quantityScaled);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("履约数量超过订单未履约数量。");
            }
        } catch (SQLException e) {
            throw new DbException("更新订单履约数量失败：" + e.getMessage(), e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_order_fulfillment(order_line_id,document_id,document_line_id,quantity_scaled,created_at) VALUES(?,?,?,?,?)")) {
            ps.setLong(1, orderLineId);
            ps.setLong(2, documentId);
            ps.setLong(3, documentLineId);
            ps.setLong(4, quantityScaled);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入履约关联失败：" + e.getMessage(), e);
        }
        refreshStatus(orderLineId);
    }

    private void refreshStatus(long orderLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT order_id FROM biz_order_line WHERE id=?")) {
            ps.setLong(1, orderLineId);
            long orderId;
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return;
                }
                orderId = rs.getLong(1);
            }
            try (PreparedStatement remaining = connections.writeConnection().prepareStatement(
                    "SELECT SUM(ordered_quantity_scaled-fulfilled_quantity_scaled) FROM biz_order_line WHERE order_id=?")) {
                remaining.setLong(1, orderId);
                long left;
                try (ResultSet rs = remaining.executeQuery()) {
                    left = rs.next() ? rs.getLong(1) : 0;
                }
                try (PreparedStatement update = connections.writeConnection().prepareStatement(
                        "UPDATE biz_order SET status=CASE WHEN ?=0 THEN 'COMPLETED' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND status IN ('APPROVED','PARTIAL')")) {
                    update.setLong(1, left);
                    update.setString(2, Formatters.toDb(Formatters.now()));
                    update.setLong(3, orderId);
                    update.executeUpdate();
                }
            }
        } catch (SQLException e) {
            throw new DbException("刷新订单状态失败：" + e.getMessage(), e);
        }
    }

    private void updateStatus(long orderId, String to, String from) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order SET status=?,updated_at=? WHERE id=? AND status=?")) {
            ps.setString(1, to);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, orderId);
            ps.setString(4, from);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("订单状态不允许该操作。");
            }
        } catch (SQLException e) {
            throw new DbException("更新订单状态失败：" + e.getMessage(), e);
        }
    }

    private Order mapOrder(ResultSet rs) throws SQLException {
        long submitted = rs.getLong("submitted_by");
        Long submittedBy = rs.wasNull() ? null : submitted;
        long approved = rs.getLong("approved_by");
        Long approvedBy = rs.wasNull() ? null : approved;
        return new Order(rs.getLong("id"), rs.getString("order_no"), rs.getString("order_type"),
                rs.getLong("party_id"), rs.getLong("warehouse_id"), rs.getString("status"),
                Formatters.parseDate(rs.getString("order_date")).orElseThrow(),
                rs.getLong("total_amount_minor"), rs.getLong("operator_id"),
                submittedBy, approvedBy, rs.getString("approved_at"));
    }

    private OrderLine mapLine(ResultSet rs) throws SQLException {
        return new OrderLine(rs.getLong("id"), rs.getLong("order_id"), rs.getInt("line_no"),
                rs.getLong("sku_id"), rs.getLong("unit_id"), rs.getLong("conversion_numerator"),
                rs.getLong("conversion_denominator"), rs.getLong("ordered_quantity_scaled"),
                rs.getLong("fulfilled_quantity_scaled"), rs.getLong("unit_price_scaled"),
                rs.getLong("amount_minor"), rs.getInt("tax_rate_bp"),
                rs.getString("description_snapshot"));
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record Order(long id, String orderNo, String orderType, long partyId,
                        long warehouseId, String status, LocalDate orderDate,
                        long totalAmountMinor, long operatorId, Long submittedBy,
                        Long approvedBy, String approvedAt) {
    }

    public record OrderLine(long id, long orderId, int lineNo, long skuId, long unitId,
                            long conversionNumerator, long conversionDenominator,
                            long orderedQuantityScaled, long fulfilledQuantityScaled,
                            long unitPriceScaled, long amountMinor, int taxRateBp,
                            String description) {
        public long remainingScaled() {
            return orderedQuantityScaled - fulfilledQuantityScaled;
        }
    }
}

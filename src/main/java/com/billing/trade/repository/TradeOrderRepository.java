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
    private static final String READ_SCOPE = " AND (? IS NULL OR EXISTS (SELECT 1 FROM biz_operator_warehouse_permission p JOIN biz_warehouse w ON w.id=p.warehouse_id WHERE p.operator_id=? AND p.warehouse_id=biz_order.warehouse_id AND p.operation='DETAIL' AND p.allowed=1 AND w.code<>'SYS-TRANSIT'))";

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
                "SELECT id,order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,submitted_by,submitted_at,approved_by,approved_at,approval_note FROM biz_order WHERE id=?")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapOrder(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取订单失败：" + e.getMessage(), e);
        }
    }

    public Optional<Order> findVisible(long operatorId, long orderId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT * FROM biz_order WHERE id=?" + READ_SCOPE)) {
            ps.setLong(1, orderId);
            ps.setLong(2, operatorId);
            ps.setLong(3, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapOrder(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取授权订单失败。", e);
        }
    }

    public List<Order> listRecent(int limit) {
        List<Order> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT id,order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,submitted_by,submitted_at,approved_by,approved_at,approval_note FROM biz_order ORDER BY order_date DESC,id DESC LIMIT ?")) {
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

    /** 分页搜索订单；所有外部值均通过绑定参数传入。 */
    public List<Order> search(String orderType, String orderNo, Long partyId, String status,
                              LocalDate dateFrom, LocalDate dateTo, Long creator,
                              Long approver, int offset, int limit) {
        return searchWithinScope(null, orderType, orderNo, partyId, status,
                dateFrom, dateTo, creator, approver, offset, limit);
    }

    public List<Order> searchVisible(long operatorId, String orderType, String orderNo, Long partyId,
                                     String status, LocalDate dateFrom, LocalDate dateTo, Long creator,
                                     Long approver, int offset, int limit) {
        return searchWithinScope(operatorId, orderType, orderNo, partyId, status,
                dateFrom, dateTo, creator, approver, offset, limit);
    }

    private List<Order> searchWithinScope(Long operatorId, String orderType, String orderNo,
                                          Long partyId, String status, LocalDate dateFrom, LocalDate dateTo,
                                          Long creator, Long approver, int offset, int limit) {
        String search = orderNo == null || orderNo.isBlank() ? null : orderNo.strip();
        String from = dateFrom == null ? null : Formatters.toDb(dateFrom);
        String to = dateTo == null ? null : Formatters.toDb(dateTo);
        List<Order> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,submitted_by,submitted_at,approved_by,approved_at,approval_note FROM biz_order WHERE order_type=? AND (? IS NULL OR order_no LIKE '%' || ? || '%') AND (? IS NULL OR party_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR order_date>=?) AND (? IS NULL OR order_date<=?) AND (? IS NULL OR operator_id=?) AND (? IS NULL OR approved_by=?)" + READ_SCOPE + " ORDER BY order_date DESC,id DESC LIMIT ? OFFSET ?")) {
            bindSearch(ps, orderType, search, partyId, status, from, to, creator, approver);
            setNullableLong(ps, 16, operatorId);
            setNullableLong(ps, 17, operatorId);
            ps.setInt(18, Math.max(1, limit));
            ps.setInt(19, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapOrder(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("搜索订单失败：" + e.getMessage(), e);
        }
    }

    public long countSearch(String orderType, String orderNo, Long partyId, String status,
                            LocalDate dateFrom, LocalDate dateTo, Long creator, Long approver) {
        return countWithinScope(null, orderType, orderNo, partyId, status, dateFrom, dateTo,
                creator, approver);
    }

    public long countVisible(long operatorId, String orderType, String orderNo, Long partyId,
                             String status, LocalDate dateFrom, LocalDate dateTo, Long creator,
                             Long approver) {
        return countWithinScope(operatorId, orderType, orderNo, partyId, status, dateFrom, dateTo,
                creator, approver);
    }

    private long countWithinScope(Long operatorId, String orderType, String orderNo, Long partyId,
                                  String status, LocalDate dateFrom, LocalDate dateTo, Long creator,
                                  Long approver) {
        String search = orderNo == null || orderNo.isBlank() ? null : orderNo.strip();
        String from = dateFrom == null ? null : Formatters.toDb(dateFrom);
        String to = dateTo == null ? null : Formatters.toDb(dateTo);
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_order WHERE order_type=? AND (? IS NULL OR order_no LIKE '%' || ? || '%') AND (? IS NULL OR party_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR order_date>=?) AND (? IS NULL OR order_date<=?) AND (? IS NULL OR operator_id=?) AND (? IS NULL OR approved_by=?)" + READ_SCOPE)) {
            bindSearch(ps, orderType, search, partyId, status, from, to, creator, approver);
            setNullableLong(ps, 16, operatorId);
            setNullableLong(ps, 17, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计订单失败：" + e.getMessage(), e);
        }
    }

    private static void bindSearch(PreparedStatement ps, String orderType, String orderNo,
                                   Long partyId, String status, String dateFrom, String dateTo,
                                   Long creator, Long approver) throws SQLException {
        ps.setString(1, orderType);
        ps.setString(2, orderNo);
        ps.setString(3, orderNo);
        setNullableLong(ps, 4, partyId);
        setNullableLong(ps, 5, partyId);
        ps.setString(6, status);
        ps.setString(7, status);
        ps.setString(8, dateFrom);
        ps.setString(9, dateFrom);
        ps.setString(10, dateTo);
        ps.setString(11, dateTo);
        setNullableLong(ps, 12, creator);
        setNullableLong(ps, 13, creator);
        setNullableLong(ps, 14, approver);
        setNullableLong(ps, 15, approver);
    }

    /** 待审核：已提交但尚未审核的草稿。 */
    public List<Order> pendingApproval(String orderType) {
        return pendingWithinScope(null, orderType);
    }

    public List<Order> pendingVisible(long operatorId, String orderType) {
        return pendingWithinScope(operatorId, orderType);
    }

    private List<Order> pendingWithinScope(Long operatorId, String orderType) {
        List<Order> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,order_no,order_type,party_id,warehouse_id,status,order_date,total_amount_minor,operator_id,submitted_by,submitted_at,approved_by,approved_at,approval_note FROM biz_order WHERE order_type=? AND status='DRAFT' AND submitted_by IS NOT NULL" + READ_SCOPE + " ORDER BY submitted_at,id")) {
            ps.setString(1, orderType);
            setNullableLong(ps, 2, operatorId);
            setNullableLong(ps, 3, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapOrder(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出待审核订单失败：" + e.getMessage(), e);
        }
    }

    public long fulfillmentCount(long orderId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_order_fulfillment f INNER JOIN biz_order_line l ON l.id=f.order_line_id WHERE l.order_id=?")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计订单履约记录失败：" + e.getMessage(), e);
        }
    }

    public List<Fulfillment> fulfillments(long orderId) {
        List<Fulfillment> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT f.id,f.order_line_id,f.document_id,d.document_no,d.document_date,d.status,f.quantity_scaled FROM biz_order_fulfillment f INNER JOIN biz_document d ON d.id=f.document_id INNER JOIN biz_order_line l ON l.id=f.order_line_id WHERE l.order_id=? ORDER BY f.id")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Fulfillment(rs.getLong("id"), rs.getLong("order_line_id"),
                            rs.getLong("document_id"), rs.getString("document_no"),
                            Formatters.parseDate(rs.getString("document_date")).orElseThrow(),
                            rs.getString("status"), rs.getLong("quantity_scaled")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取订单履约记录失败：" + e.getMessage(), e);
        }
    }

    /** 仅未提交且未履约的草稿允许编辑表头。 */
    public void updateDraftHeader(long orderId, long partyId, long warehouseId,
                                  LocalDate orderDate, long totalAmountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order SET party_id=?,warehouse_id=?,order_date=?,total_amount_minor=?,updated_at=? WHERE id=? AND status='DRAFT' AND submitted_by IS NULL AND NOT EXISTS (SELECT 1 FROM biz_order_fulfillment f INNER JOIN biz_order_line l ON l.id=f.order_line_id WHERE l.order_id=?)")) {
            ps.setLong(1, partyId);
            ps.setLong(2, warehouseId);
            ps.setString(3, Formatters.toDb(orderDate));
            ps.setLong(4, totalAmountMinor);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, orderId);
            ps.setLong(7, orderId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("只有未提交、未履约的草稿可以编辑。");
            }
        } catch (SQLException e) {
            throw new DbException("更新订单草稿失败：" + e.getMessage(), e);
        }
    }

    public void deleteDraftLines(long orderId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "DELETE FROM biz_order_line WHERE order_id=? AND NOT EXISTS (SELECT 1 FROM biz_order_fulfillment f WHERE f.order_line_id=biz_order_line.id)")) {
            ps.setLong(1, orderId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("删除订单草稿明细失败：" + e.getMessage(), e);
        }
    }

    /** 审核退回：保留提交/审核历史在审计中，订单回到可编辑草稿。 */
    public void returnToDraft(long orderId, long operatorId, String reason) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT operator_id,submitted_by,status FROM biz_order WHERE id=?")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new BusinessException("订单不存在。");
                }
                long creator = rs.getLong("operator_id");
                long submitted = rs.getLong("submitted_by");
                boolean submittedWasNull = rs.wasNull();
                String status = rs.getString("status");
                if (!"DRAFT".equals(status)) {
                    throw new BusinessException("只有待审核草稿可以退回。");
                }
                if (submittedWasNull || submitted == 0) {
                    throw new BusinessException("订单尚未提交审核，无需退回。");
                }
                if (operatorId == creator || operatorId == submitted) {
                    throw new BusinessException("退回人不能与制单人或提交人相同。");
                }
            }
        } catch (SQLException e) {
            throw new DbException("读取订单退回信息失败", e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_order SET status='DRAFT',submitted_by=NULL,submitted_at=NULL,approved_by=NULL,approved_at=NULL,approval_note=?,updated_at=? WHERE id=? AND status='DRAFT' AND submitted_by IS NOT NULL")) {
            ps.setString(1, reason);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, orderId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("订单退回失败。");
            }
        } catch (SQLException e) {
            throw new DbException("退回订单失败：" + e.getMessage(), e);
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index, value);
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
                boolean submittedWasNull = rs.wasNull();
                String status = rs.getString("status");
                if (!"DRAFT".equals(status)) {
                    throw new BusinessException("只有草稿订单可以审核。");
                }
                if (submittedWasNull || submitted == 0) {
                    throw new BusinessException("订单尚未提交审核。");
                }
                if (operatorId == creator || operatorId == submitted) {
                    throw new BusinessException("审核人不能与制单人或提交人相同。");
                }
            }
        } catch (SQLException e) {
            throw new DbException("读取订单审核信息失败", e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("UPDATE biz_order SET status='APPROVED',approved_by=?,approved_at=?,approval_note=?,updated_at=? WHERE id=? AND status='DRAFT'")) {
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
                submittedBy, rs.getString("submitted_at"), approvedBy,
                rs.getString("approved_at"), rs.getString("approval_note"));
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
                        String submittedAt, Long approvedBy, String approvedAt,
                        String approvalNote) {
    }

    public record Fulfillment(long id, long orderLineId, long documentId, String documentNo,
                              LocalDate documentDate, String documentStatus,
                              long quantityScaled) {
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

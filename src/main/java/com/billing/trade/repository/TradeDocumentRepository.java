package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import java.time.LocalDate;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 商贸单据头/行/状态历史/关联访问。写操作由 Service 事务包裹；本类不 commit。 */
public final class TradeDocumentRepository {

    private final ConnectionManager connections;

    public TradeDocumentRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public Long sourceQualityId(long documentId) {
        try (var ps = connections.writeConnection().prepareStatement("SELECT source_quality_id FROM biz_document WHERE id=?")) {
            ps.setLong(1, documentId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) { throw new BusinessException("单据不存在。"); }
                long id = rs.getLong(1);
                return rs.wasNull() ? null : id;
            }
        } catch (SQLException e) { throw new DbException("读取报损质量来源失败", e); }
    }

    public void bindSourceQuality(long documentId, long qualityId) {
        try (var ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET source_quality_id=? WHERE id=? AND document_type='DAMAGE' AND status='DRAFT' AND source_quality_id IS NULL")) {
            ps.setLong(1, qualityId);
            ps.setLong(2, documentId);
            if (ps.executeUpdate() != 1) { throw new BusinessException("报损质量来源不能被重新绑定。"); }
        } catch (SQLException e) { throw new DbException("绑定报损质量来源失败", e); }
    }

    public long insertHeader(String documentNo, TradeDocumentType type,
                             TradeDocumentSubtype subtype, TradeDocumentStatus status,
                             LocalDate documentDate, Long partyId, Long warehouseId,
                             String currency, long totalAmountMinor, long totalQuantityScaled,
                             long operatorId, Long sourceDocumentId, String businessEventId,
                             String remark) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_document(document_no,document_type,document_subtype,status,document_date,party_id,warehouse_id,currency,total_amount_minor,total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, documentNo);
            ps.setString(2, type.name());
            ps.setString(3, subtype.name());
            ps.setString(4, status.name());
            ps.setString(5, Formatters.toDb(documentDate));
            setNullableLong(ps, 6, partyId);
            setNullableLong(ps, 7, warehouseId);
            ps.setString(8, currency);
            ps.setLong(9, totalAmountMinor);
            ps.setLong(10, totalQuantityScaled);
            ps.setLong(11, operatorId);
            setNullableLong(ps, 12, sourceDocumentId);
            setNullableString(ps, 13, businessEventId);
            setNullableString(ps, 14, remark);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(15, now);
            ps.setString(16, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入单据头失败：" + e.getMessage(), e);
        }
    }

    public long insertLine(long documentId, int lineNo, long skuId, long unitId,
                           long conversionNumerator, long conversionDenominator,
                           long quantityScaled, long unitPriceScaled, long amountMinor,
                           int taxRateBp, String descriptionSnapshot, Long sourceLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_document_line(document_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot,source_line_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setInt(2, lineNo);
            ps.setLong(3, skuId);
            ps.setLong(4, unitId);
            ps.setLong(5, conversionNumerator);
            ps.setLong(6, conversionDenominator);
            ps.setLong(7, quantityScaled);
            ps.setLong(8, unitPriceScaled);
            ps.setLong(9, amountMinor);
            ps.setInt(10, taxRateBp);
            setNullableString(ps, 11, descriptionSnapshot);
            setNullableLong(ps, 12, sourceLineId);
            ps.setString(13, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入单据行失败：" + e.getMessage(), e);
        }
    }

    public void insertHistory(long documentId, TradeDocumentStatus from, TradeDocumentStatus to,
                              String action, long operatorId, String reason, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_document_status_history(document_id,from_status,to_status,action,operator_id,reason,event_id,occurred_at) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, documentId);
            setNullableString(ps, 2, from == null ? null : from.name());
            ps.setString(3, to.name());
            ps.setString(4, action);
            ps.setLong(5, operatorId);
            setNullableString(ps, 6, reason);
            setNullableString(ps, 7, eventId);
            ps.setString(8, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入单据状态历史失败：" + e.getMessage(), e);
        }
    }

    public void insertLink(long fromDocumentId, long toDocumentId, String linkType) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_document_link(from_document_id,to_document_id,link_type,created_at) VALUES(?,?,?,?)")) {
            ps.setLong(1, fromDocumentId);
            ps.setLong(2, toDocumentId);
            ps.setString(3, linkType);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入单据关联失败：" + e.getMessage(), e);
        }
    }

    /** 期初建账防重复：同一日期只允许一张有效期初单据（已冲销的 VOIDED 不占用日期）。 */
    public boolean existsOpeningBalance(LocalDate date) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT 1 FROM biz_document WHERE document_type=? AND document_date=? AND status<>'VOIDED' LIMIT 1")) {
            ps.setString(1, TradeDocumentType.OPENING_BALANCE.name());
            ps.setString(2, Formatters.toDb(date));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DbException("检查期初单据失败：" + e.getMessage(), e);
        }
    }

    /** 某日期当前有效（POSTED）的期初单据；冲销按此集合反向。 */
    public List<Long> findPostedOpeningBalanceDocumentIds(LocalDate date) {
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_document WHERE document_type=? AND document_date=? AND status='POSTED' ORDER BY id")) {
            ps.setString(1, TradeDocumentType.OPENING_BALANCE.name());
            ps.setString(2, Formatters.toDb(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
            return ids;
        } catch (SQLException e) {
            throw new DbException("读取期初单据失败：" + e.getMessage(), e);
        }
    }

    /** 期初冲销下游保护：期初日期及之后不允许存在任何非草稿业务单据。 */
    public boolean existsBusinessDocumentOnOrAfter(LocalDate date) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT 1 FROM biz_document WHERE document_date>=? AND document_type<>? AND status<>'DRAFT' LIMIT 1")) {
            ps.setString(1, Formatters.toDb(date));
            ps.setString(2, TradeDocumentType.OPENING_BALANCE.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DbException("检查下游业务单据失败：" + e.getMessage(), e);
        }
    }

    public Optional<TradeDocument> find(long id) {
        Optional<TradeDocument> header;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_no,document_type,document_subtype,status,document_date,posting_date,party_id,warehouse_id,currency,total_amount_minor,total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,posted_at,posted_by,voided_at,voided_by,void_reason,version,created_at,updated_at FROM biz_document WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                header = rs.next() ? Optional.of(mapHeader(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取单据失败：" + e.getMessage(), e);
        }
        return header.map(doc -> withLines(doc, lines(doc.id())));
    }

    public Optional<TradeDocument> findByNo(String documentNo) {
        Optional<TradeDocument> header;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_no,document_type,document_subtype,status,document_date,posting_date,party_id,warehouse_id,currency,total_amount_minor,total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,posted_at,posted_by,voided_at,voided_by,void_reason,version,created_at,updated_at FROM biz_document WHERE document_no=?")) {
            ps.setString(1, documentNo);
            try (ResultSet rs = ps.executeQuery()) {
                header = rs.next() ? Optional.of(mapHeader(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取单据失败：" + e.getMessage(), e);
        }
        return header.map(doc -> withLines(doc, lines(doc.id())));
    }

    public void linkOrder(long documentId, long orderId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET order_id=?,updated_at=? WHERE id=?")) {
            ps.setLong(1, orderId);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("关联订单失败：" + e.getMessage(), e);
        }
    }

    public void setTargetWarehouse(long documentId, long targetWarehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET target_warehouse_id=?,updated_at=? WHERE id=?")) {
            ps.setLong(1, targetWarehouseId);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("设置目标仓库失败：" + e.getMessage(), e);
        }
    }

    public void setSourceDocument(long documentId, long sourceDocumentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET source_document_id=?,updated_at=? WHERE id=?")) {
            ps.setLong(1, sourceDocumentId);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("设置来源单据失败：" + e.getMessage(), e);
        }
    }

    public void setInventoryMetadata(long documentId, String department, String project,
                                     String purpose) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET inventory_department=?,inventory_project=?,inventory_purpose=?,updated_at=? WHERE id=?")) {
            ps.setString(1, department);
            ps.setString(2, project);
            ps.setString(3, purpose);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("设置库存作业元数据失败：" + e.getMessage(), e);
        }
    }

    public void setQualityDisposition(long documentId, String disposition) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET quality_disposition=?,updated_at=? WHERE id=?")) {
            ps.setString(1, disposition);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("设置质量处置失败：" + e.getMessage(), e);
        }
    }

    public String qualityDisposition(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT quality_disposition FROM biz_document WHERE id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            throw new DbException("读取质量处置失败：" + e.getMessage(), e);
        }
    }

    public void linkOrderLine(long documentLineId, long orderLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document_line SET order_line_id=? WHERE id=?")) {
            ps.setLong(1, orderLineId);
            ps.setLong(2, documentLineId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("关联订单行失败：" + e.getMessage(), e);
        }
    }

    public Long orderId(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT order_id FROM biz_document WHERE id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long value = rs.getLong(1);
                return rs.wasNull() ? null : value;
            }
        } catch (SQLException e) {
            throw new DbException("读取单据订单关联失败：" + e.getMessage(), e);
        }
    }

    public Long targetWarehouseId(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT target_warehouse_id FROM biz_document WHERE id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long value = rs.getLong(1);
                return rs.wasNull() ? null : value;
            }
        } catch (SQLException e) {
            throw new DbException("读取目标仓库失败：" + e.getMessage(), e);
        }
    }

    public Long orderLineId(long documentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT order_line_id FROM biz_document_line WHERE id=?")) {
            ps.setLong(1, documentLineId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long value = rs.getLong(1);
                return rs.wasNull() ? null : value;
            }
        } catch (SQLException e) {
            throw new DbException("读取订单行关联失败：" + e.getMessage(), e);
        }
    }

    public List<TradeDocumentLine> lines(long documentId) {        List<TradeDocumentLine> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot,source_line_id FROM biz_document_line WHERE document_id=? ORDER BY line_no")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapLine(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取单据行失败：" + e.getMessage(), e);
        }
    }

    private static TradeDocumentLine mapLine(ResultSet rs) throws SQLException {
        long source = rs.getLong("source_line_id");
        boolean sourceNull = rs.wasNull();
        return new TradeDocumentLine(rs.getLong("id"), rs.getLong("document_id"),
                rs.getInt("line_no"), rs.getLong("sku_id"), rs.getLong("unit_id"),
                rs.getLong("conversion_numerator"), rs.getLong("conversion_denominator"),
                rs.getLong("quantity_scaled"), rs.getLong("unit_price_scaled"),
                rs.getLong("amount_minor"), rs.getInt("tax_rate_bp"),
                rs.getString("description_snapshot"), sourceNull ? null : source);
    }

    public Optional<TradeDocumentLine> line(long lineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot,source_line_id FROM biz_document_line WHERE id=?")) {
            ps.setLong(1, lineId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                long source = rs.getLong("source_line_id");
                boolean sourceNull = rs.wasNull();
                return Optional.of(new TradeDocumentLine(rs.getLong("id"), rs.getLong("document_id"),
                        rs.getInt("line_no"), rs.getLong("sku_id"), rs.getLong("unit_id"),
                        rs.getLong("conversion_numerator"), rs.getLong("conversion_denominator"),
                        rs.getLong("quantity_scaled"), rs.getLong("unit_price_scaled"),
                        rs.getLong("amount_minor"), rs.getInt("tax_rate_bp"),
                        rs.getString("description_snapshot"), sourceNull ? null : source));
            }
        } catch (SQLException e) {
            throw new DbException("读取单据行失败：" + e.getMessage(), e);
        }
    }

    public void markSubmitted(long id, int expectedVersion, long operatorId, String eventId) {
        updateStatus(id, expectedVersion, "SUBMITTED", "SUBMIT", operatorId, eventId,
                null, null, null);
    }

    public void markApproved(long id, int expectedVersion, long operatorId, String eventId) {
        updateStatus(id, expectedVersion, "APPROVED", "APPROVE", operatorId, eventId,
                null, null, null);
    }

    public void markPosted(long id, int expectedVersion, long operatorId, String eventId,
                           LocalDate postingDate) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET status='POSTED',posting_date=?,posted_at=?,posted_by=?,business_event_id=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status='APPROVED'")) {
            ps.setString(1, Formatters.toDb(postingDate));
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, operatorId);
            ps.setString(4, eventId);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, id);
            ps.setInt(7, expectedVersion);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("单据状态已变化，过账被拒绝。");
            }
        } catch (SQLException e) {
            throw new DbException("更新过账状态失败：" + e.getMessage(), e);
        }
    }

    public void markVoided(long id, int expectedVersion, long operatorId, String reason,
                           String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET status='VOIDED',voided_at=?,voided_by=?,void_reason=?,business_event_id=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status='POSTED'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, operatorId);
            ps.setString(3, reason);
            ps.setString(4, eventId);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, id);
            ps.setInt(7, expectedVersion);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("单据状态已变化，撤销被拒绝。");
            }
        } catch (SQLException e) {
            throw new DbException("更新撤销状态失败：" + e.getMessage(), e);
        }
    }

    /** 未完成母单（APPROVED+部分进度）的取消；库存子单必须先反向。 */
    public void markApprovedVoided(long id, int expectedVersion, long operatorId, String reason,
                                   String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET status='VOIDED',voided_at=?,voided_by=?,void_reason=?,business_event_id=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status='APPROVED'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, operatorId);
            ps.setString(3, reason);
            ps.setString(4, eventId);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, id);
            ps.setInt(7, expectedVersion);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("单据状态已变化，取消被拒绝。");
            }
        } catch (SQLException e) {
            throw new DbException("更新取消状态失败：" + e.getMessage(), e);
        }
    }

    private void updateStatus(long id, int expectedVersion, String toStatus, String action,
                              long operatorId, String eventId, String reason,
                              String postingDate, Long postedBy) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_document SET status=?,business_event_id=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status=?")) {
            ps.setString(1, toStatus);
            ps.setString(2, eventId);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, id);
            ps.setInt(5, expectedVersion);
            ps.setString(6, toStatus.equals("SUBMITTED") ? "DRAFT" : "SUBMITTED");
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("单据状态已变化，操作被拒绝。");
            }
            insertHistory(id,
                    TradeDocumentStatus.valueOf(toStatus.equals("SUBMITTED")
                            ? "DRAFT" : "SUBMITTED"),
                    TradeDocumentStatus.valueOf(toStatus), action, operatorId, reason, eventId);
        } catch (SQLException e) {
            throw new DbException("更新单据状态失败：" + e.getMessage(), e);
        }
    }

    private static final String INVENTORY_READ_FILTER = """
            FROM biz_document WHERE document_type=? AND (? IS NULL OR status=?)
              AND (?=0 OR source_document_id IS NULL)
              AND id IN (SELECT id FROM visible_documents)
            """;

    public Optional<TradeDocument> findInventoryVisible(long operatorId, long documentId) {
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT d.* FROM biz_document d WHERE d.id=?
                AND d.id IN (SELECT id FROM visible_documents)
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, documentId);
            TradeDocument header;
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                header = mapHeader(rs);
            }
            return Optional.of(withLines(header, inventoryVisibleLines(operatorId, documentId)));
        } catch (SQLException e) {
            throw new DbException("读取授权库存单据失败。", e);
        }
    }

    private List<TradeDocumentLine> inventoryVisibleLines(long operatorId, long documentId)
            throws SQLException {
        var rows = new ArrayList<TradeDocumentLine>();
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT l.id,l.document_id,l.line_no,l.sku_id,l.unit_id,l.conversion_numerator,
                       l.conversion_denominator,l.quantity_scaled,l.unit_price_scaled,
                       l.amount_minor,l.tax_rate_bp,l.description_snapshot,
                       CASE WHEN s.document_id IN (SELECT id FROM visible_documents) THEN s.id END source_line_id
                FROM biz_document_line l LEFT JOIN biz_document_line s ON s.id=l.source_line_id
                WHERE l.document_id=? AND l.document_id IN (SELECT id FROM visible_documents)
                ORDER BY l.line_no
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, documentId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) rows.add(mapLine(rs));
            }
        }
        return List.copyOf(rows);
    }

    public Optional<Long> findInventoryVisibleLineDocument(long operatorId, long lineId) {
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT document_id FROM biz_document_line WHERE id=?
                  AND document_id IN (SELECT id FROM visible_documents)
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, lineId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取授权库存明细失败。", e);
        }
    }

    public Long visibleInventorySourceQualityId(long operatorId, long documentId) {
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT d.source_quality_id FROM biz_document d WHERE d.id=?
                AND d.id IN (SELECT id FROM visible_documents)
                AND d.source_quality_id IN (SELECT id FROM visible_quality)
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, documentId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        } catch (SQLException e) {
            throw new DbException("读取授权质量关联失败。", e);
        }
    }

    public Long visibleInventoryOrderId(long operatorId, long documentId) {
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT o.id FROM biz_document d JOIN biz_order o ON o.id=d.order_id
                WHERE d.id=? AND d.id IN (SELECT id FROM visible_documents)
                  AND o.warehouse_id IN detail_warehouses
                  AND EXISTS (SELECT 1 FROM grants WHERE module=o.order_type AND operation='BROWSE')
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, documentId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        } catch (SQLException e) {
            throw new DbException("读取授权订单关联失败。", e);
        }
    }

    /** 库存作业母单查询；excludeSourced=true 时排除由母单生成的子单据。 */
    public List<TradeDocument> searchInventory(long operatorId, TradeDocumentType type, String status,
                                               boolean excludeSourced, int offset, int limit) {
        List<TradeDocument> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + "SELECT * " + INVENTORY_READ_FILTER
                        + " ORDER BY id DESC LIMIT ? OFFSET ?")) {
            ps.setLong(1, operatorId);
            ps.setString(2, type.name());
            ps.setString(3, status);
            ps.setString(4, status);
            ps.setInt(5, excludeSourced ? 1 : 0);
            ps.setInt(6, Math.max(1, limit));
            ps.setInt(7, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapHeader(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询库存作业失败：" + e.getMessage(), e);
        }
    }

    public long countInventory(long operatorId, TradeDocumentType type, String status,
                               boolean excludeSourced) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + "SELECT COUNT(*) " + INVENTORY_READ_FILTER)) {
            ps.setLong(1, operatorId);
            ps.setString(2, type.name());
            ps.setString(3, status);
            ps.setString(4, status);
            ps.setInt(5, excludeSourced ? 1 : 0);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计库存作业失败：" + e.getMessage(), e);
        }
    }

    private static final String RETURN_SCOPE = """
             AND (? IS NULL OR EXISTS (
               SELECT 1 FROM biz_operator_warehouse_permission p JOIN biz_warehouse w ON w.id=p.warehouse_id
               WHERE p.operator_id=? AND p.operation='DETAIL' AND p.allowed=1
               AND p.warehouse_id=biz_document.warehouse_id AND w.code<>'SYS-TRANSIT'
             ) AND (source_document_id IS NULL OR EXISTS (
               SELECT 1 FROM biz_document source
               JOIN biz_operator_warehouse_permission p ON p.warehouse_id=source.warehouse_id
               JOIN biz_warehouse w ON w.id=p.warehouse_id
               WHERE source.id=biz_document.source_document_id AND p.operator_id=?
               AND p.operation='DETAIL' AND p.allowed=1 AND w.code<>'SYS-TRANSIT'
             )))
            """;

    public List<TradeDocument> searchReturns(TradeDocumentSubtype subtype, Long partyId,
                                              String status, LocalDate from, LocalDate to,
                                              int offset, int limit) {
        return searchReturns(null, subtype, partyId, status, from, to, offset, limit);
    }

    public List<TradeDocument> searchReturns(Long operatorId, TradeDocumentSubtype subtype,
                                             Long partyId, String status, LocalDate from,
                                             LocalDate to, int offset, int limit) {
        List<TradeDocument> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT * FROM biz_document WHERE document_subtype=? AND (? IS NULL OR party_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR document_date>=?) AND (? IS NULL OR document_date<=?)"
                        + RETURN_SCOPE + " ORDER BY id DESC LIMIT ? OFFSET ?")) {
            ps.setString(1, subtype.name());
            if (partyId == null) { ps.setNull(2, java.sql.Types.INTEGER); ps.setNull(3, java.sql.Types.INTEGER); }
            else { ps.setLong(2, partyId); ps.setLong(3, partyId); }
            ps.setString(4, status); ps.setString(5, status);
            ps.setString(6, from == null ? null : Formatters.toDb(from));
            ps.setString(7, from == null ? null : Formatters.toDb(from));
            ps.setString(8, to == null ? null : Formatters.toDb(to));
            ps.setString(9, to == null ? null : Formatters.toDb(to));
            bindReturnScope(ps, operatorId);
            ps.setInt(13, Math.max(1, limit));
            ps.setInt(14, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapHeader(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询退货单失败：" + e.getMessage(), e);
        }
    }

    public long countReturns(TradeDocumentSubtype subtype, Long partyId, String status,
                             LocalDate from, LocalDate to) {
        return countReturns(null, subtype, partyId, status, from, to);
    }

    public long countReturns(Long operatorId, TradeDocumentSubtype subtype, Long partyId,
                             String status, LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_document WHERE document_subtype=? AND (? IS NULL OR party_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR document_date>=?) AND (? IS NULL OR document_date<=?)"
                        + RETURN_SCOPE)) {
            ps.setString(1, subtype.name());
            if (partyId == null) { ps.setNull(2, java.sql.Types.INTEGER); ps.setNull(3, java.sql.Types.INTEGER); }
            else { ps.setLong(2, partyId); ps.setLong(3, partyId); }
            ps.setString(4, status); ps.setString(5, status);
            ps.setString(6, from == null ? null : Formatters.toDb(from));
            ps.setString(7, from == null ? null : Formatters.toDb(from));
            ps.setString(8, to == null ? null : Formatters.toDb(to));
            ps.setString(9, to == null ? null : Formatters.toDb(to));
            bindReturnScope(ps, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计退货单失败：" + e.getMessage(), e);
        }
    }

    private static void bindReturnScope(PreparedStatement ps, Long operatorId) throws SQLException {
        for (int index = 10; index <= 12; index++) {
            if (operatorId == null) ps.setNull(index, java.sql.Types.INTEGER);
            else ps.setLong(index, operatorId);
        }
    }

    public long visiblePostedReturnedQuantity(long sourceLineId, long operatorId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("""
                SELECT IFNULL(SUM(dl.quantity_scaled),0)
                FROM biz_document_line dl JOIN biz_document d ON d.id=dl.document_id
                JOIN biz_document_link l ON l.from_document_id=d.id AND l.link_type='RETURN_OF'
                WHERE dl.source_line_id=? AND d.status='POSTED' AND EXISTS (
                    SELECT 1 FROM biz_operator_warehouse_permission p
                    JOIN biz_warehouse w ON w.id=p.warehouse_id
                    WHERE p.operator_id=? AND p.warehouse_id=d.warehouse_id
                    AND p.operation='DETAIL' AND p.allowed=1 AND w.code<>'SYS-TRANSIT'
                )
                """)) {
            ps.setLong(1, sourceLineId);
            ps.setLong(2, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计可见退货数量失败。", e);
        }
    }

    public List<TradeDocument> listPosted(TradeDocumentType type, int limit) {
        List<TradeDocument> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_no,document_type,document_subtype,status,document_date,posting_date,party_id,warehouse_id,currency,total_amount_minor,total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,posted_at,posted_by,voided_at,voided_by,void_reason,version,created_at,updated_at FROM biz_document WHERE document_type=? AND status='POSTED' ORDER BY id DESC LIMIT ?")) {
            ps.setString(1, type.name());
            ps.setInt(2, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapHeader(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出已过账单据失败：" + e.getMessage(), e);
        }
    }

    public Long submittedOperator(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT operator_id FROM biz_document_status_history WHERE document_id=? AND action='submit' ORDER BY id DESC LIMIT 1")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                long value = rs.getLong(1);
                return rs.wasNull() ? null : value;
            }
        } catch (SQLException e) {
            throw new DbException("读取单据提交人失败：" + e.getMessage(), e);
        }
    }

    public long postedReturnedQuantity(long sourceLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(dl.quantity_scaled),0) FROM biz_document_line dl JOIN biz_document d ON d.id=dl.document_id JOIN biz_document_link l ON l.from_document_id=d.id AND l.link_type='RETURN_OF' WHERE dl.source_line_id=? AND d.status='POSTED'")) {
            ps.setLong(1, sourceLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计退货数量失败：" + e.getMessage(), e);
        }
    }

    public int countByTypeStatus(TradeDocumentType type, TradeDocumentStatus status) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_document WHERE document_type=? AND status=?")) {
            ps.setString(1, type.name());
            ps.setString(2, status.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException("统计单据失败：" + e.getMessage(), e);
        }
    }

    private TradeDocument mapHeader(ResultSet rs) throws SQLException {
        long party = rs.getLong("party_id");
        Long partyId = rs.wasNull() ? null : party;
        long warehouse = rs.getLong("warehouse_id");
        Long warehouseId = rs.wasNull() ? null : warehouse;
        long source = rs.getLong("source_document_id");
        Long sourceId = rs.wasNull() ? null : source;
        long postedByRaw = rs.getLong("posted_by");
        Long postedBy = rs.wasNull() ? null : postedByRaw;
        long voidedByRaw = rs.getLong("voided_by");
        Long voidedBy = rs.wasNull() ? null : voidedByRaw;
        String postingDate = rs.getString("posting_date");
        String postedAt = rs.getString("posted_at");
        String voidedAt = rs.getString("voided_at");
        long id = rs.getLong("id");
        return new TradeDocument(id,
                rs.getString("document_no"),
                TradeDocumentType.valueOf(rs.getString("document_type")),
                TradeDocumentSubtype.valueOf(rs.getString("document_subtype")),
                TradeDocumentStatus.valueOf(rs.getString("status")),
                Formatters.parseDate(rs.getString("document_date")).orElseThrow(),
                postingDate == null ? null : Formatters.parseDate(postingDate).orElseThrow(),
                partyId, warehouseId, rs.getString("currency"),
                rs.getLong("total_amount_minor"), rs.getLong("total_quantity_scaled"),
                rs.getLong("operator_id"), sourceId, rs.getString("business_event_id"),
                rs.getString("remark"),
                postedAt == null ? null : parseDateTime(postedAt),
                postedBy,
                voidedAt == null ? null : parseDateTime(voidedAt),
                voidedBy, rs.getString("void_reason"), rs.getInt("version"),
                parseDateTime(rs.getString("created_at")),
                parseDateTime(rs.getString("updated_at")),
                List.of());
    }

    private TradeDocument withLines(TradeDocument doc, List<TradeDocumentLine> lines) {
        return new TradeDocument(doc.id(), doc.documentNo(), doc.documentType(),
                doc.documentSubtype(), doc.status(), doc.documentDate(), doc.postingDate(),
                doc.partyId(), doc.warehouseId(), doc.currency(), doc.totalAmountMinor(),
                doc.totalQuantityScaled(), doc.operatorId(), doc.sourceDocumentId(),
                doc.businessEventId(), doc.remark(), doc.postedAt(), doc.postedBy(),
                doc.voidedAt(), doc.voidedBy(), doc.voidReason(), doc.version(),
                doc.createdAt(), doc.updatedAt(), lines);
    }

    private static LocalDateTime parseDateTime(String text) {
        return Formatters.parseDateTime(text)
                .orElseThrow(() -> new DbException("单据时间格式非法：" + text));
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static void setNullableString(PreparedStatement ps, int index, String value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.VARCHAR);
        } else {
            ps.setString(index, value);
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
}

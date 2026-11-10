package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 销售退货质量记录与质量事件。库存移动由正式调拨单完成。 */
public final class TradeQualityRepository {

    private final ConnectionManager connections;

    public TradeQualityRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public void createForReturn(long returnDocumentId, long sourceDocumentId,
                                long returnWarehouseId, long sourceWarehouseId,
                                String disposition, long operatorId, String eventId) {
        String initial = normalizeDisposition(disposition);
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement lines = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,quantity_scaled,source_line_id FROM biz_document_line WHERE document_id=? AND source_line_id IS NOT NULL ORDER BY line_no");
             PreparedStatement insert = connections.writeConnection().prepareStatement(
                     "INSERT INTO biz_return_quality(return_document_id,return_line_id,source_document_id,source_line_id,sku_id,quantity_scaled,initial_status,status,initial_warehouse_id,current_warehouse_id,source_warehouse_id,inspected_by,inspected_at,inspection_note,transfer_document_id,version,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,NULL,NULL,NULL,NULL,0,?,?)")) {
            lines.setLong(1, returnDocumentId);
            try (ResultSet rs = lines.executeQuery()) {
                while (rs.next()) {
                    long lineId = rs.getLong("id");
                    long sourceLineId = rs.getLong("source_line_id");
                    long skuId = rs.getLong("sku_id");
                    long quantity = rs.getLong("quantity_scaled");
                    insert.setLong(1, returnDocumentId);
                    insert.setLong(2, lineId);
                    insert.setLong(3, sourceDocumentId);
                    insert.setLong(4, sourceLineId);
                    insert.setLong(5, skuId);
                    insert.setLong(6, quantity);
                    insert.setString(7, initial);
                    insert.setString(8, initial);
                    insert.setLong(9, returnWarehouseId);
                    insert.setLong(10, returnWarehouseId);
                    insert.setLong(11, sourceWarehouseId);
                    insert.setString(12, now);
                    insert.setString(13, now);
                    insert.executeUpdate();
                    long qualityId = lastInsertId();
                    insertEvent(qualityId, null, initial, quantity, returnWarehouseId,
                            returnWarehouseId, null, operatorId, "销售退货过账",
                            eventId);
                }
            }
        } catch (SQLException e) {
            throw new DbException("创建质量记录失败：" + e.getMessage(), e);
        }
    }

    public Optional<Quality> find(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT q.*,rd.document_no return_no,rd.party_id,rd.document_date,sd.document_no source_no FROM biz_return_quality q INNER JOIN biz_document rd ON rd.id=q.return_document_id INNER JOIN biz_document sd ON sd.id=q.source_document_id WHERE q.id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取质量记录失败：" + e.getMessage(), e);
        }
    }

    public Optional<Quality> findByReturnLine(long returnLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT q.*,rd.document_no return_no,rd.party_id,rd.document_date,sd.document_no source_no FROM biz_return_quality q INNER JOIN biz_document rd ON rd.id=q.return_document_id INNER JOIN biz_document sd ON sd.id=q.source_document_id WHERE q.return_line_id=?")) {
            ps.setLong(1, returnLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取质量记录失败：" + e.getMessage(), e);
        }
    }

    private static final String VISIBLE_FIELDS = """
            SELECT q.id,q.return_document_id,rd.document_no return_no,q.return_line_id,
                   q.source_document_id,sd.document_no source_no,q.source_line_id,q.sku_id,
                   q.quantity_scaled,q.initial_status,q.status,q.initial_warehouse_id,
                   q.current_warehouse_id,q.source_warehouse_id,q.inspected_by,q.inspected_at,
                   CASE WHEN q.transfer_document_id IS NULL OR t.id IS NOT NULL
                        THEN q.inspection_note END AS inspection_note,
                   t.id AS transfer_document_id,q.version,q.created_at,q.updated_at,rd.party_id,rd.document_date
            FROM visible_quality v JOIN biz_return_quality q ON q.id=v.id
            JOIN biz_document rd ON rd.id=q.return_document_id
            JOIN biz_document sd ON sd.id=q.source_document_id
            LEFT JOIN visible_documents t ON t.id=q.transfer_document_id
            """;
    private static final String QUALITY_FILTER = """
            WHERE (? IS NULL OR q.status=?) AND (? IS NULL OR rd.party_id=?)
              AND (? IS NULL OR rd.document_date>=?) AND (? IS NULL OR rd.document_date<=?)
            """;

    public Optional<Quality> findVisible(long operatorId, long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + VISIBLE_FIELDS + "WHERE q.id=?")) {
            ps.setLong(1, operatorId);
            ps.setLong(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取授权范围内质量记录失败。", e);
        }
    }

    public List<Quality> search(long operatorId, String status, Long partyId, LocalDate from, LocalDate to,
                                int offset, int limit) {
        List<Quality> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + VISIBLE_FIELDS + QUALITY_FILTER + " ORDER BY q.id DESC LIMIT ? OFFSET ?")) {
            bindSearch(ps, operatorId, status, partyId, from, to);
            ps.setInt(10, Math.max(1, limit));
            ps.setInt(11, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(map(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询质量记录失败：" + e.getMessage(), e);
        }
    }

    public long count(long operatorId, String status, Long partyId, LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + """
                SELECT COUNT(*) FROM visible_quality v JOIN biz_return_quality q ON q.id=v.id
                JOIN biz_document rd ON rd.id=q.return_document_id
                """ + QUALITY_FILTER)) {
            bindSearch(ps, operatorId, status, partyId, from, to);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计质量记录失败：" + e.getMessage(), e);
        }
    }

    public List<VisibleQualityEvent> visibleEvents(long operatorId, long qualityId) {
        var events = new ArrayList<VisibleQualityEvent>();
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT e.from_status,e.to_status,e.from_warehouse_id,e.to_warehouse_id,e.reason,e.created_at
                FROM biz_return_quality_event e JOIN visible_quality q ON q.id=e.quality_id
                WHERE e.quality_id=? AND e.from_warehouse_id IN detail_warehouses
                  AND e.to_warehouse_id IN detail_warehouses
                  AND (e.transfer_document_id IS NULL OR e.transfer_document_id IN
                       (SELECT id FROM visible_documents))
                ORDER BY e.id
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, qualityId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) events.add(new VisibleQualityEvent(rs.getString("from_status"),
                        rs.getString("to_status"), rs.getLong("from_warehouse_id"),
                        rs.getLong("to_warehouse_id"), rs.getString("reason"),
                        parseTime(rs.getString("created_at"))));
            }
            return List.copyOf(events);
        } catch (SQLException e) {
            throw new DbException("读取授权质量历史失败。", e);
        }
    }

    public record VisibleQualityEvent(String fromStatus, String toStatus, long fromWarehouseId,
                                      long toWarehouseId, String reason, LocalDateTime createdAt) {}

    private static void bindSearch(PreparedStatement ps, long operatorId, String status, Long partyId,
                                   LocalDate from, LocalDate to) throws SQLException {
        ps.setLong(1, operatorId);
        ps.setString(2, status);
        ps.setString(3, status);
        setNullableLong(ps, 4, partyId);
        setNullableLong(ps, 5, partyId);
        ps.setString(6, from == null ? null : Formatters.toDb(from));
        ps.setString(7, from == null ? null : Formatters.toDb(from));
        ps.setString(8, to == null ? null : Formatters.toDb(to));
        ps.setString(9, to == null ? null : Formatters.toDb(to));
    }

    public void markInspected(long qualityId, int expectedVersion, String status,
                              long currentWarehouseId, long transferDocumentId,
                              long operatorId, String note, LocalDateTime inspectedAt) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_return_quality SET status=?,current_warehouse_id=?,inspected_by=?,inspected_at=?,inspection_note=?,transfer_document_id=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status='PENDING_INSPECTION'")) {
            ps.setString(1, status);
            ps.setLong(2, currentWarehouseId);
            ps.setLong(3, operatorId);
            ps.setString(4, Formatters.toDb(inspectedAt));
            ps.setString(5, note);
            ps.setLong(6, transferDocumentId);
            ps.setString(7, Formatters.toDb(Formatters.now()));
            ps.setLong(8, qualityId);
            ps.setInt(9, expectedVersion);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("质量状态已变化或重复质检，请刷新后重试。");
            }
        } catch (SQLException e) {
            throw new DbException("更新质量状态失败：" + e.getMessage(), e);
        }
    }

    public void insertEvent(long qualityId, String fromStatus, String toStatus,
                            long quantityScaled, long fromWarehouseId, long toWarehouseId,
                            Long transferDocumentId, long operatorId, String reason,
                            String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_return_quality_event(quality_id,from_status,to_status,quantity_scaled,from_warehouse_id,to_warehouse_id,transfer_document_id,operator_id,reason,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, qualityId);
            ps.setString(2, fromStatus);
            ps.setString(3, toStatus);
            ps.setLong(4, quantityScaled);
            ps.setLong(5, fromWarehouseId);
            ps.setLong(6, toWarehouseId);
            setNullableLong(ps, 7, transferDocumentId);
            ps.setLong(8, operatorId);
            ps.setString(9, reason);
            ps.setString(10, eventId);
            ps.setString(11, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入质量事件失败：" + e.getMessage(), e);
        }
    }

    public void assertReturnReversible(long returnDocumentId) {
        if (!isReturnReversible(returnDocumentId)) {
            throw new BusinessException("退货质量处置已转仓、已质检或已报损，不能直接冲正退货。");
        }
    }

    /** 未质检、未转仓、未取消的质量记录才允许退货冲正。 */
    public boolean isReturnReversible(long returnDocumentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_return_quality q WHERE return_document_id=? AND (transfer_document_id IS NOT NULL OR inspected_at IS NOT NULL OR current_warehouse_id<>initial_warehouse_id OR status='CANCELLED' OR EXISTS (SELECT 1 FROM biz_quality_scrap s WHERE s.quality_id=q.id AND s.status='ACTIVE'))")) {
            ps.setLong(1, returnDocumentId);
            try (ResultSet rs = ps.executeQuery()) {
                return !rs.next() || rs.getLong(1) == 0;
            }
        } catch (SQLException e) {
            throw new DbException("校验质量冲正失败：" + e.getMessage(), e);
        }
    }

    public void cancelForReturn(long returnDocumentId, long operatorId, String reason,
                                String eventId) {
        List<Quality> qualities = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT q.*,rd.document_no return_no,rd.party_id,rd.document_date,sd.document_no source_no FROM biz_return_quality q INNER JOIN biz_document rd ON rd.id=q.return_document_id INNER JOIN biz_document sd ON sd.id=q.source_document_id WHERE q.return_document_id=? AND q.status<>'CANCELLED'")) {
            ps.setLong(1, returnDocumentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) qualities.add(map(rs));
            }
        } catch (SQLException e) {
            throw new DbException("读取待取消质量记录失败：" + e.getMessage(), e);
        }
        for (Quality quality : qualities) {
            try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                    "UPDATE biz_return_quality SET status='CANCELLED',version=version+1,updated_at=? WHERE id=? AND status<>'CANCELLED'")) {
                ps.setString(1, Formatters.toDb(Formatters.now()));
                ps.setLong(2, quality.id());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new DbException("取消质量记录失败：" + e.getMessage(), e);
            }
            insertEvent(quality.id(), quality.status(), "CANCELLED", quality.quantityScaled(),
                    quality.currentWarehouseId(), quality.currentWarehouseId(), null,
                    operatorId, reason, eventId);
        }
    }

    public boolean isQualityTransfer(long transferDocumentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_return_quality WHERE transfer_document_id=?")) {
            ps.setLong(1, transferDocumentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        } catch (SQLException e) {
            throw new DbException("校验质量转仓失败：" + e.getMessage(), e);
        }
    }

    public List<QualityEvent> events(long qualityId) {
        List<QualityEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,quality_id,from_status,to_status,quantity_scaled,from_warehouse_id,to_warehouse_id,transfer_document_id,operator_id,reason,business_event_id,created_at FROM biz_return_quality_event WHERE quality_id=? ORDER BY id")) {
            ps.setLong(1, qualityId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long transferRaw = rs.getLong("transfer_document_id");
                    Long transfer = rs.wasNull() ? null : transferRaw;
                    result.add(new QualityEvent(rs.getLong("id"), rs.getLong("quality_id"),
                            rs.getString("from_status"), rs.getString("to_status"),
                            rs.getLong("quantity_scaled"),
                            rs.getLong("from_warehouse_id"), rs.getLong("to_warehouse_id"),
                            transfer, rs.getLong("operator_id"), rs.getString("reason"),
                            rs.getString("business_event_id"),
                            parseTime(rs.getString("created_at"))));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取质量事件失败：" + e.getMessage(), e);
        }
    }

    private Quality map(ResultSet rs) throws SQLException {
        long inspectedByRaw = rs.getLong("inspected_by");
        Long inspectedBy = rs.wasNull() ? null : inspectedByRaw;
        long transferRaw = rs.getLong("transfer_document_id");
        Long transferDocumentId = rs.wasNull() ? null : transferRaw;
        String inspectedAt = rs.getString("inspected_at");
        return new Quality(rs.getLong("id"), rs.getLong("return_document_id"),
                rs.getString("return_no"), rs.getLong("return_line_id"),
                rs.getLong("source_document_id"), rs.getString("source_no"),
                rs.getLong("source_line_id"), rs.getLong("sku_id"),
                rs.getLong("quantity_scaled"), rs.getString("initial_status"),
                rs.getString("status"), rs.getLong("initial_warehouse_id"),
                rs.getLong("current_warehouse_id"), rs.getLong("source_warehouse_id"),
                inspectedBy, inspectedAt == null ? null
                        : Formatters.parseDateTime(inspectedAt).orElseThrow(),
                rs.getString("inspection_note"), transferDocumentId, rs.getInt("version"),
                parseTime(rs.getString("created_at")), parseTime(rs.getString("updated_at")),
                rs.getLong("party_id"),
                Formatters.parseDate(rs.getString("document_date")).orElseThrow());
    }

    private static String normalizeDisposition(String disposition) {
        if (disposition == null || disposition.isBlank()) return "SALEABLE";
        return switch (disposition) {
            case "SELLABLE", "SALEABLE" -> "SALEABLE";
            case "PENDING_INSPECTION", "DAMAGED", "UNSALEABLE" -> disposition;
            default -> throw new BusinessException("未知质量处置：" + disposition);
        };
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) ps.setNull(index, java.sql.Types.INTEGER);
        else ps.setLong(index, value);
    }

    private static LocalDateTime parseTime(String text) {
        return Formatters.parseDateTime(text)
                .orElseThrow(() -> new DbException("质量时间格式非法：" + text));
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record Quality(long id, long returnDocumentId, String returnDocumentNo,
                          long returnLineId, long sourceDocumentId, String sourceDocumentNo,
                          long sourceLineId, long skuId, long quantityScaled,
                          String initialStatus, String status, long initialWarehouseId,
                          long currentWarehouseId, long sourceWarehouseId,
                          Long inspectedBy, LocalDateTime inspectedAt, String inspectionNote,
                          Long transferDocumentId, int version, LocalDateTime createdAt,
                          LocalDateTime updatedAt, long partyId, LocalDate documentDate) {
    }

    public record QualityEvent(long id, long qualityId, String fromStatus, String toStatus,
                               long quantityScaled, long fromWarehouseId, long toWarehouseId,
                               Long transferDocumentId, long operatorId, String reason,
                               String businessEventId, LocalDateTime createdAt) {
    }
}

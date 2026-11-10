package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 库存作业进度、实际移动、盘点快照与质量报损关联。 */
public final class TradeInventoryOperationRepository {

    private final ConnectionManager connections;

    public TradeInventoryOperationRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public Progress ensureProgress(long documentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_inventory_progress(document_line_id,created_at,updated_at) VALUES(?,?,?) ON CONFLICT(document_line_id) DO NOTHING")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, documentLineId);
            ps.setString(2, now);
            ps.setString(3, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("初始化库存作业进度失败：" + e.getMessage(), e);
        }
        return progress(documentLineId).orElseThrow();
    }

    public Optional<Progress> progress(long documentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT document_line_id,shipped_scaled,received_scaled,issued_scaled,returned_scaled,scrapped_scaled,in_transit_cost_minor,version FROM biz_inventory_progress WHERE document_line_id=?")) {
            ps.setLong(1, documentLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Progress(rs.getLong(1), rs.getLong(2),
                        rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                        rs.getLong(7), rs.getInt(8))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取库存作业进度失败：" + e.getMessage(), e);
        }
    }

    public void addShipped(long lineId, long quantity, long costMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_inventory_progress SET shipped_scaled=shipped_scaled+?,in_transit_cost_minor=in_transit_cost_minor+?,version=version+1,updated_at=? WHERE document_line_id=? AND shipped_scaled+?<=COALESCE((SELECT quantity_scaled FROM biz_document_line WHERE id=?),shipped_scaled+?)")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, quantity);
            ps.setLong(2, costMinor);
            ps.setString(3, now);
            ps.setLong(4, lineId);
            ps.setLong(5, quantity);
            ps.setLong(6, lineId);
            ps.setLong(7, quantity);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("调拨调出数量超过母单数量或进度已变化。");
            }
        } catch (SQLException e) {
            throw new DbException("更新调拨调出进度失败：" + e.getMessage(), e);
        }
    }

    public void addReceived(long lineId, long quantity, long costMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_inventory_progress SET received_scaled=received_scaled+?,in_transit_cost_minor=in_transit_cost_minor-?,version=version+1,updated_at=? WHERE document_line_id=? AND received_scaled+?<=shipped_scaled AND in_transit_cost_minor>=?")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, quantity);
            ps.setLong(2, costMinor);
            ps.setString(3, now);
            ps.setLong(4, lineId);
            ps.setLong(5, quantity);
            ps.setLong(6, costMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("调拨调入数量或成本超过该母单在途余额，操作已取消。");
            }
        } catch (SQLException e) {
            throw new DbException("更新调拨调入进度失败：" + e.getMessage(), e);
        }
    }

    public void addIssued(long lineId, long quantity) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_inventory_progress SET issued_scaled=issued_scaled+?,version=version+1,updated_at=? WHERE document_line_id=? AND issued_scaled+?<=COALESCE((SELECT quantity_scaled FROM biz_document_line WHERE id=?),issued_scaled+?)")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, quantity);
            ps.setString(2, now);
            ps.setLong(3, lineId);
            ps.setLong(4, quantity);
            ps.setLong(5, lineId);
            ps.setLong(6, quantity);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("领料发料数量超过批准数量或进度已变化。");
            }
        } catch (SQLException e) {
            throw new DbException("更新领料进度失败：" + e.getMessage(), e);
        }
    }

    public void addReturned(long lineId, long quantity) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_inventory_progress SET returned_scaled=returned_scaled+?,version=version+1,updated_at=? WHERE document_line_id=? AND returned_scaled+?<=issued_scaled")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, quantity);
            ps.setString(2, now);
            ps.setLong(3, lineId);
            ps.setLong(4, quantity);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("退料数量超过已发料数量或进度已变化。");
            }
        } catch (SQLException e) {
            throw new DbException("更新退料进度失败：" + e.getMessage(), e);
        }
    }

    public void addScrapped(long lineId, long quantity) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_inventory_progress SET scrapped_scaled=scrapped_scaled+?,version=version+1,updated_at=? WHERE document_line_id=? AND scrapped_scaled+?<=COALESCE((SELECT quantity_scaled FROM biz_document_line WHERE id=?),scrapped_scaled+?)")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, quantity);
            ps.setString(2, now);
            ps.setLong(3, lineId);
            ps.setLong(4, quantity);
            ps.setLong(5, lineId);
            ps.setLong(6, quantity);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("报损数量超过可报损数量或进度已变化。");
            }
        } catch (SQLException e) {
            throw new DbException("更新报损进度失败：" + e.getMessage(), e);
        }
    }

    public long insertMove(long parentDocumentId, long parentLineId, String moveType,
                           long quantityScaled, long costMinor, long childDocumentId,
                           long childLineId, Long qualityId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_inventory_move(parent_document_id,parent_line_id,move_type,quantity_scaled,cost_minor,child_document_id,child_line_id,source_quality_id,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, parentDocumentId);
            ps.setLong(2, parentLineId);
            ps.setString(3, moveType);
            ps.setLong(4, quantityScaled);
            ps.setLong(5, costMinor);
            ps.setLong(6, childDocumentId);
            ps.setLong(7, childLineId);
            if (qualityId == null) ps.setNull(8, java.sql.Types.INTEGER);
            else ps.setLong(8, qualityId);
            ps.setString(9, eventId);
            ps.setString(10, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入库存移动失败：" + e.getMessage(), e);
        }
    }

    public List<Move> moves(long parentDocumentId) {
        List<Move> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,parent_document_id,parent_line_id,move_type,quantity_scaled,cost_minor,child_document_id,child_line_id,source_quality_id,business_event_id,created_at FROM biz_inventory_move WHERE parent_document_id=? ORDER BY id")) {
            ps.setLong(1, parentDocumentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapMove(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取库存移动失败：" + e.getMessage(), e);
        }
    }

    public List<Move> visibleMoves(long operatorId, long parentDocumentId) {
        var result = new ArrayList<Move>();
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT m.id,m.parent_document_id,m.parent_line_id,m.move_type,m.quantity_scaled,
                       m.cost_minor,m.child_document_id,m.child_line_id,
                       CASE WHEN m.source_quality_id IN (SELECT id FROM visible_quality)
                            THEN m.source_quality_id END AS source_quality_id,
                       NULL AS business_event_id,m.created_at
                FROM biz_inventory_move m WHERE m.parent_document_id=?
                  AND m.parent_document_id IN (SELECT id FROM visible_documents)
                  AND m.child_document_id IN (SELECT id FROM visible_documents)
                ORDER BY m.id
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, parentDocumentId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapMove(rs));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new DbException("读取授权库存移动失败。", e);
        }
    }

    public void insertSnapshot(long documentId, long skuId, long warehouseId,
                               long bookScaled, long physicalScaled, long differenceScaled,
                               long bookCostMinor, long ledgerWatermark) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_stocktake_snapshot(document_id,sku_id,warehouse_id,book_quantity_scaled,physical_quantity_scaled,difference_scaled,book_cost_minor,snapshot_at,created_at,ledger_watermark) VALUES(?,?,?,?,?,?,?,?,?,?)")) {
            String now = Formatters.toDb(Formatters.now());
            ps.setLong(1, documentId);
            ps.setLong(2, skuId);
            ps.setLong(3, warehouseId);
            ps.setLong(4, bookScaled);
            ps.setLong(5, physicalScaled);
            ps.setLong(6, differenceScaled);
            ps.setLong(7, bookCostMinor);
            ps.setString(8, now);
            ps.setString(9, now);
            ps.setLong(10, ledgerWatermark);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入盘点快照失败：" + e.getMessage(), e);
        }
    }

    public List<Snapshot> snapshots(long documentId) {
        List<Snapshot> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT document_id,sku_id,warehouse_id,book_quantity_scaled,physical_quantity_scaled,difference_scaled,book_cost_minor,ledger_watermark FROM biz_stocktake_snapshot WHERE document_id=? ORDER BY id")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long watermark = rs.getLong(8);
                    Long recorded = rs.wasNull() ? null : watermark;
                    result.add(new Snapshot(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7), recorded));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取盘点快照失败：" + e.getMessage(), e);
        }
    }

    public void insertQualityScrap(long qualityId, long documentId, long quantityScaled) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_quality_scrap(quality_id,document_id,quantity_scaled,status,created_at) VALUES(?,?,?, 'ACTIVE',?)")) {
            ps.setLong(1, qualityId);
            ps.setLong(2, documentId);
            ps.setLong(3, quantityScaled);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("关联质量报损失败：" + e.getMessage(), e);
        }
    }

    public long activeScrappedQuantity(long qualityId) {
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT COALESCE(SUM(quantity_scaled),0) FROM biz_quality_scrap WHERE quality_id=? AND status='ACTIVE'")) {
            ps.setLong(1, qualityId);
            try (var rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0L; }
        } catch (SQLException e) { throw new DbException("读取累计质量报损数量失败", e); }
    }

    /** Draft/submitted/approved quality scraps reserve quantity before posting. */
    public long pendingScrappedQuantity(long qualityId, long excludeDocumentId) {
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT COALESCE(SUM(total_quantity_scaled),0) FROM biz_document WHERE source_quality_id=? AND document_type='DAMAGE' AND status IN ('DRAFT','SUBMITTED','APPROVED') AND id<>?")) {
            ps.setLong(1, qualityId);
            ps.setLong(2, excludeDocumentId);
            try (var rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0L; }
        } catch (SQLException e) { throw new DbException("读取待过账质量报损数量失败", e); }
    }

    public List<Long> qualityScrapDocuments(long qualityId) {
        List<Long> ids = new ArrayList<>();
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT document_id FROM biz_quality_scrap WHERE quality_id=? ORDER BY id")) {
            ps.setLong(1, qualityId);
            try (var rs = ps.executeQuery()) { while (rs.next()) { ids.add(rs.getLong(1)); } }
            return List.copyOf(ids);
        } catch (SQLException e) { throw new DbException("读取质量报损历史失败", e); }
    }

    public Optional<Long> qualityScrapDocument(long qualityId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT document_id FROM biz_quality_scrap WHERE quality_id=? AND status='ACTIVE'")) {
            ps.setLong(1, qualityId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取质量报损关联失败：" + e.getMessage(), e);
        }
    }

    public void voidQualityScrap(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_quality_scrap SET status='VOID' WHERE document_id=? AND status='ACTIVE'")) {
            ps.setLong(1, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("作废质量报损关联失败：" + e.getMessage(), e);
        }
    }

    private Move mapMove(ResultSet rs) throws SQLException {
        long quality = rs.getLong("source_quality_id");
        Long qualityId = rs.wasNull() ? null : quality;
        return new Move(rs.getLong("id"), rs.getLong("parent_document_id"),
                rs.getLong("parent_line_id"), rs.getString("move_type"),
                rs.getLong("quantity_scaled"), rs.getLong("cost_minor"),
                rs.getLong("child_document_id"), rs.getLong("child_line_id"),
                qualityId, rs.getString("business_event_id"),
                Formatters.parseDateTime(rs.getString("created_at")).orElseThrow());
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record Progress(long documentLineId, long shippedScaled, long receivedScaled,
                           long issuedScaled, long returnedScaled, long scrappedScaled,
                           long inTransitCostMinor, int version) {
    }

    public record Move(long id, long parentDocumentId, long parentLineId, String moveType,
                       long quantityScaled, long costMinor, long childDocumentId,
                       long childLineId, Long sourceQualityId, String businessEventId,
                       LocalDateTime createdAt) {
    }

    public record Snapshot(long documentId, long skuId, long warehouseId,
                           long bookQuantityScaled, long physicalQuantityScaled,
                           long differenceScaled, long bookCostMinor, Long ledgerWatermark) {
    }
}

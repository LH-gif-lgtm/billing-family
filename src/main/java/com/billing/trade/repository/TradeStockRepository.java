package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** 库存流水、结存与待成本/待制证访问。写操作由 Service 事务包裹；本类不 commit。 */
public final class TradeStockRepository {

    /** Monotonic fact watermark, scoped to a SKU and warehouse (including reversal movements). */
    public long ledgerWatermark(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COALESCE(MAX(id),0) FROM biz_stock_ledger WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0L; }
        } catch (SQLException e) { throw new DbException("读取库存流水水位失败", e); }
    }

    private final ConnectionManager connections;

    public TradeStockRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long balance(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT quantity_scaled FROM biz_stock_balance WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("读取库存结存失败：" + e.getMessage(), e);
        }
    }

    /** 增减结存；负库存由 CHECK 与调用方双重拦截。 */
    public void applyDelta(long skuId, long warehouseId, long deltaScaled) {
        if (deltaScaled == 0) {
            return;
        }
        String now = Formatters.toDb(Formatters.now());
        try {
            if (deltaScaled < 0) {
                // 不能用带负值的 UPSERT：SQLite 会先对候选 INSERT 行执行 CHECK，
                // 即使最终是 UPDATE 也会被 quantity_scaled >= 0 拒绝。
                long quantity = -deltaScaled;
                try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                        "UPDATE biz_stock_balance SET quantity_scaled=quantity_scaled-?,updated_at=? WHERE sku_id=? AND warehouse_id=? AND quantity_scaled>=?")) {
                    ps.setLong(1, quantity);
                    ps.setString(2, now);
                    ps.setLong(3, skuId);
                    ps.setLong(4, warehouseId);
                    ps.setLong(5, quantity);
                    if (ps.executeUpdate() != 1) {
                        throw new BusinessException("库存不足，禁止产生负库存。");
                    }
                }
            } else {
                try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                        "INSERT INTO biz_stock_balance(sku_id,warehouse_id,quantity_scaled,updated_at) VALUES(?,?,?,?) ON CONFLICT(sku_id,warehouse_id) DO UPDATE SET quantity_scaled=biz_stock_balance.quantity_scaled+excluded.quantity_scaled,updated_at=excluded.updated_at")) {
                    ps.setLong(1, skuId);
                    ps.setLong(2, warehouseId);
                    ps.setLong(3, deltaScaled);
                    ps.setString(4, now);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException e) {
            if (e.getMessage() != null && e.getMessage().contains("CHECK constraint failed")) {
                throw new BusinessException("库存不足，禁止产生负库存。");
            }
            throw new DbException("更新库存结存失败：" + e.getMessage(), e);
        }
    }

    public void insertLedger(long documentId, long documentLineId, long skuId, long warehouseId,
                             String direction, long quantityScaled, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_stock_ledger(document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            ps.setLong(3, skuId);
            ps.setLong(4, warehouseId);
            ps.setString(5, direction);
            ps.setLong(6, quantityScaled);
            ps.setString(7, eventId);
            ps.setString(8, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入库存流水失败：" + e.getMessage(), e);
        }
    }

    public void insertCostPending(long documentId, long documentLineId, long skuId,
                                  long quantityScaled, String reason) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_pending(document_id,document_line_id,sku_id,quantity_scaled,status,reason,created_at,updated_at) VALUES(?,?,?,?, 'PENDING', ?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            ps.setLong(3, skuId);
            ps.setLong(4, quantityScaled);
            ps.setString(5, reason);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入待成本记录失败：" + e.getMessage(), e);
        }
    }

    public void markCostPendingReady(long documentId, long documentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_pending SET status='READY',reason=NULL,updated_at=? WHERE document_id=? AND document_line_id=? AND status='PENDING'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, documentId);
            ps.setLong(3, documentLineId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("更新待成本记录失败：" + e.getMessage(), e);
        }
    }

    public long readyCostCount(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_cost_pending WHERE document_id=? AND status='READY'")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计已成本记录失败：" + e.getMessage(), e);
        }
    }

    public void insertJournalPending(long documentId, String eventId, String reason) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_journal_pending(document_id,event_id,status,reason,created_at,updated_at) VALUES(?,?, 'PENDING', ?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setString(2, eventId);
            ps.setString(3, reason);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(4, now);
            ps.setString(5, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入待制证记录失败：" + e.getMessage(), e);
        }
    }

    public void markPendingFailed(long documentId, String reason) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_pending SET status='FAILED',reason=?,updated_at=? WHERE document_id=? AND status='PENDING'")) {
            ps.setString(1, reason);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("标记待成本失败状态出错：" + e.getMessage(), e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_journal_pending SET status='FAILED',reason=?,updated_at=? WHERE document_id=? AND status='PENDING'")) {
            ps.setString(1, reason);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("标记待制证失败状态出错：" + e.getMessage(), e);
        }
    }

    /** 某 SKU×仓库的流水净额，用于结存对账。 */
    public long ledgerNet(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN quantity_scaled ELSE -quantity_scaled END),0) FROM biz_stock_ledger WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("汇总库存流水失败：" + e.getMessage(), e);
        }
    }

    public List<StockBalance> balances() {
        List<StockBalance> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT sku_id,warehouse_id,quantity_scaled FROM biz_stock_balance ORDER BY sku_id,warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new StockBalance(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出库存结存失败：" + e.getMessage(), e);
        }
    }

    public long pendingCostCount(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_cost_pending WHERE document_id=? AND status='PENDING'")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计待成本记录失败：" + e.getMessage(), e);
        }
    }

    public long pendingJournalCount(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_journal_pending WHERE document_id=? AND status='PENDING'")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计待制证记录失败：" + e.getMessage(), e);
        }
    }

    public long totalInbound(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(quantity_scaled),0) FROM biz_stock_ledger WHERE sku_id=? AND warehouse_id=? AND direction='IN'")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("汇总累计入库失败：" + e.getMessage(), e);
        }
    }

    public List<LedgerRow> ledger(long skuId, long warehouseId, int limit) {
        List<LedgerRow> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT l.id,l.document_id,d.document_no,d.document_date,l.direction,l.quantity_scaled,o.order_no,l.created_at FROM biz_stock_ledger l INNER JOIN biz_document d ON d.id=l.document_id LEFT JOIN biz_order o ON o.id=d.order_id WHERE l.sku_id=? AND l.warehouse_id=? ORDER BY l.id DESC LIMIT ?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            ps.setInt(3, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new LedgerRow(rs.getLong("id"), rs.getLong("document_id"),
                            rs.getString("document_no"), rs.getString("document_date"),
                            rs.getString("direction"), rs.getLong("quantity_scaled"),
                            rs.getString("order_no"), rs.getString("created_at")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取库存流水失败：" + e.getMessage(), e);
        }
    }

    public long ledgerCount(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_stock_ledger WHERE document_id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计库存流水失败：" + e.getMessage(), e);
        }
    }

    /** Runs a read-only callback on a short-lived connection without exposing the manager. */
    public <T> T read(java.util.function.Function<java.sql.Connection, T> work) {
        try (java.sql.Connection connection = connections.newReadConnection()) {
            return work.apply(connection);
        } catch (SQLException e) {
            throw new DbException("读取库存数据失败：" + e.getMessage(), e);
        }
    }

    public record StockBalance(long skuId, long warehouseId, long quantityScaled) {
    }

    public record LedgerRow(long id, long documentId, String documentNo, String documentDate,
                            String direction, long quantityScaled, String orderNo,
                            String createdAt) {
    }
}

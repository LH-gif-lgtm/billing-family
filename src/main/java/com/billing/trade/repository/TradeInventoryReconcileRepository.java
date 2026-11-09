package com.billing.trade.repository;

import com.billing.db.DbException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Independent read-only fact queries for the inventory reconciler. No balance API reuse. */
public final class TradeInventoryReconcileRepository {

    public record BalanceFact(long skuId, long warehouseId, long balanceScaled,
                              long ledgerNetScaled) {
    }

    public record PoolFact(long skuId, long warehouseId, long poolQuantityScaled,
                           long poolAmountMinor, long entryNetAmountMinor, String algorithm) {
    }

    public record LayerFact(long skuId, long warehouseId, long layerQuantityScaled,
                            long layerAmountMinor) {
    }

    public record ProgressFact(long documentLineId, long shipped, long received,
                               long issued, long returned, long scrapped) {
    }

    public record MoveFact(long parentLineId, String moveType, long quantityScaled) {
    }

    public record QualityFact(long qualityId, long qualityScaled, long activeScrapScaled) {
    }

    public record ScrapDocumentFact(long scrapId, long scrapScaled, long documentScaled) {
    }

    public record TransferLineFact(long lineId, long skuId) {
    }

    public record TransitBalanceFact(long skuId, long quantityScaled) {
    }

    public List<BalanceFact> balances(Connection connection) {
        List<BalanceFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT b.sku_id,b.warehouse_id,b.quantity_scaled,COALESCE(SUM(CASE WHEN l.direction='IN' THEN l.quantity_scaled ELSE -l.quantity_scaled END),0) FROM biz_stock_balance b LEFT JOIN biz_stock_ledger l ON l.sku_id=b.sku_id AND l.warehouse_id=b.warehouse_id GROUP BY b.sku_id,b.warehouse_id ORDER BY b.sku_id,b.warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new BalanceFact(rs.getLong(1), rs.getLong(2),
                        rs.getLong(3), rs.getLong(4)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取库存余额失败：" + e.getMessage(), e);
        }
    }

    public List<BalanceFact> orphanLedger(Connection connection) {
        List<BalanceFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT l.sku_id,l.warehouse_id,0,SUM(CASE WHEN l.direction='IN' THEN l.quantity_scaled ELSE -l.quantity_scaled END) FROM biz_stock_ledger l LEFT JOIN biz_stock_balance b ON b.sku_id=l.sku_id AND b.warehouse_id=l.warehouse_id WHERE b.sku_id IS NULL GROUP BY l.sku_id,l.warehouse_id ORDER BY l.sku_id,l.warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new BalanceFact(rs.getLong(1), rs.getLong(2),
                        rs.getLong(3), rs.getLong(4)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取孤儿流水失败：" + e.getMessage(), e);
        }
    }

    public List<PoolFact> pools(Connection connection) {
        List<PoolFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT p.sku_id,p.warehouse_id,p.quantity_scaled,p.amount_minor,COALESCE(SUM(CASE WHEN e.direction='IN' THEN e.amount_minor ELSE -e.amount_minor END),0),p.algorithm FROM biz_cost_pool p LEFT JOIN biz_cost_entry e ON e.sku_id=p.sku_id AND e.warehouse_id=p.warehouse_id AND e.status='READY' GROUP BY p.id ORDER BY p.sku_id,p.warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new PoolFact(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                        rs.getLong(4), rs.getLong(5), rs.getString(6)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取成本池失败：" + e.getMessage(), e);
        }
    }

    public List<LayerFact> layers(Connection connection) {
        List<LayerFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT sku_id,warehouse_id,SUM(remaining_quantity_scaled),SUM(remaining_amount_minor) FROM biz_cost_layer WHERE status='OPEN' GROUP BY sku_id,warehouse_id ORDER BY sku_id,warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new LayerFact(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                        rs.getLong(4)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取成本层失败：" + e.getMessage(), e);
        }
    }

    public List<ProgressFact> progress(Connection connection) {
        List<ProgressFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT document_line_id,shipped_scaled,received_scaled,issued_scaled,returned_scaled,scrapped_scaled FROM biz_inventory_progress ORDER BY document_line_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new ProgressFact(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                        rs.getLong(4), rs.getLong(5), rs.getLong(6)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取库存进度失败：" + e.getMessage(), e);
        }
    }

    public List<MoveFact> moves(Connection connection) {
        List<MoveFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT parent_line_id,move_type,quantity_scaled FROM biz_inventory_move ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new MoveFact(rs.getLong(1), rs.getString(2), rs.getLong(3)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取库存移动失败：" + e.getMessage(), e);
        }
    }

    public long movesWithoutProgress(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM biz_inventory_move m LEFT JOIN biz_inventory_progress p ON p.document_line_id=m.parent_line_id WHERE p.document_line_id IS NULL");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("独立复算读取无进度移动失败：" + e.getMessage(), e);
        }
    }

    public List<QualityFact> qualities(Connection connection) {
        List<QualityFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT q.id,q.quantity_scaled,COALESCE(SUM(CASE WHEN s.status='ACTIVE' THEN s.quantity_scaled ELSE 0 END),0) FROM biz_return_quality q LEFT JOIN biz_quality_scrap s ON s.quality_id=q.id GROUP BY q.id ORDER BY q.id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new QualityFact(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取质量累计失败：" + e.getMessage(), e);
        }
    }

    public List<ScrapDocumentFact> qualityScrapDocuments(Connection connection) {
        List<ScrapDocumentFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT s.id,s.quantity_scaled,d.total_quantity_scaled FROM biz_quality_scrap s JOIN biz_document d ON d.id=s.document_id WHERE s.status='ACTIVE' ORDER BY s.id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new ScrapDocumentFact(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取质量报损单失败：" + e.getMessage(), e);
        }
    }

    public List<TransferLineFact> transferLines(Connection connection) {
        List<TransferLineFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT l.id,l.sku_id FROM biz_document_line l JOIN biz_document d ON d.id=l.document_id WHERE d.document_type='TRANSFER' AND d.status IN ('APPROVED','POSTED') ORDER BY l.id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new TransferLineFact(rs.getLong(1), rs.getLong(2)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取调拨行失败：" + e.getMessage(), e);
        }
    }

    public List<TransitBalanceFact> transitBalances(Connection connection) {
        List<TransitBalanceFact> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT b.sku_id,b.quantity_scaled FROM biz_stock_balance b JOIN biz_warehouse w ON w.id=b.warehouse_id WHERE w.code='SYS-TRANSIT' ORDER BY b.sku_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new TransitBalanceFact(rs.getLong(1), rs.getLong(2)));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("独立复算读取在途余额失败：" + e.getMessage(), e);
        }
    }

    public long ledgerWithoutCostEntry(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM biz_stock_ledger l LEFT JOIN biz_cost_entry e ON e.document_line_id=l.document_line_id AND e.direction=l.direction AND e.status='READY' WHERE e.id IS NULL");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("独立复算读取缺成本流水失败：" + e.getMessage(), e);
        }
    }
}

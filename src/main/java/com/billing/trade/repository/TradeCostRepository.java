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

/** P3-B 成本池、FIFO 层、成本分录与调整访问；写操作由 Service 事务包裹。 */
public final class TradeCostRepository {

    private final ConnectionManager connections;

    public TradeCostRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    // ============================ config ============================

    public String algorithm(long skuId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT algorithm FROM biz_cost_config WHERE sku_id=?")) {
            ps.setLong(1, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "MOVING_AVERAGE";
            }
        } catch (SQLException e) {
            throw new DbException("读取成本算法失败：" + e.getMessage(), e);
        }
    }

    public int algorithmVersion(long skuId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT algorithm_version FROM biz_cost_config WHERE sku_id=?")) {
            ps.setLong(1, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 1;
            }
        } catch (SQLException e) {
            throw new DbException("读取成本算法版本失败：" + e.getMessage(), e);
        }
    }

    public void upsertConfig(long skuId, String algorithm, int version) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_config(sku_id,algorithm,algorithm_version,updated_at) VALUES(?,?,?,?) ON CONFLICT(sku_id) DO UPDATE SET algorithm=excluded.algorithm,algorithm_version=excluded.algorithm_version,updated_at=excluded.updated_at")) {
            ps.setLong(1, skuId);
            ps.setString(2, algorithm);
            ps.setInt(3, version);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("保存成本算法失败：" + e.getMessage(), e);
        }
    }

    public boolean hasCostStock(long skuId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT (SELECT IFNULL(SUM(quantity_scaled),0) FROM biz_cost_pool WHERE sku_id=?) + (SELECT IFNULL(SUM(remaining_quantity_scaled),0) FROM biz_cost_layer WHERE sku_id=?)")) {
            ps.setLong(1, skuId);
            ps.setLong(2, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        } catch (SQLException e) {
            throw new DbException("检查成本库存失败：" + e.getMessage(), e);
        }
    }

    // ============================ pool ============================

    public void ensurePool(long skuId, long warehouseId, String algorithm, int version) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_pool(sku_id,warehouse_id,quantity_scaled,amount_minor,algorithm,algorithm_version,updated_at) VALUES(?,?,0,0,?,?,?) ON CONFLICT(sku_id,warehouse_id) DO NOTHING")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            ps.setString(3, algorithm);
            ps.setInt(4, version);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("初始化成本池失败：" + e.getMessage(), e);
        }
    }

    public Optional<Pool> findPool(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,warehouse_id,quantity_scaled,amount_minor,algorithm,algorithm_version FROM biz_cost_pool WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Pool(rs.getLong(1), rs.getLong(2),
                        rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getString(6),
                        rs.getInt(7))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取成本池失败：" + e.getMessage(), e);
        }
    }

    public void addToPool(long skuId, long warehouseId, long deltaQuantity,
                          long deltaAmount) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_pool SET quantity_scaled=quantity_scaled+?,amount_minor=amount_minor+?,updated_at=? WHERE sku_id=? AND warehouse_id=? AND quantity_scaled+?>=0 AND amount_minor+?>=0")) {
            ps.setLong(1, deltaQuantity);
            ps.setLong(2, deltaAmount);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, skuId);
            ps.setLong(5, warehouseId);
            ps.setLong(6, deltaQuantity);
            ps.setLong(7, deltaAmount);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("成本池数量或金额不足，成本操作被拒绝。");
            }
        } catch (SQLException e) {
            throw new DbException("更新成本池失败：" + e.getMessage(), e);
        }
    }

    public void setPoolAlgorithm(long skuId, long warehouseId, String algorithm, int version) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_pool SET algorithm=?,algorithm_version=?,updated_at=? WHERE sku_id=? AND warehouse_id=?")) {
            ps.setString(1, algorithm);
            ps.setInt(2, version);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, skuId);
            ps.setLong(5, warehouseId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("更新成本池算法失败：" + e.getMessage(), e);
        }
    }

    // ============================ layers ============================

    public long insertLayer(long skuId, long warehouseId, String layerType,
                            long sourceDocumentId, long sourceLineId,
                            long quantityScaled, long amountMinor, long unitCostScaled) {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_layer(sku_id,warehouse_id,layer_type,source_document_id,source_line_id,original_quantity_scaled,remaining_quantity_scaled,original_amount_minor,remaining_amount_minor,unit_cost_scaled,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?, 'OPEN', ?,?) ON CONFLICT(source_document_id,source_line_id,warehouse_id,layer_type) DO NOTHING")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            ps.setString(3, layerType);
            ps.setLong(4, sourceDocumentId);
            ps.setLong(5, sourceLineId);
            ps.setLong(6, quantityScaled);
            ps.setLong(7, quantityScaled);
            ps.setLong(8, amountMinor);
            ps.setLong(9, amountMinor);
            ps.setLong(10, unitCostScaled);
            ps.setString(11, now);
            ps.setString(12, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入成本层失败：" + e.getMessage(), e);
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_cost_layer WHERE source_document_id=? AND source_line_id=? AND warehouse_id=? AND layer_type=?")) {
            ps.setLong(1, sourceDocumentId);
            ps.setLong(2, sourceLineId);
            ps.setLong(3, warehouseId);
            ps.setString(4, layerType);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new DbException("成本层写入后无法读取。");
                }
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new DbException("读取成本层失败：" + e.getMessage(), e);
        }
    }

    public Optional<Layer> findLayer(long layerId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,warehouse_id,layer_type,source_document_id,source_line_id,original_quantity_scaled,remaining_quantity_scaled,original_amount_minor,remaining_amount_minor,unit_cost_scaled,status FROM biz_cost_layer WHERE id=?")) {
            ps.setLong(1, layerId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapLayer(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取成本层失败：" + e.getMessage(), e);
        }
    }

    public Optional<Layer> findLayerBySource(long skuId, long warehouseId, String layerType,
                                             long sourceDocumentId, long sourceLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,warehouse_id,layer_type,source_document_id,source_line_id,original_quantity_scaled,remaining_quantity_scaled,original_amount_minor,remaining_amount_minor,unit_cost_scaled,status FROM biz_cost_layer WHERE sku_id=? AND warehouse_id=? AND layer_type=? AND source_document_id=? AND source_line_id=?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            ps.setString(3, layerType);
            ps.setLong(4, sourceDocumentId);
            ps.setLong(5, sourceLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapLayer(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取来源成本层失败：" + e.getMessage(), e);
        }
    }

    public List<Layer> openLayers(long skuId, long warehouseId) {
        List<Layer> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,warehouse_id,layer_type,source_document_id,source_line_id,original_quantity_scaled,remaining_quantity_scaled,original_amount_minor,remaining_amount_minor,unit_cost_scaled,status FROM biz_cost_layer WHERE sku_id=? AND warehouse_id=? AND status='OPEN' AND remaining_quantity_scaled>0 ORDER BY id")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapLayer(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取 FIFO 成本层失败：" + e.getMessage(), e);
        }
    }

    public boolean isTransitWarehouse(long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT 1 FROM biz_warehouse WHERE id=? AND code='SYS-TRANSIT'")) {
            ps.setLong(1, warehouseId);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException e) {
            throw new DbException("检查在途仓失败：" + e.getMessage(), e);
        }
    }

    /** Only the approved parent's actual SHIP facts can fund its receipt; never warehouse FIFO. */
    public List<Layer> transitSourceLayers(long parentId, long parentLineId, long skuId,
                                          long transitWarehouseId, long targetWarehouseId) {
        List<Layer> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("""
                SELECT l.* FROM biz_inventory_move m
                JOIN biz_document p ON p.id=m.parent_document_id
                JOIN biz_document_line pl ON pl.id=m.parent_line_id AND pl.document_id=p.id
                JOIN biz_document child ON child.id=m.child_document_id AND child.status='POSTED'
                JOIN biz_cost_entry e ON e.document_id=m.child_document_id
                    AND e.document_line_id=m.child_line_id AND e.direction='IN' AND e.status='READY'
                JOIN biz_cost_layer l ON l.id=e.source_layer_id
                WHERE m.parent_document_id=? AND m.parent_line_id=? AND m.move_type='SHIP'
                    AND p.document_type='TRANSFER' AND p.status IN ('APPROVED','POSTED')
                    AND pl.sku_id=? AND l.sku_id=pl.sku_id AND e.sku_id=pl.sku_id
                    AND l.warehouse_id=? AND e.warehouse_id=l.warehouse_id
                    AND p.target_warehouse_id=? AND l.layer_type='TRANSFER_IN'
                    AND child.source_document_id=p.id AND child.warehouse_id=p.warehouse_id
                    AND child.target_warehouse_id=l.warehouse_id
                    AND l.source_document_id=m.child_document_id AND l.source_line_id=m.child_line_id
                    AND e.quantity_scaled=m.quantity_scaled AND e.amount_minor=m.cost_minor
                    AND l.original_quantity_scaled=e.quantity_scaled AND l.original_amount_minor=e.amount_minor
                    AND l.status='OPEN' AND l.remaining_quantity_scaled>0
                ORDER BY m.id,l.id
                """)) {
            ps.setLong(1, parentId); ps.setLong(2, parentLineId); ps.setLong(3, skuId);
            ps.setLong(4, transitWarehouseId); ps.setLong(5, targetWarehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapLayer(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取调拨来源成本层失败：" + e.getMessage(), e);
        }
    }

    public Optional<LayerTotals> transitProgress(long parentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT shipped_scaled-received_scaled,in_transit_cost_minor FROM biz_inventory_progress WHERE document_line_id=?")) {
            ps.setLong(1, parentLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new LayerTotals(rs.getLong(1), rs.getLong(2))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取母单在途成本余额失败：" + e.getMessage(), e);
        }
    }

    public Layer latestLayer(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,warehouse_id,layer_type,source_document_id,source_line_id,original_quantity_scaled,remaining_quantity_scaled,original_amount_minor,remaining_amount_minor,unit_cost_scaled,status FROM biz_cost_layer WHERE sku_id=? AND warehouse_id=? AND original_quantity_scaled>0 ORDER BY id DESC LIMIT 1")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapLayer(rs) : null;
            }
        } catch (SQLException e) {
            throw new DbException("读取最近成本层失败：" + e.getMessage(), e);
        }
    }

    public void reduceLayer(long layerId, long quantityScaled, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_layer SET remaining_quantity_scaled=remaining_quantity_scaled-?,remaining_amount_minor=remaining_amount_minor-?,status=CASE WHEN remaining_quantity_scaled-?=0 THEN 'EXHAUSTED' ELSE status END,updated_at=? WHERE id=? AND remaining_quantity_scaled>=? AND remaining_amount_minor>=?")) {
            ps.setLong(1, quantityScaled);
            ps.setLong(2, amountMinor);
            ps.setLong(3, quantityScaled);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, layerId);
            ps.setLong(6, quantityScaled);
            ps.setLong(7, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("成本层剩余数量或金额不足。");
            }
        } catch (SQLException e) {
            throw new DbException("扣减成本层失败：" + e.getMessage(), e);
        }
    }

    public void restoreLayer(long layerId, long quantityScaled, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_layer SET remaining_quantity_scaled=remaining_quantity_scaled+?,remaining_amount_minor=remaining_amount_minor+?,status='OPEN',updated_at=? WHERE id=? AND remaining_quantity_scaled+?<=original_quantity_scaled AND remaining_amount_minor+?<=original_amount_minor")) {
            ps.setLong(1, quantityScaled);
            ps.setLong(2, amountMinor);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, layerId);
            ps.setLong(5, quantityScaled);
            ps.setLong(6, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("成本层恢复超过原始数量或金额。");
            }
        } catch (SQLException e) {
            throw new DbException("恢复成本层失败：" + e.getMessage(), e);
        }
    }

    public void reverseLayer(long layerId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_layer SET remaining_quantity_scaled=0,remaining_amount_minor=0,status='REVERSED',updated_at=? WHERE id=?")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, layerId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("冲销成本层失败：" + e.getMessage(), e);
        }
    }

    /** FIFO 成本调整：正数同时增加原始/剩余金额，负数只减剩余金额。 */
    public void adjustLayerAmount(long layerId, long deltaAmountMinor) {
        if (deltaAmountMinor > 0) {
            try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                    "UPDATE biz_cost_layer SET original_amount_minor=original_amount_minor+?,remaining_amount_minor=remaining_amount_minor+?,updated_at=? WHERE id=?")) {
                ps.setLong(1, deltaAmountMinor);
                ps.setLong(2, deltaAmountMinor);
                ps.setString(3, Formatters.toDb(Formatters.now()));
                ps.setLong(4, layerId);
                if (ps.executeUpdate() != 1) {
                    throw new BusinessException("成本层金额调整失败。");
                }
            } catch (SQLException e) {
                throw new DbException("调整成本层金额失败：" + e.getMessage(), e);
            }
            return;
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_layer SET remaining_amount_minor=remaining_amount_minor+?,updated_at=? WHERE id=? AND remaining_amount_minor+?>=0")) {
            ps.setLong(1, deltaAmountMinor);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, layerId);
            ps.setLong(4, deltaAmountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("成本层金额调整失败。");
            }
        } catch (SQLException e) {
            throw new DbException("调整成本层金额失败：" + e.getMessage(), e);
        }
    }

    // ============================ reconciliation ============================

    public List<Pool> allPools() {
        List<Pool> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,sku_id,warehouse_id,quantity_scaled,amount_minor,algorithm,algorithm_version FROM biz_cost_pool ORDER BY sku_id,warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Pool(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                        rs.getLong(4), rs.getLong(5), rs.getString(6), rs.getInt(7)));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取成本池列表失败：" + e.getMessage(), e);
        }
    }

    /** Report read: exclude unauthorized warehouses in SQL before any result is materialized. */
    public List<Pool> costPoolsForOperator(long operatorId) {
        List<Pool> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT cp.id,cp.sku_id,cp.warehouse_id,cp.quantity_scaled,cp.amount_minor,"
                        + "cp.algorithm,cp.algorithm_version FROM biz_cost_pool cp "
                        + "JOIN biz_warehouse w ON w.id=cp.warehouse_id "
                        + "WHERE w.code<>'SYS-TRANSIT' AND EXISTS "
                        + "(SELECT 1 FROM biz_operator_warehouse_permission p "
                        + "WHERE p.operator_id=? AND p.warehouse_id=cp.warehouse_id "
                        + "AND p.operation='COST' AND p.allowed=1) "
                        + "ORDER BY cp.sku_id,cp.warehouse_id")) {
            ps.setLong(1, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Pool(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5), rs.getString(6), rs.getInt(7)));
                }
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new DbException("读取授权范围内成本池失败：" + e.getMessage(), e);
        }
    }

    public List<StockPair> stockPairs() {        List<StockPair> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT sku_id,warehouse_id,quantity_scaled FROM biz_stock_balance ORDER BY sku_id,warehouse_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new StockPair(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取库存成本对账数据失败：" + e.getMessage(), e);
        }
    }

    public LayerTotals layerTotals(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(remaining_quantity_scaled),0),IFNULL(SUM(remaining_amount_minor),0) FROM biz_cost_layer WHERE sku_id=? AND warehouse_id=? AND status='OPEN'")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new LayerTotals(0, 0);
                }
                return new LayerTotals(rs.getLong(1), rs.getLong(2));
            }
        } catch (SQLException e) {
            throw new DbException("读取成本层汇总失败：" + e.getMessage(), e);
        }
    }

    public long readyEntryNetAmount(long skuId, long warehouseId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_cost_entry WHERE sku_id=? AND warehouse_id=? AND status='READY'")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("汇总成本分录净额失败：" + e.getMessage(), e);
        }
    }

    // ============================ entries ============================

    public Optional<Long> findEntryId(long documentLineId, String direction, int version) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_cost_entry WHERE document_line_id=? AND direction=? AND algorithm_version=?")) {
            ps.setLong(1, documentLineId);
            ps.setString(2, direction);
            ps.setInt(3, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取成本分录失败：" + e.getMessage(), e);
        }
    }

    public long insertEntry(long documentId, long documentLineId, long skuId,
                            long warehouseId, String direction, long quantityScaled,
                            long amountMinor, long unitCostScaled, String algorithm,
                            int version, Long sourceDocumentId, Long sourceLineId,
                            Long sourceLayerId, String eventId) {
        return insertEntry(documentId, documentLineId, skuId, warehouseId, direction,
                quantityScaled, amountMinor, unitCostScaled, algorithm, version,
                sourceDocumentId, sourceLineId, sourceLayerId, "SOURCE", null, eventId);
    }

    public long insertEntry(long documentId, long documentLineId, long skuId,
                            long warehouseId, String direction, long quantityScaled,
                            long amountMinor, long unitCostScaled, String algorithm,
                            int version, Long sourceDocumentId, Long sourceLineId,
                            Long sourceLayerId, String costBasis, String fallbackReason,
                            String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_entry(document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,amount_minor,unit_cost_scaled,algorithm,algorithm_version,source_document_id,source_line_id,source_layer_id,cost_basis,fallback_reason,status,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'READY', ?,?)")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            ps.setLong(3, skuId);
            ps.setLong(4, warehouseId);
            ps.setString(5, direction);
            ps.setLong(6, quantityScaled);
            ps.setLong(7, amountMinor);
            ps.setLong(8, unitCostScaled);
            ps.setString(9, algorithm);
            ps.setInt(10, version);
            setNullableLong(ps, 11, sourceDocumentId);
            setNullableLong(ps, 12, sourceLineId);
            setNullableLong(ps, 13, sourceLayerId);
            ps.setString(14, costBasis);
            ps.setString(15, fallbackReason);
            ps.setString(16, eventId);
            ps.setString(17, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入成本分录失败：" + e.getMessage(), e);
        }
    }

    public void insertEntryLayer(long entryId, long layerId, long quantityScaled,
                                 long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_entry_layer(cost_entry_id,layer_id,quantity_scaled,amount_minor) VALUES(?,?,?,?)")) {
            ps.setLong(1, entryId);
            ps.setLong(2, layerId);
            ps.setLong(3, quantityScaled);
            ps.setLong(4, amountMinor);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入成本耗层明细失败：" + e.getMessage(), e);
        }
    }

    public List<Entry> recentEntries(int limit) {
        List<Entry> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,amount_minor,unit_cost_scaled,algorithm,algorithm_version,source_document_id,source_line_id,source_layer_id,cost_basis,fallback_reason,status,business_event_id FROM biz_cost_entry ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Entry(rs.getLong("id"), rs.getLong("document_id"),
                            rs.getLong("document_line_id"), rs.getLong("sku_id"),
                            rs.getLong("warehouse_id"), rs.getString("direction"),
                            rs.getLong("quantity_scaled"), rs.getLong("amount_minor"),
                            rs.getLong("unit_cost_scaled"), rs.getString("algorithm"),
                            rs.getInt("algorithm_version"), nullableLong(rs, "source_document_id"),
                            nullableLong(rs, "source_line_id"),
                            nullableLong(rs, "source_layer_id"), rs.getString("cost_basis"),
                            rs.getString("fallback_reason"), rs.getString("status"),
                            rs.getString("business_event_id")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取最近成本分录失败：" + e.getMessage(), e);
        }
    }

    // Cost authority does not independently authorize navigation to source documents.
    private static final String VISIBLE_COST_ENTRIES = """
            SELECT e.id,e.document_id,e.document_line_id,e.sku_id,e.warehouse_id,
                   e.direction,e.quantity_scaled,e.amount_minor,e.unit_cost_scaled,
                   e.algorithm,e.algorithm_version,e.cost_basis,e.fallback_reason,e.status,
                   s.id AS source_document_id,sl.id AS source_line_id,cl.id AS source_layer_id,
                   NULL AS business_event_id
            FROM biz_cost_entry e JOIN biz_warehouse w ON w.id=e.warehouse_id
            JOIN visible_documents d ON d.id=e.document_id
            LEFT JOIN visible_documents s ON s.id=e.source_document_id
            LEFT JOIN biz_document_line sl ON sl.id=e.source_line_id AND sl.document_id=s.id
            LEFT JOIN biz_cost_layer cl ON cl.id=e.source_layer_id
                 AND cl.source_document_id IN (SELECT id FROM visible_documents)
                 AND cl.warehouse_id IN (SELECT warehouse_id FROM detail_warehouses)
            WHERE w.code<>'SYS-TRANSIT' AND EXISTS (
                SELECT 1 FROM biz_operator_warehouse_permission p JOIN actor a ON a.id=p.operator_id
                WHERE p.warehouse_id=e.warehouse_id AND p.operation='COST' AND p.allowed=1)
            """;

    /** GUI cost history: apply COST and document scope in SQL before LIMIT. */
    public List<Entry> recentCostEntriesForOperator(long operatorId, int limit) {
        List<Entry> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + VISIBLE_COST_ENTRIES + " ORDER BY e.id DESC LIMIT ?")) {
            ps.setLong(1, operatorId);
            ps.setInt(2, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapEntry(rs));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new DbException("读取授权范围内成本分录失败：" + e.getMessage(), e);
        }
    }

    /** Document drill-down may contain multiple warehouses; never reveal a foreign cost row. */
    public List<Entry> costEntriesForOperatorDocument(long operatorId, long documentId) {
        List<Entry> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                InventoryLinkScope.SQL + VISIBLE_COST_ENTRIES + " AND e.document_id=? ORDER BY e.id")) {
            ps.setLong(1, operatorId);
            ps.setLong(2, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapEntry(rs));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new DbException("读取授权范围内单据成本分录失败：" + e.getMessage(), e);
        }
    }

    public List<Layer> visibleOpenLayers(long operatorId, long skuId, long warehouseId) {
        var result = new ArrayList<Layer>();
        try (var ps = connections.writeConnection().prepareStatement(InventoryLinkScope.SQL + """
                SELECT l.* FROM biz_cost_layer l WHERE l.sku_id=? AND l.warehouse_id=?
                  AND l.status='OPEN' AND l.remaining_quantity_scaled>0
                  AND l.source_document_id IN (SELECT id FROM visible_documents)
                ORDER BY l.id
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, skuId);
            ps.setLong(3, warehouseId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapLayer(rs));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw new DbException("读取授权成本层失败。", e);
        }
    }

    public List<Entry> entriesForDocument(long documentId) {        List<Entry> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,amount_minor,unit_cost_scaled,algorithm,algorithm_version,source_document_id,source_line_id,source_layer_id,cost_basis,fallback_reason,status,business_event_id FROM biz_cost_entry WHERE document_id=? ORDER BY id")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapEntry(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取单据成本分录失败：" + e.getMessage(), e);
        }
    }

    public List<EntryLayer> entryLayers(long entryId) {
        List<EntryLayer> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,cost_entry_id,layer_id,quantity_scaled,amount_minor FROM biz_cost_entry_layer WHERE cost_entry_id=? ORDER BY id")) {
            ps.setLong(1, entryId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new EntryLayer(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5)));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取成本耗层明细失败：" + e.getMessage(), e);
        }
    }

    public Optional<Entry> findOutEntry(long documentId, long documentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,amount_minor,unit_cost_scaled,algorithm,algorithm_version,source_document_id,source_line_id,source_layer_id,cost_basis,fallback_reason,status,business_event_id FROM biz_cost_entry WHERE document_id=? AND document_line_id=? AND direction='OUT' ORDER BY id LIMIT 1")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapEntry(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取来源出库成本失败：" + e.getMessage(), e);
        }
    }

    public void markEntryReversed(long entryId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_cost_entry SET status='REVERSED' WHERE id=?")) {
            ps.setLong(1, entryId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("标记成本分录取反失败：" + e.getMessage(), e);
        }
    }

    // ============================ adjustment ============================

    public long insertAdjustment(long skuId, long warehouseId, long amountMinor, String reason,
                                 LocalDate date, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_cost_adjustment(sku_id,warehouse_id,amount_minor,reason,period_key,operator_id,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            ps.setLong(3, amountMinor);
            ps.setString(4, reason);
            ps.setString(5, Formatters.monthKey(date));
            ps.setLong(6, operatorId);
            ps.setString(7, eventId);
            ps.setString(8, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入成本调整失败：" + e.getMessage(), e);
        }
    }

    private Layer mapLayer(ResultSet rs) throws SQLException {
        return new Layer(rs.getLong("id"), rs.getLong("sku_id"), rs.getLong("warehouse_id"),
                rs.getString("layer_type"), rs.getLong("source_document_id"),
                rs.getLong("source_line_id"), rs.getLong("original_quantity_scaled"),
                rs.getLong("remaining_quantity_scaled"), rs.getLong("original_amount_minor"),
                rs.getLong("remaining_amount_minor"), rs.getLong("unit_cost_scaled"),
                rs.getString("status"));
    }

    private Entry mapEntry(ResultSet rs) throws SQLException {
        return new Entry(rs.getLong("id"), rs.getLong("document_id"),
                rs.getLong("document_line_id"), rs.getLong("sku_id"),
                rs.getLong("warehouse_id"), rs.getString("direction"),
                rs.getLong("quantity_scaled"), rs.getLong("amount_minor"),
                rs.getLong("unit_cost_scaled"), rs.getString("algorithm"),
                rs.getInt("algorithm_version"), nullableLong(rs, "source_document_id"),
                nullableLong(rs, "source_line_id"), nullableLong(rs, "source_layer_id"),
                rs.getString("cost_basis"), rs.getString("fallback_reason"),
                rs.getString("status"), rs.getString("business_event_id"));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record Pool(long id, long skuId, long warehouseId, long quantityScaled,
                       long amountMinor, String algorithm, int algorithmVersion) {
    }

    public record Layer(long id, long skuId, long warehouseId, String layerType,
                        long sourceDocumentId, long sourceLineId,
                        long originalQuantityScaled, long remainingQuantityScaled,
                        long originalAmountMinor, long remainingAmountMinor,
                        long unitCostScaled, String status) {
    }

    public record Entry(long id, long documentId, long documentLineId, long skuId,
                        long warehouseId, String direction, long quantityScaled,
                        long amountMinor, long unitCostScaled, String algorithm,
                        int algorithmVersion, Long sourceDocumentId, Long sourceLineId,
                        Long sourceLayerId, String costBasis, String fallbackReason,
                        String status, String businessEventId) {
    }

    public record EntryLayer(long id, long entryId, long layerId, long quantityScaled,
                             long amountMinor) {
    }

    public record StockPair(long skuId, long warehouseId, long quantityScaled) {
    }

    public record LayerTotals(long quantityScaled, long amountMinor) {
    }
}

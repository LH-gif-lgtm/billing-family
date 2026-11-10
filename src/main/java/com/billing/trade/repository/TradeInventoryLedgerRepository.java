package com.billing.trade.repository;

import com.billing.db.DbException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Read-only unified inventory ledger over the V17 read-model views. Overview filtering
 * and pagination are performed on the read model after a single view scan; movement
 * pagination stays in SQL. Every statement is one fixed literal with bound values.
 */
public final class TradeInventoryLedgerRepository {

    public record Filter(String keyword, Long warehouseId, String categoryCode, String status,
                         Long minQuantityScaled, Long maxQuantityScaled,
                         Long minAmountMinor, Long maxAmountMinor, boolean includeZero) {
        public static Filter empty() {
            return new Filter(null, null, null, null, null, null, null, null, true);
        }
    }

    public record OverviewRow(long skuId, long warehouseId, String skuCode, String spec,
                              String unitCode, String goodsCode, String goodsName,
                              String categoryCode, String categoryName, String barcode,
                              String warehouseCode, String warehouseName,
                              long onHandScaled, long reservedScaled, long availableScaled,
                              long inTransitScaled, long pendingInspectionScaled,
                              long damagedScaled, long unsaleableScaled,
                              long costQuantityScaled, long costAmountMinor,
                              long unitCostScaled, String status) {
    }

    public record OverviewPage(List<OverviewRow> rows, long total) {
    }

    public record InventoryLedgerRow(Long id, Long documentId, Long documentLineId,
                                     String documentNo, String documentType,
                                     String documentSubtype, String documentStatus,
                                     String documentDate, String remark, String direction,
                                     long quantityScaled, long unitCostScaled,
                                     long amountMinor, String skuCode, String warehouseCode,
                                     String warehouseName, String parentDocumentNo,
                                     Long sourceDocumentId, Long sourceQualityId,
                                     String operatorCode, String operatorName,
                                     String createdAt) {
    }

    public record InventoryLedgerPage(List<InventoryLedgerRow> rows, long total) {
    }

    public record CategoryRow(long id, String code, String name, String status) {
    }

    public record SkuHeader(long skuId, String skuCode, String spec, String unitCode,
                            String goodsCode, String goodsName, String categoryCode,
                            String categoryName, String skuStatus, String goodsStatus,
                            String barcode) {
    }

    public record SkuDocumentRow(long documentId, String documentNo, String documentType,
                                 String documentSubtype, String status, String documentDate,
                                 long quantityScaled, String warehouseCode, String parentNo) {
    }

    public record SkuQualityRow(long qualityId, String returnDocumentNo, String status,
                                long quantityScaled, long scrappedScaled,
                                String currentWarehouseCode) {
    }

    public record SkuProgressRow(long documentId, String documentNo, long skuId,
                                 long shippedScaled, long receivedScaled,
                                 long inTransitScaled, long inTransitCostMinor) {
    }

    public record SkuCard(SkuHeader header, List<OverviewRow> warehouses,
                          List<SkuDocumentRow> documents, List<SkuQualityRow> qualities,
                          List<SkuProgressRow> transitProgress) {
    }

    /** SQL-side filtered page; the fixed query binds every filter as a SQL value. */
    public OverviewPage overviewPage(Connection connection, Filter filter, int offset, int limit) {
        return overviewPage(connection, filter, null, offset, limit);
    }

    public OverviewPage overviewPage(Connection connection, Filter filter, Long operatorId,
                                     int offset, int limit) {
        Filter f = filter == null ? Filter.empty() : filter;
        String status = blankToNull(f.status());
        if ("COST_MISSING".equals(status)) {
            status = "M";
        } else if ("COST_MISMATCH".equals(status)) {
            status = "X";
        }
        List<Object[]> raw = new ArrayList<>();
        long[] total = {0L};
        try {
            new TradeInventoryOverviewQuery().page(connection,
                    operatorId, f.warehouseId(), f.keyword(), f.categoryCode(), status,
                    f.includeZero() ? 1 : 0, f.minQuantityScaled(), f.maxQuantityScaled(),
                    f.minAmountMinor(), f.maxAmountMinor(), limit, offset, raw, total);
        } catch (Exception e) {
            throw new DbException("读取统一库存总览失败：" + e.getMessage(), e);
        }
        List<OverviewRow> rows = new ArrayList<>(raw.size());
        for (Object[] value : raw) {
            rows.add(mapArray(value));
        }
        return new OverviewPage(rows, total[0]);
    }

    public List<OverviewRow> overviewForSku(Connection connection, long skuId, long operatorId) {
        List<Object[]> raw = new ArrayList<>();
        try {
            new TradeInventoryOverviewQuery().forSku(connection, skuId, operatorId, raw);
        } catch (Exception e) {
            throw new DbException("读取 SKU 库存分布失败：" + e.getMessage(), e);
        }
        List<OverviewRow> rows = new ArrayList<>(raw.size());
        for (Object[] value : raw) {
            rows.add(mapArray(value));
        }
        return rows;
    }

    public long totalQuantity(Connection connection, long operatorId) {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT COALESCE(SUM(b.quantity_scaled),0)
                FROM biz_stock_balance b JOIN biz_warehouse w ON w.id=b.warehouse_id
                WHERE w.code<>'SYS-TRANSIT' AND EXISTS (
                    SELECT 1 FROM biz_operator_warehouse_permission p
                    WHERE p.operator_id=? AND p.warehouse_id=b.warehouse_id
                      AND p.operation='OVERVIEW' AND p.allowed=1)
                """)) {
            ps.setLong(1, operatorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new DbException("读取授权仓库存总量失败。", e);
        }
    }

    private static OverviewRow mapArray(Object[] value) {
        return new OverviewRow((Long) value[0], (Long) value[1], (String) value[2],
                (String) value[3], (String) value[4], (String) value[5], (String) value[6],
                (String) value[7], (String) value[8], (String) value[9], (String) value[10],
                (String) value[11], (Long) value[12], 0L, (Long) value[12],
                (Long) value[13], (Long) value[14], (Long) value[15], (Long) value[16],
                (Long) value[17], (Long) value[18], (Long) value[19], (String) value[20]);
    }

    private static OverviewRow mapOverview(ResultSet rs) throws SQLException {
        return new OverviewRow(rs.getLong("sku_id"), rs.getLong("warehouse_id"),
                rs.getString("sku_code"), rs.getString("spec"), rs.getString("unit_code"),
                rs.getString("goods_code"), rs.getString("goods_name"),
                rs.getString("category_code"), rs.getString("category_name"),
                rs.getString("barcode"), rs.getString("warehouse_code"),
                rs.getString("warehouse_name"), rs.getLong("on_hand"), 0L,
                rs.getLong("on_hand"), rs.getLong("in_transit"),
                rs.getLong("pending_inspection"), rs.getLong("damaged"),
                rs.getLong("unsaleable"), rs.getLong("cost_quantity"),
                rs.getLong("cost_amount"), rs.getLong("unit_cost"),
                rs.getString("stock_status"));
    }

    public SkuHeader skuHeader(Connection connection, long skuId) {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT s.id,s.sku_code,s.spec,u.code unit_code,g.code goods_code,g.name goods_name,c.code category_code,c.name category_name,s.status sku_status,g.status goods_status,(SELECT bc.barcode FROM biz_sku_barcode bc WHERE bc.sku_id=s.id AND bc.is_default=1 LIMIT 1) barcode FROM biz_sku s JOIN biz_goods g ON g.id=s.goods_id JOIN biz_unit u ON u.id=s.base_unit_id LEFT JOIN biz_goods_category c ON c.id=g.category_id WHERE s.id=?")) {
            ps.setLong(1, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new SkuHeader(rs.getLong("id"), rs.getString("sku_code"),
                        rs.getString("spec"), rs.getString("unit_code"),
                        rs.getString("goods_code"), rs.getString("goods_name"),
                        rs.getString("category_code"), rs.getString("category_name"),
                        rs.getString("sku_status"), rs.getString("goods_status"),
                        rs.getString("barcode"));
            }
        } catch (SQLException e) {
            throw new DbException("读取 SKU 卡片失败：" + e.getMessage(), e);
        }
    }

    public List<CategoryRow> categories(Connection connection) {
        List<CategoryRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT id,code,name,status FROM biz_goods_category ORDER BY code");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new CategoryRow(rs.getLong("id"), rs.getString("code"),
                        rs.getString("name"), rs.getString("status")));
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("读取商品分类失败：" + e.getMessage(), e);
        }
    }

    public List<SkuDocumentRow> documentsForSku(Connection connection, long skuId, long operatorId,
                                               int limit) {
        List<SkuDocumentRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(InventoryLinkScope.SQL +
                """
                SELECT d.id,d.document_no,d.document_type,d.document_subtype,d.status,d.document_date,
                       SUM(l.quantity_scaled) quantity_scaled,w.code warehouse_code,p.document_no parent_no
                FROM visible_documents v JOIN biz_document d ON d.id=v.id
                JOIN biz_document_line l ON l.document_id=d.id
                JOIN biz_warehouse w ON w.id=d.warehouse_id AND w.code<>'SYS-TRANSIT'
                LEFT JOIN biz_document p ON p.id=d.source_document_id
                WHERE l.sku_id=? AND d.status IN ('APPROVED','POSTED','VOIDED')
                GROUP BY d.id ORDER BY d.document_date DESC,d.id DESC LIMIT ?
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, skuId);
            ps.setInt(3, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new SkuDocumentRow(rs.getLong("id"), rs.getString("document_no"),
                            rs.getString("document_type"), rs.getString("document_subtype"),
                            rs.getString("status"), rs.getString("document_date"),
                            rs.getLong("quantity_scaled"), rs.getString("warehouse_code"),
                            rs.getString("parent_no")));
                }
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("读取 SKU 关联单据失败：" + e.getMessage(), e);
        }
    }

    public List<SkuQualityRow> qualitiesForSku(Connection connection, long skuId, long operatorId) {
        List<SkuQualityRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(InventoryLinkScope.SQL +
                """
                SELECT q.id,q.return_document_id,d.document_no return_no,q.status,q.quantity_scaled,
                       COALESCE((SELECT SUM(s.quantity_scaled) FROM biz_quality_scrap s
                                 WHERE s.quality_id=q.id AND s.status='ACTIVE'
                                   AND s.document_id IN (SELECT id FROM visible_documents)),0) scrapped,
                       w.code warehouse_code
                FROM visible_quality v JOIN biz_return_quality q ON q.id=v.id
                JOIN biz_document d ON d.id=q.return_document_id
                JOIN biz_warehouse w ON w.id=q.current_warehouse_id AND w.code<>'SYS-TRANSIT'
                WHERE q.sku_id=?
                ORDER BY q.id DESC
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new SkuQualityRow(rs.getLong("id"), rs.getString("return_no"),
                            rs.getString("status"), rs.getLong("quantity_scaled"),
                            rs.getLong("scrapped"), rs.getString("warehouse_code")));
                }
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("读取 SKU 质量记录失败：" + e.getMessage(), e);
        }
    }

    public List<SkuProgressRow> transitProgressForSku(Connection connection, long skuId,
                                                     long operatorId, boolean canCost) {
        List<SkuProgressRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(InventoryLinkScope.SQL +
                """
                , cost AS (
                    SELECT p.warehouse_id FROM biz_operator_warehouse_permission p
                    JOIN actor a ON a.id=p.operator_id WHERE p.operation='COST' AND p.allowed=1
                )
                SELECT d.id document_id,d.document_no,p.shipped_scaled,p.received_scaled,
                       p.shipped_scaled-p.received_scaled in_transit,
                       CASE WHEN ?=1 AND d.warehouse_id IN cost AND d.target_warehouse_id IN cost
                            THEN p.in_transit_cost_minor ELSE 0 END in_transit_cost_minor
                FROM biz_inventory_progress p JOIN biz_document_line l ON l.id=p.document_line_id
                JOIN biz_document d ON d.id=l.document_id
                WHERE l.sku_id=? AND d.document_type='TRANSFER' AND d.status IN ('APPROVED','POSTED')
                  AND p.shipped_scaled>p.received_scaled
                  AND d.id IN (SELECT id FROM visible_documents)
                ORDER BY d.id DESC
                """)) {
            ps.setLong(1, operatorId);
            ps.setInt(2, canCost ? 1 : 0);
            ps.setLong(3, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new SkuProgressRow(rs.getLong("document_id"),
                            rs.getString("document_no"), skuId,
                            rs.getLong("shipped_scaled"), rs.getLong("received_scaled"),
                            rs.getLong("in_transit"), rs.getLong("in_transit_cost_minor")));
                }
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("读取 SKU 在途进度失败：" + e.getMessage(), e);
        }
    }

    public InventoryLedgerPage ledger(Connection connection, long operatorId, long skuId, long warehouseId,
                                      String documentNo, String documentType, String direction,
                                      String fromDate, String toDate, int offset, int limit) {
        String pattern = likePattern(documentNo);
        String type = blankToNull(documentType);
        String dir = blankToNull(direction);
        String from = blankToNull(fromDate);
        String to = blankToNull(toDate);
        try (PreparedStatement ps = connection.prepareStatement(InventoryLinkScope.SQL + """
                , projected AS (
                    SELECT l.id AS sort_id,
                           CASE WHEN v.id IS NOT NULL THEN l.id END AS id,
                           v.id AS document_id,
                           CASE WHEN v.id IS NOT NULL THEN l.document_line_id END AS document_line_id,
                           CASE WHEN v.id IS NOT NULL THEN l.document_no END AS document_no,
                           l.document_type,
                           CASE WHEN v.id IS NOT NULL THEN l.document_subtype END AS document_subtype,
                           CASE WHEN v.id IS NOT NULL THEN l.document_status END AS document_status,
                           l.document_date,
                           CASE WHEN v.id IS NOT NULL THEN l.remark END AS remark,
                           l.direction,l.quantity_scaled,
                           CASE WHEN v.id IS NOT NULL AND c.warehouse_id IS NOT NULL
                                THEN l.unit_cost_scaled END AS unit_cost_scaled,
                           CASE WHEN v.id IS NOT NULL AND c.warehouse_id IS NOT NULL
                                THEN l.amount_minor END AS amount_minor,
                           l.sku_code,l.warehouse_code,l.warehouse_name,
                           CASE WHEN v.id IS NOT NULL AND p.id IS NOT NULL THEN l.parent_document_no END AS parent_document_no,
                           CASE WHEN v.id IS NOT NULL THEN p.id END AS source_document_id,
                           CASE WHEN v.id IS NOT NULL THEN q.id END AS source_quality_id,
                           CASE WHEN v.id IS NOT NULL THEN l.operator_code END AS operator_code,
                           CASE WHEN v.id IS NOT NULL THEN l.operator_name END AS operator_name,
                           l.created_at
                    FROM v_inventory_ledger l
                    LEFT JOIN visible_documents v ON v.id=l.document_id
                    LEFT JOIN visible_documents p ON p.id=l.source_document_id
                    LEFT JOIN visible_quality q ON q.id=l.source_quality_id
                    LEFT JOIN biz_operator_warehouse_permission c ON c.warehouse_id=l.warehouse_id
                        AND c.operator_id=(SELECT id FROM actor) AND c.operation='COST' AND c.allowed=1
                        AND EXISTS (SELECT 1 FROM grants WHERE module='INVENTORY' AND operation='COST')
                    WHERE l.sku_id=? AND l.warehouse_id=?
                      AND EXISTS (SELECT 1 FROM grants WHERE module='INVENTORY' AND operation='LEDGER')
                      AND EXISTS (
                        SELECT 1 FROM biz_operator_warehouse_permission w JOIN actor a ON a.id=w.operator_id
                        JOIN biz_warehouse wh ON wh.id=w.warehouse_id AND wh.code<>'SYS-TRANSIT'
                        WHERE w.warehouse_id=l.warehouse_id AND w.operation='LEDGER' AND w.allowed=1
                      )
                ), filtered AS (
                    SELECT * FROM projected
                    WHERE (? IS NULL OR document_no LIKE ? ESCAPE '\\'
                                     OR parent_document_no LIKE ? ESCAPE '\\')
                      AND (? IS NULL OR document_type=?) AND (? IS NULL OR direction=?)
                      AND (? IS NULL OR document_date>=?) AND (? IS NULL OR document_date<=?)
                ), page AS (
                    SELECT * FROM filtered ORDER BY sort_id DESC LIMIT ? OFFSET ?
                )
                SELECT page.*, totals.total_count
                FROM (SELECT COUNT(*) AS total_count FROM filtered) totals
                LEFT JOIN page ON TRUE ORDER BY page.sort_id DESC
                """)) {
            ps.setLong(1, operatorId);
            ps.setLong(2, skuId);
            ps.setLong(3, warehouseId);
            ps.setString(4, pattern);
            ps.setString(5, pattern);
            ps.setString(6, pattern);
            ps.setString(7, type);
            ps.setString(8, type);
            ps.setString(9, dir);
            ps.setString(10, dir);
            ps.setString(11, from);
            ps.setString(12, from);
            ps.setString(13, to);
            ps.setString(14, to);
            ps.setInt(15, limit);
            ps.setInt(16, offset);
            List<InventoryLedgerRow> rows = new ArrayList<>();
            long total = 0L;
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    total = rs.getLong("total_count");
                    if (nullableLong(rs, "sort_id") == null) continue;
                    rows.add(new InventoryLedgerRow(nullableLong(rs, "id"),
                            nullableLong(rs, "document_id"), nullableLong(rs, "document_line_id"),
                            rs.getString("document_no"), rs.getString("document_type"),
                            rs.getString("document_subtype"),
                            rs.getString("document_status"), rs.getString("document_date"),
                            rs.getString("remark"), rs.getString("direction"),
                            rs.getLong("quantity_scaled"), rs.getLong("unit_cost_scaled"),
                            rs.getLong("amount_minor"), rs.getString("sku_code"),
                            rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                            rs.getString("parent_document_no"),
                            nullableLong(rs, "source_document_id"),
                            nullableLong(rs, "source_quality_id"),
                            rs.getString("operator_code"), rs.getString("operator_name"),
                            rs.getString("created_at")));
                }
            }
            return new InventoryLedgerPage(rows, total);
        } catch (SQLException e) {
            throw new DbException("读取库存流水失败：" + e.getMessage(), e);
        }
    }

    private static String likePattern(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String escaped = value.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return String.join("", "%", escaped, "%");
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() || "ALL".equalsIgnoreCase(value)
                || "全部".equals(value.strip()) ? null : value.strip();
    }
}

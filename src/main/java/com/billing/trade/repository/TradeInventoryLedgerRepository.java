package com.billing.trade.repository;

import com.billing.db.DbException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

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

    public record InventoryLedgerRow(long id, long documentId, long documentLineId,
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

    public OverviewPage overview(Connection connection, Filter filter, int offset, int limit) {
        Filter f = filter == null ? Filter.empty() : filter;
        List<OverviewRow> all = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM v_inventory_overview");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                all.add(mapOverview(rs));
            }
        } catch (SQLException e) {
            throw new DbException("读取统一库存总览失败：" + e.getMessage(), e);
        }
        List<OverviewRow> filtered = all.stream().filter(row -> matches(row, f)).toList();
        int from = Math.min(Math.max(0, offset), filtered.size());
        int to = Math.min(filtered.size(), from + Math.max(0, limit));
        return new OverviewPage(filtered.subList(from, to), filtered.size());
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

    private static boolean matches(OverviewRow row, Filter f) {
        if (f.warehouseId() != null && row.warehouseId() != f.warehouseId()) {
            return false;
        }
        if (f.keyword() != null && !f.keyword().isBlank()) {
            String key = f.keyword().strip().toLowerCase(Locale.ROOT);
            if (!contains(row.skuCode(), key) && !contains(row.goodsCode(), key)
                    && !contains(row.goodsName(), key) && !contains(row.barcode(), key)) {
                return false;
            }
        }
        if (f.categoryCode() != null && !f.categoryCode().isBlank()) {
            if (!f.categoryCode().equals(row.categoryCode())) {
                return false;
            }
        }
        String status = f.status() == null ? null : f.status().strip().toUpperCase(Locale.ROOT);
        if (status != null && !status.isBlank() && !"ALL".equals(status)) {
            boolean match = switch (status) {
                case "ZERO" -> row.onHandScaled() == 0;
                case "IN_STOCK" -> row.onHandScaled() > 0;
                case "COST_MISSING" -> "COST_MISSING".equals(row.status());
                case "COST_MISMATCH" -> "COST_MISMATCH".equals(row.status());
                case "ANOMALY" -> "COST_MISSING".equals(row.status())
                        || "COST_MISMATCH".equals(row.status());
                case "TRANSIT" -> row.inTransitScaled() > 0;
                default -> true;
            };
            if (!match) {
                return false;
            }
        }
        if (!f.includeZero() && f.status() == null && row.onHandScaled() == 0) {
            return false;
        }
        if (f.minQuantityScaled() != null && row.onHandScaled() < f.minQuantityScaled()) {
            return false;
        }
        if (f.maxQuantityScaled() != null && row.onHandScaled() > f.maxQuantityScaled()) {
            return false;
        }
        if (f.minAmountMinor() != null && row.costAmountMinor() < f.minAmountMinor()) {
            return false;
        }
        return f.maxAmountMinor() == null || row.costAmountMinor() <= f.maxAmountMinor();
    }

    private static boolean contains(String value, String lowerKey) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKey);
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

    public List<SkuDocumentRow> documentsForSku(Connection connection, long skuId, int limit) {
        List<SkuDocumentRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT d.id,d.document_no,d.document_type,d.document_subtype,d.status,d.document_date,SUM(l.quantity_scaled) quantity_scaled,w.code warehouse_code,p.document_no parent_no FROM biz_document d JOIN biz_document_line l ON l.document_id=d.id LEFT JOIN biz_warehouse w ON w.id=d.warehouse_id LEFT JOIN biz_document p ON p.id=d.source_document_id WHERE l.sku_id=? AND d.status IN ('APPROVED','POSTED','VOIDED') GROUP BY d.id ORDER BY d.document_date DESC,d.id DESC LIMIT ?")) {
            ps.setLong(1, skuId);
            ps.setInt(2, Math.max(1, limit));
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

    public List<SkuQualityRow> qualitiesForSku(Connection connection, long skuId) {
        List<SkuQualityRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT q.id,q.return_document_id,d.document_no return_no,q.status,q.quantity_scaled,COALESCE((SELECT SUM(s.quantity_scaled) FROM biz_quality_scrap s WHERE s.quality_id=q.id AND s.status='ACTIVE'),0) scrapped,w.code warehouse_code FROM biz_return_quality q JOIN biz_document d ON d.id=q.return_document_id JOIN biz_warehouse w ON w.id=q.current_warehouse_id WHERE q.sku_id=? ORDER BY q.id DESC")) {
            ps.setLong(1, skuId);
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

    public List<SkuProgressRow> transitProgressForSku(Connection connection, long skuId) {
        List<SkuProgressRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT d.id document_id,d.document_no,p.shipped_scaled,p.received_scaled,p.shipped_scaled-p.received_scaled in_transit,p.in_transit_cost_minor FROM biz_inventory_progress p JOIN biz_document_line l ON l.id=p.document_line_id JOIN biz_document d ON d.id=l.document_id WHERE l.sku_id=? AND d.document_type='TRANSFER' AND d.status IN ('APPROVED','POSTED') AND p.shipped_scaled>p.received_scaled ORDER BY d.id DESC")) {
            ps.setLong(1, skuId);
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

    public InventoryLedgerPage ledger(Connection connection, long skuId, long warehouseId,
                                      String documentNo, String documentType, String direction,
                                      String fromDate, String toDate, int offset, int limit) {
        String pattern = likePattern(documentNo);
        String type = blankToNull(documentType);
        String dir = blankToNull(direction);
        String from = blankToNull(fromDate);
        String to = blankToNull(toDate);
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT *,COUNT(*) OVER() total_count FROM v_inventory_ledger WHERE sku_id=? AND warehouse_id=? AND (? IS NULL OR document_no LIKE ? ESCAPE '\\') AND (? IS NULL OR document_type=?) AND (? IS NULL OR direction=?) AND (? IS NULL OR document_date>=?) AND (? IS NULL OR document_date<=?) ORDER BY id DESC LIMIT ? OFFSET ?")) {
            ps.setLong(1, skuId);
            ps.setLong(2, warehouseId);
            ps.setString(3, pattern);
            ps.setString(4, pattern);
            ps.setString(5, type);
            ps.setString(6, type);
            ps.setString(7, dir);
            ps.setString(8, dir);
            ps.setString(9, from);
            ps.setString(10, from);
            ps.setString(11, to);
            ps.setString(12, to);
            ps.setInt(13, limit);
            ps.setInt(14, offset);
            List<InventoryLedgerRow> rows = new ArrayList<>();
            long total = 0L;
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    total = rs.getLong("total_count");
                    rows.add(new InventoryLedgerRow(rs.getLong("id"),
                            rs.getLong("document_id"), rs.getLong("document_line_id"),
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
        return value == null || value.isBlank() || "ALL".equalsIgnoreCase(value) ? null : value.strip();
    }
}

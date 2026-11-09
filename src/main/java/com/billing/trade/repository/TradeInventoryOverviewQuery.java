package com.billing.trade.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

/** Fixed SQL page query for the unified inventory overview. All filters are bound values. */
final class TradeInventoryOverviewQuery {
    private static final String SCOPED_OVERVIEW = """
            WITH reader(operator_id) AS (VALUES (?)),
                 detail AS (
                     SELECT warehouse_id FROM biz_operator_warehouse_permission, reader
                     WHERE biz_operator_warehouse_permission.operator_id=reader.operator_id
                       AND operation='DETAIL' AND allowed=1),
                 transit AS (
                     SELECT l.sku_id,d.warehouse_id,SUM(p.shipped_scaled-p.received_scaled) quantity
                     FROM biz_inventory_progress p JOIN biz_document_line l ON l.id=p.document_line_id
                     JOIN biz_document d ON d.id=l.document_id
                     WHERE d.document_type='TRANSFER' AND d.status IN ('APPROVED','POSTED')
                       AND p.shipped_scaled>p.received_scaled
                       AND d.warehouse_id IN detail AND d.target_warehouse_id IN detail
                     GROUP BY l.sku_id,d.warehouse_id),
                 scoped_overview AS (
                     SELECT v.*,CASE WHEN reader.operator_id IS NULL THEN v.in_transit
                                     ELSE COALESCE(t.quantity,0) END authorized_transit
                     FROM v_inventory_overview v CROSS JOIN reader
                     LEFT JOIN transit t ON t.sku_id=v.sku_id AND t.warehouse_id=v.warehouse_id
                     WHERE reader.operator_id IS NULL OR v.warehouse_id IN detail)
            """;

    void page(Connection c, Long operatorId, Long wh, String kw, String cat, String st, int z,
              Long minq, Long maxq, Long mina, Long maxa, int limit, int offset,
              List<Object[]> out, long[] total) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                SCOPED_OVERVIEW +
                "SELECT v.*,COUNT(*) OVER() total_count FROM scoped_overview v,json_each(json_array(json_object('w',?,'k',?,'c',?,'s',?,'z',?,'q',?,'Q',?,'a',?,'A',?))) f WHERE (f.value->>'$.w' IS NULL OR v.warehouse_id=f.value->>'$.w') AND (f.value->>'$.k' IS NULL OR instr(lower(v.sku_code||v.goods_code||v.goods_name||COALESCE(v.barcode,'')),lower(f.value->>'$.k'))>0) AND (f.value->>'$.c' IS NULL OR v.category_code=f.value->>'$.c') AND (f.value->>'$.s' IS NULL OR (f.value->>'$.s'='ZERO' AND v.on_hand=0) OR (f.value->>'$.s'='IN_STOCK' AND v.on_hand>0) OR (f.value->>'$.s'='M' AND v.stock_status='COST_MISSING') OR (f.value->>'$.s'='X' AND v.stock_status='COST_MISMATCH') OR (f.value->>'$.s'='ANOMALY' AND v.stock_status IN ('COST_MISSING','COST_MISMATCH')) OR (f.value->>'$.s'='TRANSIT' AND v.authorized_transit>0)) AND (f.value->>'$.z'=1 OR v.on_hand<>0) AND (f.value->>'$.q' IS NULL OR v.on_hand>=f.value->>'$.q') AND (f.value->>'$.Q' IS NULL OR v.on_hand<=f.value->>'$.Q') AND (f.value->>'$.a' IS NULL OR v.cost_amount>=f.value->>'$.a') AND (f.value->>'$.A' IS NULL OR v.cost_amount<=f.value->>'$.A') ORDER BY v.warehouse_code,v.sku_code LIMIT ? OFFSET ?")) {
            ps.setObject(1, operatorId);
            ps.setObject(2, wh);
            ps.setString(3, kw);
            ps.setString(4, cat);
            ps.setString(5, st);
            ps.setInt(6, z);
            ps.setObject(7, minq);
            ps.setObject(8, maxq);
            ps.setObject(9, mina);
            ps.setObject(10, maxa);
            ps.setInt(11, limit);
            ps.setInt(12, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    total[0] = rs.getLong("total_count");
                    out.add(new Object[]{
                            rs.getLong("sku_id"), rs.getLong("warehouse_id"),
                            rs.getString("sku_code"), rs.getString("spec"),
                            rs.getString("unit_code"), rs.getString("goods_code"),
                            rs.getString("goods_name"), rs.getString("category_code"),
                            rs.getString("category_name"), rs.getString("barcode"),
                            rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                            rs.getLong("on_hand"), rs.getLong("authorized_transit"),
                            rs.getLong("pending_inspection"), rs.getLong("damaged"),
                            rs.getLong("unsaleable"), rs.getLong("cost_quantity"),
                            rs.getLong("cost_amount"), rs.getLong("unit_cost"),
                            rs.getString("stock_status")});
                }
            }
        }
    }

    void forSku(Connection c, long skuId, long operatorId, List<Object[]> out) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                SCOPED_OVERVIEW + "SELECT * FROM scoped_overview WHERE sku_id=? ORDER BY warehouse_code")) {
            ps.setLong(1, operatorId);
            ps.setLong(2, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Object[]{
                            rs.getLong("sku_id"), rs.getLong("warehouse_id"),
                            rs.getString("sku_code"), rs.getString("spec"),
                            rs.getString("unit_code"), rs.getString("goods_code"),
                            rs.getString("goods_name"), rs.getString("category_code"),
                            rs.getString("category_name"), rs.getString("barcode"),
                            rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                            rs.getLong("on_hand"), rs.getLong("authorized_transit"),
                            rs.getLong("pending_inspection"), rs.getLong("damaged"),
                            rs.getLong("unsaleable"), rs.getLong("cost_quantity"),
                            rs.getLong("cost_amount"), rs.getLong("unit_cost"),
                            rs.getString("stock_status")});
                }
            }
        }
    }
}

package com.billing.trade.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

/** Fixed SQL page query for the unified inventory overview. All filters are bound values. */
final class TradeInventoryOverviewQuery {
    void page(Connection c, Long wh, String kw, String cat, String st, int z,
              Long minq, Long maxq, Long mina, Long maxa, int limit, int offset,
              List<Object[]> out, long[] total) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT v.*,COUNT(*) OVER() total_count FROM v_inventory_overview v,json_each(json_array(json_object('w',?,'k',?,'c',?,'s',?,'z',?,'q',?,'Q',?,'a',?,'A',?))) f WHERE (f.value->>'$.w' IS NULL OR v.warehouse_id=f.value->>'$.w') AND (f.value->>'$.k' IS NULL OR instr(lower(v.sku_code||v.goods_code||v.goods_name||COALESCE(v.barcode,'')),lower(f.value->>'$.k'))>0) AND (f.value->>'$.c' IS NULL OR v.category_code=f.value->>'$.c') AND (f.value->>'$.s' IS NULL OR (f.value->>'$.s'='ZERO' AND v.stock_status='ZERO') OR (f.value->>'$.s'='IN_STOCK' AND v.on_hand>0) OR (f.value->>'$.s'='M' AND v.stock_status='COST_MISSING') OR (f.value->>'$.s'='X' AND v.stock_status='COST_MISMATCH') OR (f.value->>'$.s'='ANOMALY' AND v.stock_status IN ('COST_MISSING','COST_MISMATCH')) OR (f.value->>'$.s'='TRANSIT' AND v.in_transit>0)) AND (f.value->>'$.z'=1 OR v.on_hand<>0) AND (f.value->>'$.q' IS NULL OR v.on_hand>=f.value->>'$.q') AND (f.value->>'$.Q' IS NULL OR v.on_hand<=f.value->>'$.Q') AND (f.value->>'$.a' IS NULL OR v.cost_amount>=f.value->>'$.a') AND (f.value->>'$.A' IS NULL OR v.cost_amount<=f.value->>'$.A') ORDER BY v.warehouse_code,v.sku_code LIMIT ? OFFSET ?")) {
            ps.setObject(1, wh);
            ps.setString(2, kw);
            ps.setString(3, cat);
            ps.setString(4, st);
            ps.setInt(5, z);
            ps.setObject(6, minq);
            ps.setObject(7, maxq);
            ps.setObject(8, mina);
            ps.setObject(9, maxa);
            ps.setInt(10, limit);
            ps.setInt(11, offset);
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
                            rs.getLong("on_hand"), rs.getLong("in_transit"),
                            rs.getLong("pending_inspection"), rs.getLong("damaged"),
                            rs.getLong("unsaleable"), rs.getLong("cost_quantity"),
                            rs.getLong("cost_amount"), rs.getLong("unit_cost"),
                            rs.getString("stock_status")});
                }
            }
        }
    }

    void forSku(Connection c, long skuId, List<Object[]> out) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM v_inventory_overview WHERE sku_id=? ORDER BY warehouse_code")) {
            ps.setLong(1, skuId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Object[]{
                            rs.getLong("sku_id"), rs.getLong("warehouse_id"),
                            rs.getString("sku_code"), rs.getString("spec"),
                            rs.getString("unit_code"), rs.getString("goods_code"),
                            rs.getString("goods_name"), rs.getString("category_code"),
                            rs.getString("category_name"), rs.getString("barcode"),
                            rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                            rs.getLong("on_hand"), rs.getLong("in_transit"),
                            rs.getLong("pending_inspection"), rs.getLong("damaged"),
                            rs.getLong("unsaleable"), rs.getLong("cost_quantity"),
                            rs.getLong("cost_amount"), rs.getLong("unit_cost"),
                            rs.getString("stock_status")});
                }
            }
        }
    }
}

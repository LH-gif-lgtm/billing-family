package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** 盘点快照行访问。 */
public final class TradeStocktakeRepository {

    private final ConnectionManager connections;

    public TradeStocktakeRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public void insertLine(long documentId, long documentLineId, long skuId, long warehouseId,
                           long bookScaled, long physicalScaled, long differenceScaled,
                           String reason) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_stocktake_line(document_id,document_line_id,sku_id,warehouse_id,book_quantity_scaled,physical_quantity_scaled,difference_scaled,reason,created_at) VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            ps.setLong(3, skuId);
            ps.setLong(4, warehouseId);
            ps.setLong(5, bookScaled);
            ps.setLong(6, physicalScaled);
            ps.setLong(7, differenceScaled);
            if (reason == null) {
                ps.setNull(8, java.sql.Types.VARCHAR);
            } else {
                ps.setString(8, reason);
            }
            ps.setString(9, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入盘点行失败：" + e.getMessage(), e);
        }
    }

    public List<CountLine> lines(long documentId) {
        List<CountLine> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT document_line_id,sku_id,warehouse_id,book_quantity_scaled,physical_quantity_scaled,difference_scaled FROM biz_stocktake_line WHERE document_id=? ORDER BY id")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new CountLine(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5), rs.getLong(6)));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取盘点行失败：" + e.getMessage(), e);
        }
    }

    public record CountLine(long documentLineId, long skuId, long warehouseId,
                            long bookQuantityScaled, long physicalQuantityScaled,
                            long differenceScaled) {
    }
}

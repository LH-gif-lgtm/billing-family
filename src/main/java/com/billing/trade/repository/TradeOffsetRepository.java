package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** 人工应收应付抵销凭据。 */
public final class TradeOffsetRepository {

    private final ConnectionManager connections;

    public TradeOffsetRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(String offsetNo, long partyId, long receivableId, long payableId,
                       long amountMinor, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_offset(offset_no,party_id,receivable_id,payable_id,amount_minor,status,operator_id,business_event_id,created_at) VALUES(?,?,?,?,?, 'POSTED', ?,?,?)")) {
            ps.setString(1, offsetNo);
            ps.setLong(2, partyId);
            ps.setLong(3, receivableId);
            ps.setLong(4, payableId);
            ps.setLong(5, amountMinor);
            ps.setLong(6, operatorId);
            ps.setString(7, eventId);
            ps.setString(8, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入抵销凭据失败：" + e.getMessage(), e);
        }
    }

    public java.util.Optional<Long> findByPair(long receivableId, long payableId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_offset WHERE receivable_id=? AND payable_id=?")) {
            ps.setLong(1, receivableId);
            ps.setLong(2, payableId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? java.util.Optional.of(rs.getLong(1)) : java.util.Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取抵销凭据失败：" + e.getMessage(), e);
        }
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }
}

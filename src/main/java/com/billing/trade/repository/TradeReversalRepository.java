package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** 未分配收付款撤销凭据与反向资金流水。 */
public final class TradeReversalRepository {

    private final ConnectionManager connections;

    public TradeReversalRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertReversal(String no, String sourceType, long sourceId, long amountMinor,
                               String reason, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_fund_reversal(reversal_no,source_type,source_id,amount_minor,status,reason,operator_id,business_event_id,created_at) VALUES(?,?,?,?, 'POSTED', ?,?,?,?)")) {
            ps.setString(1, no);
            ps.setString(2, sourceType);
            ps.setLong(3, sourceId);
            ps.setLong(4, amountMinor);
            ps.setString(5, reason);
            ps.setLong(6, operatorId);
            ps.setString(7, eventId);
            ps.setString(8, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入撤销凭据失败：" + e.getMessage(), e);
        }
    }

    public void insertLedger(long reversalId, long fundAccountId, String direction,
                             long amountMinor, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_fund_reversal_ledger(reversal_id,fund_account_id,direction,amount_minor,business_event_id,created_at) VALUES(?,?,?,?,?,?)")) {
            ps.setLong(1, reversalId);
            ps.setLong(2, fundAccountId);
            ps.setString(3, direction);
            ps.setLong(4, amountMinor);
            ps.setString(5, eventId);
            ps.setString(6, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入撤销资金流水失败：" + e.getMessage(), e);
        }
    }

    public java.util.Optional<Long> findBySource(String sourceType, long sourceId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_fund_reversal WHERE source_type=? AND source_id=?")) {
            ps.setString(1, sourceType);
            ps.setLong(2, sourceId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? java.util.Optional.of(rs.getLong(1)) : java.util.Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取资金冲正记录失败：" + e.getMessage(), e);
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

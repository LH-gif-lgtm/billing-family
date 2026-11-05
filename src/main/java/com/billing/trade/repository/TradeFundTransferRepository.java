package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/** 商贸内部资金转账头与两条资金流水。 */
public final class TradeFundTransferRepository {

    private final ConnectionManager connections;

    public TradeFundTransferRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertTransfer(String no, long from, long to, long amountMinor,
                               LocalDate date, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_fund_transfer(transfer_no,from_account_id,to_account_id,amount_minor,transfer_date,status,operator_id,business_event_id,created_at) VALUES(?,?,?,?,?, 'POSTED', ?,?,?)")) {
            ps.setString(1, no);
            ps.setLong(2, from);
            ps.setLong(3, to);
            ps.setLong(4, amountMinor);
            ps.setString(5, Formatters.toDb(date));
            ps.setLong(6, operatorId);
            ps.setString(7, eventId);
            ps.setString(8, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入内部转账失败：" + e.getMessage(), e);
        }
    }

    public void insertLedger(long transferId, long accountId, String direction, long amountMinor,
                             String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_fund_transfer_ledger(transfer_id,fund_account_id,direction,amount_minor,business_event_id,created_at) VALUES(?,?,?,?,?,?)")) {
            ps.setLong(1, transferId);
            ps.setLong(2, accountId);
            ps.setString(3, direction);
            ps.setLong(4, amountMinor);
            ps.setString(5, eventId);
            ps.setString(6, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入内部转账流水失败：" + e.getMessage(), e);
        }
    }

    public long netForAccount(long accountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_transfer_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("汇总内部转账流水失败：" + e.getMessage(), e);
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

package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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

    /** 按主键读取转账头（凭证溯源用）。 */
    public Optional<TransferRow> findById(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,from_account_id,to_account_id,amount_minor FROM biz_fund_transfer WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new TransferRow(rs.getLong("id"),
                        rs.getLong("from_account_id"), rs.getLong("to_account_id"),
                        rs.getLong("amount_minor"))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取内部转账失败：" + e.getMessage(), e);
        }
    }

    /** 期初资金冲销：原 POSTED 转账置 VOID（表仅允许 POSTED/VOID）；净额由补偿转账恢复。 */
    public void markReversed(long transferId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_fund_transfer SET status='VOID' WHERE id=? AND status='POSTED'")) {
            ps.setLong(1, transferId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("内部转账状态不允许冲销。");
            }
        } catch (SQLException e) {
            throw new DbException("冲销内部转账失败：" + e.getMessage(), e);
        }
    }

    /** 按期初业务事件逐个读取 POSTED 转账（冲销补偿与下游保护共用）。 */
    public List<TransferRow> findPostedTransfersByEventIds(List<String> eventIds) {
        List<TransferRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,from_account_id,to_account_id,amount_minor FROM biz_fund_transfer WHERE business_event_id=? AND status='POSTED' ORDER BY id")) {
            for (String eventId : eventIds) {
                ps.setString(1, eventId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new TransferRow(rs.getLong("id"), rs.getLong("from_account_id"),
                                rs.getLong("to_account_id"), rs.getLong("amount_minor")));
                    }
                }
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("读取期初资金转账失败：" + e.getMessage(), e);
        }
    }

    /** 期初冲销下游保护：期初日期及之后不允许存在非期初事件的 POSTED 转账。 */
    public boolean existsPostedTransferOnOrAfterExcludingEvents(LocalDate date,
                                                                List<String> eventIds) {
        Set<String> openingEvents = Set.copyOf(eventIds);
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT business_event_id FROM biz_fund_transfer WHERE transfer_date>=? AND status='POSTED'")) {
            ps.setString(1, Formatters.toDb(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (!openingEvents.contains(rs.getString(1))) {
                        return true;
                    }
                }
            }
            return false;
        } catch (SQLException e) {
            throw new DbException("检查下游资金转账失败：" + e.getMessage(), e);
        }
    }

    public record TransferRow(long id, long fromAccountId, long toAccountId, long amountMinor) {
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

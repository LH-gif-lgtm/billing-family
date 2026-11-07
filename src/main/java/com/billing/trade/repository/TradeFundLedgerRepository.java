package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 商贸资金账户净额（合并收款/付款/退款/转账/冲正流水）用于总账对账。 */
public final class TradeFundLedgerRepository {

    private final ConnectionManager connections;

    public TradeFundLedgerRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long netAll() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT (SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_ledger) - (SELECT IFNULL(SUM(amount_minor),0) FROM biz_disbursement_fund_ledger) + (SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_refund_fund_ledger) + (SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_transfer_ledger) + (SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_reversal_ledger)")) {
            return scalar(ps);
        } catch (SQLException e) {
            throw new DbException("汇总全部资金账户净额失败：" + e.getMessage(), e);
        }
    }

    public long netForAccount(long fundAccountId) {
        return paymentNet(fundAccountId) - disbursementNet(fundAccountId)
                + refundNet(fundAccountId) + transferNet(fundAccountId)
                + reversalNet(fundAccountId);
    }

    private long paymentNet(long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, fundAccountId);
            return scalar(ps);
        } catch (SQLException e) {
            throw new DbException("汇总收款资金失败：" + e.getMessage(), e);
        }
    }

    private long disbursementNet(long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(amount_minor),0) FROM biz_disbursement_fund_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, fundAccountId);
            return scalar(ps);
        } catch (SQLException e) {
            throw new DbException("汇总付款资金失败：" + e.getMessage(), e);
        }
    }

    private long refundNet(long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_refund_fund_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, fundAccountId);
            return scalar(ps);
        } catch (SQLException e) {
            throw new DbException("汇总退款资金失败：" + e.getMessage(), e);
        }
    }

    private long transferNet(long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_transfer_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, fundAccountId);
            return scalar(ps);
        } catch (SQLException e) {
            throw new DbException("汇总转账资金失败：" + e.getMessage(), e);
        }
    }

    private long reversalNet(long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_reversal_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, fundAccountId);
            return scalar(ps);
        } catch (SQLException e) {
            throw new DbException("汇总冲正资金失败：" + e.getMessage(), e);
        }
    }

    /**
     * 统一资金流水：客户收款、供应商付款、内部转账、退款、资金冲正。
     * 每行保留来源类型/来源单号/资金账户/方向/金额/业务事件；不把不同资金事实合并成收支净额。
     */
    public List<FundEntry> listEntries(Long fundAccountId, String entryType, LocalDate from,
                                       LocalDate to, int offset, int limit) {
        List<FundEntry> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "WITH entries AS ("
                        + "SELECT 'CUSTOMER_RECEIPT' entry_type,l.id entry_id,l.fund_account_id,l.direction,l.amount_minor,p.payment_no source_no,p.party_id party_id,l.business_event_id,l.created_at occurred_at FROM biz_fund_ledger l INNER JOIN biz_payment p ON p.id=l.payment_id "
                        + "UNION ALL "
                        + "SELECT 'SUPPLIER_PAYMENT' entry_type,l.id entry_id,l.fund_account_id,'OUT' direction,l.amount_minor,d.disbursement_no source_no,d.party_id party_id,l.business_event_id,l.created_at occurred_at FROM biz_disbursement_fund_ledger l INNER JOIN biz_disbursement d ON d.id=l.disbursement_id "
                        + "UNION ALL "
                        + "SELECT 'INTERNAL_TRANSFER' entry_type,l.id entry_id,l.fund_account_id,l.direction,l.amount_minor,t.transfer_no source_no,NULL party_id,l.business_event_id,l.created_at occurred_at FROM biz_fund_transfer_ledger l INNER JOIN biz_fund_transfer t ON t.id=l.transfer_id "
                        + "UNION ALL "
                        + "SELECT CASE WHEN l.refund_payment_reversal_id IS NOT NULL THEN 'REFUND_PAYMENT_REVERSAL' WHEN l.refund_payment_id IS NOT NULL THEN 'REFUND_PAYMENT' ELSE 'REFUND' END entry_type,l.id entry_id,l.fund_account_id,l.direction,l.amount_minor,COALESCE(rr.reversal_no,rp.refund_no,CAST(r.id AS TEXT)) source_no,r.party_id party_id,l.business_event_id,l.created_at occurred_at FROM biz_refund_fund_ledger l INNER JOIN biz_refund r ON r.id=l.refund_id LEFT JOIN biz_refund_payment rp ON rp.id=l.refund_payment_id LEFT JOIN biz_refund_payment_reversal rr ON rr.id=l.refund_payment_reversal_id "
                        + "UNION ALL "
                        + "SELECT 'REVERSAL' entry_type,l.id entry_id,l.fund_account_id,l.direction,l.amount_minor,v.reversal_no source_no,NULL party_id,l.business_event_id,l.created_at occurred_at FROM biz_fund_reversal_ledger l INNER JOIN biz_fund_reversal v ON v.id=l.reversal_id"
                        + ") SELECT entry_type,entry_id,fund_account_id,direction,amount_minor,source_no,party_id,business_event_id,occurred_at FROM entries WHERE (? IS NULL OR fund_account_id=?) AND (? IS NULL OR entry_type=?) AND (? IS NULL OR substr(occurred_at,1,10)>=?) AND (? IS NULL OR substr(occurred_at,1,10)<=?) ORDER BY occurred_at DESC,entry_id DESC LIMIT ? OFFSET ?")) {
            if (fundAccountId == null) {
                ps.setNull(1, java.sql.Types.INTEGER);
                ps.setNull(2, java.sql.Types.INTEGER);
            } else {
                ps.setLong(1, fundAccountId);
                ps.setLong(2, fundAccountId);
            }
            ps.setString(3, entryType);
            ps.setString(4, entryType);
            ps.setString(5, from == null ? null : from.toString());
            ps.setString(6, from == null ? null : from.toString());
            ps.setString(7, to == null ? null : to.toString());
            ps.setString(8, to == null ? null : to.toString());
            ps.setInt(9, Math.max(1, limit));
            ps.setInt(10, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long party = rs.getLong("party_id");
                    Long partyId = rs.wasNull() ? null : party;
                    result.add(new FundEntry(rs.getString("entry_type"),
                            rs.getLong("entry_id"), rs.getLong("fund_account_id"),
                            rs.getString("direction"), rs.getLong("amount_minor"),
                            rs.getString("source_no"), partyId,
                            rs.getString("business_event_id"),
                            rs.getString("occurred_at")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取统一资金流水失败：" + e.getMessage(), e);
        }
    }

    private long scalar(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record FundEntry(String entryType, long entryId, long fundAccountId,
                            String direction, long amountMinor, String sourceNo,
                            Long partyId, String businessEventId, String occurredAt) {
    }
}

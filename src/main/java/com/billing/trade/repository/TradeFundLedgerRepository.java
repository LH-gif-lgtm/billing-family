package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** 商贸资金账户净额（合并收款/付款/退款/转账/冲正流水）用于总账对账。 */
public final class TradeFundLedgerRepository {

    private final ConnectionManager connections;

    public TradeFundLedgerRepository(ConnectionManager connections) {
        this.connections = connections;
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

    private long scalar(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }
}

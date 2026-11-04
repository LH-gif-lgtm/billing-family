package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

/** 销售退货退款义务与退款资金流水。退款与退货分开记账。 */
public final class TradeRefundRepository {

    private final ConnectionManager connections;

    public TradeRefundRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertObligation(long returnDocumentId, long partyId, long amountMinor,
                                 long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund(return_document_id,party_id,amount_minor,refunded_minor,status,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,0, 'PENDING', ?,?,?,?)")) {
            ps.setLong(1, returnDocumentId);
            ps.setLong(2, partyId);
            ps.setLong(3, amountMinor);
            ps.setLong(4, operatorId);
            ps.setString(5, eventId);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款义务失败：" + e.getMessage(), e);
        }
    }

    public Optional<Refund> find(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,return_document_id,party_id,amount_minor,refunded_minor,status,fund_account_id,operator_id,business_event_id,created_at,updated_at FROM biz_refund WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款失败：" + e.getMessage(), e);
        }
    }

    public Optional<Refund> findByReturnDocument(long returnDocumentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,return_document_id,party_id,amount_minor,refunded_minor,status,fund_account_id,operator_id,business_event_id,created_at,updated_at FROM biz_refund WHERE return_document_id=?")) {
            ps.setLong(1, returnDocumentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款失败：" + e.getMessage(), e);
        }
    }

    /** 记录一笔实际退款；refunded_minor 增加，状态随余额变化。 */
    public void applyRefund(long refundId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_refund SET refunded_minor=refunded_minor+?,status=CASE WHEN refunded_minor+?=amount_minor THEN 'POSTED' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND status IN ('PENDING','PARTIAL') AND refunded_minor+?<=amount_minor")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, refundId);
            ps.setLong(5, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("退款金额超过可退余额或状态不允许。");
            }
        } catch (SQLException e) {
            throw new DbException("更新退款失败：" + e.getMessage(), e);
        }
    }

    public void bindFundAccount(long refundId, long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_refund SET fund_account_id=?,updated_at=? WHERE id=?")) {
            ps.setLong(1, fundAccountId);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, refundId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("绑定退款资金账户失败：" + e.getMessage(), e);
        }
    }

    public void insertFundLedger(long fundAccountId, long amountMinor, long refundId,
                                 String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund_fund_ledger(fund_account_id,amount_minor,refund_id,business_event_id,created_at) VALUES(?,?,?,?,?)")) {
            ps.setLong(1, fundAccountId);
            ps.setLong(2, amountMinor);
            ps.setLong(3, refundId);
            ps.setString(4, eventId);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入退款资金流水失败：" + e.getMessage(), e);
        }
    }

    private Refund map(ResultSet rs) throws SQLException {
        long fund = rs.getLong("fund_account_id");
        Long fundAccountId = rs.wasNull() ? null : fund;
        return new Refund(rs.getLong("id"), rs.getLong("return_document_id"),
                rs.getLong("party_id"), rs.getLong("amount_minor"),
                rs.getLong("refunded_minor"), rs.getString("status"), fundAccountId,
                rs.getLong("operator_id"), rs.getString("business_event_id"),
                parseTime(rs.getString("created_at")), parseTime(rs.getString("updated_at")));
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static LocalDateTime parseTime(String text) {
        return Formatters.parseDateTime(text)
                .orElseThrow(() -> new DbException("退款时间格式非法：" + text));
    }

    public record Refund(long id, long returnDocumentId, long partyId, long amountMinor,
                         long refundedMinor, String status, Long fundAccountId,
                         long operatorId, String businessEventId, LocalDateTime createdAt,
                         LocalDateTime updatedAt) {
    }
}

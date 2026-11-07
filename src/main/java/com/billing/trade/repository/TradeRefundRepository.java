package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 销售退货退款义务与退款资金流水。退款与退货分开记账。 */
public final class TradeRefundRepository {

    private final ConnectionManager connections;

    public TradeRefundRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertObligation(long returnDocumentId, long partyId, long amountMinor,
                                 long operatorId, String eventId) {
        return insert(returnDocumentId, partyId, amountMinor, operatorId, eventId,
                "OUT", "CUSTOMER");
    }

    public long insertSupplierObligation(long returnDocumentId, long partyId, long amountMinor,
                                         long operatorId, String eventId) {
        return insert(returnDocumentId, partyId, amountMinor, operatorId, eventId,
                "IN", "SUPPLIER");
    }

    private long insert(long returnDocumentId, long partyId, long amountMinor,
                        long operatorId, String eventId, String direction, String type) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund(return_document_id,party_id,amount_minor,refunded_minor,status,operator_id,business_event_id,refund_direction,refund_type,created_at,updated_at) VALUES(?,?,?,0, 'PENDING', ?,?,?,?,?,?)")) {
            ps.setLong(1, returnDocumentId);
            ps.setLong(2, partyId);
            ps.setLong(3, amountMinor);
            ps.setLong(4, operatorId);
            ps.setString(5, eventId);
            ps.setString(6, direction);
            ps.setString(7, type);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款义务失败：" + e.getMessage(), e);
        }
    }

    public Optional<Refund> find(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,return_document_id,party_id,amount_minor,refunded_minor,status,fund_account_id,operator_id,business_event_id,refund_direction,refund_type,created_at,updated_at FROM biz_refund WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款失败：" + e.getMessage(), e);
        }
    }

    public List<Refund> searchRefunds(Long partyId, String refundType, String status,
                                      LocalDate from, LocalDate to, int offset, int limit) {
        List<Refund> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,return_document_id,party_id,amount_minor,refunded_minor,status,fund_account_id,operator_id,business_event_id,refund_direction,refund_type,created_at,updated_at FROM biz_refund WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR refund_type=?) AND (? IS NULL OR status=?) AND (? IS NULL OR substr(created_at,1,10)>=?) AND (? IS NULL OR substr(created_at,1,10)<=?) ORDER BY id DESC LIMIT ? OFFSET ?")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, refundType); ps.setString(4, refundType);
            ps.setString(5, status); ps.setString(6, status);
            ps.setString(7, from == null ? null : Formatters.toDb(from));
            ps.setString(8, from == null ? null : Formatters.toDb(from));
            ps.setString(9, to == null ? null : Formatters.toDb(to));
            ps.setString(10, to == null ? null : Formatters.toDb(to));
            ps.setInt(11, Math.max(1, limit));
            ps.setInt(12, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(map(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询退款失败：" + e.getMessage(), e);
        }
    }

    public long countRefunds(Long partyId, String refundType, String status,
                             LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_refund WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR refund_type=?) AND (? IS NULL OR status=?) AND (? IS NULL OR substr(created_at,1,10)>=?) AND (? IS NULL OR substr(created_at,1,10)<=?)")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, refundType); ps.setString(4, refundType);
            ps.setString(5, status); ps.setString(6, status);
            ps.setString(7, from == null ? null : Formatters.toDb(from));
            ps.setString(8, from == null ? null : Formatters.toDb(from));
            ps.setString(9, to == null ? null : Formatters.toDb(to));
            ps.setString(10, to == null ? null : Formatters.toDb(to));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计退款失败：" + e.getMessage(), e);
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) ps.setNull(index, java.sql.Types.INTEGER);
        else ps.setLong(index, value);
    }

    public Optional<Refund> findByReturnDocument(long returnDocumentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,return_document_id,party_id,amount_minor,refunded_minor,status,fund_account_id,operator_id,business_event_id,refund_direction,refund_type,created_at,updated_at FROM biz_refund WHERE return_document_id=?")) {
            ps.setLong(1, returnDocumentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款失败：" + e.getMessage(), e);
        }
    }

    /** 可参与合并退款/单笔退款的未结义务。 */
    public List<Refund> openObligations(Long partyId, String refundType) {
        List<Refund> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,return_document_id,party_id,amount_minor,refunded_minor,status,fund_account_id,operator_id,business_event_id,refund_direction,refund_type,created_at,updated_at FROM biz_refund WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR refund_type=?) AND status IN ('PENDING','PARTIAL') AND refunded_minor < amount_minor ORDER BY id")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, refundType);
            ps.setString(4, refundType);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(map(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询未结退款义务失败：" + e.getMessage(), e);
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

    public long insertFundLedger(long fundAccountId, long amountMinor, long refundId,
                                 String eventId, String direction) {
        return insertFundLedger(fundAccountId, amountMinor, refundId, eventId, direction,
                LocalDate.now());
    }

    public long insertFundLedger(long fundAccountId, long amountMinor, long refundId,
                                 String eventId, String direction, LocalDate refundDate) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund_fund_ledger(fund_account_id,amount_minor,refund_id,business_event_id,direction,created_at) VALUES(?,?,?,?,?,?)")) {
            ps.setLong(1, fundAccountId);
            ps.setLong(2, amountMinor);
            ps.setLong(3, refundId);
            ps.setString(4, eventId);
            ps.setString(5, direction);
            ps.setString(6, Formatters.toDb(refundDate.atStartOfDay()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款资金流水失败：" + e.getMessage(), e);
        }
    }

    /** 采购退货撤销前取消尚未实际付款的退款义务；已发生资金流水的退款必须拒绝。 */
    public void cancelPendingForReturn(long returnDocumentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_refund SET status='CANCELLED',updated_at=? WHERE return_document_id=? AND refunded_minor=0 AND status='PENDING'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, returnDocumentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("退款义务已发生资金流水或状态不允许取消。");
            }
        } catch (SQLException e) {
            throw new DbException("取消退款义务失败：" + e.getMessage(), e);
        }
    }

    /** 退款冲正：只减少 refunded_minor 并把义务恢复为可再次处理，不删除原退款流水。 */
    public void reverseRefundAmount(long refundId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_refund SET refunded_minor=refunded_minor-?,status=CASE WHEN refunded_minor-?=0 THEN 'PENDING' WHEN refunded_minor-?<amount_minor THEN 'PARTIAL' ELSE 'POSTED' END,updated_at=? WHERE id=? AND refunded_minor>=? AND status IN ('PARTIAL','POSTED')")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, refundId);
            ps.setLong(6, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("退款已冲正或可退金额不一致。");
            }
        } catch (SQLException e) {
            throw new DbException("冲正退款失败：" + e.getMessage(), e);
        }
    }

    private Refund map(ResultSet rs) throws SQLException {
        long fund = rs.getLong("fund_account_id");
        Long fundAccountId = rs.wasNull() ? null : fund;
        return new Refund(rs.getLong("id"), rs.getLong("return_document_id"),
                rs.getLong("party_id"), rs.getLong("amount_minor"),
                rs.getLong("refunded_minor"), rs.getString("status"), fundAccountId,
                rs.getLong("operator_id"), rs.getString("business_event_id"),
                rs.getString("refund_direction"), rs.getString("refund_type"),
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
                         long operatorId, String businessEventId, String refundDirection,
                         String refundType, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }
}

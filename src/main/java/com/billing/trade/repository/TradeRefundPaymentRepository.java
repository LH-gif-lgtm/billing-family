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

/**
 * 合并退款单：一笔实际退款对应多条退货退款义务。
 *
 * <p>退款单是资金事实；{@link TradeRefundRepository} 中的 biz_refund 仍是退货义务。
 * 分配表只追加、不删除；冲正表按退款单唯一。
 */
public final class TradeRefundPaymentRepository {

    private final ConnectionManager connections;

    public TradeRefundPaymentRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertPayment(String refundNo, String refundType, String refundDirection,
                              long partyId, long fundAccountId, LocalDate refundDate,
                              long totalAmountMinor, long allocatedMinor,
                              long unallocatedMinor, long operatorId, String eventId,
                              String remark) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund_payment(refund_no,refund_type,refund_direction,party_id,fund_account_id,refund_date,total_amount_minor,allocated_minor,unallocated_minor,status,operator_id,business_event_id,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?, 'POSTED', ?,?,?,?,?)")) {
            ps.setString(1, refundNo);
            ps.setString(2, refundType);
            ps.setString(3, refundDirection);
            ps.setLong(4, partyId);
            ps.setLong(5, fundAccountId);
            ps.setString(6, Formatters.toDb(refundDate));
            ps.setLong(7, totalAmountMinor);
            ps.setLong(8, allocatedMinor);
            ps.setLong(9, unallocatedMinor);
            ps.setLong(10, operatorId);
            ps.setString(11, eventId);
            ps.setString(12, remark);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(13, now);
            ps.setString(14, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款单失败：" + e.getMessage(), e);
        }
    }

    public long insertAllocation(long refundPaymentId, long refundObligationId,
                                 long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund_payment_allocation(refund_payment_id,refund_obligation_id,amount_minor,reversed_minor,created_at) VALUES(?,?,?,0,?)")) {
            ps.setLong(1, refundPaymentId);
            ps.setLong(2, refundObligationId);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款分配失败：" + e.getMessage(), e);
        }
    }

    public Optional<RefundPayment> findPayment(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,refund_no,refund_type,refund_direction,party_id,fund_account_id,refund_date,total_amount_minor,allocated_minor,unallocated_minor,status,operator_id,business_event_id,remark,created_at,updated_at FROM biz_refund_payment WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPayment(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款单失败：" + e.getMessage(), e);
        }
    }

    public List<RefundPayment> searchPayments(Long partyId, String refundType, String status,
                                              LocalDate from, LocalDate to, int offset, int limit) {
        List<RefundPayment> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,refund_no,refund_type,refund_direction,party_id,fund_account_id,refund_date,total_amount_minor,allocated_minor,unallocated_minor,status,operator_id,business_event_id,remark,created_at,updated_at FROM biz_refund_payment WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR refund_type=?) AND (? IS NULL OR status=?) AND (? IS NULL OR refund_date>=?) AND (? IS NULL OR refund_date<=?) ORDER BY id DESC LIMIT ? OFFSET ?")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, refundType);
            ps.setString(4, refundType);
            ps.setString(5, status);
            ps.setString(6, status);
            ps.setString(7, from == null ? null : Formatters.toDb(from));
            ps.setString(8, from == null ? null : Formatters.toDb(from));
            ps.setString(9, to == null ? null : Formatters.toDb(to));
            ps.setString(10, to == null ? null : Formatters.toDb(to));
            ps.setInt(11, Math.max(1, limit));
            ps.setInt(12, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapPayment(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询退款单失败：" + e.getMessage(), e);
        }
    }

    public long countPayments(Long partyId, String refundType, String status,
                              LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_refund_payment WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR refund_type=?) AND (? IS NULL OR status=?) AND (? IS NULL OR refund_date>=?) AND (? IS NULL OR refund_date<=?)")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, refundType);
            ps.setString(4, refundType);
            ps.setString(5, status);
            ps.setString(6, status);
            ps.setString(7, from == null ? null : Formatters.toDb(from));
            ps.setString(8, from == null ? null : Formatters.toDb(from));
            ps.setString(9, to == null ? null : Formatters.toDb(to));
            ps.setString(10, to == null ? null : Formatters.toDb(to));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计退款单失败：" + e.getMessage(), e);
        }
    }

    public List<Allocation> allocations(long refundPaymentId) {
        List<Allocation> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,refund_payment_id,refund_obligation_id,amount_minor,reversed_minor,created_at FROM biz_refund_payment_allocation WHERE refund_payment_id=? ORDER BY id")) {
            ps.setLong(1, refundPaymentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapAllocation(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取退款分配失败：" + e.getMessage(), e);
        }
    }

    public Optional<Allocation> findAllocationByObligation(long refundObligationId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,refund_payment_id,refund_obligation_id,amount_minor,reversed_minor,created_at FROM biz_refund_payment_allocation WHERE refund_obligation_id=? ORDER BY id DESC LIMIT 1")) {
            ps.setLong(1, refundObligationId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAllocation(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款义务分配失败：" + e.getMessage(), e);
        }
    }

    public void markPaymentVoid(long refundPaymentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_refund_payment SET status='VOID',updated_at=? WHERE id=? AND status='POSTED'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, refundPaymentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("退款单状态不允许冲正。");
            }
        } catch (SQLException e) {
            throw new DbException("作废退款单失败：" + e.getMessage(), e);
        }
    }

    public void reverseAllocation(long allocationId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_refund_payment_allocation SET reversed_minor=reversed_minor+? WHERE id=? AND reversed_minor+?<=amount_minor")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, allocationId);
            ps.setLong(3, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("退款分配金额不一致，无法冲正。");
            }
        } catch (SQLException e) {
            throw new DbException("冲正退款分配失败：" + e.getMessage(), e);
        }
    }

    public long insertReversal(String reversalNo, long refundPaymentId, long amountMinor,
                               String reason, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund_payment_reversal(reversal_no,refund_payment_id,amount_minor,reason,operator_id,business_event_id,created_at) VALUES(?,?,?,?,?,?,?)")) {
            ps.setString(1, reversalNo);
            ps.setLong(2, refundPaymentId);
            ps.setLong(3, amountMinor);
            ps.setString(4, reason);
            ps.setLong(5, operatorId);
            ps.setString(6, eventId);
            ps.setString(7, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款单冲正失败：" + e.getMessage(), e);
        }
    }

    public Optional<Reversal> findReversal(long refundPaymentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,reversal_no,refund_payment_id,amount_minor,reason,operator_id,business_event_id,created_at FROM biz_refund_payment_reversal WHERE refund_payment_id=?")) {
            ps.setLong(1, refundPaymentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Reversal(rs.getLong("id"),
                        rs.getString("reversal_no"), rs.getLong("refund_payment_id"),
                        rs.getLong("amount_minor"), rs.getString("reason"),
                        rs.getLong("operator_id"), rs.getString("business_event_id"),
                        parseTime(rs.getString("created_at")))) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取退款单冲正失败：" + e.getMessage(), e);
        }
    }

    public long insertFundLedger(long fundAccountId, long amountMinor, long refundId,
                                 Long refundPaymentId, Long reversalId, String eventId,
                                 String direction, LocalDate refundDate) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_refund_fund_ledger(fund_account_id,amount_minor,refund_id,business_event_id,direction,created_at,refund_payment_id,refund_payment_reversal_id) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, fundAccountId);
            ps.setLong(2, amountMinor);
            ps.setLong(3, refundId);
            ps.setString(4, eventId);
            ps.setString(5, direction);
            ps.setString(6, Formatters.toDb(refundDate.atStartOfDay()));
            setNullableLong(ps, 7, refundPaymentId);
            setNullableLong(ps, 8, reversalId);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入退款单资金流水失败：" + e.getMessage(), e);
        }
    }

    public static long lastInsertId(ConnectionManager connections) throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private long lastInsertId() throws SQLException {
        return lastInsertId(connections);
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) ps.setNull(index, java.sql.Types.INTEGER);
        else ps.setLong(index, value);
    }

    private static RefundPayment mapPayment(ResultSet rs) throws SQLException {
        return new RefundPayment(rs.getLong("id"), rs.getString("refund_no"),
                rs.getString("refund_type"), rs.getString("refund_direction"),
                rs.getLong("party_id"), rs.getLong("fund_account_id"),
                Formatters.parseDate(rs.getString("refund_date")).orElseThrow(),
                rs.getLong("total_amount_minor"), rs.getLong("allocated_minor"),
                rs.getLong("unallocated_minor"), rs.getString("status"),
                rs.getLong("operator_id"), rs.getString("business_event_id"),
                rs.getString("remark"), parseTime(rs.getString("created_at")),
                parseTime(rs.getString("updated_at")));
    }

    private static Allocation mapAllocation(ResultSet rs) throws SQLException {
        return new Allocation(rs.getLong("id"), rs.getLong("refund_payment_id"),
                rs.getLong("refund_obligation_id"), rs.getLong("amount_minor"),
                rs.getLong("reversed_minor"), parseTime(rs.getString("created_at")));
    }

    private static LocalDateTime parseTime(String text) {
        return Formatters.parseDateTime(text)
                .orElseThrow(() -> new DbException("退款单时间格式非法：" + text));
    }

    public record RefundPayment(long id, String refundNo, String refundType,
                                String refundDirection, long partyId, long fundAccountId,
                                LocalDate refundDate, long totalAmountMinor,
                                long allocatedMinor, long unallocatedMinor, String status,
                                long operatorId, String businessEventId, String remark,
                                LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record Allocation(long id, long refundPaymentId, long refundObligationId,
                             long amountMinor, long reversedMinor,
                             LocalDateTime createdAt) {
    }

    public record Reversal(long id, String reversalNo, long refundPaymentId, long amountMinor,
                           String reason, long operatorId, String businessEventId,
                           LocalDateTime createdAt) {
    }
}

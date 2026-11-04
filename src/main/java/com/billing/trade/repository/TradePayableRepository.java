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

/** 应付、供应商付款、付款核销与付款资金流水访问。 */
public final class TradePayableRepository {

    private final ConnectionManager connections;

    public TradePayableRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertPayable(long documentId, long partyId, long amountMinor,
                              LocalDate dueDate) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_payable(document_id,party_id,original_amount_minor,paid_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,0,?, 'OPEN', ?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setLong(2, partyId);
            ps.setLong(3, amountMinor);
            ps.setLong(4, amountMinor);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(5, dueDate == null ? null : Formatters.toDb(dueDate));
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入应付失败：" + e.getMessage(), e);
        }
    }

    public Optional<Payable> findPayable(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,original_amount_minor,paid_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPayable(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取应付失败：" + e.getMessage(), e);
        }
    }

    public Optional<Payable> findPayableByDocument(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,original_amount_minor,paid_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable WHERE document_id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPayable(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取应付失败：" + e.getMessage(), e);
        }
    }

    public List<Payable> openPayables(long partyId) {
        List<Payable> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,original_amount_minor,paid_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable WHERE party_id=? AND status IN ('OPEN','PARTIAL') ORDER BY id")) {
            ps.setLong(1, partyId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapPayable(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出应付失败：" + e.getMessage(), e);
        }
    }

    public void applyPayment(long payableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET paid_minor=paid_minor+?,balance_minor=balance_minor-?,status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL') AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, payableId);
            ps.setLong(6, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应付余额不足或状态不允许付款核销。");
            }
        } catch (SQLException e) {
            throw new DbException("更新应付失败：" + e.getMessage(), e);
        }
    }

    /** 采购退货冲减未付款应付；已付款应付必须走退款/冲正流程。 */
    public void reducePayableForReturn(long documentId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET original_amount_minor=original_amount_minor-?,balance_minor=balance_minor-?,status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE status END,updated_at=? WHERE document_id=? AND paid_minor=0 AND original_amount_minor>=? AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, documentId);
            ps.setLong(6, amountMinor);
            ps.setLong(7, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("采购应付已付款或金额不足，不能直接退货冲减。");
            }
        } catch (SQLException e) {
            throw new DbException("采购退货调整应付失败：" + e.getMessage(), e);
        }
    }

    /** 采购单撤销：未付款应付置 VOID；保留原额/余额供审计，不回写历史。 */
    public void voidPayable(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET status='VOID',updated_at=? WHERE document_id=? AND paid_minor=0 AND status IN ('OPEN','PARTIAL')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, documentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("采购应付已付款或已关闭，不能直接撤销。");
            }
        } catch (SQLException e) {
            throw new DbException("撤销应付失败：" + e.getMessage(), e);
        }
    }

    /** 采购退货撤销：恢复原应付金额。 */
    public void restorePayableForReturn(long documentId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET original_amount_minor=original_amount_minor+?,balance_minor=balance_minor+?,status=CASE WHEN paid_minor>0 THEN 'PARTIAL' ELSE 'OPEN' END,updated_at=? WHERE document_id=? AND status IN ('CLOSED','OPEN','PARTIAL')")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, documentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("采购应付状态不允许恢复。");
            }
        } catch (SQLException e) {
            throw new DbException("恢复应付失败：" + e.getMessage(), e);
        }
    }

    public long insertDisbursement(String no, long partyId, long fundAccountId, long amountMinor,
                                   LocalDate paymentDate, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_disbursement(disbursement_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,0, 'OPEN', ?,?,?,?,?)")) {
            ps.setString(1, no);
            ps.setLong(2, partyId);
            ps.setLong(3, fundAccountId);
            ps.setLong(4, amountMinor);
            ps.setString(5, Formatters.toDb(paymentDate));
            ps.setLong(6, operatorId);
            ps.setString(7, eventId);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入付款失败：" + e.getMessage(), e);
        }
    }

    public Optional<Disbursement> findDisbursement(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,disbursement_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at FROM biz_disbursement WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapDisbursement(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取付款失败：" + e.getMessage(), e);
        }
    }

    public void allocate(long disbursementId, long payableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_payable_allocation(disbursement_id,payable_id,amount_minor,created_at) VALUES(?,?,?,?)")) {
            ps.setLong(1, disbursementId);
            ps.setLong(2, payableId);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入付款核销失败（可能重复）：" + e.getMessage(), e);
        }
    }

    public void applyAllocation(long disbursementId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_disbursement SET allocated_minor=allocated_minor+?,status=CASE WHEN allocated_minor+?=amount_minor THEN 'ALLOCATED' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL') AND allocated_minor+?<=amount_minor")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, disbursementId);
            ps.setLong(5, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("付款可分配余额不足或状态不允许核销。");
            }
        } catch (SQLException e) {
            throw new DbException("更新付款分配额失败：" + e.getMessage(), e);
        }
    }

    public void insertFundLedger(long fundAccountId, long amountMinor, long disbursementId,
                                 String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_disbursement_fund_ledger(fund_account_id,amount_minor,disbursement_id,business_event_id,created_at) VALUES(?,?,?,?,?)")) {
            ps.setLong(1, fundAccountId);
            ps.setLong(2, amountMinor);
            ps.setLong(3, disbursementId);
            ps.setString(4, eventId);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入付款资金流水失败：" + e.getMessage(), e);
        }
    }

    public List<PayableAllocation> allocations(long disbursementId) {
        List<PayableAllocation> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,disbursement_id,payable_id,amount_minor FROM biz_payable_allocation WHERE disbursement_id=? ORDER BY id")) {
            ps.setLong(1, disbursementId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new PayableAllocation(rs.getLong(1), rs.getLong(2),
                            rs.getLong(3), rs.getLong(4)));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取付款核销失败：" + e.getMessage(), e);
        }
    }

    private Payable mapPayable(ResultSet rs) throws SQLException {
        String due = rs.getString("due_date");
        return new Payable(rs.getLong("id"), rs.getLong("document_id"),
                rs.getLong("party_id"), rs.getLong("original_amount_minor"),
                rs.getLong("paid_minor"), rs.getLong("balance_minor"),
                rs.getString("status"), due == null ? null : Formatters.parseDate(due).orElseThrow(),
                parseTime(rs.getString("created_at")), parseTime(rs.getString("updated_at")));
    }

    private Disbursement mapDisbursement(ResultSet rs) throws SQLException {
        return new Disbursement(rs.getLong("id"), rs.getString("disbursement_no"),
                rs.getLong("party_id"), rs.getLong("fund_account_id"),
                rs.getLong("amount_minor"), rs.getLong("allocated_minor"),
                rs.getString("status"),
                Formatters.parseDate(rs.getString("payment_date")).orElseThrow(),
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
                .orElseThrow(() -> new DbException("应付时间格式非法：" + text));
    }

    public record Payable(long id, long documentId, long partyId, long originalAmountMinor,
                          long paidMinor, long balanceMinor, String status, LocalDate dueDate,
                          LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record Disbursement(long id, String disbursementNo, long partyId, long fundAccountId,
                               long amountMinor, long allocatedMinor, String status,
                               LocalDate paymentDate, long operatorId, String businessEventId,
                               LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record PayableAllocation(long id, long disbursementId, long payableId, long amountMinor) {
    }
}

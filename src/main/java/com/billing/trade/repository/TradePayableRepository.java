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
                "INSERT INTO biz_payable(document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,?,0,0,0,?, 'OPEN', ?,?,?)")) {
            ps.setLong(1, documentId);
            ps.setLong(2, partyId);
            ps.setLong(3, amountMinor);
            ps.setLong(4, amountMinor);
            ps.setLong(5, amountMinor);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(6, dueDate == null ? null : Formatters.toDb(dueDate));
            ps.setString(7, now);
            ps.setString(8, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入应付失败：" + e.getMessage(), e);
        }
    }

    public Optional<Payable> findPayable(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable WHERE id=?")) {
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
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable WHERE document_id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPayable(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取应付失败：" + e.getMessage(), e);
        }
    }

    public List<Payable> listAll(int limit) {
        List<Payable> result = new java.util.ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, Math.max(1, limit));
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

    public List<Payable> searchPayables(Long partyId, String orderNo, String status,
                                        LocalDate from, LocalDate to, int offset, int limit) {
        List<Payable> result = new ArrayList<>();
        String search = orderNo == null || orderNo.isBlank() ? null : orderNo.strip();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT p.id,p.document_id,p.party_id,p.gross_amount_minor,p.original_amount_minor,p.paid_minor,p.returned_minor,p.offset_minor,p.balance_minor,p.status,p.due_date,p.created_at,p.updated_at FROM biz_payable p INNER JOIN biz_document d ON d.id=p.document_id LEFT JOIN biz_order o ON o.id=d.order_id WHERE (? IS NULL OR p.party_id=?) AND (? IS NULL OR o.order_no LIKE '%' || ? || '%') AND (? IS NULL OR p.status=?) AND (? IS NULL OR substr(p.created_at,1,10)>=?) AND (? IS NULL OR substr(p.created_at,1,10)<=?) ORDER BY p.id DESC LIMIT ? OFFSET ?")) {
            bindPayableFilters(ps, partyId, search, status, from, to);
            ps.setInt(11, Math.max(1, limit));
            ps.setInt(12, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapPayable(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("搜索应付失败：" + e.getMessage(), e);
        }
    }

    public long countPayables(Long partyId, String orderNo, String status,
                              LocalDate from, LocalDate to) {
        String search = orderNo == null || orderNo.isBlank() ? null : orderNo.strip();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_payable p INNER JOIN biz_document d ON d.id=p.document_id LEFT JOIN biz_order o ON o.id=d.order_id WHERE (? IS NULL OR p.party_id=?) AND (? IS NULL OR o.order_no LIKE '%' || ? || '%') AND (? IS NULL OR p.status=?) AND (? IS NULL OR substr(p.created_at,1,10)>=?) AND (? IS NULL OR substr(p.created_at,1,10)<=?)")) {
            bindPayableFilters(ps, partyId, search, status, from, to);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计应付失败：" + e.getMessage(), e);
        }
    }

    private static void bindPayableFilters(PreparedStatement ps, Long partyId, String orderNo,
                                           String status, LocalDate from, LocalDate to)
            throws SQLException {
        setNullableLong(ps, 1, partyId);
        setNullableLong(ps, 2, partyId);
        ps.setString(3, orderNo);
        ps.setString(4, orderNo);
        ps.setString(5, status);
        ps.setString(6, status);
        ps.setString(7, from == null ? null : Formatters.toDb(from));
        ps.setString(8, from == null ? null : Formatters.toDb(from));
        ps.setString(9, to == null ? null : Formatters.toDb(to));
        ps.setString(10, to == null ? null : Formatters.toDb(to));
    }

    public List<PayableAllocation> allocationsForPayable(long payableId) {
        List<PayableAllocation> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,disbursement_id,payable_id,amount_minor,reversed_minor FROM biz_payable_allocation WHERE payable_id=? ORDER BY id")) {
            ps.setLong(1, payableId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new PayableAllocation(rs.getLong(1), rs.getLong(2),
                            rs.getLong(3), rs.getLong(4), rs.getLong(5)));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取应付核销历史失败：" + e.getMessage(), e);
        }
    }

    public List<Disbursement> searchDisbursements(Long partyId, Long fundAccountId,
                                                   String status, LocalDate from,
                                                   LocalDate to, int offset, int limit) {
        List<Disbursement> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,disbursement_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at FROM biz_disbursement WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR fund_account_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR payment_date>=?) AND (? IS NULL OR payment_date<=?) ORDER BY id DESC LIMIT ? OFFSET ?")) {
            bindDisbursementFilters(ps, partyId, fundAccountId, status, from, to);
            ps.setInt(11, Math.max(1, limit));
            ps.setInt(12, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapDisbursement(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("搜索供应商付款失败：" + e.getMessage(), e);
        }
    }

    public long countDisbursements(Long partyId, Long fundAccountId, String status,
                                   LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_disbursement WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR fund_account_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR payment_date>=?) AND (? IS NULL OR payment_date<=?)")) {
            bindDisbursementFilters(ps, partyId, fundAccountId, status, from, to);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计供应商付款失败：" + e.getMessage(), e);
        }
    }

    private static void bindDisbursementFilters(PreparedStatement ps, Long partyId,
                                                 Long fundAccountId, String status,
                                                 LocalDate from, LocalDate to)
            throws SQLException {
        setNullableLong(ps, 1, partyId);
        setNullableLong(ps, 2, partyId);
        setNullableLong(ps, 3, fundAccountId);
        setNullableLong(ps, 4, fundAccountId);
        ps.setString(5, status);
        ps.setString(6, status);
        ps.setString(7, from == null ? null : Formatters.toDb(from));
        ps.setString(8, from == null ? null : Formatters.toDb(from));
        ps.setString(9, to == null ? null : Formatters.toDb(to));
        ps.setString(10, to == null ? null : Formatters.toDb(to));
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    public PayableTotals payableTotals() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(original_amount_minor),0),IFNULL(SUM(paid_minor),0),IFNULL(SUM(returned_minor),0),IFNULL(SUM(offset_minor),0),IFNULL(SUM(balance_minor),0) FROM biz_payable")) {
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new PayableTotals(rs.getLong(1), rs.getLong(2),
                        rs.getLong(3), rs.getLong(4), rs.getLong(5)) : new PayableTotals(0, 0, 0, 0, 0);
            }
        } catch (SQLException e) {
            throw new DbException("汇总应付对账失败：" + e.getMessage(), e);
        }
    }

    public long sumOpenPayableBalance() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(balance_minor),0) FROM biz_payable WHERE status IN ('OPEN','PARTIAL')");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("汇总应付余额失败：" + e.getMessage(), e);
        }
    }

    public long sumUnallocatedDisbursements() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(amount_minor-allocated_minor),0) FROM biz_disbursement WHERE status IN ('OPEN','PARTIAL')");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("汇总未分配付款失败：" + e.getMessage(), e);
        }
    }

    public List<Payable> openPayables(long partyId) {
        List<Payable> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_payable WHERE party_id=? AND status IN ('OPEN','PARTIAL') ORDER BY id")) {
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
                "UPDATE biz_payable SET original_amount_minor=original_amount_minor-?,returned_minor=returned_minor+?,balance_minor=balance_minor-?,status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE status END,updated_at=? WHERE document_id=? AND paid_minor=0 AND original_amount_minor>=? AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setLong(4, amountMinor);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, documentId);
            ps.setLong(7, amountMinor);
            ps.setLong(8, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("采购应付已付款或金额不足，不能直接退货冲减。");
            }
        } catch (SQLException e) {
            throw new DbException("采购退货调整应付失败：" + e.getMessage(), e);
        }
    }

    /** 采购退货：原额与退货额分开累计；多付部分由调用方生成供应商退款义务。 */
    public void applyReturn(long payableId, long oldOriginal, long oldPaid,
                            long oldReturned, long newOriginal, long newPaid,
                            long newReturned) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET original_amount_minor=?,paid_minor=?,returned_minor=?,balance_minor=?,status=CASE WHEN ?=0 THEN 'CLOSED' WHEN ?=0 THEN 'OPEN' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND original_amount_minor=? AND paid_minor=? AND returned_minor=?")) {
            ps.setLong(1, newOriginal);
            ps.setLong(2, newPaid);
            ps.setLong(3, newReturned);
            ps.setLong(4, newOriginal - newPaid);
            ps.setLong(5, newOriginal - newPaid);
            ps.setLong(6, newPaid);
            ps.setString(7, Formatters.toDb(Formatters.now()));
            ps.setLong(8, payableId);
            ps.setLong(9, oldOriginal);
            ps.setLong(10, oldPaid);
            ps.setLong(11, oldReturned);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应付状态已变化，退货调整被拒绝。");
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

    /** 期初冲销下游保护：期初日期及之后不允许存在有效付款（付款单）。 */
    public boolean existsNonVoidDisbursementOnOrAfter(LocalDate date) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT 1 FROM biz_disbursement WHERE payment_date>=? AND status<>'VOID' LIMIT 1")) {
            ps.setString(1, Formatters.toDb(date));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DbException("检查下游付款失败：" + e.getMessage(), e);
        }
    }

    /** D-11=B 到期逾期口径（应付对称）：未结应付 + 源单据记账日 + 往来标签；VOID 与零余额不参与。 */
    public List<AgingSourceRow> agingSourceRows() {
        List<AgingSourceRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT r.id,r.party_id,p.code||' '||p.name AS party_label,d.document_date,r.due_date,r.original_amount_minor,r.balance_minor FROM biz_payable r JOIN biz_document d ON d.id=r.document_id JOIN biz_party p ON p.id=r.party_id WHERE r.status<>'VOID' AND r.balance_minor>0 ORDER BY r.id")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String due = rs.getString("due_date");
                    rows.add(new AgingSourceRow(rs.getLong("id"), rs.getLong("party_id"),
                            rs.getString("party_label"),
                            Formatters.parseDate(rs.getString("document_date")).orElseThrow(),
                            due == null ? null : Formatters.parseDate(due).orElseThrow(),
                            rs.getLong("original_amount_minor"),
                            rs.getLong("balance_minor")));
                }
            }
            return rows;
        } catch (SQLException e) {
            throw new DbException("读取应付账龄数据源失败：" + e.getMessage(), e);
        }
    }

    public record AgingSourceRow(long id, long partyId, String partyLabel, LocalDate documentDate,
                                 LocalDate dueDate, long originalAmountMinor,
                                 long balanceMinor) {
    }

    /** 采购退货撤销：恢复原应付金额并冲减累计退货额。 */
    public void restorePayableForReturn(long documentId, long amountMinor,
                                        long paidRestoreMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET original_amount_minor=original_amount_minor+?,returned_minor=returned_minor-?,paid_minor=paid_minor+?,balance_minor=balance_minor+?-?,status=CASE WHEN balance_minor+?-?=0 THEN 'CLOSED' WHEN paid_minor+?=0 THEN 'OPEN' ELSE 'PARTIAL' END,updated_at=? WHERE document_id=? AND returned_minor>=? AND paid_minor+?<=original_amount_minor+? AND status IN ('CLOSED','OPEN','PARTIAL')")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, paidRestoreMinor);
            ps.setLong(4, amountMinor);
            ps.setLong(5, paidRestoreMinor);
            ps.setLong(6, amountMinor);
            ps.setLong(7, paidRestoreMinor);
            ps.setLong(8, paidRestoreMinor);
            ps.setString(9, Formatters.toDb(Formatters.now()));
            ps.setLong(10, documentId);
            ps.setLong(11, amountMinor);
            ps.setLong(12, paidRestoreMinor);
            ps.setLong(13, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("采购应付状态不允许恢复。");
            }
        } catch (SQLException e) {
            throw new DbException("恢复应付失败：" + e.getMessage(), e);
        }
    }

    /** 应付/应收抵销：累计抵销额并减少余额，不写资金流水；原额基数仍保留。 */
    public void applyOffset(long payableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET original_amount_minor=original_amount_minor-?,offset_minor=offset_minor+?,balance_minor=balance_minor-?,status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE status END,updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL') AND original_amount_minor>=? AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setLong(4, amountMinor);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, payableId);
            ps.setLong(7, amountMinor);
            ps.setLong(8, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应付余额不足或状态不允许抵销。");
            }
        } catch (SQLException e) {
            throw new DbException("应付抵销失败：" + e.getMessage(), e);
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

    public long allocate(long disbursementId, long payableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_payable_allocation(disbursement_id,payable_id,amount_minor,created_at) VALUES(?,?,?,?)")) {
            ps.setLong(1, disbursementId);
            ps.setLong(2, payableId);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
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

    /** 付款撤销：分配必须先全部冲回（allocated_minor=0），原流水保留。 */
    public void voidDisbursement(long disbursementId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_disbursement SET status='VOID',updated_at=? WHERE id=? AND allocated_minor=0 AND status IN ('OPEN','PARTIAL','ALLOCATED')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, disbursementId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("付款已分配或状态不允许撤销。");
            }
        } catch (SQLException e) {
            throw new DbException("撤销付款失败：" + e.getMessage(), e);
        }
    }

    /** 冲回一笔付款核销：分配行只累计 reversed_minor，不删除。 */
    public void reverseAllocation(long allocationId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable_allocation SET reversed_minor=reversed_minor+? WHERE id=? AND reversed_minor+?<=amount_minor")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, allocationId);
            ps.setLong(3, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("付款核销已冲回或金额不一致。");
            }
        } catch (SQLException e) {
            throw new DbException("冲回付款核销失败：" + e.getMessage(), e);
        }
    }

    /** 冲回付款后恢复应付已付额与余额；状态按剩余已付额重算。 */
    public void restorePayablePaid(long payableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payable SET paid_minor=paid_minor-?,balance_minor=balance_minor+?,status=CASE WHEN original_amount_minor=0 THEN 'CLOSED' WHEN paid_minor-?=0 THEN 'OPEN' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND paid_minor>=? AND status IN ('OPEN','PARTIAL','CLOSED')")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, payableId);
            ps.setLong(6, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应付已付额不足，无法冲回付款。");
            }
        } catch (SQLException e) {
            throw new DbException("冲回付款对应付失败：" + e.getMessage(), e);
        }
    }

    /** 分配全部冲回后把付款的已分配额归零，供随后的 VOID 使用。 */
    public void releaseDisbursementAllocated(long disbursementId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_disbursement SET allocated_minor=0,status='OPEN',updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL','ALLOCATED')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, disbursementId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("付款状态不允许释放分配额。");
            }
        } catch (SQLException e) {
            throw new DbException("释放付款分配额失败：" + e.getMessage(), e);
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
                "SELECT id,disbursement_id,payable_id,amount_minor,reversed_minor FROM biz_payable_allocation WHERE disbursement_id=? ORDER BY id")) {
            ps.setLong(1, disbursementId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new PayableAllocation(rs.getLong(1), rs.getLong(2),
                            rs.getLong(3), rs.getLong(4), rs.getLong(5)));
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
                rs.getLong("party_id"), rs.getLong("gross_amount_minor"),
                rs.getLong("original_amount_minor"), rs.getLong("paid_minor"),
                rs.getLong("returned_minor"), rs.getLong("offset_minor"),
                rs.getLong("balance_minor"), rs.getString("status"),
                due == null ? null : Formatters.parseDate(due).orElseThrow(),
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

    public record PayableTotals(long originalMinor, long paidMinor, long returnedMinor,
                                long offsetMinor, long balanceMinor) {
    }

    public record Payable(long id, long documentId, long partyId, long grossAmountMinor,
                          long originalAmountMinor, long paidMinor, long returnedMinor,
                          long offsetMinor, long balanceMinor, String status, LocalDate dueDate,
                          LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record Disbursement(long id, String disbursementNo, long partyId, long fundAccountId,
                               long amountMinor, long allocatedMinor, String status,
                               LocalDate paymentDate, long operatorId, String businessEventId,
                               LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record PayableAllocation(long id, long disbursementId, long payableId, long amountMinor,
                                    long reversedMinor) {
    }
}

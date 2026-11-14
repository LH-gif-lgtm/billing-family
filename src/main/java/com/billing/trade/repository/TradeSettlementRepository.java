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

/** 应收、收款、核销分配、商贸资金流水访问。写操作由 Service 事务包裹；本类不 commit。 */
public final class TradeSettlementRepository {

    private final ConnectionManager connections;

    public TradeSettlementRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertReceivable(long documentId, long partyId, long amountMinor,
                                 LocalDate dueDate) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_receivable(document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,?,0,0,0,?, 'OPEN', ?,?,?)")) {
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
            throw new DbException("写入应收失败：" + e.getMessage(), e);
        }
    }

    public Optional<Receivable> findReceivable(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_receivable WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapReceivable(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取应收失败：" + e.getMessage(), e);
        }
    }

    public Optional<Receivable> findReceivableByDocument(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_receivable WHERE document_id=?")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapReceivable(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取应收失败：" + e.getMessage(), e);
        }
    }

    public List<Receivable> listReceivables(Long partyId, String status, LocalDate from,
                                             LocalDate to, int limit) {
        List<Receivable> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_receivable WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR substr(created_at,1,10)>=?) AND (? IS NULL OR substr(created_at,1,10)<=?) ORDER BY id DESC LIMIT ?")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, status);
            ps.setString(4, status);
            ps.setString(5, from == null ? null : Formatters.toDb(from));
            ps.setString(6, from == null ? null : Formatters.toDb(from));
            ps.setString(7, to == null ? null : Formatters.toDb(to));
            ps.setString(8, to == null ? null : Formatters.toDb(to));
            ps.setInt(9, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapReceivable(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出应收失败：" + e.getMessage(), e);
        }
    }

    public List<Payment> listPayments(Long partyId, LocalDate from, LocalDate to, int limit) {
        List<Payment> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at FROM biz_payment WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR payment_date>=?) AND (? IS NULL OR payment_date<=?) ORDER BY id DESC LIMIT ?")) {
            setNullableLong(ps, 1, partyId);
            setNullableLong(ps, 2, partyId);
            ps.setString(3, from == null ? null : Formatters.toDb(from));
            ps.setString(4, from == null ? null : Formatters.toDb(from));
            ps.setString(5, to == null ? null : Formatters.toDb(to));
            ps.setString(6, to == null ? null : Formatters.toDb(to));
            ps.setInt(7, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapPayment(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出收款失败：" + e.getMessage(), e);
        }
    }

    public List<Allocation> allocationsForReceivable(long receivableId) {
        List<Allocation> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,payment_id,receivable_id,amount_minor,reversed_minor FROM biz_settlement_allocation WHERE receivable_id=? ORDER BY id")) {
            ps.setLong(1, receivableId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Allocation(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5)));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取应收核销历史失败：" + e.getMessage(), e);
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    public List<Receivable> searchReceivables(Long partyId, String orderNo, String status,
                                               LocalDate from, LocalDate to, Long minBalance,
                                               Long maxBalance, int offset, int limit) {
        List<Receivable> result = new ArrayList<>();
        String search = orderNo == null || orderNo.isBlank() ? null : orderNo.strip();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT r.id,r.document_id,r.party_id,r.gross_amount_minor,r.original_amount_minor,r.received_minor,r.returned_minor,r.offset_minor,r.balance_minor,r.status,r.due_date,r.created_at,r.updated_at FROM biz_receivable r INNER JOIN biz_document d ON d.id=r.document_id LEFT JOIN biz_order o ON o.id=d.order_id WHERE (? IS NULL OR r.party_id=?) AND (? IS NULL OR o.order_no LIKE '%' || ? || '%') AND (? IS NULL OR r.status=?) AND (? IS NULL OR substr(r.created_at,1,10)>=?) AND (? IS NULL OR substr(r.created_at,1,10)<=?) AND (? IS NULL OR r.balance_minor>=?) AND (? IS NULL OR r.balance_minor<=?) ORDER BY r.id DESC LIMIT ? OFFSET ?")) {
            bindReceivableFilters(ps, partyId, search, status, from, to, minBalance, maxBalance);
            ps.setInt(15, Math.max(1, limit));
            ps.setInt(16, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapReceivable(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("搜索应收失败：" + e.getMessage(), e);
        }
    }

    public long countReceivables(Long partyId, String orderNo, String status,
                                 LocalDate from, LocalDate to, Long minBalance, Long maxBalance) {
        String search = orderNo == null || orderNo.isBlank() ? null : orderNo.strip();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_receivable r INNER JOIN biz_document d ON d.id=r.document_id LEFT JOIN biz_order o ON o.id=d.order_id WHERE (? IS NULL OR r.party_id=?) AND (? IS NULL OR o.order_no LIKE '%' || ? || '%') AND (? IS NULL OR r.status=?) AND (? IS NULL OR substr(r.created_at,1,10)>=?) AND (? IS NULL OR substr(r.created_at,1,10)<=?) AND (? IS NULL OR r.balance_minor>=?) AND (? IS NULL OR r.balance_minor<=?)")) {
            bindReceivableFilters(ps, partyId, search, status, from, to, minBalance, maxBalance);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计应收失败：" + e.getMessage(), e);
        }
    }

    private static void bindReceivableFilters(PreparedStatement ps, Long partyId, String orderNo,
                                              String status, LocalDate from, LocalDate to,
                                              Long minBalance, Long maxBalance)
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
        setNullableLong(ps, 11, minBalance);
        setNullableLong(ps, 12, minBalance);
        setNullableLong(ps, 13, maxBalance);
        setNullableLong(ps, 14, maxBalance);
    }

    public List<Payment> searchPayments(Long partyId, Long fundAccountId, String status,
                                        LocalDate from, LocalDate to, int offset, int limit) {
        List<Payment> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at FROM biz_payment WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR fund_account_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR payment_date>=?) AND (? IS NULL OR payment_date<=?) ORDER BY id DESC LIMIT ? OFFSET ?")) {
            bindPaymentFilters(ps, partyId, fundAccountId, status, from, to);
            ps.setInt(11, Math.max(1, limit));
            ps.setInt(12, Math.max(0, offset));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapPayment(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("搜索收款失败：" + e.getMessage(), e);
        }
    }

    public long countPayments(Long partyId, Long fundAccountId, String status,
                              LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_payment WHERE (? IS NULL OR party_id=?) AND (? IS NULL OR fund_account_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR payment_date>=?) AND (? IS NULL OR payment_date<=?)")) {
            bindPaymentFilters(ps, partyId, fundAccountId, status, from, to);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计收款失败：" + e.getMessage(), e);
        }
    }

    private static void bindPaymentFilters(PreparedStatement ps, Long partyId,
                                           Long fundAccountId, String status,
                                           LocalDate from, LocalDate to) throws SQLException {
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

    public ReceivableTotals receivableTotals() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(original_amount_minor),0),IFNULL(SUM(received_minor),0),IFNULL(SUM(returned_minor),0),IFNULL(SUM(offset_minor),0),IFNULL(SUM(balance_minor),0) FROM biz_receivable")) {
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new ReceivableTotals(rs.getLong(1), rs.getLong(2),
                        rs.getLong(3), rs.getLong(4), rs.getLong(5)) : new ReceivableTotals(0, 0, 0, 0, 0);
            }
        } catch (SQLException e) {
            throw new DbException("汇总应收对账失败：" + e.getMessage(), e);
        }
    }

    public long sumOpenReceivableBalance() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(balance_minor),0) FROM biz_receivable WHERE status IN ('OPEN','PARTIAL')");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("汇总应收余额失败：" + e.getMessage(), e);
        }
    }

    public long sumUnallocatedReceipts() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(amount_minor-allocated_minor),0) FROM biz_payment WHERE status IN ('OPEN','PARTIAL')");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("汇总未分配收款失败：" + e.getMessage(), e);
        }
    }

    /** 期初冲销下游保护：期初日期及之后不允许存在有效收款。 */
    public boolean existsNonVoidPaymentOnOrAfter(LocalDate date) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT 1 FROM biz_payment WHERE payment_date>=? AND status<>'VOID' LIMIT 1")) {
            ps.setString(1, Formatters.toDb(date));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DbException("检查下游收款失败：" + e.getMessage(), e);
        }
    }

    /** D-11=B 账龄数据源：未结应收 + 源单据开票日 + 往来标签；VOID 与零余额不参与。 */
    public List<AgingSourceRow> agingSourceRows() {
        List<AgingSourceRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT r.id,r.party_id,p.code||' '||p.name AS party_label,d.document_date,r.due_date,r.original_amount_minor,r.balance_minor FROM biz_receivable r JOIN biz_document d ON d.id=r.document_id JOIN biz_party p ON p.id=r.party_id WHERE r.status<>'VOID' AND r.balance_minor>0 ORDER BY r.id")) {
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
            throw new DbException("读取账龄数据源失败：" + e.getMessage(), e);
        }
    }

    public record AgingSourceRow(long id, long partyId, String partyLabel, LocalDate documentDate,
                                 LocalDate dueDate, long originalAmountMinor,
                                 long balanceMinor) {
    }

    public List<Receivable> openReceivables(long partyId) {        List<Receivable> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at FROM biz_receivable WHERE party_id=? AND status IN ('OPEN','PARTIAL') ORDER BY id")) {
            ps.setLong(1, partyId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapReceivable(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("列出应收失败：" + e.getMessage(), e);
        }
    }

    /** 受控核销：只有余额足够且未关闭的应收可增加已收金额。 */
    public void applyReceipt(long receivableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET received_minor=received_minor+?, balance_minor=balance_minor-?, status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE 'PARTIAL' END, updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL') AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, receivableId);
            ps.setLong(6, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应收余额不足或状态不允许核销。");
            }
        } catch (SQLException e) {
            throw new DbException("更新应收失败：" + e.getMessage(), e);
        }
    }

    /** 已收款为 0 的应收可随销售单撤销；有收款则拒绝。 */
    public void voidReceivable(long documentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET status='VOID',updated_at=? WHERE document_id=? AND received_minor=0 AND status IN ('OPEN','PARTIAL')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, documentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应收已有收款，不能直接撤销；请走退款/冲销流程。");
            }
        } catch (SQLException e) {
            throw new DbException("撤销应收失败：" + e.getMessage(), e);
        }
    }

    /** 未收款的销售退货：按退货金额减少原应收；已收款退货必须走退款流程。 */
    public void reduceReceivableForReturn(long documentId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET original_amount_minor=original_amount_minor-?, returned_minor=returned_minor+?, balance_minor=balance_minor-?, status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE status END, updated_at=? WHERE document_id=? AND received_minor=0 AND original_amount_minor>=? AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setLong(4, amountMinor);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, documentId);
            ps.setLong(7, amountMinor);
            ps.setLong(8, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("原销售应收不可减退货金额（已收款或不匹配）。");
            }
        } catch (SQLException e) {
            throw new DbException("销售退货调整应收失败：" + e.getMessage(), e);
        }
    }

    /**
     * 销售退货的应收调整：原额与退货额分开累计；多收部分通过退款义务单独处理。
     * 使用旧原额/旧已收额/旧退货额做乐观条件，避免并发覆盖。
     */
    public void applyReturn(long receivableId, long oldOriginal, long oldReceived,
                            long oldReturned, long newOriginal, long newReceived,
                            long newReturned) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET original_amount_minor=?,received_minor=?,returned_minor=?,balance_minor=?,status=CASE WHEN ?=0 THEN 'CLOSED' WHEN ?=0 THEN 'OPEN' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND original_amount_minor=? AND received_minor=? AND returned_minor=?")) {
            ps.setLong(1, newOriginal);
            ps.setLong(2, newReceived);
            ps.setLong(3, newReturned);
            ps.setLong(4, newOriginal - newReceived);
            ps.setLong(5, newOriginal - newReceived);
            ps.setLong(6, newReceived);
            ps.setString(7, Formatters.toDb(Formatters.now()));
            ps.setLong(8, receivableId);
            ps.setLong(9, oldOriginal);
            ps.setLong(10, oldReceived);
            ps.setLong(11, oldReturned);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应收状态已变化，退货调整被拒绝。");
            }
        } catch (SQLException e) {
            throw new DbException("销售退货调整应收失败：" + e.getMessage(), e);
        }
    }

    /** 销售退货撤销：恢复原应收金额与已收金额，冲减累计退货额。 */
    public void restoreReceivableForReturn(long receivableId, long amountMinor,
                                           long receivedRestoreMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET original_amount_minor=original_amount_minor+?,returned_minor=returned_minor-?,received_minor=received_minor+?,balance_minor=balance_minor+?-?,status=CASE WHEN balance_minor+?-?=0 THEN 'CLOSED' WHEN received_minor+?=0 THEN 'OPEN' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND returned_minor>=? AND received_minor+?<=original_amount_minor+? AND status IN ('CLOSED','OPEN','PARTIAL')")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, receivedRestoreMinor);
            ps.setLong(4, amountMinor);
            ps.setLong(5, receivedRestoreMinor);
            ps.setLong(6, amountMinor);
            ps.setLong(7, receivedRestoreMinor);
            ps.setLong(8, receivedRestoreMinor);
            ps.setString(9, Formatters.toDb(Formatters.now()));
            ps.setLong(10, receivableId);
            ps.setLong(11, amountMinor);
            ps.setLong(12, receivedRestoreMinor);
            ps.setLong(13, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应收状态不允许恢复。");
            }
        } catch (SQLException e) {
            throw new DbException("恢复应收失败：" + e.getMessage(), e);
        }
    }

    /** 应收/应付抵销：累计抵销额并减少余额，不写资金流水；原额基数仍保留。 */
    public void applyOffset(long receivableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET original_amount_minor=original_amount_minor-?,offset_minor=offset_minor+?,balance_minor=balance_minor-?,status=CASE WHEN balance_minor-?=0 THEN 'CLOSED' ELSE status END,updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL') AND original_amount_minor>=? AND balance_minor>=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setLong(4, amountMinor);
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, receivableId);
            ps.setLong(7, amountMinor);
            ps.setLong(8, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应收余额不足或状态不允许抵销。");
            }
        } catch (SQLException e) {
            throw new DbException("应收抵销失败：" + e.getMessage(), e);
        }
    }

    public long insertPayment(String paymentNo, long partyId, long fundAccountId, long amountMinor,
                              LocalDate paymentDate, long operatorId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_payment(payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,0, 'OPEN', ?,?,?,?,?)")) {
            ps.setString(1, paymentNo);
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
            throw new DbException("写入收款失败：" + e.getMessage(), e);
        }
    }

    public Optional<Payment> findPayment(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at FROM biz_payment WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPayment(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取收款失败：" + e.getMessage(), e);
        }
    }

    public long allocate(long paymentId, long receivableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_settlement_allocation(payment_id,receivable_id,amount_minor,created_at) VALUES(?,?,?,?)")) {
            ps.setLong(1, paymentId);
            ps.setLong(2, receivableId);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入核销分配失败（可能重复核销）：" + e.getMessage(), e);
        }
    }

    public void applyAllocation(long paymentId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payment SET allocated_minor=allocated_minor+?, status=CASE WHEN allocated_minor+?=amount_minor THEN 'ALLOCATED' ELSE 'PARTIAL' END, updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL') AND allocated_minor+?<=amount_minor")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setString(3, Formatters.toDb(Formatters.now()));
            ps.setLong(4, paymentId);
            ps.setLong(5, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("收款可分配余额不足或状态不允许核销。");
            }
        } catch (SQLException e) {
            throw new DbException("更新收款分配额失败：" + e.getMessage(), e);
        }
    }

    /** 收款撤销：分配必须先全部冲回（allocated_minor=0），原流水保留。 */
    public void voidPayment(long paymentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payment SET status='VOID',updated_at=? WHERE id=? AND allocated_minor=0 AND status IN ('OPEN','PARTIAL','ALLOCATED')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, paymentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("收款已分配或状态不允许撤销。");
            }
        } catch (SQLException e) {
            throw new DbException("撤销收款失败：" + e.getMessage(), e);
        }
    }

    /** 冲回一笔核销分配：分配行只累计 reversed_minor，不删除。 */
    public void reverseAllocation(long allocationId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_settlement_allocation SET reversed_minor=reversed_minor+? WHERE id=? AND reversed_minor+?<=amount_minor")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, allocationId);
            ps.setLong(3, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("核销分配已冲回或金额不一致。");
            }
        } catch (SQLException e) {
            throw new DbException("冲回核销分配失败：" + e.getMessage(), e);
        }
    }

    /** 冲回收款后恢复应收已收额与余额；状态按剩余已收额重算。 */
    public void restoreReceivableReceived(long receivableId, long amountMinor) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_receivable SET received_minor=received_minor-?,balance_minor=balance_minor+?,status=CASE WHEN original_amount_minor=0 THEN 'CLOSED' WHEN received_minor-?=0 THEN 'OPEN' ELSE 'PARTIAL' END,updated_at=? WHERE id=? AND received_minor>=? AND status IN ('OPEN','PARTIAL','CLOSED')")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, amountMinor);
            ps.setLong(3, amountMinor);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, receivableId);
            ps.setLong(6, amountMinor);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("应收已收额不足，无法冲回收款。");
            }
        } catch (SQLException e) {
            throw new DbException("冲回收款对应收失败：" + e.getMessage(), e);
        }
    }

    /** 分配全部冲回后把收款的已分配额归零，供随后的 VOID 使用。 */
    public void releasePaymentAllocated(long paymentId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_payment SET allocated_minor=0,status='OPEN',updated_at=? WHERE id=? AND status IN ('OPEN','PARTIAL','ALLOCATED')")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, paymentId);
            if (ps.executeUpdate() != 1) {
                throw new BusinessException("收款状态不允许释放分配额。");
            }
        } catch (SQLException e) {
            throw new DbException("释放收款分配额失败：" + e.getMessage(), e);
        }
    }

    public void insertFundLedger(long fundAccountId, String direction, long amountMinor,
                                 long paymentId, String eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_fund_ledger(fund_account_id,direction,amount_minor,payment_id,business_event_id,created_at) VALUES(?,?,?,?,?,?)")) {
            ps.setLong(1, fundAccountId);
            ps.setString(2, direction);
            ps.setLong(3, amountMinor);
            ps.setLong(4, paymentId);
            ps.setString(5, eventId);
            ps.setString(6, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入商贸资金流水失败：" + e.getMessage(), e);
        }
    }

    public List<Allocation> allocations(long paymentId) {
        List<Allocation> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,payment_id,receivable_id,amount_minor,reversed_minor FROM biz_settlement_allocation WHERE payment_id=? ORDER BY id")) {
            ps.setLong(1, paymentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Allocation(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5)));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取核销分配失败：" + e.getMessage(), e);
        }
    }

    private Receivable mapReceivable(ResultSet rs) throws SQLException {
        String due = rs.getString("due_date");
        return new Receivable(rs.getLong("id"), rs.getLong("document_id"),
                rs.getLong("party_id"), rs.getLong("gross_amount_minor"),
                rs.getLong("original_amount_minor"), rs.getLong("received_minor"),
                rs.getLong("returned_minor"), rs.getLong("offset_minor"),
                rs.getLong("balance_minor"), rs.getString("status"),
                due == null ? null : Formatters.parseDate(due).orElseThrow(),
                parseTime(rs.getString("created_at")), parseTime(rs.getString("updated_at")));
    }

    private Payment mapPayment(ResultSet rs) throws SQLException {
        return new Payment(rs.getLong("id"), rs.getString("payment_no"),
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
                .orElseThrow(() -> new DbException("往来时间格式非法：" + text));
    }

    public record ReceivableTotals(long originalMinor, long receivedMinor, long returnedMinor,
                                   long offsetMinor, long balanceMinor) {
    }

    public record Receivable(long id, long documentId, long partyId, long grossAmountMinor,
                             long originalAmountMinor, long receivedMinor, long returnedMinor,
                             long offsetMinor, long balanceMinor, String status, LocalDate dueDate,
                             LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record Payment(long id, String paymentNo, long partyId, long fundAccountId,
                          long amountMinor, long allocatedMinor, String status,
                          LocalDate paymentDate, long operatorId, String businessEventId,
                          LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record Allocation(long id, long paymentId, long receivableId, long amountMinor,
                             long reversedMinor) {
    }
}

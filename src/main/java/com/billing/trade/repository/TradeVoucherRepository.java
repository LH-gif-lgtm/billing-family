package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 凭证、分录与余额查询；写操作由 Service 事务包裹。 */
public final class TradeVoucherRepository {

    private final ConnectionManager connections;

    public TradeVoucherRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insertVoucher(String no, LocalDate date, String periodKey, String status,
                              String sourceType, long sourceId, String eventType,
                              String ruleCode, int ruleVersion, String description,
                              long debitMinor, long creditMinor, long operatorId,
                              String businessEventId, Long reversalOfVoucherId) {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_voucher(voucher_no,voucher_date,period_key,status,source_type,source_id,event_type,rule_code,rule_version,description,total_debit_minor,total_credit_minor,operator_id,business_event_id,reversal_of_voucher_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, no);
            ps.setString(2, Formatters.toDb(date));
            ps.setString(3, periodKey);
            ps.setString(4, status);
            ps.setString(5, sourceType);
            ps.setLong(6, sourceId);
            ps.setString(7, eventType);
            ps.setString(8, ruleCode);
            ps.setInt(9, ruleVersion);
            ps.setString(10, description);
            ps.setLong(11, debitMinor);
            ps.setLong(12, creditMinor);
            ps.setLong(13, operatorId);
            ps.setString(14, businessEventId);
            setNullableLong(ps, 15, reversalOfVoucherId);
            ps.setString(16, now);
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入凭证失败：" + e.getMessage(), e);
        }
    }

    public void insertLine(long voucherId, int lineNo, TradeAccountRepository.Account account,
                           String side, long amountMinor, Long partyId, Long fundAccountId,
                           Long warehouseId, String description, String sourceEventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_voucher_line(voucher_id,line_no,account_id,account_code,side,amount_minor,party_id,fund_account_id,warehouse_id,description,source_event_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, voucherId);
            ps.setInt(2, lineNo);
            ps.setLong(3, account.id());
            ps.setString(4, account.code());
            ps.setString(5, side);
            ps.setLong(6, amountMinor);
            setNullableLong(ps, 7, partyId);
            setNullableLong(ps, 8, fundAccountId);
            setNullableLong(ps, 9, warehouseId);
            ps.setString(10, description);
            ps.setString(11, sourceEventId);
            ps.setString(12, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入凭证分录失败：" + e.getMessage(), e);
        }
    }

    public Optional<Long> findVoucherId(String sourceType, long sourceId, String eventType,
                                        String ruleCode, int ruleVersion) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_voucher WHERE source_type=? AND source_id=? AND event_type=? AND rule_code=? AND rule_version=?")) {
            ps.setString(1, sourceType);
            ps.setLong(2, sourceId);
            ps.setString(3, eventType);
            ps.setString(4, ruleCode);
            ps.setInt(5, ruleVersion);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取凭证失败：" + e.getMessage(), e);
        }
    }

    public Optional<Voucher> findById(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,voucher_no,voucher_date,period_key,status,source_type,source_id,event_type,rule_code,rule_version,description,total_debit_minor,total_credit_minor,operator_id,business_event_id,reversal_of_voucher_id,reversed_by_voucher_id,created_at FROM biz_voucher WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapVoucher(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取凭证失败：" + e.getMessage(), e);
        }
    }

    public void markReversalOf(long voucherId, long originalVoucherId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_voucher SET reversal_of_voucher_id=? WHERE id=?")) {
            ps.setLong(1, originalVoucherId);
            ps.setLong(2, voucherId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入凭证冲销关联失败：" + e.getMessage(), e);
        }
    }

    public void markPosted(long voucherId, long operatorId) {        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_voucher SET status='POSTED',posted_at=?,posted_by=? WHERE id=? AND status='DRAFT'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setLong(2, operatorId);
            ps.setLong(3, voucherId);
            if (ps.executeUpdate() != 1) {
                throw new DbException("凭证状态不允许过账。");
            }
        } catch (SQLException e) {
            throw new DbException("凭证过账失败：" + e.getMessage(), e);
        }
    }

    public List<VoucherLine> lines(long voucherId) {
        List<VoucherLine> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,voucher_id,line_no,account_id,account_code,side,amount_minor,party_id,fund_account_id,warehouse_id,description,source_event_id FROM biz_voucher_line WHERE voucher_id=? ORDER BY line_no")) {
            ps.setLong(1, voucherId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapLine(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取凭证分录失败：" + e.getMessage(), e);
        }
    }

    public List<AccountBalance> trialBalance(String periodKey) {
        List<AccountBalance> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT a.code,a.name,a.account_type,a.normal_side,SUM(CASE WHEN l.side='DEBIT' THEN l.amount_minor ELSE 0 END) AS debit_minor,SUM(CASE WHEN l.side='CREDIT' THEN l.amount_minor ELSE 0 END) AS credit_minor FROM biz_voucher v JOIN biz_voucher_line l ON l.voucher_id=v.id JOIN biz_account a ON a.id=l.account_id WHERE v.period_key=? AND v.status='POSTED' GROUP BY a.code,a.name,a.account_type,a.normal_side ORDER BY a.code")) {
            ps.setString(1, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new AccountBalance(rs.getString("code"), rs.getString("name"),
                            rs.getString("account_type"), rs.getString("normal_side"),
                            rs.getLong("debit_minor"), rs.getLong("credit_minor")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取试算平衡失败：" + e.getMessage(), e);
        }
    }

    public List<AccountBalance> accountBalances(LocalDate from, LocalDate to) {
        List<AccountBalance> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT a.code,a.name,a.account_type,a.normal_side,SUM(CASE WHEN l.side='DEBIT' THEN l.amount_minor ELSE 0 END) AS debit_minor,SUM(CASE WHEN l.side='CREDIT' THEN l.amount_minor ELSE 0 END) AS credit_minor FROM biz_voucher v JOIN biz_voucher_line l ON l.voucher_id=v.id JOIN biz_account a ON a.id=l.account_id WHERE v.status='POSTED' AND v.voucher_date>=? AND v.voucher_date<=? GROUP BY a.code,a.name,a.account_type,a.normal_side ORDER BY a.code")) {
            ps.setString(1, Formatters.toDb(from));
            ps.setString(2, Formatters.toDb(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new AccountBalance(rs.getString("code"), rs.getString("name"),
                            rs.getString("account_type"), rs.getString("normal_side"),
                            rs.getLong("debit_minor"), rs.getLong("credit_minor")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取科目余额失败：" + e.getMessage(), e);
        }
    }

    public long accountSignedBalance(String accountCode) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN l.side='DEBIT' THEN l.amount_minor ELSE -l.amount_minor END),0) FROM biz_voucher v JOIN biz_voucher_line l ON l.voucher_id=v.id WHERE v.status='POSTED' AND l.account_code=?")) {
            ps.setString(1, accountCode);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("读取科目余额失败：" + e.getMessage(), e);
        }
    }

    public long fundAccountSignedBalance(long fundAccountId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN l.side='DEBIT' THEN l.amount_minor ELSE -l.amount_minor END),0) FROM biz_voucher v JOIN biz_voucher_line l ON l.voucher_id=v.id WHERE v.status='POSTED' AND l.fund_account_id=?")) {
            ps.setLong(1, fundAccountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("读取资金科目余额失败：" + e.getMessage(), e);
        }
    }

    public List<LedgerLine> ledgerLines(String accountCode, LocalDate from, LocalDate to) {
        List<LedgerLine> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT v.voucher_no,v.voucher_date,v.description AS voucher_description,l.line_no,l.account_code,l.side,l.amount_minor,l.description AS line_description FROM biz_voucher v JOIN biz_voucher_line l ON l.voucher_id=v.id WHERE v.status='POSTED' AND l.account_code=? AND v.voucher_date>=? AND v.voucher_date<=? ORDER BY v.voucher_date,v.id,l.line_no")) {
            ps.setString(1, accountCode);
            ps.setString(2, Formatters.toDb(from));
            ps.setString(3, Formatters.toDb(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new LedgerLine(rs.getString("voucher_no"),
                            Formatters.parseDate(rs.getString("voucher_date")).orElseThrow(),
                            rs.getString("voucher_description"), rs.getInt("line_no"),
                            rs.getString("account_code"), rs.getString("side"),
                            rs.getLong("amount_minor"), rs.getString("line_description")));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取明细账失败：" + e.getMessage(), e);
        }
    }

    public long cashNet(LocalDate from, LocalDate to) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN l.side='DEBIT' THEN l.amount_minor ELSE -l.amount_minor END),0) FROM biz_voucher v JOIN biz_voucher_line l ON l.voucher_id=v.id WHERE v.status='POSTED' AND l.account_code IN ('1001','1002') AND v.voucher_date>=? AND v.voucher_date<=?")) {
            ps.setString(1, Formatters.toDb(from));
            ps.setString(2, Formatters.toDb(to));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("读取现金净变动失败：" + e.getMessage(), e);
        }
    }

    public long countByPeriod(String periodKey) {        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_voucher WHERE period_key=? AND status='POSTED'")) {
            ps.setString(1, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new DbException("统计凭证失败：" + e.getMessage(), e);
        }
    }

    private Voucher mapVoucher(ResultSet rs) throws SQLException {
        return new Voucher(rs.getLong("id"), rs.getString("voucher_no"),
                Formatters.parseDate(rs.getString("voucher_date")).orElseThrow(),
                rs.getString("period_key"), rs.getString("status"),
                rs.getString("source_type"), rs.getLong("source_id"),
                rs.getString("event_type"), rs.getString("rule_code"),
                rs.getInt("rule_version"), rs.getString("description"),
                rs.getLong("total_debit_minor"), rs.getLong("total_credit_minor"),
                rs.getLong("operator_id"), rs.getString("business_event_id"),
                nullableLong(rs, "reversal_of_voucher_id"),
                nullableLong(rs, "reversed_by_voucher_id"),
                Formatters.parseDateTime(rs.getString("created_at")).orElseThrow());
    }

    private VoucherLine mapLine(ResultSet rs) throws SQLException {
        return new VoucherLine(rs.getLong("id"), rs.getLong("voucher_id"),
                rs.getInt("line_no"), rs.getLong("account_id"), rs.getString("account_code"),
                rs.getString("side"), rs.getLong("amount_minor"),
                nullableLong(rs, "party_id"), nullableLong(rs, "fund_account_id"),
                nullableLong(rs, "warehouse_id"), rs.getString("description"),
                rs.getString("source_event_id"));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record Voucher(long id, String voucherNo, LocalDate voucherDate, String periodKey,
                          String status, String sourceType, long sourceId, String eventType,
                          String ruleCode, int ruleVersion, String description,
                          long totalDebitMinor, long totalCreditMinor, long operatorId,
                          String businessEventId, Long reversalOfVoucherId,
                          Long reversedByVoucherId, LocalDateTime createdAt) {
    }

    public record VoucherLine(long id, long voucherId, int lineNo, long accountId,
                              String accountCode, String side, long amountMinor,
                              Long partyId, Long fundAccountId, Long warehouseId,
                              String description, String sourceEventId) {
    }

    public record AccountBalance(String accountCode, String accountName, String accountType,
                                 String normalSide, long debitMinor, long creditMinor) {
    }

    public record LedgerLine(String voucherNo, LocalDate voucherDate, String voucherDescription,
                             int lineNo, String accountCode, String side, long amountMinor,
                             String lineDescription) {
    }
}

package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringStatus;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 固定账单规则数据访问。
 *
 * <p>生成草稿时只需要"到期日已经到了、且状态为生效"的规则，因此查询条件写在 SQL 里
 * （{@link #findGeneratable(LocalDate)}）而不是把全部规则取回内存再筛：规则数量再多也只走索引
 * {@code ix_recurring_status_due}。
 */
public final class RecurringRuleRepository {

    private final ConnectionManager connections;

    public RecurringRuleRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(RecurringRule rule) {
        String insertSql = "INSERT INTO recurring_rule(name, txn_type, amount_minor, account_id, category_id, member_id, frequency, interval_count, start_date, end_date, next_due_date, status, remark, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, rule.name());
            ps.setString(2, rule.txnType().dbValue());
            ps.setLong(3, rule.amount().toMinor());
            ps.setLong(4, rule.accountId());
            JdbcSupport.setNullableLong(ps, 5, rule.categoryId());
            JdbcSupport.setNullableLong(ps, 6, rule.memberId());
            ps.setString(7, rule.frequency().dbValue());
            ps.setInt(8, rule.intervalCount());
            JdbcSupport.setDate(ps, 9, rule.startDate());
            JdbcSupport.setDate(ps, 10, rule.endDate());
            JdbcSupport.setDate(ps, 11, rule.nextDueDate());
            ps.setString(12, rule.status().dbValue());
            JdbcSupport.setNullableString(ps, 13, rule.remark());
            ps.setString(14, now);
            ps.setString(15, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "新增固定账单"), e);
        }
        return lastInsertId();
    }

    /** 更新规则的全部可编辑字段（含周期配置与下次到期日）。 */
    public void update(RecurringRule rule) {
        String updateSql = "UPDATE recurring_rule SET name = ?, txn_type = ?, amount_minor = ?, account_id = ?, category_id = ?, member_id = ?, frequency = ?, interval_count = ?, start_date = ?, end_date = ?, next_due_date = ?, status = ?, remark = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, rule.name());
            ps.setString(2, rule.txnType().dbValue());
            ps.setLong(3, rule.amount().toMinor());
            ps.setLong(4, rule.accountId());
            JdbcSupport.setNullableLong(ps, 5, rule.categoryId());
            JdbcSupport.setNullableLong(ps, 6, rule.memberId());
            ps.setString(7, rule.frequency().dbValue());
            ps.setInt(8, rule.intervalCount());
            JdbcSupport.setDate(ps, 9, rule.startDate());
            JdbcSupport.setDate(ps, 10, rule.endDate());
            JdbcSupport.setDate(ps, 11, rule.nextDueDate());
            ps.setString(12, rule.status().dbValue());
            JdbcSupport.setNullableString(ps, 13, rule.remark());
            ps.setString(14, Formatters.toDb(Formatters.now()));
            ps.setLong(15, requireId(rule.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改固定账单"), e);
        }
    }

    /** 只推进下次到期日（生成草稿时每期调用一次，属于高频小更新）。 */
    public void updateNextDueDate(long ruleId, LocalDate nextDueDate) {
        String updateSql = "UPDATE recurring_rule SET next_due_date = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            JdbcSupport.setDate(ps, 1, nextDueDate);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, ruleId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "更新下次到期日"), e);
        }
    }

    public void updateStatus(long ruleId, RecurringStatus status) {
        String updateSql = "UPDATE recurring_rule SET status = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, status.dbValue());
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, ruleId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改固定账单状态"), e);
        }
    }

    public void deleteById(long ruleId) {
        String deleteSql = "DELETE FROM recurring_rule WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(deleteSql)) {
            ps.setLong(1, ruleId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "删除固定账单"), e);
        }
    }

    public Optional<RecurringRule> findById(long ruleId) {
        String querySql = "SELECT * FROM recurring_rule WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, ruleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toRecurringRule(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取固定账单"), e);
        }
    }

    /** 全部规则：生效中的在前，然后按下次到期日排序（P-15 的固定顺序）。 */
    public List<RecurringRule> findAll() {
        String querySql = "SELECT * FROM recurring_rule ORDER BY CASE status WHEN 'ACTIVE' THEN 0 WHEN 'PAUSED' THEN 1 ELSE 2 END, next_due_date, id";
        List<RecurringRule> rules = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rules.add(RowMappers.toRecurringRule(rs));
            }
            return rules;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取固定账单列表"), e);
        }
    }

    /** 到期日已到（含今天）且生效中的规则——生成草稿的输入。 */
    public List<RecurringRule> findGeneratable(LocalDate today) {
        String querySql = "SELECT * FROM recurring_rule WHERE status = 'ACTIVE' AND next_due_date <= ? ORDER BY next_due_date, id";
        List<RecurringRule> rules = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            JdbcSupport.setDate(ps, 1, today);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rules.add(RowMappers.toRecurringRule(rs));
                }
            }
            return rules;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取待生成的固定账单"), e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM recurring_rule";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计固定账单"), e);
        }
    }

    public long countByAccount(long accountId) {
        String countSql = "SELECT COUNT(*) FROM recurring_rule WHERE account_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户固定账单"), e);
        }
    }

    public long countByCategory(long categoryId) {
        String countSql = "SELECT COUNT(*) FROM recurring_rule WHERE category_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类固定账单"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("新增固定账单后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回新增固定账单编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("固定账单尚未保存，无法修改");
        }
        return id;
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：关联的账户 / 分类 / 成员不存在。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：内容不符合规定"
                    + "（名称 1~60 字、金额大于 0、间隔 1~99、支出必须选分类）。数据没有被修改。";
        }
        if (message.contains("NOT NULL constraint failed")) {
            return action + "失败：有必填内容没有填写。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

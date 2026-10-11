package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurringOccurrence;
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
 * 固定账单草稿数据访问。
 *
 * <h2>幂等是数据库保证的</h2>
 * {@link #insertIfAbsent} 遇到 {@code UNIQUE(rule_id, due_date)} 冲突时返回 {@code false}
 * 而不是抛错——这让"生成草稿"这件事<b>重复执行不会产生重复数据</b>（BR-803），
 * 无论调用方是同一次启动里跑了两次、还是用户点了两次「刷新待确认账单」。
 *
 * <p>刻意<b>不用</b> {@code INSERT OR IGNORE}：那个写法会把 CHECK / NOT NULL 违规也一并忽略，
 * 于是"草稿一条都没生成、也没有任何报错"这种最难查的故障就有了入口。
 * 这里只把<b>唯一索引冲突</b>这一种情况当作正常结果，其余错误照常抛出。
 */
public final class RecurringOccurrenceRepository {

    private final ConnectionManager connections;

    public RecurringOccurrenceRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 写入一条待确认草稿；若该规则该到期日已存在则返回 {@code false}（幂等）。 */
    public boolean insertIfAbsent(RecurringOccurrence occurrence) {
        String insertSql = "INSERT INTO recurring_occurrence(rule_id, due_date, amount_minor, status, confirmed_txn_id, handled_at, skip_reason, created_at) VALUES(?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setLong(1, occurrence.ruleId());
            JdbcSupport.setDate(ps, 2, occurrence.dueDate());
            ps.setLong(3, occurrence.amount().toMinor());
            ps.setString(4, occurrence.status().dbValue());
            JdbcSupport.setNullableLong(ps, 5, occurrence.confirmedTxnId());
            JdbcSupport.setDateTime(ps, 6, occurrence.handledAt());
            JdbcSupport.setNullableString(ps, 7, occurrence.skipReason());
            ps.setString(8, Formatters.toDb(Formatters.now()));
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            if (isDuplicateDueDate(e)) {
                return false;
            }
            throw new DbException(friendly(e, "生成待确认账单"), e);
        }
    }

    /** 确认入账：状态改为已入账并关联账单。返回影响行数（0 表示该草稿已不是待确认状态）。 */
    public boolean markConfirmed(long occurrenceId, long txnId, LocalDateTime handledAt) {
        String updateSql = "UPDATE recurring_occurrence SET status = 'CONFIRMED', confirmed_txn_id = ?, handled_at = ? WHERE id = ? AND status = 'PENDING'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, txnId);
            JdbcSupport.setDateTime(ps, 2, handledAt);
            ps.setLong(3, occurrenceId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "确认待确认账单"), e);
        }
    }

    /** 跳过本次：状态改为已跳过并记录原因。 */
    public boolean markSkipped(long occurrenceId, String reason, LocalDateTime handledAt) {
        String updateSql = "UPDATE recurring_occurrence SET status = 'SKIPPED', skip_reason = ?, handled_at = ? WHERE id = ? AND status = 'PENDING'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, reason);
            JdbcSupport.setDateTime(ps, 2, handledAt);
            ps.setLong(3, occurrenceId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "跳过待确认账单"), e);
        }
    }

    /**
     * 把 {@code before} 之前仍然待确认的草稿标记为已过期。
     *
     * <p>只由用户显式发起的"清理过期草稿"调用（P-17），绝不在生成流程里自动执行：
     * 自动过期等于<b>悄悄丢掉一条提醒</b>，而"这笔房租我到底记没记"正是家庭账目里最不该出现的疑问。
     */
    public int expirePendingBefore(LocalDate before, LocalDateTime handledAt) {
        String updateSql = "UPDATE recurring_occurrence SET status = 'EXPIRED', handled_at = ? WHERE status = 'PENDING' AND due_date < ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            JdbcSupport.setDateTime(ps, 1, handledAt);
            JdbcSupport.setDate(ps, 2, before);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "清理过期草稿"), e);
        }
    }

    public Optional<RecurringOccurrence> findById(long occurrenceId) {
        String querySql = "SELECT * FROM recurring_occurrence WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, occurrenceId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toRecurringOccurrence(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取待确认账单"), e);
        }
    }

    /** 待确认草稿，按到期日排序（P-17 的顺序：先到期的先处理）。 */
    public List<RecurringOccurrence> findPending() {
        String querySql = "SELECT * FROM recurring_occurrence WHERE status = 'PENDING' ORDER BY due_date, rule_id";
        List<RecurringOccurrence> occurrences = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                occurrences.add(RowMappers.toRecurringOccurrence(rs));
            }
            return occurrences;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取待确认账单列表"), e);
        }
    }

    /** 某条规则的草稿（P-15 展开查看"已处理过哪几期"）。 */
    public List<RecurringOccurrence> findByRule(long ruleId) {
        String querySql = "SELECT * FROM recurring_occurrence WHERE rule_id = ? ORDER BY due_date DESC";
        List<RecurringOccurrence> occurrences = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, ruleId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    occurrences.add(RowMappers.toRecurringOccurrence(rs));
                }
            }
            return occurrences;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取规则的草稿"), e);
        }
    }

    public long countByStatus(OccurrenceStatus status) {
        String countSql = "SELECT COUNT(*) FROM recurring_occurrence WHERE status = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setString(1, status.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计草稿"), e);
        }
    }

    /** 待确认草稿笔数（状态栏与总览页的"本月 N 笔待确认账单"）。 */
    public long countPending() {
        return countByStatus(OccurrenceStatus.PENDING);
    }

    public long countByRule(long ruleId) {
        String countSql = "SELECT COUNT(*) FROM recurring_occurrence WHERE rule_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, ruleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计规则草稿"), e);
        }
    }

    /** 规则已确认入账的笔数（停用/删除规则前的影响面提示）。 */
    public long countConfirmedByRule(long ruleId) {
        String countSql = "SELECT COUNT(*) FROM recurring_occurrence WHERE rule_id = ? AND status = 'CONFIRMED'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, ruleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计规则已入账笔数"), e);
        }
    }

    /** 是否命中"同一规则同一到期日只能有一条草稿"的唯一索引（BR-803）。 */
    private static boolean isDuplicateDueDate(SQLException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        return message.contains("ux_occ_rule_due")
                || message.contains("recurring_occurrence.rule_id, recurring_occurrence.due_date");
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("ux_occ_txn") || message.contains("recurring_occurrence.confirmed_txn_id")) {
            return action + "失败：这笔草稿已经入账过了。数据没有被修改。";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：关联的规则或账单不存在。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：草稿内容不符合规定（已入账必须有账单、跳过必须填原因）。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

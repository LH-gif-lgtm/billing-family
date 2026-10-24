package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.Account;
import com.billing.domain.AuthorizedRecurringRuleView;
import com.billing.domain.AuthorizedBudgetView;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.SavingsGoal;
import com.billing.domain.SavingsGoalStatus;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnType;
import com.billing.infra.Formatters;
import com.billing.security.AccessContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Authorization-aware SQL for every family-finance read model. */
public final class AuthorizedFamilyFinanceRepository {
    private final ConnectionManager connections;

    public AuthorizedFamilyFinanceRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public List<Account> accounts(AccessContext actor, boolean activeOnly, LocalDateTime now) {
        String sql = "SELECT a.* FROM account a JOIN resource_access ra ON ra.resource_type='ACCOUNT' "
                + "AND ra.resource_id=a.id WHERE " + visible("ra", "ACCOUNT", "a.id")
                + (activeOnly ? " AND a.status='ACTIVE'" : "")
                + " ORDER BY CASE a.status WHEN 'ACTIVE' THEN 0 ELSE 1 END,a.sort_order,a.id";
        List<Account> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) result.add(RowMappers.toAccount(rs)); }
            return result;
        } catch (SQLException e) { throw failure("读取授权账户失败", e); }
    }

    public Optional<Account> account(AccessContext actor, long id, LocalDateTime now) {
        String sql = "SELECT a.* FROM account a JOIN resource_access ra ON ra.resource_type='ACCOUNT' "
                + "AND ra.resource_id=a.id WHERE a.id=? AND " + visible("ra", "ACCOUNT", "a.id");
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, id); bindVisibility(ps, 2, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toAccount(rs)) : Optional.empty();
            }
        } catch (SQLException e) { throw failure("读取授权账户详情失败", e); }
    }

    public Money visibleBalanceTotal(AccessContext actor, LocalDateTime now) {
        String sql = "SELECT IFNULL(SUM(a.balance_minor),0) FROM account a JOIN resource_access ra "
                + "ON ra.resource_type='ACCOUNT' AND ra.resource_id=a.id WHERE a.status='ACTIVE' AND "
                + visible("ra", "ACCOUNT", "a.id");
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) { return Money.ofMinor(rs.next() ? rs.getLong(1) : 0); }
        } catch (SQLException e) { throw failure("统计授权账户余额失败", e); }
    }

    public List<Budget> budgets(AccessContext actor, BudgetPeriod period, String key,
            LocalDateTime now) {
        String sql = "SELECT b.* FROM budget b JOIN resource_access ra ON ra.resource_type='BUDGET' "
                + "AND ra.resource_id=b.id WHERE b.period_type=? AND b.period_key=? AND "
                + visible("ra", "BUDGET", "b.id")
                + " ORDER BY CASE WHEN b.category_id IS NULL THEN 0 ELSE 1 END,b.id";
        List<Budget> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, period.dbValue()); ps.setString(2, key);
            bindVisibility(ps, 3, actor, now);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) result.add(RowMappers.toBudget(rs)); }
            return result;
        } catch (SQLException e) { throw failure("读取授权预算失败", e); }
    }

    public Optional<Long> budgetId(BudgetPeriod period, String key, Long categoryId) {
        String sql = "SELECT id FROM budget WHERE period_type=? AND period_key=? AND "
                + (categoryId == null ? "category_id IS NULL" : "category_id=?");
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, period.dbValue());
            ps.setString(2, key);
            if (categoryId != null) ps.setLong(3, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) { throw failure("检查预算归属失败", e); }
    }

    /** Analysis projection keeps personal and family budget ownership explicit. */
    public List<AuthorizedBudgetView> analysisBudgets(AccessContext actor, LocalDateTime now) {
        String sql = "SELECT b.*,ra.owner_member_id AS access_owner_member_id,"
                + "ra.visibility AS access_visibility FROM budget b JOIN resource_access ra "
                + "ON ra.resource_type='BUDGET' AND ra.resource_id=b.id WHERE "
                + visible("ra", "BUDGET", "b.id") + " ORDER BY b.period_type,b.period_key,b.id";
        List<AuthorizedBudgetView> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new AuthorizedBudgetView(RowMappers.toBudget(rs),
                        rs.getLong("access_owner_member_id"),
                        DataVisibility.valueOf(rs.getString("access_visibility"))));
            }
            return result;
        } catch (SQLException e) { throw failure("读取授权分析预算失败", e); }
    }

    public Money budgetSpent(AccessContext actor, Budget budget, LocalDateTime now) {
        DateRange range = budget.periodType() == BudgetPeriod.MONTH
                ? DateRange.ofMonth(budget.periodKey())
                : DateRange.ofYear(Integer.parseInt(budget.periodKey()));
        String categoryClause = budget.categoryId() == null ? ""
                : " AND (v.category_id=? OR v.category_parent_id=?)";
        String sql = "SELECT IFNULL(SUM(v.amount_minor),0) FROM v_txn_detail v JOIN resource_access ra ON ra.resource_type='TXN' AND ra.resource_id=v.id WHERE status='NORMAL' AND exclude_from_stats=0 AND v.txn_type='EXPENSE' "
                + "AND v.txn_time>=? AND v.txn_time<?" + categoryClause + " AND "
                + visible("ra", "TXN", "v.id");
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            int index = 3;
            if (budget.categoryId() != null) {
                ps.setLong(index++, budget.categoryId());
                ps.setLong(index++, budget.categoryId());
            }
            bindVisibility(ps, index, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                return Money.ofMinor(rs.next() ? rs.getLong(1) : 0);
            }
        } catch (SQLException e) { throw failure("统计授权预算用额失败", e); }
    }

    public List<RecurringRule> recurringRules(AccessContext actor, LocalDateTime now) {
        String sql = "SELECT r.* FROM recurring_rule r JOIN resource_access ra "
                + "ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id WHERE "
                + visible("ra", "RECURRING_RULE", "r.id") + " ORDER BY r.next_due_date,r.id";
        List<RecurringRule> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) result.add(RowMappers.toRecurringRule(rs)); }
            return result;
        } catch (SQLException e) { throw failure("读取授权固定账单失败", e); }
    }

    /** Selects the security owner in the same authorized statement as the rule itself. */
    public List<AuthorizedRecurringRuleView> analysisRecurringRules(AccessContext actor,
            LocalDateTime now) {
        String sql = "SELECT r.*,ra.owner_member_id AS access_owner_member_id,"
                + "ra.visibility AS access_visibility "
                + "FROM recurring_rule r JOIN resource_access ra "
                + "ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id WHERE "
                + visible("ra", "RECURRING_RULE", "r.id") + " ORDER BY r.next_due_date,r.id";
        List<AuthorizedRecurringRuleView> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new AuthorizedRecurringRuleView(
                          RowMappers.toRecurringRule(rs), rs.getLong("access_owner_member_id"),
                          DataVisibility.valueOf(rs.getString("access_visibility"))));
            }
            return result;
        } catch (SQLException e) { throw failure("读取授权分析固定账单失败", e); }
    }

    /**
     * Read-only occurrence evidence. A confirmed transaction needs independent transaction access;
     * knowing a rule never grants access to a private confirmation or its identifier.
     */
    public List<RecurringOccurrence> analysisOccurrences(AccessContext actor, DateRange range,
            LocalDateTime now) {
        String sql = "SELECT o.* FROM recurring_occurrence o JOIN recurring_rule r ON r.id=o.rule_id "
                + "JOIN resource_access ra ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id "
                + "WHERE o.due_date>=? AND o.due_date<=? AND "
                + visible("ra", "RECURRING_RULE", "r.id")
                + " AND (o.confirmed_txn_id IS NULL OR EXISTS (SELECT 1 FROM v_txn_detail v "
                + "JOIN resource_access ta ON ta.resource_type='TXN' AND ta.resource_id=v.id "
                + "WHERE v.id=o.confirmed_txn_id AND v.status='NORMAL' AND "
                + visible("ta", "TXN", "v.id") + ")) ORDER BY o.rule_id,o.due_date,o.id";
        List<RecurringOccurrence> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            JdbcSupport.setDate(ps, 1, range.from());
            JdbcSupport.setDate(ps, 2, range.to());
            int next = bindVisibility(ps, 3, actor, now);
            bindVisibility(ps, next, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(RowMappers.toRecurringOccurrence(rs));
            }
            return result;
        } catch (SQLException e) { throw failure("读取授权分析固定账单期次失败", e); }
    }

    public long pendingRecurringCount(AccessContext actor, LocalDateTime now) {
        String sql = "SELECT COUNT(*) FROM recurring_occurrence o JOIN recurring_rule r ON r.id=o.rule_id "
                + "JOIN resource_access ra ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id "
                + "WHERE o.status='PENDING' AND " + visible("ra", "RECURRING_RULE", "r.id");
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0; }
        } catch (SQLException e) { throw failure("统计授权固定账单失败", e); }
    }

    public List<RecurringOccurrence> pendingRecurringOccurrences(AccessContext actor,
            LocalDateTime now) {
        String sql = "SELECT o.* FROM recurring_occurrence o JOIN recurring_rule r ON r.id=o.rule_id "
                + "JOIN resource_access ra ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id "
                + "WHERE o.status='PENDING' AND " + visible("ra", "RECURRING_RULE", "r.id")
                + " ORDER BY o.due_date,o.rule_id";
        List<RecurringOccurrence> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(RowMappers.toRecurringOccurrence(rs));
            }
            return result;
        } catch (SQLException e) { throw failure("读取授权固定账单草稿失败", e); }
    }

    public Optional<RecurringRule> recurringRuleForOccurrence(AccessContext actor,
            long occurrenceId, LocalDateTime now) {
        String sql = "SELECT r.* FROM recurring_occurrence o JOIN recurring_rule r ON r.id=o.rule_id "
                + "JOIN resource_access ra ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id "
                + "WHERE o.id=? AND " + visible("ra", "RECURRING_RULE", "r.id");
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, occurrenceId);
            bindVisibility(ps, 2, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toRecurringRule(rs)) : Optional.empty();
            }
        } catch (SQLException e) { throw failure("读取授权固定账单草稿失败", e); }
    }

    public int expirePendingRecurring(AccessContext actor, LocalDate before,
            LocalDateTime handledAt, LocalDateTime now) {
        String sql = "UPDATE recurring_occurrence SET status='EXPIRED',handled_at=? "
                + "WHERE status='PENDING' AND due_date<? AND id IN (SELECT o.id FROM recurring_occurrence o "
                + "JOIN recurring_rule r ON r.id=o.rule_id JOIN resource_access ra "
                + "ON ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id WHERE "
                + visible("ra", "RECURRING_RULE", "r.id") + ")";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            JdbcSupport.setDateTime(ps, 1, handledAt);
            JdbcSupport.setDate(ps, 2, before);
            bindVisibility(ps, 3, actor, now);
            return ps.executeUpdate();
        } catch (SQLException e) { throw failure("清理授权固定账单草稿失败", e); }
    }

    public PeriodTotals periodTotals(AccessContext actor, DateRange range, LocalDateTime now) {
        String sql = "SELECT v.txn_type,COUNT(*),SUM(v.amount_minor) FROM v_txn_detail v JOIN resource_access ra ON ra.resource_type='TXN' AND ra.resource_id=v.id WHERE status='NORMAL' AND exclude_from_stats=0 AND v.txn_type<>'TRANSFER' "
                + "AND v.txn_time>=? AND v.txn_time<? AND " + visible("ra", "TXN", "v.id")
                + " GROUP BY v.txn_type";
        long income = 0, expense = 0, incomeCount = 0, expenseCount = 0;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            bindVisibility(ps, 3, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (TxnType.fromDb(rs.getString(1)) == TxnType.INCOME) {
                        incomeCount = rs.getLong(2); income = JdbcSupport.getLongOrZero(rs, 3);
                    } else { expenseCount = rs.getLong(2); expense = JdbcSupport.getLongOrZero(rs, 3); }
                }
            }
            return new PeriodTotals(Money.ofMinor(income), Money.ofMinor(expense), incomeCount, expenseCount);
        } catch (SQLException e) { throw failure("统计授权收支失败", e); }
    }

    public List<AggregateRow> categoryTotals(AccessContext actor, DateRange range, TxnType type,
            LocalDateTime now) {
        String sql = "SELECT IFNULL(v.category_parent_id,v.category_id),SUM(v.amount_minor),COUNT(*) FROM v_txn_detail v JOIN resource_access ra ON ra.resource_type='TXN' AND ra.resource_id=v.id WHERE status='NORMAL' AND exclude_from_stats=0 "
                + "AND v.txn_type=? AND v.txn_time>=? AND v.txn_time<? AND "
                + visible("ra", "TXN", "v.id") + " GROUP BY 1 ORDER BY 2 DESC";
        return aggregate(actor, range, type, now, sql);
    }

    public List<AggregateRow> dailyTotals(AccessContext actor, DateRange range, LocalDateTime now) {
        String sql = "SELECT date(v.txn_time),SUM(CASE WHEN v.txn_type='INCOME' THEN v.amount_minor ELSE 0 END),SUM(CASE WHEN v.txn_type='EXPENSE' THEN v.amount_minor ELSE 0 END) FROM v_txn_detail v JOIN resource_access ra ON ra.resource_type='TXN' AND ra.resource_id=v.id WHERE status='NORMAL' AND exclude_from_stats=0 AND v.txn_type<>'TRANSFER' "
                + "AND v.txn_time>=? AND v.txn_time<? AND " + visible("ra", "TXN", "v.id")
                + " GROUP BY 1 ORDER BY 1";
        List<AggregateRow> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            bindVisibility(ps, 3, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new AggregateRow(rs.getString(1), rs.getLong(2), rs.getLong(3)));
            }
            return result;
        } catch (SQLException e) { throw failure("统计授权趋势失败", e); }
    }

    public List<MemberAggregateRow> memberTotals(AccessContext actor, DateRange range,
            LocalDateTime now) {
        String sql = "SELECT v.member_id,COALESCE(v.member_name,'未指定'),"
                + "SUM(CASE WHEN v.txn_type='INCOME' THEN v.amount_minor ELSE 0 END),"
                + "SUM(CASE WHEN v.txn_type='EXPENSE' THEN v.amount_minor ELSE 0 END),COUNT(*) "
                + "FROM v_txn_detail v JOIN resource_access ra ON ra.resource_type='TXN' "
                + "AND ra.resource_id=v.id WHERE status='NORMAL' AND exclude_from_stats=0 "
                + "AND v.txn_type<>'TRANSFER' AND v.txn_time>=? AND v.txn_time<? AND "
                + visible("ra", "TXN", "v.id") + " GROUP BY v.member_id,v.member_name ORDER BY 4 DESC";
        List<MemberAggregateRow> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            bindVisibility(ps, 3, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Long memberId = rs.getObject(1) == null ? null : rs.getLong(1);
                    result.add(new MemberAggregateRow(memberId, rs.getString(2), rs.getLong(3),
                            rs.getLong(4), rs.getLong(5)));
                }
            }
            return result;
        } catch (SQLException e) { throw failure("统计授权成员收支失败", e); }
    }

    public List<SavingsGoal> goals(AccessContext actor, LocalDateTime now) {
        String sql = "SELECT g.* FROM savings_goal g JOIN resource_access ra "
                + "ON ra.resource_type='SAVINGS_GOAL' AND ra.resource_id=g.id WHERE "
                + visible("ra", "SAVINGS_GOAL", "g.id") + " ORDER BY g.status,g.target_date,g.id";
        List<SavingsGoal> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bindVisibility(ps, 1, actor, now);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) result.add(mapGoal(rs)); }
            return result;
        } catch (SQLException e) { throw failure("读取授权储蓄目标失败", e); }
    }

    public long insertGoal(SavingsGoal goal, LocalDateTime now) {
        String sql = "INSERT INTO savings_goal(household_id,owner_member_id,name,target_minor,saved_minor,"
                + "target_date,visibility,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql,
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, goal.householdId()); ps.setLong(2, goal.ownerMemberId());
            ps.setString(3, goal.name()); ps.setLong(4, goal.target().toMinor());
            ps.setLong(5, goal.saved().toMinor());
            JdbcSupport.setNullableString(ps, 6, goal.targetDate() == null ? null : goal.targetDate().toString());
            ps.setString(7, goal.visibility().name()); ps.setString(8, goal.status().name());
            ps.setString(9, Formatters.toDb(now)); ps.setString(10, Formatters.toDb(now));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) { if (keys.next()) return keys.getLong(1); }
            throw new DbException("创建储蓄目标后未返回编号");
        } catch (SQLException e) { throw failure("创建储蓄目标失败", e); }
    }

    private List<AggregateRow> aggregate(AccessContext actor, DateRange range, TxnType type,
            LocalDateTime now, String sql) {
        List<AggregateRow> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, type.dbValue());
            JdbcSupport.setDateTime(ps, 2, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 3, range.toExclusive().atStartOfDay());
            bindVisibility(ps, 4, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new AggregateRow(rs.getString(1), rs.getLong(2), rs.getLong(3)));
            }
            return result;
        } catch (SQLException e) { throw failure("统计授权分类失败", e); }
    }

    private static String visible(String alias, String type, String id) {
        return alias + ".household_id=? AND (" + alias + ".owner_member_id=? OR " + alias
                + ".visibility='FAMILY' OR (" + alias + ".visibility='PERSONAL_SHARED' AND ?<>'GUEST') "
                + "OR EXISTS (SELECT 1 FROM privacy_grant pg WHERE pg.owner_member_id=" + alias
                + ".owner_member_id AND pg.grantee_identity_id=? AND pg.revoked_at IS NULL "
                + "AND (pg.expires_at IS NULL OR pg.expires_at>?) AND ((pg.resource_type IS NULL "
                + "AND pg.resource_id IS NULL) OR (pg.resource_type='" + type + "' AND pg.resource_id="
                + id + "))))";
    }

    private static int bindVisibility(PreparedStatement ps, int i, AccessContext actor,
            LocalDateTime now) throws SQLException {
        ps.setLong(i++, actor.householdId()); ps.setLong(i++, actor.memberId());
        ps.setString(i++, actor.role().name()); ps.setLong(i++, actor.identityId());
        ps.setString(i++, Formatters.toDb(now)); return i;
    }

    private static SavingsGoal mapGoal(ResultSet rs) throws SQLException {
        return new SavingsGoal(rs.getLong("id"), rs.getLong("household_id"),
                rs.getLong("owner_member_id"), rs.getString("name"),
                Money.ofMinor(rs.getLong("target_minor")), Money.ofMinor(rs.getLong("saved_minor")),
                Formatters.parseDate(rs.getString("target_date")).orElse(null),
                DataVisibility.valueOf(rs.getString("visibility")),
                SavingsGoalStatus.valueOf(rs.getString("status")),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    private static DbException failure(String action, SQLException e) {
        return new DbException(action + "。数据没有被修改。", e);
    }

    public record AggregateRow(String key, long firstMinor, long secondOrCount) { }
    public record MemberAggregateRow(Long memberId, String name, long incomeMinor,
            long expenseMinor, long count) { }
}

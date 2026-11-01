package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TxnType;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 报表与统计的聚合查询（阶段 11）。
 *
 * <h2>四条实现纪律</h2>
 * <ol>
 *   <li><b>口径只来自 {@link StatsScope}</b>：每条聚合 SQL 都逐字包含它定义的口径片段，
 *       由架构测试 T-Arch-10 强制（INV-5）；</li>
 *   <li><b>一律从视图 {@code v_txn_detail} 读取</b>：显示名与 {@code exclude_from_stats}
 *       都在视图里拼好了，统计查询因此不需要 JOIN，也就不会出现"同一个数在两条 SQL 里
 *       JOIN 条件不同"这种最难查的偏差；</li>
 *   <li><b>SQL 是完整字面量，就地写在每个方法里</b>：不拼接、不用条件表达式挑 SQL、
 *       <b>也不作为参数在方法之间传递</b>（安全基线要求查询文本必须能被静态识别）。
 *       因此本类看起来"重复"——那是这个约束的直接结果，不是没整理。
 *       顺着它改反而会踩到注入扫描：请不要把 SQL 抽成参数或常量再传进来；</li>
 *   <li><b>分组聚合而不是循环单查</b>：账户维度用 5 条 GROUP BY 覆盖全部账户，
 *       而不是"每个账户 5 条短查询"——账户数增长时前者的代价恒定。</li>
 * </ol>
 *
 * <p>金额一律以整数分返回（{@link Money}），只有在界面层才会为了画图转成 double。
 *
 * <p><b>历史/测试专用：</b>本类不接收 actor，不能用于生产报表。生产聚合使用
 * {@code AuthorizedFamilyFinanceRepository}；第五阶段新增报表必须复用其可见性谓词。
 */
public final class StatsQueries {

    private final ConnectionManager connections;

    public StatsQueries(ConnectionManager connections) {
        this.connections = connections;
    }

    // =====================================================================
    // 收支合计（月度 / 年度报表与总览的核心数字）
    // =====================================================================

    /**
     * 区间内的收入、支出与结余（统计口径）。
     *
     * <p>转账与「余额调整」不会出现在结果里——不是被过滤掉，而是它们不属于收入与支出这个概念。
     */
    public PeriodTotals periodTotals(DateRange range) {
        String sumSql = "SELECT txn_type, COUNT(*), SUM(amount_minor) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type<>'TRANSFER' AND txn_time>=? AND txn_time<? GROUP BY txn_type";
        long incomeMinor = 0;
        long incomeCount = 0;
        long expenseMinor = 0;
        long expenseCount = 0;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    TxnType type = TxnType.fromDb(rs.getString(1));
                    long count = rs.getLong(2);
                    long amount = JdbcSupport.getLongOrZero(rs, 3);
                    if (type == TxnType.INCOME) {
                        incomeMinor = amount;
                        incomeCount = count;
                    } else if (type == TxnType.EXPENSE) {
                        expenseMinor = amount;
                        expenseCount = count;
                    }
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计收支合计"), e);
        }
        return new PeriodTotals(Money.ofMinor(incomeMinor), Money.ofMinor(expenseMinor),
                incomeCount, expenseCount);
    }

    // =====================================================================
    // 分类维度
    // =====================================================================

    /**
     * 支出按<b>一级分类</b>归并后的金额排行（子分类计入其父分类）。
     *
     * <p>为什么不按叶子分类排行：默认分类 66 条里近 50 条是二级分类，
     * 一张 50 片的饼图或 50 行排行对用户没有任何帮助——"餐饮花了多少"才是他想知道的，
     * "买菜 / 午餐 / 外卖各多少"是要下钻时才看的细节（{@link #expenseChildrenTotals}）。
     */
    public List<CategoryAmount> expenseCategoryTotals(DateRange range) {
        String sumSql = "SELECT IFNULL(category_parent_id, category_id) AS root_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND txn_time>=? AND txn_time<? GROUP BY root_id ORDER BY SUM(amount_minor) DESC";
        List<CategoryAmount> totals = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.add(new CategoryAmount(rs.getLong(1),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 2)), rs.getLong(3)));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类支出"), e);
        }
    }

    /** 收入按一级分类归并后的金额排行。 */
    public List<CategoryAmount> incomeCategoryTotals(DateRange range) {
        String sumSql = "SELECT IFNULL(category_parent_id, category_id) AS root_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='INCOME' AND txn_time>=? AND txn_time<? GROUP BY root_id ORDER BY SUM(amount_minor) DESC";
        List<CategoryAmount> totals = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.add(new CategoryAmount(rs.getLong(1),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 2)), rs.getLong(3)));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类收入"), e);
        }
    }

    /** 某个一级分类下的二级明细（下钻时才用得到）。 */
    public List<CategoryAmount> expenseChildrenTotals(DateRange range, long parentCategoryId) {
        String sumSql = "SELECT category_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND txn_time>=? AND txn_time<? AND category_parent_id=? GROUP BY category_id ORDER BY SUM(amount_minor) DESC";
        List<CategoryAmount> totals = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            ps.setLong(3, parentCategoryId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.add(new CategoryAmount(rs.getLong(1),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 2)), rs.getLong(3)));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计子分类支出"), e);
        }
    }

    /** 分类金额合计（排行用的一行）。 */
    public record CategoryAmount(long categoryId, Money amount, long count) {
    }

    // =====================================================================
    // 趋势（日 / 月）
    // =====================================================================

    /** 按天汇总（近 N 天的趋势图）。 */
    public List<BucketAmount> dailyTotals(DateRange range) {
        String sumSql = "SELECT date(txn_time) AS bucket, txn_type, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type<>'TRANSFER' AND txn_time>=? AND txn_time<? GROUP BY bucket, txn_type ORDER BY bucket";
        List<BucketAmount> buckets = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    buckets.add(new BucketAmount(rs.getString(1), TxnType.fromDb(rs.getString(2)),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 3)), rs.getLong(4)));
                }
            }
            return buckets;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计每日收支"), e);
        }
    }

    /** 按月汇总（年度报表与"近 12 个月"趋势）。 */
    public List<BucketAmount> monthlyTotals(DateRange range) {
        String sumSql = "SELECT substr(txn_time, 1, 7) AS bucket, txn_type, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type<>'TRANSFER' AND txn_time>=? AND txn_time<? GROUP BY bucket, txn_type ORDER BY bucket";
        List<BucketAmount> buckets = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    buckets.add(new BucketAmount(rs.getString(1), TxnType.fromDb(rs.getString(2)),
                            Money.ofMinor(JdbcSupport.getLongOrZero(rs, 3)), rs.getLong(4)));
                }
            }
            return buckets;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计每月收支"), e);
        }
    }

    /** 某个时间桶（一天或一个月）的合计。 */
    public record BucketAmount(String bucket, TxnType type, Money amount, long count) {
    }

    // =====================================================================
    // 账户维度（含转账与余额调整——账户报表回答的是"钱去哪了"）
    // =====================================================================

    /**
     * 全部账户在区间内的资金变化。
     *
     * <p>5 条分组查询覆盖所有账户：收入、支出、转出、转入（按转入账户分组）、余额调整。
     * 转账在两边各记一次（转出方记转出、转入方记转入）不是重复计数——
     * 它正是"这笔钱从哪来、到哪去"的完整表达，而总资产不受转账影响。
     */
    public List<AccountFlows> accountFlows(DateRange range) {
        Map<Long, long[]> byAccount = new LinkedHashMap<>();
        for (Long accountId : accountIds()) {
            byAccount.put(accountId, new long[6]);
        }
        sumIncomeByAccount(range, byAccount);
        sumExpenseByAccount(range, byAccount);
        sumTransferOutByAccount(range, byAccount);
        sumTransferInByAccount(range, byAccount);
        sumAdjustmentByAccount(range, byAccount);

        List<AccountFlows> flows = new ArrayList<>();
        for (Map.Entry<Long, long[]> entry : byAccount.entrySet()) {
            long[] values = entry.getValue();
            flows.add(new AccountFlows(entry.getKey(), Money.ofMinor(values[0]),
                    Money.ofMinor(values[1]), Money.ofMinor(values[3]), Money.ofMinor(values[2]),
                    Money.ofMinor(values[4]), values[5]));
        }
        return flows;
    }

    private void sumIncomeByAccount(DateRange range, Map<Long, long[]> target) {
        String sumSql = "SELECT account_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='INCOME' AND txn_time>=? AND txn_time<? GROUP BY account_id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long[] values = target.get(rs.getLong(1));
                    if (values != null) {
                        values[0] = JdbcSupport.getLongOrZero(rs, 2);
                        values[5] += rs.getLong(3);
                    }
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户收入"), e);
        }
    }

    private void sumExpenseByAccount(DateRange range, Map<Long, long[]> target) {
        String sumSql = "SELECT account_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type='EXPENSE' AND txn_time>=? AND txn_time<? GROUP BY account_id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long[] values = target.get(rs.getLong(1));
                    if (values != null) {
                        values[1] = JdbcSupport.getLongOrZero(rs, 2);
                        values[5] += rs.getLong(3);
                    }
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户支出"), e);
        }
    }

    private void sumTransferOutByAccount(DateRange range, Map<Long, long[]> target) {
        String sumSql = "SELECT account_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND txn_type='TRANSFER' AND txn_time>=? AND txn_time<? GROUP BY account_id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long[] values = target.get(rs.getLong(1));
                    if (values != null) {
                        values[2] = JdbcSupport.getLongOrZero(rs, 2);
                        values[5] += rs.getLong(3);
                    }
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户转出"), e);
        }
    }

    private void sumTransferInByAccount(DateRange range, Map<Long, long[]> target) {
        String sumSql = "SELECT target_account_id, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND txn_type='TRANSFER' AND txn_time>=? AND txn_time<? GROUP BY target_account_id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long[] values = target.get(rs.getLong(1));
                    if (values != null) {
                        values[3] = JdbcSupport.getLongOrZero(rs, 2);
                        values[5] += rs.getLong(3);
                    }
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户转入"), e);
        }
    }

    /** 余额调整净额（增加为正、减少为负），只出现在某一侧账户上。 */
    private void sumAdjustmentByAccount(DateRange range, Map<Long, long[]> target) {
        String sumSql = "SELECT account_id, SUM(signed_amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=1 AND txn_time>=? AND txn_time<? GROUP BY account_id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long[] values = target.get(rs.getLong(1));
                    if (values != null) {
                        values[4] = JdbcSupport.getLongOrZero(rs, 2);
                        values[5] += rs.getLong(3);
                    }
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计账户余额调整"), e);
        }
    }

    private List<Long> accountIds() {
        String querySql = "SELECT id FROM account ORDER BY sort_order, id";
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
            }
            return ids;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取账户列表"), e);
        }
    }

    /** 某账户在区间内的资金变化（金额均为正数，方向由字段名表达）。 */
    public record AccountFlows(long accountId, Money income, Money expense, Money transferIn,
                              Money transferOut, Money adjustment, long count) {
    }

    // =====================================================================
    // 成员维度（BR-606：成员支出、收入、结余、占比）
    // =====================================================================

    /** 按成员汇总收入与支出；未指定成员的账单归入 {@code memberId == null} 的一组。 */
    public List<MemberAmount> memberTotals(DateRange range) {
        String sumSql = "SELECT member_id, txn_type, SUM(amount_minor), COUNT(*) FROM v_txn_detail WHERE status='NORMAL' AND exclude_from_stats=0 AND txn_type<>'TRANSFER' AND txn_time>=? AND txn_time<? GROUP BY member_id, txn_type";
        Map<Long, long[]> byMember = new LinkedHashMap<>();
        Map<Long, Long> itemCounts = new LinkedHashMap<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sumSql)) {
            JdbcSupport.setDateTime(ps, 1, range.from().atStartOfDay());
            JdbcSupport.setDateTime(ps, 2, range.toExclusive().atStartOfDay());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long rawId = rs.getLong(1);
                    Long memberId = rs.wasNull() ? null : rawId;
                    TxnType type = TxnType.fromDb(rs.getString(2));
                    long amount = JdbcSupport.getLongOrZero(rs, 3);
                    long count = rs.getLong(4);
                    long[] totals = byMember.computeIfAbsent(memberId, key -> new long[2]);
                    if (type == TxnType.INCOME) {
                        totals[0] = amount;
                    } else if (type == TxnType.EXPENSE) {
                        totals[1] = amount;
                    }
                    itemCounts.merge(memberId, count, Long::sum);
                }
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计成员收支"), e);
        }
        List<MemberAmount> totals = new ArrayList<>();
        for (Map.Entry<Long, long[]> entry : byMember.entrySet()) {
            long[] values = entry.getValue();
            totals.add(new MemberAmount(entry.getKey(), Money.ofMinor(values[0]),
                    Money.ofMinor(values[1]), itemCounts.get(entry.getKey())));
        }
        return totals;
    }

    /** 某成员在区间内的收入与支出（金额均为正数）。 */
    public record MemberAmount(Long memberId, Money income, Money expense, long count) {

        public Money net() {
            return income.subtract(expense);
        }
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        return action + "失败：" + message + "。这只是统计，账单数据没有被修改。";
    }
}

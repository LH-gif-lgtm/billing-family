package com.billing.service;

import com.billing.domain.Account;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.BudgetUsage;
import com.billing.domain.CategoryStat;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TrendPoint;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnView;
import com.billing.repository.AccountRepository;
import com.billing.repository.TxnRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 总览（Dashboard，P-02）的数据组装。
 *
 * <h2>六张指标卡</h2>
 * 本月收入、本月支出、本月结余、账户总资产、待确认账单、预算提醒。
 * 前三个来自统计口径（{@link ReportService}），后三个来自各自的模块——
 * <b>总览页不自己算任何数字</b>，它只是把别处已经算好、并且被测试守住的结果摆在一起。
 * 这条纪律的价值在于：总览页的数字与对应模块页面上的数字必然相同，不会出现
 * "总览说 3000、预算页说 3800"。
 *
 * <h2>四张图</h2>
 * 近 12 个月收支趋势、近 30 天每日支出、本月支出分类占比、账户余额分布。
 * 图表数据也用整数分的 {@link TrendPoint}：只有 JavaFX 的图表 API 需要 double 时，
 * 才在界面层转一次，因此"图上各点之和"与指标卡的数字能精确对上。
 */
public final class DashboardService {

    private static final Logger log = LoggerFactory.getLogger(DashboardService.class);

    /** 总览页展示的最近账单条数。 */
    public static final int RECENT_LIMIT = 10;

    /** 日趋势图的天数。 */
    public static final int DAILY_TREND_DAYS = 30;

    /** 月趋势图的月数（含本月）。 */
    public static final int MONTHLY_TREND_MONTHS = 12;

    private final ReportService reports;
    private final TxnRepository txns;
    private final AccountRepository accounts;
    private final RecurringService recurringService;
    private final BudgetService budgetService;

    public DashboardService(ReportService reports, TxnRepository txns, AccountRepository accounts,
                            RecurringService recurringService, BudgetService budgetService) {
        this.reports = reports;
        this.txns = txns;
        this.accounts = accounts;
        this.recurringService = recurringService;
        this.budgetService = budgetService;
    }

    /**
     * 总览页的全部数据（一次组装好，界面只负责摆放）。
     *
     * <p>{@code today} 由调用方传入而不是内部取 {@code LocalDate.now()}：
     * 这样"某一天的总览"是可重复的，测试也能精确断言到月份边界。
     */
    public Snapshot snapshot(LocalDate today) {
        DateRange month = DateRange.ofMonth(today);
        String periodKey = BudgetPeriod.MONTH.keyOf(today);
        PeriodTotals monthTotals = reports.totals(month);
        long pending = recurringService.pendingCount();
        List<BudgetUsage> budgets = budgetService.listActive(BudgetPeriod.MONTH, periodKey);
        long attention = budgets.stream().filter(BudgetUsage::needsAttention).count();

        return new Snapshot(today,
                month,
                monthTotals,
                totalAssets(),
                pending,
                budgets.size(),
                attention,
                budgetService.summary(BudgetPeriod.MONTH, periodKey),
                recentTxns(),
                reports.recentMonthsTrend(today, MONTHLY_TREND_MONTHS),
                reports.dailyTrend(DateRange.ofLastDays(today, DAILY_TREND_DAYS)),
                reports.categoryStats(month, CategoryType.EXPENSE),
                balanceShares());
    }

    /**
     * 顶栏"本月心跳"用的三个数字（收入 / 支出 / 结余）。
     *
     * <p>单独一个方法是因为它每次切换页面都会被调用：只跑一条聚合查询，
     * 不必把整个快照（含四张图的数据）都算一遍。
     */
    public PeriodTotals currentMonthTotals(LocalDate today) {
        return reports.totals(DateRange.ofMonth(today));
    }

    /** 账户总资产（所有启用账户的余额之和）。 */
    public Money totalAssets() {
        Money total = Money.ZERO;
        for (Account account : accounts.findAll()) {
            if (account.isActive()) {
                total = total.add(account.balanceMinor());
            }
        }
        return total;
    }

    /** 最近若干笔账单（按时间倒序，含转账与余额调整——"最近发生了什么"要看全部）。 */
    public List<TxnView> recentTxns() {
        return txns.search(TxnQuery.builder()
                .sort(TxnQuery.SortField.TIME, true)
                .page(1)
                .pageSize(RECENT_LIMIT)
                .build()).items();
    }

    /**
     * 账户余额分布（"我的钱在哪里"）。
     *
     * <p>只统计<b>正余额</b>的账户：饼图里出现负值会让整张图失去意义（比例无法解释），
     * 负余额（例如信用卡欠款）在账户页与账户报表里都有明确展示，不必挤进这张图。
     */
    public List<BalanceShare> balanceShares() {
        List<Account> positive = new ArrayList<>();
        Money total = Money.ZERO;
        for (Account account : accounts.findAll()) {
            if (account.isActive() && account.balanceMinor().isPositive()) {
                positive.add(account);
                total = total.add(account.balanceMinor());
            }
        }
        List<BalanceShare> shares = new ArrayList<>();
        for (Account account : positive) {
            shares.add(new BalanceShare(account.name(), account.balanceMinor(),
                    Money.shareBasisPoints(account.balanceMinor(), total)));
        }
        return shares;
    }

    /** 总览页的全部数据。 */
    public record Snapshot(
            LocalDate today,
            DateRange month,
            PeriodTotals monthTotals,
            Money totalAssets,
            long pendingRecurring,
            int budgetCount,
            long budgetAttention,
            String budgetSummary,
            List<TxnView> recentTxns,
            List<TrendPoint> monthlyTrend,
            List<TrendPoint> dailyTrend,
            List<CategoryStat> expenseByCategory,
            List<BalanceShare> balanceShares) {

        /** 本月支出分类的合计（占比的分母）。 */
        public Money expenseCategoryTotal() {
            Money total = Money.ZERO;
            for (CategoryStat stat : expenseByCategory) {
                total = total.add(stat.amount());
            }
            return total;
        }

        /** 是否有任何值得提醒用户的事情（待确认账单或预算超支）。 */
        public boolean hasAlerts() {
            return pendingRecurring > 0 || budgetAttention > 0;
        }

        /** 指标卡下方的提示文案。 */
        public String alertText() {
            if (!hasAlerts()) {
                return "没有需要注意的事项";
            }
            List<String> parts = new ArrayList<>();
            if (pendingRecurring > 0) {
                parts.add(String.format("%d 笔待确认账单", pendingRecurring));
            }
            if (budgetAttention > 0) {
                parts.add(String.format("%d 项预算需要关注", budgetAttention));
            }
            return "需要处理：" + String.join("、", parts);
        }

        /** 最近账单里金额的展示（避免界面重复写格式化）。 */
        public static String amountOf(TxnView view) {
            return view.txn().amountMinor().format();
        }
    }

    /** 账户余额分布的一项（饼图）。 */
    public record BalanceShare(String accountName, Money balance, long shareBasisPoints) {

        /** 占比百分数（四舍五入）。 */
        public int sharePercent() {
            return Money.basisPointsToPercent(shareBasisPoints);
        }

        /** 饼图标签。 */
        public String label() {
            return String.format("%s %s（%d%%）", accountName, balance.format(), sharePercent());
        }
    }

    /** 供界面/测试核对：总资产的构成来源（账户 → 余额）。 */
    public Map<String, Money> assetBreakdown() {
        Map<String, Money> breakdown = new java.util.LinkedHashMap<>();
        for (Account account : accounts.findAll()) {
            if (account.isActive()) {
                breakdown.put(account.name(), account.balanceMinor());
            }
        }
        return breakdown;
    }
}

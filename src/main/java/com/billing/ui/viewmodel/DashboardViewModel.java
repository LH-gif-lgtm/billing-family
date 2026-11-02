package com.billing.ui.viewmodel;

import com.billing.domain.CategoryStat;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.SavingsGoalStatus;
import com.billing.domain.TrendPoint;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import com.billing.service.DashboardService;
import com.billing.service.FamilyFinanceService;
import com.billing.service.CategoryService;
import com.billing.security.SecuritySession;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 总览页视图模型（P-02）。
 *
 * <p>页面上的每个数字都来自 {@link DashboardService}——<b>总览页不自己算任何数字</b>。
 * 这条纪律的收益很直接：总览显示的本月支出与报表页、预算页的数字必然相同，
 * 不会出现"总览说 3000、预算页说 3800"这种用户无法判断谁对的情况。
 *
 * <p>图表数据保存在视图模型里（整数分的领域类型），由控制器在画图时转成 double——
 * 转换只发生在画图这一处，因此"图上各点之和"与指标卡的数字能精确对上。
 */
public final class DashboardViewModel {

    /** 一张指标卡。 */
    public record KpiCard(String title, String value, String hint, String styleClass) {

        /** 是否是"需要用户注意"的卡片（待确认账单、预算提醒）。 */
        public boolean needsAttention() {
            return "kpi-alert".equals(styleClass);
        }
    }

    /** 最近账单的一行。 */
    public record RecentRow(String time, String summary, String amount, String sourceLabel,
                            boolean counted) {
    }

    /** 当前身份有权查看的一项储蓄目标。百分比沿用 Money 的整数占比算法。 */
    public record GoalRow(String name, String progressText, int percent, String meta) {

        /**
         * ProgressBar 需要 0..1 的比例，而 percent 是 0..100 的整数展示百分比。
         * 这是「百分比 → 比例」的展示换算，与金额（元↔分）无关。
         */
        public double ratio() {
            return percent * 0.01;
        }
    }

    private final DashboardService dashboardService;
    private final FamilyFinanceService familyFinance;
    private final CategoryService categories;
    private final SecuritySession session;

    private final ObservableList<KpiCard> cards = FXCollections.observableArrayList();
    private final ObservableList<RecentRow> recent = FXCollections.observableArrayList();
    private final ObservableList<GoalRow> goals = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper monthLabel = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper alertText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper recentTitle = new ReadOnlyStringWrapper("最近账单");
    private final ReadOnlyObjectWrapper<QueryState> state =
            new ReadOnlyObjectWrapper<>(QueryState.IDLE);
    private Instant lastSuccessAt;

    private List<TrendPoint> monthlyTrend = List.of();
    private List<TrendPoint> dailyTrend = List.of();
    private List<CategoryStat> expenseByCategory = List.of();
    private List<com.billing.domain.BalanceShare> balanceShares = List.of();
    private PeriodTotals monthTotals = PeriodTotals.EMPTY;

    /** 历史/测试构造器；生产 UI 必须使用授权构造器。 */
    @Deprecated(forRemoval = true)
    public DashboardViewModel(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
        this.familyFinance = null;
        this.categories = null;
        this.session = null;
    }

    public DashboardViewModel(FamilyFinanceService familyFinance, CategoryService categories,
            SecuritySession session) {
        this.dashboardService = null;
        this.familyFinance = familyFinance;
        this.categories = categories;
        this.session = session;
    }

    public ObservableList<KpiCard> cards() {
        return cards;
    }

    public ObservableList<RecentRow> recent() {
        return recent;
    }

    public ObservableList<GoalRow> goals() {
        return goals;
    }

    public ReadOnlyStringProperty monthLabelProperty() {
        return monthLabel.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty alertTextProperty() {
        return alertText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty recentTitleProperty() {
        return recentTitle.getReadOnlyProperty();
    }

    /** 当前查询状态；ERROR/STALE_SNAPSHOT 时页面不得把旧金额当作最新结果。 */
    public ReadOnlyObjectProperty<QueryState> stateProperty() {
        return state.getReadOnlyProperty();
    }

    public QueryState state() {
        return state.get();
    }

    /** 最后一次成功刷新的时间；失败刷新不会推进它。 */
    public Instant lastSuccessAt() {
        return lastSuccessAt;
    }

    public List<TrendPoint> monthlyTrend() {
        return monthlyTrend;
    }

    public List<TrendPoint> dailyTrend() {
        return dailyTrend;
    }

    public List<CategoryStat> expenseByCategory() {
        return expenseByCategory;
    }

    /**
     * 饼图用的分类数据：**只保留最大的几项，其余合并成「其他」**。
     *
     * <h2>为什么必须合并（这是实测出来的，不是理论洁癖）</h2>
     * 真实账本一个月的支出通常集中在 2~3 个分类上，剩下 4~5 个各占 1%~2%。
     * 7 个切片一起画时，1% 的切片在 180px 的饼上只有 <b>2 像素</b>宽——看不见；
     * 而图例里 7 个色点又无法与"看不见的切片"对应。结果是：
     * 用户看着一张饼，既不知道每一块是什么，也不知道各占多少。
     *
     * <p>合并成「最大 5 项 + 其他」之后，每一块都足够大、颜色也能一一对上，
     * 而**总额一分不少**（「其他」就是其余各项之和）。
     *
     * @param topN 最多保留几项（不含「其他」）
     * @return 按金额降序的列表；不足 {@code topN + 2} 项时原样返回（没必要合并）
     */
    public List<CategoryStat> expenseByCategoryForPie(int topN) {
        if (expenseByCategory.size() <= topN + 1) {
            return expenseByCategory;
        }
        List<CategoryStat> sorted = new ArrayList<>(expenseByCategory);
        sorted.sort(java.util.Comparator.comparing((CategoryStat stat) -> stat.amount()).reversed());

        List<CategoryStat> result = new ArrayList<>(sorted.subList(0, topN));
        List<CategoryStat> tail = sorted.subList(topN, sorted.size());
        Money restAmount = Money.ZERO;
        long restCount = 0;
        for (CategoryStat stat : tail) {
            restAmount = restAmount.add(stat.amount());
            restCount += stat.count();
        }
        // categoryId 用 0 表示"合成项"：它不对应数据库里的任何分类，只在本页展示
        result.add(new CategoryStat(0L, "其他 " + tail.size() + " 项", CategoryType.EXPENSE,
                restAmount, restCount));
        return result;
    }

    public List<com.billing.domain.BalanceShare> balanceShares() {
        return balanceShares;
    }

    public Money expenseCategoryTotal() {
        return sumOf(expenseByCategory);
    }

    public PeriodTotals monthTotals() {
        return monthTotals;
    }

    /** 查询失败时清空当前快照；旧金额不能继续冒充最新成功结果。 */
    public void clearForError() {
        state.set(QueryState.ERROR);
        clearSnapshot();
    }

    /** 身份、权限或账本状态变化后主动作废旧快照。 */
    public void invalidate() {
        state.set(QueryState.STALE_SNAPSHOT);
        clearSnapshot();
    }

    private void clearSnapshot() {
        cards.clear();
        recent.clear();
        goals.clear();
        monthTotals = PeriodTotals.EMPTY;
        monthLabel.set("—");
        alertText.set("");
        recentTitle.set("最近账单");
        monthlyTrend = List.of();
        dailyTrend = List.of();
        expenseByCategory = List.of();
        balanceShares = List.of();
    }

    /** 刷新整个页面。{@code today} 由外部传入，便于测试固定到某一天。 */
    public void reload(LocalDate today) {
        state.set(QueryState.LOADING);
        try {
            if (familyFinance != null) {
                if (!reloadAuthorized(today)) {
                    // 未登录：如果此前已有成功快照，明确标记为失效，而不是保留旧金额。
                    state.set(lastSuccessAt == null ? QueryState.IDLE : QueryState.STALE_SNAPSHOT);
                    return;
                }
            } else {
                DashboardService.Snapshot snapshot = dashboardService.snapshot(today);
                monthTotals = snapshot.monthTotals();
                monthLabel.set(snapshot.month().label());
                alertText.set(snapshot.alertText());
                recentTitle.set(String.format("最近 %d 笔账单", snapshot.recentTxns().size()));

                cards.setAll(buildCards(snapshot));
                recent.setAll(snapshot.recentTxns().stream().map(DashboardViewModel::toRow).toList());
                goals.clear();
                monthlyTrend = snapshot.monthlyTrend();
                dailyTrend = snapshot.dailyTrend();
                expenseByCategory = snapshot.expenseByCategory();
                balanceShares = snapshot.balanceShares();
            }
            lastSuccessAt = Instant.now();
            state.set(recent.isEmpty() && monthTotals.incomeCount() == 0
                    && monthTotals.expenseCount() == 0 ? QueryState.EMPTY : QueryState.SUCCESS);
        } catch (RuntimeException e) {
            clearForError();
            throw e;
        }
    }

    /** @return 是否有已登录身份；未登录时不会查询任何账本数据。 */
    private boolean reloadAuthorized(LocalDate today) {
        var actor = session.currentOrNull();
        if (actor == null) {
            monthTotals = PeriodTotals.EMPTY;
            monthLabel.set(com.billing.domain.DateRange.ofMonth(today).label());
            alertText.set("请先登录家庭成员");
            recentTitle.set("最近账单");
            cards.setAll(
                    new KpiCard("本月收入", "—", "登录后显示", "kpi-normal"),
                    new KpiCard("本月支出", "—", "登录后显示", "kpi-normal"),
                    new KpiCard("本月结余", "—", "登录后显示", "kpi-normal"),
                    new KpiCard("账户总资产", "—", "登录后显示", "kpi-normal"),
                    new KpiCard("待确认账单", "—", "登录后显示", "kpi-normal"),
                    new KpiCard("预算", "—", "登录后显示", "kpi-normal"));
            recent.clear();
            goals.clear();
            monthlyTrend = List.of();
            dailyTrend = List.of();
            expenseByCategory = List.of();
            balanceShares = List.of();
            return false;
        }
        com.billing.domain.DateRange month = com.billing.domain.DateRange.ofMonth(today);
        monthTotals = familyFinance.totals(actor, month);
        monthLabel.set(month.label());

        long pending = familyFinance.pendingRecurringCount(actor);
        var visibleBudgets = familyFinance.budgetUsages(actor,
                com.billing.domain.BudgetPeriod.MONTH,
                com.billing.domain.BudgetPeriod.MONTH.keyOf(today));
        long budgetAttention = visibleBudgets.stream()
                .filter(com.billing.domain.BudgetUsage::needsAttention).count();
        Money assets = familyFinance.visibleAssets(actor);
        cards.setAll(
                new KpiCard("本月收入", monthTotals.income().format(), monthTotals.incomeCount() + " 笔", "kpi-income"),
                new KpiCard("本月支出", monthTotals.expense().format(), monthTotals.expenseCount() + " 笔", "kpi-expense"),
                new KpiCard("本月结余", monthTotals.net().format(), monthTotals.netText(), "kpi-net"),
                new KpiCard("账户总资产", assets.format(), "仅统计当前成员可见账户", "kpi-asset"),
                new KpiCard("待确认账单", String.valueOf(pending), pending == 0 ? "没有待处理" : "点击「固定账单」处理",
                        pending > 0 ? "kpi-alert" : "kpi-normal"),
                new KpiCard("预算提醒", String.valueOf(budgetAttention),
                        visibleBudgets.isEmpty() ? "当前范围尚未设置预算"
                                : budgetAttention == 0 ? "当前可见预算执行正常"
                                : "当前可见预算中有需要关注的项",
                        budgetAttention > 0 ? "kpi-alert" : "kpi-normal"));
        List<String> alerts = new ArrayList<>();
        if (pending > 0) {
            alerts.add("有待确认账单需要处理");
        }
        if (budgetAttention > 0) {
            alerts.add("有 " + budgetAttention + " 项预算需要关注");
        }
        alertText.set(alerts.isEmpty() ? "没有需要注意的事项" : String.join("；", alerts));

        var recentPage = familyFinance.transactions(actor, com.billing.domain.TxnQuery.builder()
                .includeVoided(true).pageSize(8).build());
        recent.setAll(recentPage.items().stream().map(DashboardViewModel::toRow).toList());
        recentTitle.set(String.format("最近 %d 笔账单", recent.size()));

        dailyTrend = TrendSeries.daily(month, familyFinance.dailyTotals(actor, month));
        monthlyTrend = java.util.stream.IntStream.rangeClosed(1, 12).mapToObj(number -> {
            var range = com.billing.domain.DateRange.ofMonth(LocalDate.of(today.getYear(), number, 1));
            PeriodTotals value = familyFinance.totals(actor, range);
            return TrendPoint.of(number + "月", value.income(), value.expense());
        }).toList();
        expenseByCategory = familyFinance.categoryTotals(actor, month, TxnType.EXPENSE).stream()
                .map(row -> {
                    long id = Long.parseLong(row.key());
                    return new CategoryStat(id, categories.pathOf(id), CategoryType.EXPENSE,
                            Money.ofMinor(row.firstMinor()), row.secondOrCount());
                }).toList();

        var positive = familyFinance.accounts(actor, true).stream()
                .filter(account -> account.balanceMinor().isPositive()).toList();
        Money positiveTotal = positive.stream().map(com.billing.domain.Account::balanceMinor)
                .reduce(Money.ZERO, Money::add);
        balanceShares = positive.stream().map(account -> new com.billing.domain.BalanceShare(
                account.name(), account.balanceMinor(), Money.shareBasisPoints(account.balanceMinor(), positiveTotal)))
                .toList();

        goals.setAll(familyFinance.savingsGoals(actor).stream()
                .filter(goal -> goal.status() == SavingsGoalStatus.ACTIVE)
                .limit(3)
                .map(goal -> {
                    int progress = Math.max(0, Math.min(100,
                            Money.sharePercent(goal.saved(), goal.target())));
                    String date = goal.targetDate() == null ? "未设置目标日期"
                            : "目标日期 " + goal.targetDate();
                    String visibility = switch (goal.visibility()) {
                        case FAMILY -> "家庭公开";
                        case PERSONAL_SHARED -> "个人公开";
                        case PRIVATE -> "个人隐私";
                    };
                    return new GoalRow(goal.name(),
                            goal.saved().format() + " / " + goal.target().format(),
                            progress, visibility + " · " + date);
                }).toList());
        return true;
    }

    /** 便捷方法：按"今天"刷新。 */
    public void reload() {
        reload(LocalDate.now());
    }

    private List<KpiCard> buildCards(DashboardService.Snapshot snapshot) {
        List<KpiCard> list = new ArrayList<>();
        list.add(new KpiCard("本月收入", snapshot.monthTotals().income().format(),
                snapshot.monthTotals().incomeCount() + " 笔", "kpi-income"));
        list.add(new KpiCard("本月支出", snapshot.monthTotals().expense().format(),
                snapshot.monthTotals().expenseCount() + " 笔", "kpi-expense"));
        list.add(new KpiCard("本月结余", snapshot.monthTotals().net().format(),
                snapshot.monthTotals().netText(), "kpi-net"));
        list.add(new KpiCard("账户总资产", snapshot.totalAssets().format(),
                snapshot.balanceShares().size() + " 个有余额的账户", "kpi-asset"));
        list.add(new KpiCard("待确认账单", String.valueOf(snapshot.pendingRecurring()),
                snapshot.pendingRecurring() == 0 ? "没有待处理" : "点击「固定账单」处理",
                snapshot.pendingRecurring() > 0 ? "kpi-alert" : "kpi-normal"));
        list.add(new KpiCard("预算提醒", String.valueOf(snapshot.budgetAttention()),
                snapshot.budgetSummary(),
                snapshot.budgetAttention() > 0 ? "kpi-alert" : "kpi-normal"));
        return list;
    }

    private static RecentRow toRow(TxnView view) {
        return new RecentRow(
                Formatters.toDisplay(view.txn().txnTime()),
                summaryOf(view),
                view.txn().amountMinor().format(),
                view.txn().source().label(),
                view.countsInStats());
    }

    /** 账单摘要：转账显示"转出 → 转入"，其余优先用备注，没有备注就用分类路径。 */
    private static String summaryOf(TxnView view) {
        if (view.txn().txnType() == TxnType.TRANSFER) {
            return String.format("%s → %s", nullToDash(view.accountName()),
                    nullToDash(view.targetAccountName()));
        }
        String remark = view.txn().remark();
        if (remark != null && !remark.isBlank()) {
            return remark;
        }
        String path = view.categoryPath();
        return path == null || path.isBlank() ? "（无分类）" : path;
    }

    private static String nullToDash(String text) {
        return text == null ? "—" : text;
    }

    private static Money sumOf(List<CategoryStat> stats) {
        Money total = Money.ZERO;
        for (CategoryStat stat : stats) {
            total = total.add(stat.amount());
        }
        return total;
    }
}

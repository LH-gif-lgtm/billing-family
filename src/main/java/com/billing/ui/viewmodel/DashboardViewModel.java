package com.billing.ui.viewmodel;

import com.billing.domain.CategoryStat;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TrendPoint;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import com.billing.service.DashboardService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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

    private final DashboardService dashboardService;

    private final ObservableList<KpiCard> cards = FXCollections.observableArrayList();
    private final ObservableList<RecentRow> recent = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper monthLabel = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper alertText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper recentTitle = new ReadOnlyStringWrapper("最近账单");

    private List<TrendPoint> monthlyTrend = List.of();
    private List<TrendPoint> dailyTrend = List.of();
    private List<CategoryStat> expenseByCategory = List.of();
    private List<DashboardService.BalanceShare> balanceShares = List.of();
    private PeriodTotals monthTotals = PeriodTotals.EMPTY;

    public DashboardViewModel(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    public ObservableList<KpiCard> cards() {
        return cards;
    }

    public ObservableList<RecentRow> recent() {
        return recent;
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

    public List<DashboardService.BalanceShare> balanceShares() {
        return balanceShares;
    }

    public Money expenseCategoryTotal() {
        return sumOf(expenseByCategory);
    }

    public PeriodTotals monthTotals() {
        return monthTotals;
    }

    /** 刷新整个页面。{@code today} 由外部传入，便于测试固定到某一天。 */
    public void reload(LocalDate today) {
        DashboardService.Snapshot snapshot = dashboardService.snapshot(today);
        monthTotals = snapshot.monthTotals();
        monthLabel.set(snapshot.month().label());
        alertText.set(snapshot.alertText());
        recentTitle.set(String.format("最近 %d 笔账单", snapshot.recentTxns().size()));

        cards.setAll(buildCards(snapshot));
        recent.setAll(snapshot.recentTxns().stream().map(DashboardViewModel::toRow).toList());
        monthlyTrend = snapshot.monthlyTrend();
        dailyTrend = snapshot.dailyTrend();
        expenseByCategory = snapshot.expenseByCategory();
        balanceShares = snapshot.balanceShares();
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

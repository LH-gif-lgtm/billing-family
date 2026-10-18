package com.billing.ui.viewmodel;

import com.billing.domain.AccountStat;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryStat;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TrendPoint;
import com.billing.repository.AuthorizedFamilyFinanceRepository;
import com.billing.security.SecuritySession;
import com.billing.service.CategoryService;
import com.billing.service.FamilyFinanceService;
import java.time.LocalDate;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 财务分析视图模型（P-18）。
 *
 * <p>五个页签回答五个不同的问题，刻意不合并：
 * <ul>
 *   <li><b>月度</b>：这个月挣了多少花了多少，谁花的（含成员支出）；</li>
 *   <li><b>分类</b>：钱花在哪些方面、各占多少；</li>
 *   <li><b>趋势</b>：这一年每个月的走向；</li>
 *   <li><b>年度</b>：全年汇总 + 12 个月的月度明细；</li>
 *   <li><b>账户</b>：钱在哪、这个月从哪进哪出（含转账与余额调整）。</li>
 * </ul>
 * 所有金额都来自 {@link ReportService}（统计口径在其中统一），本类只负责把结果整理成
 * 表格行。切换月份只改一个周期键，其余全部重新取数——不做增量缓存，
 * 因为"报表数据过期"比"报表慢几十毫秒"糟糕得多。
 */
public final class ReportViewModel {

    /** 分类报表的一行。 */
    public record CategoryRow(long categoryId, String path, String amountText, String shareText, long count) {
    }

    /** 账户报表的一行。 */
    public record AccountRow(long accountId, String name, String typeLabel, String openingText, String incomeText,
                             String expenseText, String transferText, String adjustmentText,
                             String closingText, boolean negative) {
    }

    /** 成员报表的一行。 */
    public record MemberRow(String name, String incomeText, String expenseText, String netText,
                            String shareText, boolean unspecified) {
    }

    /** 年度报表的一行（一个月）。 */
    public record MonthRow(String label, String incomeText, String expenseText, String netText) {
    }

    private final FamilyFinanceService reports;
    private final CategoryService categories;
    private final SecuritySession session;

    private final ObservableList<CategoryRow> expenseCategories = FXCollections.observableArrayList();
    private final ObservableList<CategoryRow> incomeCategories = FXCollections.observableArrayList();
    private final ObservableList<AccountRow> accountRows = FXCollections.observableArrayList();
    private final ObservableList<MemberRow> memberRows = FXCollections.observableArrayList();
    private final ObservableList<MonthRow> monthRows = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper periodText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper totalsText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper categorySummary = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper yearText = new ReadOnlyStringWrapper("");

    /** 当前查看的月份键（{@code 2026-09}）。 */
    private String periodKey = BudgetPeriod.MONTH.keyOf(LocalDate.now());

    private List<TrendPoint> monthTrend = List.of();
    private List<CategoryStat> expenseStats = List.of();
    private PeriodTotals totals = PeriodTotals.EMPTY;

    public ReportViewModel(FamilyFinanceService reports, CategoryService categories,
            SecuritySession session) {
        this.reports = reports;
        this.categories = categories;
        this.session = session;
    }

    public ObservableList<CategoryRow> expenseCategories() {
        return expenseCategories;
    }

    public ObservableList<CategoryRow> incomeCategories() {
        return incomeCategories;
    }

    public ObservableList<AccountRow> accountRows() {
        return accountRows;
    }

    public ObservableList<MemberRow> memberRows() {
        return memberRows;
    }

    public ObservableList<MonthRow> monthRows() {
        return monthRows;
    }

    public ReadOnlyStringProperty periodTextProperty() {
        return periodText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty totalsTextProperty() {
        return totalsText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty categorySummaryProperty() {
        return categorySummary.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty yearTextProperty() {
        return yearText.getReadOnlyProperty();
    }

    /** 当前月份的日趋势（趋势页签的折线图数据）。 */
    public List<TrendPoint> monthTrend() {
        return monthTrend;
    }

    /** 当前月份的支出分类（饼图数据）。 */
    public List<CategoryStat> expenseStats() {
        return expenseStats;
    }

    public String periodKey() {
        return periodKey;
    }

    public int year() {
        return BudgetPeriod.MONTH.startOf(periodKey).getYear();
    }

    public void previousMonth() {
        periodKey = BudgetPeriod.MONTH.previousKey(periodKey);
        refresh();
    }

    public void nextMonth() {
        periodKey = BudgetPeriod.MONTH.nextKey(periodKey);
        refresh();
    }

    public void currentMonth() {
        periodKey = BudgetPeriod.MONTH.keyOf(LocalDate.now());
        refresh();
    }

    public void selectMonth(String newPeriodKey) {
        if (BudgetPeriod.MONTH.isValidKey(newPeriodKey)) {
            periodKey = newPeriodKey;
            refresh();
        }
    }

    /** 重新取数（切换月份、切换页签、页面显示时都调用它；不做缓存，避免看到过期数字）。 */
    public void refresh() {
        var actor = session.requireCurrent();
        DateRange month = DateRange.ofMonth(periodKey);
        totals = reports.totals(actor, month);
        periodText.set(month.label());
        totalsText.set(String.format("收入 %s · 支出 %s · %s",
                totals.income().format(), totals.expense().format(), totals.netText()));

        expenseStats = categoryStats(actor, month, CategoryType.EXPENSE);
        Money expenseTotal = total(expenseStats);
        expenseCategories.setAll(expenseStats.stream()
                .map(stat -> new CategoryRow(stat.categoryId(), stat.path(), stat.amount().format(),
                        stat.sharePercent(expenseTotal) + "%", stat.count()))
                .toList());
        catalogSummary(expenseTotal);

        List<CategoryStat> incomeStats = categoryStats(actor, month, CategoryType.INCOME);
        Money incomeTotal = total(incomeStats);
        incomeCategories.setAll(incomeStats.stream()
                .map(stat -> new CategoryRow(stat.categoryId(), stat.path(), stat.amount().format(),
                        stat.sharePercent(incomeTotal) + "%", stat.count()))
                .toList());

        monthTrend = reports.dailyTotals(actor, month).stream()
                .map(row -> TrendPoint.of(row.key(), Money.ofMinor(row.firstMinor()),
                        Money.ofMinor(row.secondOrCount())))
                .toList();
        accountRows.setAll(reports.accounts(actor, false).stream()
                .map(account -> new AccountRow(account.id(), account.name(), account.type().label(), "—", "—", "—",
                        "—", "—", account.balanceMinor().format(), account.balanceMinor().isNegative()))
                .toList());
        memberRows.setAll(toMemberRows(reports.memberTotals(actor, month)));

        DateRange yearRange = DateRange.ofYear(year());
        yearText.set(String.format("%d 年 · 收入 %s · 支出 %s",
                year(), reports.totals(actor, DateRange.ofYear(year())).income().format(),
                reports.totals(actor, DateRange.ofYear(year())).expense().format()));
        monthRows.setAll(java.util.stream.IntStream.rangeClosed(1, 12)
                .mapToObj(monthNumber -> {
                    DateRange range = DateRange.ofMonth(LocalDate.of(year(), monthNumber, 1));
                    PeriodTotals value = reports.totals(actor, range);
                    TrendPoint point = TrendPoint.of(monthNumber + " 月",
                            value.income(), value.expense());
                    return new MonthRow(point.label(), point.income().format(),
                            point.expense().format(), netText(point));
                }).toList());
    }

    private void catalogSummary(Money expenseTotal) {
        categorySummary.set(expenseStats.isEmpty()
                ? "本月还没有支出"
                : String.format("共 %d 个分类，合计 %s；最大的一项占 %d%%",
                        expenseStats.size(), expenseTotal.format(),
                        expenseStats.get(0).sharePercent(expenseTotal)));
    }

    private List<MemberRow> toMemberRows(
            List<AuthorizedFamilyFinanceRepository.MemberAggregateRow> stats) {
        Money total = stats.stream().map(row -> Money.ofMinor(row.expenseMinor()))
                .reduce(Money.ZERO, Money::add);
        return stats.stream()
                .map(stat -> {
                    Money income = Money.ofMinor(stat.incomeMinor());
                    Money expense = Money.ofMinor(stat.expenseMinor());
                    return new MemberRow(stat.name(), income.format(), expense.format(),
                            income.subtract(expense).format(), Money.sharePercent(expense, total) + "%",
                            stat.memberId() == null);
                })
                .toList();
    }

    private List<CategoryStat> categoryStats(com.billing.security.AccessContext actor,
            DateRange range, CategoryType type) {
        com.billing.domain.TxnType txnType = type == CategoryType.INCOME
                ? com.billing.domain.TxnType.INCOME : com.billing.domain.TxnType.EXPENSE;
        return reports.categoryTotals(actor, range, txnType).stream().map(row -> {
            long id = Long.parseLong(row.key());
            return new CategoryStat(id, categories.pathOf(id), type,
                    Money.ofMinor(row.firstMinor()), row.secondOrCount());
        }).toList();
    }

    private static Money total(List<CategoryStat> stats) {
        return stats.stream().map(CategoryStat::amount).reduce(Money.ZERO, Money::add);
    }

    private static AccountRow toAccountRow(AccountStat stat) {
        return new AccountRow(stat.accountId(), stat.name(), stat.type().label(), stat.openingBalance().format(),
                stat.income().format(), stat.expense().format(),
                String.format("%s / %s", stat.transferIn().format(), stat.transferOut().format()),
                stat.adjustment().format(), stat.balance().format(),
                stat.balance().isNegative());
    }

    private static String netText(TrendPoint point) {
        Money net = point.net();
        return net.isNegative() ? "支出多 " + net.abs().format() : net.format();
    }
}

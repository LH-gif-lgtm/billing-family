package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.AccountStat;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryStat;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.MemberStat;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TrendPoint;
import com.billing.domain.TxnType;
import com.billing.repository.TxnRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 统计与报表测试（阶段 11 的核心验收）。
 *
 * <h2>两个必须被守住的数字</h2>
 * <ol>
 *   <li><b>INV-5：转账与「余额调整」不计入收支。</b>这不是"少算一点"的问题——从银行卡转 5000 到微信，
 *       如果算进去，本月收入与支出会同时虚增 5000，用户会以为自己这个月挣了 5000 又花了 5000；</li>
 *   <li><b>三处数字必须相同。</b>总览页、报表页、预算页对"本月支出"的回答必须完全一致。
 *       只要有一处口径不同，用户就无法判断谁对——而这正是他最需要信任这个软件的地方。</li>
 * </ol>
 */
class StatsReportTest extends ServiceTestBase {

    /** 报表基准：2026 年 9 月。 */
    private static final LocalDate SEPTEMBER_DAY = LocalDate.of(2026, 9, 15);

    /** 夹具里的固定数字，断言直接引用它们，避免"多处各写一遍数字"。 */
    private static final Money INCOME_TOTAL = Money.parse("8500");
    private static final Money EXPENSE_TOTAL = Money.parse("1800");
    private static final Money OPENING_ASSETS = Money.parse("2000");

    private long secondMemberId;

    @BeforeEach
    void prepareSecondMember() {
        secondMemberId = memberService.create("家人", null);
    }

    // ================= INV-5：口径 =================

    @Test
    @DisplayName("T-Stats-01（INV-5）：转账与余额调整不进收支，作废账单也不进")
    void onlyIncomeAndExpenseCount() {
        seedMixedMonth();

        PeriodTotals totals = reportService.monthTotals(SEPTEMBER_DAY);

        assertEquals(INCOME_TOTAL, totals.income(), "只算两笔工资类收入");
        assertEquals(2, totals.incomeCount());
        assertEquals(EXPENSE_TOTAL, totals.expense(), "只算买菜 800 + 房租 1000");
        assertEquals(2, totals.expenseCount(), "作废的那笔不计入笔数");
        assertEquals(INCOME_TOTAL.subtract(EXPENSE_TOTAL), totals.net());

        // 另一条历史路径（列表/报表共用）必须给出同样的数字——两条路径口径分叉是最危险的漂移
        List<TxnRepository.AmountByType> legacy = transactionService.statsTotalsForMonth(SEPTEMBER_DAY);
        assertEquals(INCOME_TOTAL, amountOf(legacy, TxnType.INCOME));
        assertEquals(EXPENSE_TOTAL, amountOf(legacy, TxnType.EXPENSE));
    }

    @Test
    @DisplayName("T-Stats-02：总览、报表、预算三处对「本月支出」给出同一个数字")
    void threePlacesAgreeOnTheSameNumber() {
        seedMixedMonth();
        budgetService.save(adminActor(), BudgetPeriod.MONTH, "2026-09", null, Money.parse("5000"),
                80, 100, 120, null);

        Money fromReport = reportService.monthTotals(SEPTEMBER_DAY).expense();
        Money fromDashboard = dashboardService.snapshot(SEPTEMBER_DAY).monthTotals().expense();
        Money fromBudget = budgetService.list(BudgetPeriod.MONTH, "2026-09").get(0).used();

        assertEquals(EXPENSE_TOTAL, fromReport);
        assertEquals(fromReport, fromDashboard, "总览与报表必须一致");
        assertEquals(fromReport, fromBudget, "预算已用额与报表必须一致");
    }

    // ================= 分类 =================

    @Test
    @DisplayName("T-Stats-03：分类归并到一级分类，占比合计为 100%")
    void categorySharesRollUpAndSumToTotal() {
        seedMixedMonth();

        List<CategoryStat> stats = reportService.categoryStats(DateRange.ofMonth(SEPTEMBER_DAY),
                CategoryType.EXPENSE);
        Money total = reportService.categoryTotal(stats);

        assertEquals(EXPENSE_TOTAL, total);
        assertEquals(2, stats.size(), "餐饮（含买菜的 800）与居住（房租 1000）两条");
        assertTrue(stats.stream().anyMatch(stat -> stat.path().equals("餐饮")
                && stat.amount().equals(Money.parse("800"))), "买菜的 800 应归入餐饮");
        assertTrue(stats.stream().anyMatch(stat -> stat.path().equals("居住")
                && stat.amount().equals(Money.parse("1000"))));

        CategoryStat living = stats.stream().filter(stat -> stat.path().equals("居住"))
                .findFirst().orElseThrow();
        assertEquals(56, living.sharePercent(total), "1000/1800 ≈ 56%");
        long shareSum = stats.stream().mapToLong(stat -> stat.shareBasisPoints(total)).sum();
        assertTrue(Math.abs(shareSum - 10_000L) <= 2, "占比之和应当约为 100%："
                + shareSum + "（万分比）");
    }

    @Test
    @DisplayName("T-Stats-03b：子分类下钻的合计等于一级分类的金额")
    void childBreakdownMatchesParent() {
        seedMixedMonth();

        long foodParentId = categories.findByNameAndParent("餐饮", CategoryType.EXPENSE, null)
                .orElseThrow().id();
        List<CategoryStat> children = reportService.childCategoryStats(
                DateRange.ofMonth(SEPTEMBER_DAY), foodParentId);

        assertEquals(1, children.size());
        assertEquals("餐饮 / 买菜", children.get(0).path());
        assertEquals(Money.parse("800"), children.get(0).amount());
    }

    // ================= 趋势 =================

    @Test
    @DisplayName("T-Stats-04：日趋势补齐每一天，各点之和等于区间合计")
    void dailyTrendIsCompleteAndSumsUp() {
        seedMixedMonth();

        List<TrendPoint> points = reportService.dailyTrend(DateRange.ofMonth(SEPTEMBER_DAY));

        assertEquals(30, points.size(), "9 月有 30 天，每天都要有点");
        PeriodTotals totals = reportService.monthTotals(SEPTEMBER_DAY);
        assertEquals(totals.income().toMinor(), sumIncome(points));
        assertEquals(totals.expense().toMinor(), sumExpense(points));
        assertTrue(points.stream().anyMatch(TrendPoint::isEmpty),
                "没有账单的那天必须存在且为 0（否则折线会把两天连成一条直线）");
    }

    @Test
    @DisplayName("T-Stats-04b：年度报表固定 12 个点，求和等于年度合计")
    void yearlyTrendSumsUp() {
        seedMixedMonth();
        spend("300", foodCategoryId, LocalDate.of(2026, 8, 15).atTime(10, 0), null);

        List<TrendPoint> points = reportService.yearlyTrend(2026);

        assertEquals(12, points.size());
        assertEquals("1 月", points.get(0).label());
        assertEquals("12 月", points.get(11).label());
        PeriodTotals year = reportService.yearTotals(2026);
        assertEquals(year.income().toMinor(), sumIncome(points));
        assertEquals(year.expense().toMinor(), sumExpense(points));
        assertEquals(EXPENSE_TOTAL.add(Money.parse("300")), year.expense(), "8 月 300 + 9 月 1800");
    }

    @Test
    @DisplayName("T-Stats-04c：近 12 个月趋势以传入日期为基准（不依赖系统时钟）")
    void recentMonthsTrendUsesGivenDate() {
        seedMixedMonth();

        List<TrendPoint> points = reportService.recentMonthsTrend(SEPTEMBER_DAY, 12);

        assertEquals(12, points.size());
        assertEquals("2025-10", points.get(0).label());
        assertEquals("2026-09", points.get(11).label());
        assertEquals(EXPENSE_TOTAL.toMinor(), sumExpense(points));
    }

    // ================= 账户 =================

    @Test
    @DisplayName("T-Stats-05：账户报表「期初 + 净变化 = 期末」，转账两边各记一次且总资产不变")
    void accountReportReconciles() {
        seedMixedMonth();

        List<AccountStat> stats = reportService.accountStats(DateRange.ofMonth(SEPTEMBER_DAY));

        for (AccountStat stat : stats) {
            assertEquals(stat.balance(), stat.openingBalance().add(stat.netChange()),
                    stat.name() + " 的期初 + 净变化必须等于期末（当前余额）");
        }

        AccountStat cash = byName(stats, "现金");
        AccountStat bank = byName(stats, "银行卡");
        assertEquals(Money.parse("5000"), cash.transferIn());
        assertEquals(Money.ZERO, cash.transferOut());
        assertEquals(Money.parse("5000"), bank.transferOut());
        assertEquals(Money.ZERO, bank.transferIn());
        assertEquals(Money.parse("200"), cash.adjustment(), "余额调整只落在被调整的那个账户上");
        assertEquals(0, bank.adjustment().toMinor());

        // 转账不改总资产；余额调整会改（它是"账面与实际对齐"的结果，不是收支）
        Money expected = OPENING_ASSETS.add(INCOME_TOTAL).subtract(EXPENSE_TOTAL)
                .add(Money.parse("200"));
        assertEquals(expected, dashboardService.totalAssets());
    }

    // ================= 成员 =================

    @Test
    @DisplayName("T-Stats-06（BR-606）：成员支出合计等于总支出，未指定成员单独成行")
    void memberStatsSumToTotalExpense() {
        seedMixedMonth();

        List<MemberStat> stats = reportService.memberStats(DateRange.ofMonth(SEPTEMBER_DAY));
        Money total = reportService.memberExpenseTotal(stats);

        assertEquals(EXPENSE_TOTAL, total, "成员支出合计必须等于总支出");
        assertTrue(stats.stream().anyMatch(MemberStat::isUnspecified),
                "未指定成员的账单必须单独成行，不能被悄悄丢掉");

        MemberStat me = stats.stream().filter(stat -> "我".equals(stat.name()))
                .findFirst().orElseThrow();
        assertEquals(Money.parse("800"), me.expense());
        assertEquals(44, me.expenseSharePercent(total), "800/1800 ≈ 44%");

        MemberStat family = stats.stream().filter(stat -> "家人".equals(stat.name()))
                .findFirst().orElseThrow();
        assertEquals(INCOME_TOTAL.subtract(Money.parse("8000")), family.income());
        assertEquals(Money.ZERO, family.expense());
    }

    // ================= 边界 =================

    @Test
    @DisplayName("T-Stats-07：没有任何数据时不抛异常，各项为 0，趋势仍然是完整曲线")
    void emptyDataIsSafe() {
        DateRange range = DateRange.ofMonth(SEPTEMBER_DAY);

        PeriodTotals totals = reportService.totals(range);
        assertTrue(totals.isEmpty());
        assertEquals(Money.ZERO, totals.net());
        assertTrue(reportService.categoryStats(range, CategoryType.EXPENSE).isEmpty());
        assertTrue(reportService.memberStats(range).isEmpty());
        assertEquals(30, reportService.dailyTrend(range).size(), "空数据也要有完整日期轴");

        DashboardService.Snapshot snapshot = dashboardService.snapshot(SEPTEMBER_DAY);
        assertTrue(snapshot.monthTotals().isEmpty());
        assertTrue(snapshot.recentTxns().isEmpty());
        assertEquals(12, snapshot.monthlyTrend().size());
        assertFalse(snapshot.hasAlerts());
        assertEquals("没有需要注意的事项", snapshot.alertText());
    }

    @Test
    @DisplayName("T-Stats-08：月初零点前后分属两个月，跨年也不串")
    void crossMonthAndYearBoundaries() {
        spend("100", foodCategoryId, LocalDate.of(2025, 12, 31).atTime(23, 30), null);
        spend("200", foodCategoryId, LocalDate.of(2026, 1, 1).atTime(0, 30), null);
        income("1000", LocalDate.of(2026, 9, 1).atTime(9, 0), meId);

        assertEquals(Money.parse("100"), reportService.monthTotals("2025-12").expense(),
                "23:30 仍然属于 12 月");
        assertEquals(Money.parse("200"), reportService.monthTotals("2026-01").expense(),
                "次日 00:30 属于 1 月");
        assertEquals(Money.parse("-100"), reportService.yearTotals(2025).net());
        assertEquals(Money.parse("800"), reportService.yearTotals(2026).net(), "1000 − 200");
    }

    @Test
    @DisplayName("T-Stats-09：账户余额分布只含正余额账户，占比之和为 100%")
    void balanceSharesOnlyPositiveAccounts() {
        seedMixedMonth();

        List<com.billing.domain.BalanceShare> shares = dashboardService.balanceShares();

        assertTrue(shares.stream().allMatch(share -> share.balance().isPositive()));
        long shareSum = shares.stream().mapToLong(com.billing.domain.BalanceShare::shareBasisPoints).sum();
        assertTrue(Math.abs(shareSum - 10_000L) <= 2, "占比之和应当是 100%：" + shareSum
                + "（" + shares + "）");
        assertTrue(dashboardService.assetBreakdown().size() >= 2);
    }

    @Test
    @DisplayName("T-Stats-10：总览的警告汇总把待确认账单与预算提醒都算进来")
    void dashboardAlertsAggregateBothSources() {
        seedMixedMonth();
        LocalDate today = LocalDate.now(TEST_CLOCK);
        recurringService.createRule(adminActor(), "房租", TxnType.EXPENSE, Money.parse("3000"), cashAccountId,
                rentCategoryId, null, com.billing.domain.RecurrenceFrequency.MONTHLY, 1,
                today.minusMonths(1), null, null);
        recurringService.generateDue(adminActor(), today);
        budgetService.save(adminActor(), BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("100"), 80, 100, 120, null);

        DashboardService.Snapshot snapshot = dashboardService.snapshot(today);

        assertTrue(snapshot.pendingRecurring() >= 2, "两期房租草稿");
        assertEquals(1, snapshot.budgetCount());
        assertEquals(1, snapshot.budgetAttention(), "100 元预算早就超了");
        assertTrue(snapshot.alertText().contains("待确认账单"));
        assertTrue(snapshot.alertText().contains("预算"));
    }

    // ================= 夹具 =================

    /**
     * 造一个"什么都有"的月份，用来验证口径：
     * <pre>
     *   收入：工资 8000（我，银行卡）、500（家人，银行卡）      → 8500，2 笔
     *   支出：买菜 800（我，现金）、房租 1000（未指定，现金）  → 1800，2 笔
     *   转账：银行卡 → 现金 5000                               → 不进收支
     *   余额调整：现金 +200                                    → 不进收支
     *   作废：现金支出 300 后作废                              → 不进收支
     * </pre>
     */
    private void seedMixedMonth() {
        LocalDateTime noon = SEPTEMBER_DAY.atTime(12, 0);
        income("8000", noon, meId);
        income("500", noon.plusHours(1), secondMemberId);
        spend("800", foodCategoryId, noon.plusHours(2), meId);
        spend("1000", rentCategoryId, noon.plusHours(3), null);
        transactionService.create(adminActor(), TransactionCommand
                .transfer(Money.parse("5000"), bankAccountId, cashAccountId, noon.plusHours(4))
                .confirmedByUser());
        transactionService.adjustBalance(adminActor(), cashAccountId,
                accounts.findById(cashAccountId).orElseThrow().balanceMinor().add(Money.parse("200")),
                "对账");
        SaveOutcome voided = transactionService.create(adminActor(), TransactionCommand
                .expense(Money.parse("300"), cashAccountId, foodCategoryId, noon.plusHours(5))
                .confirmedByUser());
        transactionService.voidTxn(adminActor(), voided.txnId(), "记错了");
    }

    private void spend(String amount, long categoryId, LocalDateTime when, Long memberId) {
        TransactionCommand command = TransactionCommand
                .expense(Money.parse(amount), cashAccountId, categoryId, when).confirmedByUser();
        transactionService.create(adminActor(), memberId == null ? command : command.withMember(memberId));
    }

    private void income(String amount, LocalDateTime when, Long memberId) {
        TransactionCommand command = TransactionCommand.income(Money.parse(amount), bankAccountId,
                salaryCategoryId, when).confirmedByUser();
        transactionService.create(adminActor(), memberId == null ? command : command.withMember(memberId));
    }

    private static AccountStat byName(List<AccountStat> stats, String name) {
        return stats.stream().filter(stat -> stat.name().equals(name)).findFirst().orElseThrow();
    }

    private static Money amountOf(List<TxnRepository.AmountByType> totals, TxnType type) {
        return totals.stream().filter(total -> total.type() == type).findFirst()
                .map(TxnRepository.AmountByType::total).orElse(Money.ZERO);
    }

    private static long sumIncome(List<TrendPoint> points) {
        return points.stream().mapToLong(point -> point.income().toMinor()).sum();
    }

    private static long sumExpense(List<TrendPoint> points) {
        return points.stream().mapToLong(point -> point.expense().toMinor()).sum();
    }
}

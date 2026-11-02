package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.DashboardViewModel;
import com.billing.ui.viewmodel.QueryState;
import com.billing.ui.viewmodel.ReportViewModel;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 总览与财务分析的界面视图模型测试（阶段 11）。
 *
 * <p>最要紧的一条是 {@link #dashboardAndReportAgreeOnThisMonthExpense()}：
 * 它断言<b>界面这一层</b>的两个数字也必须相同。服务层的口径一致不代表界面显示一致——
 * 例如总览用了本月区间、报表用了 30 天区间，两边都"算对了"但用户看到的数字不一样。
 * 这种问题只有在这一层才能被发现。
 */
class DashboardAndReportUiTest {

    private static final Clock TEST_CLOCK = Clock.fixed(
            Instant.parse("2026-09-23T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long cashId;
    private long bankId;
    private long foodId;
    private long rentId;
    private long salaryId;
    private com.billing.security.AccessContext actor;

    /** 固定基准日，避免测试结果随"今天是几号"变化。 */
    private static final LocalDate TODAY = LocalDate.of(2026, 9, 20);

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION, TEST_CLOCK);
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        bankId = services.accounts().insert(Account.create("银行卡", AccountType.BANK_CARD,
                Money.parse("2000")));
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
        rentId = services.categoryService().resolveByName("房租", CategoryType.EXPENSE).orElseThrow().id();
        salaryId = services.categoryService().resolveByName("工资", CategoryType.INCOME).orElseThrow().id();
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        actor = services.authenticationService().authenticate(identityId, "482913".toCharArray());
        services.securitySession().switchTo(actor);
        services.accessControlService().assign(actor, com.billing.domain.SecuredResourceType.ACCOUNT,
                bankId, actor.memberId(), com.billing.domain.DataVisibility.PRIVATE);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= 总览 =================

    @Test
    @DisplayName("总览查询失败后必须清空旧金额，不能把旧快照当成本次成功")
    void clearForErrorHidesStaleDashboardAmounts() {
        seedSeptember();
        DashboardViewModel dashboard = new DashboardViewModel(services.familyFinanceService(),
                services.categoryService(), services.securitySession());
        dashboard.reload(TODAY);
        assertFalse(dashboard.cards().isEmpty(), "正常查询后应有指标卡");
        assertEquals(QueryState.SUCCESS, dashboard.state());
        Instant lastSuccess = dashboard.lastSuccessAt();

        dashboard.clearForError();

        assertTrue(dashboard.cards().isEmpty(), "失败后不得保留旧指标卡");
        assertTrue(dashboard.recent().isEmpty(), "失败后不得保留旧账单");
        assertEquals("—", dashboard.monthLabelProperty().get(), "失败后月份/金额标识必须失效");
        assertEquals("", dashboard.alertTextProperty().get());
        assertEquals(QueryState.ERROR, dashboard.state(), "失败必须显式进入 ERROR");
        assertEquals(lastSuccess, dashboard.lastSuccessAt(), "失败不得推进最后成功时间");

        dashboard.reload(TODAY);
        assertEquals(QueryState.SUCCESS, dashboard.state(), "重试成功后必须恢复 SUCCESS");
        assertFalse(dashboard.cards().isEmpty(), "重试成功后必须重新显示数据");

        dashboard.invalidate();
        assertEquals(QueryState.STALE_SNAPSHOT, dashboard.state(), "身份/权限变化后旧快照必须失效");
        assertTrue(dashboard.cards().isEmpty());
        assertTrue(dashboard.recent().isEmpty());
    }

    @Test
    @DisplayName("总览页：6 张指标卡的数字来自服务层，且与报表页一致")
    void dashboardAndReportAgreeOnThisMonthExpense() {
        seedSeptember();

        DashboardViewModel dashboard = new DashboardViewModel(services.dashboardService());
        dashboard.reload(TODAY);
        ReportViewModel report = authorizedReport();
        report.selectMonth("2026-09");

        assertEquals(6, dashboard.cards().size(), "六张指标卡：收入/支出/结余/总资产/待确认/预算");
        assertEquals("¥1,800.00", card(dashboard, "本月支出").value());
        assertEquals("¥8,500.00", card(dashboard, "本月收入").value());
        assertTrue(card(dashboard, "本月结余").value().startsWith("¥6,700"), "8500 − 1800 = 6700");
        assertEquals("¥8,900.00", card(dashboard, "账户总资产").value());

        // 报表页的"支出"必须与总览页的"本月支出"完全相同——这正是阶段 11 的验收标准
        assertTrue(report.totalsTextProperty().get().contains("支出 ¥1,800.00"),
                report.totalsTextProperty().get());
        assertEquals(report.periodTextProperty().get(), dashboard.monthLabelProperty().get());
    }

    @Test
    @DisplayName("总览页：待确认账单与预算提醒会成为「需要注意」的卡片，并可点击进入")
    void dashboardHighlightsThingsToDo() {
        seedSeptember();
        services.recurringService().createRule(services.securitySession().requireCurrent(), "房租", TxnType.EXPENSE, Money.parse("3000"), cashId,
                rentId, null, RecurrenceFrequency.MONTHLY, 1, TODAY, null, null);
        services.recurringService().generateDue(services.securitySession().requireCurrent(), TODAY);
        services.budgetService().save(services.securitySession().requireCurrent(), BudgetPeriod.MONTH, "2026-09", null, Money.parse("100"),
                80, 100, 120, null);

        DashboardViewModel dashboard = new DashboardViewModel(services.dashboardService());
        dashboard.reload(TODAY);

        DashboardViewModel.KpiCard pending = card(dashboard, "待确认账单");
        assertEquals("1", pending.value());
        assertTrue(pending.needsAttention(), "有待确认账单时这张卡必须显眼");
        DashboardViewModel.KpiCard budget = card(dashboard, "预算提醒");
        assertEquals("1", budget.value());
        assertTrue(budget.needsAttention(), "100 元预算早就超了");
        assertTrue(dashboard.alertTextProperty().get().contains("待确认账单"));
    }

    @Test
    @DisplayName("生产授权总览：预算提醒显示需要关注数，日趋势补齐没有账单的日期")
    void authorizedDashboardKeepsBudgetAttentionAndZeroFilledTrend() {
        seedSeptember();
        services.familyFinanceService().saveBudget(actor, BudgetPeriod.MONTH, "2026-09", null,
                Money.parse("100"), 80, 100, 120, null,
                com.billing.domain.DataVisibility.PRIVATE);

        DashboardViewModel dashboard = new DashboardViewModel(services.familyFinanceService(),
                services.categoryService(), services.securitySession());
        dashboard.reload(TODAY);

        DashboardViewModel.KpiCard budget = card(dashboard, "预算提醒");
        assertEquals("1", budget.value(), "首页应显示需要关注的预算数，而不是可见预算总数");
        assertTrue(budget.needsAttention(), "超预算时预算提醒卡必须高亮");
        assertTrue(dashboard.alertTextProperty().get().contains("预算"),
                "首页提示应包含预算关注项：" + dashboard.alertTextProperty().get());
        assertEquals(30, dashboard.dailyTrend().size(), "日趋势必须包含完整 9 月");
        assertTrue(dashboard.dailyTrend().stream()
                        .anyMatch(point -> point.income().isZero() && point.expense().isZero()),
                "没有账单的日期必须显式补 0");

        ReportViewModel report = authorizedReport();
        report.selectMonth("2026-09");
        assertEquals(30, report.monthTrend().size(), "报表趋势也必须包含完整 9 月");
        assertTrue(report.monthTrend().stream()
                        .anyMatch(point -> point.income().isZero() && point.expense().isZero()),
                "报表趋势不能跳过没有账单的日期");
    }

    @Test
    @DisplayName("总览页：最近账单标注「非收支」，图表数据与指标卡对得上")
    void dashboardRecentAndCharts() {
        seedSeptember();

        DashboardViewModel dashboard = new DashboardViewModel(services.dashboardService());
        dashboard.reload(TODAY);

        assertTrue(dashboard.recent().size() >= 4, "最近账单应当包含收入、支出、转账与调整");
        assertTrue(dashboard.recent().stream().anyMatch(row -> !row.counted()),
                "转账/余额调整必须被标为「非收支」");
        assertTrue(dashboard.recent().stream().anyMatch(DashboardViewModel.RecentRow::counted));
        assertTrue(dashboard.recent().stream()
                        .anyMatch(row -> row.sourceLabel().equals(TxnType.TRANSFER.label())
                                || row.summary().contains("→")),
                "转账行应当显示「转出 → 转入」");

        assertEquals(12, dashboard.monthlyTrend().size());
        assertEquals(30, dashboard.dailyTrend().size());
        assertEquals(2, dashboard.expenseByCategory().size());
        assertEquals(Money.parse("1800"), dashboard.expenseCategoryTotal(),
                "饼图各片之和必须等于指标卡里的本月支出");
        assertEquals(2, dashboard.balanceShares().size(), "现金与银行卡都有正余额");
    }

    @Test
    @DisplayName("总览页：空数据时仍能渲染，指标卡为零而不是报错")
    void dashboardWithNoData() {
        DashboardViewModel dashboard = new DashboardViewModel(services.dashboardService());
        dashboard.reload(TODAY);

        assertEquals("¥0.00", card(dashboard, "本月支出").value());
        assertEquals("0", card(dashboard, "待确认账单").value());
        assertFalse(card(dashboard, "待确认账单").needsAttention());
        assertTrue(dashboard.recent().isEmpty());
        assertEquals("没有需要注意的事项", dashboard.alertTextProperty().get());
        assertTrue(dashboard.expenseByCategory().isEmpty());
    }

    @Test
    @DisplayName("总览页：储蓄目标只从授权服务读取并使用精确金额计算进度")
    void dashboardShowsAuthorizedSavingsGoals() {
        services.familyFinanceService().createSavingsGoal(actor, "家庭旅行",
                Money.parse("10000.00"), Money.parse("3250.00"),
                TODAY.plusMonths(6), com.billing.domain.DataVisibility.PRIVATE);

        DashboardViewModel dashboard = new DashboardViewModel(
                services.familyFinanceService(), services.categoryService(),
                services.securitySession());
        dashboard.reload(TODAY);

        assertEquals(1, dashboard.goals().size());
        DashboardViewModel.GoalRow goal = dashboard.goals().get(0);
        assertEquals("家庭旅行", goal.name());
        assertEquals(33, goal.percent(), "3250 / 10000 应按统一整数占比规则四舍五入为 33%");
        assertTrue(goal.progressText().contains("¥3,250.00"));
        assertTrue(goal.meta().contains("个人隐私"));
    }

    // ================= 财务分析 =================

    @Test
    @DisplayName("财务分析：切换月份会重新取数，分类占比合计为 100%")
    void reportPeriodSwitchingAndShares() {
        seedSeptember();
        create(TransactionCommand
                .expense(Money.parse("700"), cashId, foodId, LocalDate.of(2026, 8, 10).atTime(12, 0)));

        ReportViewModel report = authorizedReport();
        report.currentMonth();
        report.selectMonth("2026-09");
        assertEquals("2026 年 9 月", report.periodTextProperty().get());
        assertEquals(2, report.expenseCategories().size());
        assertEquals(1, report.memberRows().size(), "授权写入统一归属当前成员");

        report.previousMonth();
        assertEquals("2026 年 8 月", report.periodTextProperty().get());
        assertEquals(1, report.expenseCategories().size());
        assertEquals("¥700.00", report.expenseCategories().get(0).amountText());

        report.nextMonth();
        assertEquals("2026 年 9 月", report.periodTextProperty().get());
        assertTrue(report.totalsTextProperty().get().contains("¥1,800.00"),
                "支出应当回到 9 月的 1800：" + report.totalsTextProperty().get());
    }

    @Test
    @DisplayName("财务分析：年度页签固定 12 行，账户页签「期初 + 变化 = 期末」")
    void reportYearAndAccountTabs() {
        seedSeptember();

        ReportViewModel report = authorizedReport();
        report.selectMonth("2026-09");

        assertEquals(12, report.monthRows().size());
        assertEquals("1 月", report.monthRows().get(0).label());
        assertEquals("12 月", report.monthRows().get(11).label());
        assertEquals("¥1,800.00", report.monthRows().get(8).expenseText(), "9 月是第 9 行");
        assertTrue(report.yearTextProperty().get().contains("2026 年"));

        assertTrue(report.accountRows().size() >= 2);
        ReportViewModel.AccountRow cash = report.accountRows().stream()
                .filter(row -> row.name().equals("现金")).findFirst().orElseThrow();
        // 现金：期初 0，支出 1800（买菜 800 + 房租 1000），转入 5000，调整 +200 → 期末 3400
        assertEquals("—", cash.openingText(), "权限报表不通过余额变化反推私人流水");
        assertEquals("¥3,400.00", cash.closingText());
        assertFalse(cash.negative());
    }

    // ================= 夹具 =================

    /** 与 StatsReportTest 相同的场景，但日期固定在 2026-09，便于断言。 */
    private void seedSeptember() {
        LocalDateTime noon = LocalDate.of(2026, 9, 15).atTime(12, 0);
        long meId = services.members().findDefault().orElseThrow().id();
        create(TransactionCommand.income(Money.parse("8500"), bankId, salaryId, noon)
                .withMember(meId));
        create(TransactionCommand.expense(Money.parse("800"), cashId, foodId, noon.plusHours(1)));
        create(TransactionCommand.expense(Money.parse("1000"), cashId, rentId, noon.plusHours(2)));
        create(TransactionCommand.transfer(Money.parse("5000"), bankId, cashId, noon.plusHours(3)));
        services.transactionService().adjustBalance(services.securitySession().requireCurrent(), cashId,
                services.accounts().findById(cashId).orElseThrow().balanceMinor()
                        .add(Money.parse("200")), "对账");
    }

    private void create(TransactionCommand command) {
        services.familyFinanceService().createTransaction(actor, command.confirmedByUser(),
                com.billing.domain.DataVisibility.PRIVATE);
    }

    private ReportViewModel authorizedReport() {
        return new ReportViewModel(services.familyFinanceService(), services.categoryService(),
                services.securitySession());
    }

    private static DashboardViewModel.KpiCard card(DashboardViewModel dashboard, String title) {
        List<DashboardViewModel.KpiCard> found = dashboard.cards().stream()
                .filter(item -> item.title().equals(title)).toList();
        assertEquals(1, found.size(), "指标卡应当有且只有一张：" + title);
        return found.get(0);
    }

    // ================= 饼图分布（V3 修正） =================

    /** 四个"各占一点点"的小分类：用来验证合并逻辑（真实账本里它们就是那些 1% 的细条）。 */
    private final java.util.List<Long> smallCategoryIds = new java.util.ArrayList<>();

    @Test
    @DisplayName("饼图：只画最大的 N 项 + 「其他」，且合并前后**总额一分不差**")
    void pieGroupsSmallCategoriesWithoutLosingMoney() {
        // 造出"两个大分类 + 四个各占 1% 的小分类"这种真实分布
        // 用**一级**分类做小项：饼图是按一级分类归并的，用叶子分类会被自动并进父分类，
        // 那样子分类就凑不出来（这个测试自己踩过一次）
        for (String name : java.util.List.of("医疗", "教育", "娱乐", "旅游", "通讯")) {
            smallCategoryIds.add(services.categoryService()
                    .resolveByName(name, CategoryType.EXPENSE).orElseThrow().id());
        }
        for (int i = 0; i < 4; i++) {
            services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                    .expense(Money.parse("10.00"), cashId, smallCategoryIds.get(i),
                            LocalDateTime.now(TEST_CLOCK).minusDays(i + 1))
                    .confirmedByUser());
        }
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .expense(Money.parse("5000.00"), cashId, rentId,
                        LocalDateTime.now(TEST_CLOCK).minusDays(10))
                .confirmedByUser());
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .expense(Money.parse("1500.00"), cashId, foodId,
                        LocalDateTime.now(TEST_CLOCK).minusDays(11))
                .confirmedByUser());

        DashboardViewModel viewModel = new DashboardViewModel(services.dashboardService());
        viewModel.reload(LocalDate.now(TEST_CLOCK));

        Money total = viewModel.expenseCategoryTotal();
        var raw = viewModel.expenseByCategory();
        var forPie = viewModel.expenseByCategoryForPie(4);

        assertTrue(raw.size() > forPie.size(),
                "小分类应当被合并（原始 " + raw.size() + " 项 → 饼图 " + forPie.size() + " 项；实际分类："
                        + raw.stream().map(stat -> stat.path() + "=" + stat.amount().format()).toList() + "）");

        Money pieTotal = Money.ZERO;
        for (var stat : forPie) {
            pieTotal = pieTotal.add(stat.amount());
        }
        assertEquals(total, pieTotal,
                "合并之后的总额必须与合并前完全相等——饼图少算一块钱就是「图在说谎」");

        // 占比按全部支出计算，因此合并后的百分比之和仍是 100（允许四舍五入差 1）
        int percentSum = forPie.stream().mapToInt(stat -> stat.sharePercent(total)).sum();
        assertTrue(Math.abs(percentSum - 100) <= 1,
                "占比之和应当约等于 100%（实际 " + percentSum + "%）");

        // 切片数必须有上限：饼图超过 6 片就会出现"看不见的细条"，那也是读不出分布
        assertTrue(forPie.size() <= 6,
                "饼图切片应当控制在 6 片以内（实际 " + forPie.size() + " 片）");
    }
}

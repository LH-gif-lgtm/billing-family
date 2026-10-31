package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.TxnType;
import com.billing.intelligence.data.AuthorizedAnalysisDataSource;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.CategoryShare;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.HealthIndicator;
import com.billing.intelligence.model.HealthReport;
import com.billing.intelligence.model.MonthDelta;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.MonthlySummary;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.intelligence.model.SummarySection;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.FamilyFinanceService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 第四阶段 D：月度财务总结（summary-v1）与健康指标（health-v1）专项测试。
 *
 * <p>覆盖任务书要求的场景：空账本、单月、多月、收支为零、只有收入/支出、跨年与闰月、
 * 退款、转账、作废账单、预算超支、固定支出、缺失预算、历史不足、私人数据隔离、
 * 家庭/个人口径、授权撤销、成员切换、结果稳定性。大规模性能在
 * {@code Phase4DPerformanceTest}。全部使用固定时钟、临时 SQLite 与合成数据。
 */
class Phase4DSummaryHealthTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    @TempDir Path temp;
    private int fixtureSequence;
    private int seedCallSequence;

    // ================= 基本总量与环比 =================

    @Test
    void emptyLedgerYieldsFactualZeroSummaryAndInsufficientHealth() {
        try (Fixture fixture = fixture(CLOCK)) {
            AnalysisResult<MonthlySummary> summary =
                    fixture.services.intelligenceService().monthlySummary(fixture.member,
                            PlanningTarget.PERSONAL);
            assertEquals(AnalysisStatus.READY, summary.status(), summary.conclusion());
            MonthlySummary finding = summary.findings().getFirst();
            assertEquals(Money.ofMinor(0), finding.income(), "空账本的收入就是 0——真实事实，不是编造");
            assertEquals(Money.ofMinor(0), finding.expense());
            assertEquals(Money.ofMinor(0), finding.net());
            assertTrue(finding.topExpenseCategories().isEmpty());
            assertTrue(finding.budget().isEmpty(), "没有预算时预算节为空");
            assertTrue(sectionText(finding, "summary.month.totals").contains("没有任何计入统计"));
            assertTrue(sectionText(finding, "summary.month.forecast").contains("暂不可用"));

            AnalysisResult<HealthReport> health =
                    fixture.services.intelligenceService().healthIndicators(fixture.member,
                            PlanningTarget.PERSONAL);
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, health.status(), health.conclusion());
            assertTrue(health.findings().isEmpty(), "数据不足时不给任何指标数值");
            assertEquals(0, health.evidence().sampleCount());
        }
    }

    @Test
    void singleMonthTotalsWithAbsoluteOnlyDeltaWhenPreviousMonthIsEmpty() {
        try (Fixture fixture = fixture(CLOCK)) {
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE,
                    List.of(income("5000", 1), expense("68", 8), expense("12", 9)));

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.parse("5000"), finding.income());
            assertEquals(Money.parse("80"), finding.expense());
            assertEquals(Money.parse("4920"), finding.net());
            assertEquals(Money.parse("5000"), finding.incomeDelta().absoluteChange(),
                    "上月为 0 时绝对变化即本月值（只显示绝对变化）");
            assertTrue(finding.incomeDelta().percentBasisPoints().isEmpty(),
                    "上月为 0 时只显示绝对变化（算法规范 §8.2）");
            assertTrue(finding.expenseDelta().percentBasisPoints().isEmpty());
            assertEquals(Money.parse("80"), finding.expenseDelta().absoluteChange());
            assertTrue(sectionText(finding, "summary.month.deltas").contains("上月为 0"));
        }
    }

    @Test
    void multiMonthDataGivesPercentDeltasAndReadyTrendIndicators() {
        try (Fixture fixture = fixture(CLOCK)) {
            // 2026-04..09 每月 5 日支出 ¥100；本月支出 ¥200、收入 ¥1000
            for (int month = 4; month <= 9; month++) {
                expense(fixture, fixture.member, fixture.account,
                        LocalDateTime.of(2026, month, 5, 9, 0), DataVisibility.PRIVATE, "100");
            }
            expense(fixture, fixture.member, fixture.account,
                    LocalDateTime.of(2026, 10, 5, 9, 0), DataVisibility.PRIVATE, "200");
            income(fixture, fixture.member, fixture.account,
                    LocalDateTime.of(2026, 10, 1, 9, 0), DataVisibility.PRIVATE, "1000");

            var service = fixture.services.intelligenceService();
            MonthlySummary finding = service
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Optional.of(10_000), finding.expenseDelta().percentBasisPoints(),
                    "100 → 200 = +100% = 10000 基点");
            assertEquals(Money.parse("100"), finding.expenseDelta().absoluteChange());

            var healthResult = service.healthIndicators(fixture.member, PlanningTarget.PERSONAL);
            assertEquals(AnalysisStatus.READY, healthResult.status(), healthResult.conclusion());
            HealthReport report = healthResult.findings().getFirst();
            assertIndicator(report, "health.savings-rate", 8_000, "(1000−200)/1000 = 80%");
            assertIndicator(report, "health.surplus-rate", 40_000, "(1000−200)/200 = 400% = 40000 基点");
            assertIndicator(report, "health.expense-trend", 0, "近 3 月与前 3 月中位数都是 100");
            assertIndicator(report, "health.expense-volatility", 0, "各月支出完全相同，MAD=0");
            assertIndicator(report, "health.expense-concentration", 10_000, "只有一个分类");
            assertIndicator(report, "health.fixed-expense-rate", 0,
                    "固定支出 0 / 支出 200 = 0%，是真实值而不是数据不足");
            assertTrue(indicator(report, "health.budget-execution").sufficiency()
                    == HealthIndicator.DataSufficiency.INSUFFICIENT, "没有预算 → 数据不足");
            assertTrue(indicator(report, "health.goal-completion").sufficiency()
                    == HealthIndicator.DataSufficiency.INSUFFICIENT,
                    "储蓄目标未接入授权数据源，v1 明确数据不足");
        }
    }

    @Test
    void topThreeCategoriesAreRankedWithExactShares() {
        try (Fixture fixture = fixture(CLOCK)) {
            long food = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "总结测试餐饮", CategoryType.EXPENSE, null, null));
            long traffic = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "总结测试交通", CategoryType.EXPENSE, null, null));
            long house = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "总结测试住房", CategoryType.EXPENSE, null, null));
            expenseWithCategory(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 3, 9, 0),
                    DataVisibility.PRIVATE, "300", food);
            expenseWithCategory(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 4, 9, 0),
                    DataVisibility.PRIVATE, "200", traffic);
            expenseWithCategory(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 5, 9, 0),
                    DataVisibility.PRIVATE, "100", house);

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            List<CategoryShare> top = finding.topExpenseCategories();
            assertEquals(3, top.size());
            assertEquals("总结测试餐饮", top.get(0).categoryName());
            assertEquals(5_000, top.get(0).shareBasisPoints(), "300/600 = 50%");
            assertEquals(3_333, top.get(1).shareBasisPoints(), "200/600 = 33.33%（基点向零取整）");
            assertEquals(1_666, top.get(2).shareBasisPoints());
            assertTrue(sectionText(finding, "summary.month.top-categories").contains("总结测试餐饮"));
        }
    }

    // ================= 预算与固定支出 =================

    @Test
    void totalBudgetExecutionUsesBudgetOwnThresholdsAndFeedsHealth() {
        try (Fixture fixture = fixture(CLOCK)) {
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE, List.of(expense("85", 8)));
            fixture.services.familyFinanceService().saveBudget(fixture.member,
                    com.billing.domain.BudgetPeriod.MONTH, "2026-10", null, Money.parse("100"),
                    80, 100, 120, "总预算", DataVisibility.PRIVATE);

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            BudgetExecution execution = finding.budget().orElseThrow();
            assertTrue(execution.totalBudget());
            assertEquals(Money.parse("100"), execution.budgetAmount());
            assertEquals(Money.parse("85"), execution.countedExpense());
            assertEquals(8_500, execution.utilizationBasisPoints());
            assertEquals(ForecastBudgetRisk.Level.WARNING, execution.level(), "85% ≥ 80% 提醒线");
            assertTrue(sectionText(finding, "summary.month.budget").contains("总预算"));

            HealthReport report = fixture.services.intelligenceService()
                    .healthIndicators(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertIndicator(report, "health.budget-execution", 8_500, "85/100");
        }
    }

    @Test
    void categoryBudgetsAggregateWithoutDoubleCounting() {
        try (Fixture fixture = fixture(CLOCK)) {
            long food = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "预算测试餐饮", CategoryType.EXPENSE, null, null));
            long traffic = fixture.services.categoryService().create(new CategoryService.CreateCommand(
                    "预算测试交通", CategoryType.EXPENSE, null, null));
            FamilyFinanceService finance = fixture.services.familyFinanceService();
            finance.saveBudget(fixture.member, com.billing.domain.BudgetPeriod.MONTH, "2026-10",
                    food, Money.parse("60"), 80, 100, 120, "餐饮预算", DataVisibility.PRIVATE);
            finance.saveBudget(fixture.member, com.billing.domain.BudgetPeriod.MONTH, "2026-10",
                    traffic, Money.parse("40"), 80, 100, 120, "交通预算", DataVisibility.PRIVATE);
            expenseWithCategory(fixture, fixture.member, fixture.account,
                    LocalDateTime.of(2026, 10, 3, 9, 0), DataVisibility.PRIVATE, "50", food);
            expenseWithCategory(fixture, fixture.member, fixture.account,
                    LocalDateTime.of(2026, 10, 4, 9, 0), DataVisibility.PRIVATE, "30", traffic);
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 5, 9, 0),
                    DataVisibility.PRIVATE, "20"); // 未设预算的分类，不得计入

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            BudgetExecution execution = finding.budget().orElseThrow();
            assertFalse(execution.totalBudget(), "没有总预算时应汇总分类预算");
            assertEquals(Money.parse("100"), execution.budgetAmount(), "60 + 40");
            assertEquals(Money.parse("80"), execution.countedExpense(),
                    "50+30 计入；未设预算的 20 不得计入，也不得重复计数");
            assertEquals(8_000, execution.utilizationBasisPoints());
            assertTrue(sectionText(finding, "summary.month.budget").contains("分类预算合计"));
        }
    }

    @Test
    void fixedExpensesCountOnlyConfirmedOccurrencesWithActualAmounts() {
        try (Fixture fixture = fixture(CLOCK)) {
            FamilyFinanceService finance = fixture.services.familyFinanceService();
            long ruleId = finance.createRecurringRule(fixture.member, "总结测试房租", TxnType.EXPENSE,
                    Money.parse("30"), fixture.account, fixture.categoryId,
                    RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 8, 1), null, "测试房租",
                    DataVisibility.PRIVATE);
            finance.generateDueRecurring(fixture.member, LocalDate.of(2026, 10, 20));
            var pending = finance.pendingRecurringOccurrences(fixture.member).stream()
                    .filter(occurrence -> occurrence.ruleId() == ruleId
                            && occurrence.status() == OccurrenceStatus.PENDING)
                    .toList();
            assertEquals(3, pending.size(), "8/9/10 月三个待确认草稿");
            var october = pending.stream().filter(occurrence ->
                    occurrence.dueDate().getMonthValue() == 10).findFirst().orElseThrow();
            // 确认时的真实金额是 32，而不是规则上的 30——总结必须报真实账单金额
            finance.confirmRecurring(fixture.member, october.id(),
                    TransactionCommand.expense(Money.parse("32"), fixture.account, fixture.categoryId,
                            LocalDateTime.of(2026, 10, 1, 9, 0)).withRemark("测试房租").confirmedByUser());

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(1, finding.fixedExpenseCount(), "只统计已确认期次，PENDING 不计入");
            assertEquals(Money.parse("32"), finding.fixedExpenseDelta().current(),
                    "固定支出报确认入账的真实金额");
            assertEquals(Optional.of(Money.ofMinor(0)), finding.fixedExpenseDelta().previous());
            assertTrue(finding.fixedExpenseDelta().percentBasisPoints().isEmpty());
            assertTrue(sectionText(finding, "summary.month.fixed").contains("1 笔"));

            HealthReport report = fixture.services.intelligenceService()
                    .healthIndicators(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            // 固定支出率 = 32 / 32 = 100%（本月只有这一笔支出）
            assertIndicator(report, "health.fixed-expense-rate", 10_000, "32/32");
        }
    }

    @Test
    void fixedExpenseMonthFollowsActualBookingRatherThanOccurrenceDueDate() {
        try (Fixture fixture = fixture(CLOCK)) {
            FamilyFinanceService finance = fixture.services.familyFinanceService();
            long ruleId = finance.createRecurringRule(fixture.member, "跨月确认房租", TxnType.EXPENSE,
                    Money.parse("1000"), fixture.account, fixture.categoryId, RecurrenceFrequency.MONTHLY,
                    1, LocalDate.of(2026, 9, 10), null, "跨月合成规则", DataVisibility.PRIVATE);
            finance.generateDueRecurring(fixture.member, LocalDate.of(2026, 10, 20));
            var pending = finance.pendingRecurringOccurrences(fixture.member).stream()
                    .filter(item -> item.ruleId() == ruleId).toList();
            var september = pending.stream().filter(item -> item.dueDate().getMonthValue() == 9)
                    .findFirst().orElseThrow();
            var october = pending.stream().filter(item -> item.dueDate().getMonthValue() == 10)
                    .findFirst().orElseThrow();
            finance.confirmRecurring(fixture.member, september.id(),
                    TransactionCommand.expense(Money.parse("40"), fixture.account, fixture.categoryId,
                            LocalDateTime.of(2026, 10, 5, 9, 0)).confirmedByUser());
            finance.confirmRecurring(fixture.member, october.id(),
                    TransactionCommand.expense(Money.parse("1000"), fixture.account, fixture.categoryId,
                            LocalDateTime.of(2026, 9, 30, 9, 0)).confirmedByUser());
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 6, 9, 0),
                    DataVisibility.PRIVATE, "10");

            MonthlySummary summary = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.parse("50"), summary.expense());
            assertEquals(Money.parse("40"), summary.fixedExpenseDelta().current());
            assertEquals(Optional.of(Money.parse("1000")), summary.fixedExpenseDelta().previous());
            assertEquals(1, summary.fixedExpenseCount());
            HealthReport health = fixture.services.intelligenceService()
                    .healthIndicators(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertIndicator(health, "health.fixed-expense-rate", 8_000,
                    "仅本月真实入账固定支出40 / 本月总支出50，不能按到期日把上月预付1000加进来");
        }
    }

    @Test
    void editedIncomeTransferAndVoidedConfirmationsAreNoLongerActualFixedExpenses() {
        try (Fixture fixture = fixture(CLOCK)) {
            FamilyFinanceService finance = fixture.services.familyFinanceService();
            long ruleId = finance.createRecurringRule(fixture.member, "改类型确认规则", TxnType.EXPENSE,
                    Money.parse("40"), fixture.account, fixture.categoryId, RecurrenceFrequency.MONTHLY,
                    1, LocalDate.of(2026, 10, 10), null, "合成规则", DataVisibility.PRIVATE);
            finance.generateDueRecurring(fixture.member, LocalDate.of(2026, 10, 20));
            var occurrence = finance.pendingRecurringOccurrences(fixture.member).stream()
                    .filter(item -> item.ruleId() == ruleId).findFirst().orElseThrow();
            long txnId = finance.confirmRecurring(fixture.member, occurrence.id(),
                    TransactionCommand.expense(Money.parse("40"), fixture.account, fixture.categoryId,
                            LocalDateTime.of(2026, 10, 10, 9, 0)).confirmedByUser());
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 11, 9, 0),
                    DataVisibility.PRIVATE, "10");
            long incomeCategory = fixture.services.categoryService().create(
                    new CategoryService.CreateCommand("合成退款分类", CategoryType.INCOME, null, null));
            finance.updateTransaction(fixture.member, txnId,
                    TransactionCommand.income(Money.parse("40"), fixture.account, incomeCategory,
                            LocalDateTime.of(2026, 10, 10, 9, 0)).withRemark("退款").confirmedByUser());
            assertNoActualFixedExpense(fixture);

            long targetAccount = finance.createAccount(fixture.member,
                    new AccountService.CreateCommand("合成转账账户", AccountType.CASH,
                            Money.parse("1000"), null), DataVisibility.PRIVATE);
            finance.updateTransaction(fixture.member, txnId,
                    TransactionCommand.transfer(Money.parse("40"), fixture.account, targetAccount,
                            LocalDateTime.of(2026, 10, 10, 9, 0)).confirmedByUser());
            assertNoActualFixedExpense(fixture);

            finance.updateTransaction(fixture.member, txnId,
                    TransactionCommand.expense(Money.parse("40"), fixture.account, fixture.categoryId,
                            LocalDateTime.of(2026, 10, 10, 9, 0)).confirmedByUser());
            finance.voidTransaction(fixture.member, txnId, "合成作废测试");
            assertNoActualFixedExpense(fixture);
        }
    }

    private void assertNoActualFixedExpense(Fixture fixture) {
        MonthlySummary summary = fixture.services.intelligenceService()
                .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
        assertEquals(Money.ZERO, summary.fixedExpenseDelta().current());
        assertEquals(0, summary.fixedExpenseCount());
        HealthReport health = fixture.services.intelligenceService()
                .healthIndicators(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
        assertIndicator(health, "health.fixed-expense-rate", 0,
                "关联交易已改为收入/转账或作废，不得用规则或草稿金额冒充真实固定支出");
    }

    @Test
    void categoryCustomThresholdRiskIsExplainedUsingThatComponentInsteadOfAggregateRate() {
        try (Fixture fixture = fixture(CLOCK)) {
            FamilyFinanceService finance = fixture.services.familyFinanceService();
            finance.saveBudget(fixture.member, com.billing.domain.BudgetPeriod.MONTH, "2026-10",
                    null, Money.parse("1000"), 80, 100, 120, "宽松总预算", DataVisibility.PRIVATE);
            finance.saveBudget(fixture.member, com.billing.domain.BudgetPeriod.MONTH, "2026-10",
                    fixture.categoryId, Money.parse("100"), 20, 50, 80, "分类自定义预算",
                    DataVisibility.PRIVATE);
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 11, 9, 0),
                    DataVisibility.PRIVATE, "70");
            MonthlySummary summary = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            BudgetExecution execution = summary.budget().orElseThrow();
            assertEquals(700, execution.utilizationBasisPoints(), "总预算实际使用率7%");
            assertEquals(ForecastBudgetRisk.Level.OVER_BUDGET, execution.level());
            assertTrue(sectionText(summary, "summary.month.budget").contains("最严重预算分项使用率 70.00%"));
            HealthReport health = fixture.services.intelligenceService()
                    .healthIndicators(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            HealthIndicator item = indicator(health, "health.budget-execution");
            assertEquals(Optional.of(700), item.valueBasisPoints());
            assertTrue(item.ratingBasis().contains("最严重预算分项已用 70.00%"));
            assertTrue(item.ratingBasis().contains("50%"));
        }
    }

    @Test
    void missingOrExcludedConfirmationNeverFallsBackToDraftAmountAndRuleEditsDoNotRewriteHistory() {
        LocalDate asOf = LocalDate.of(2026, 10, 20);
        List<com.billing.intelligence.model.AnalysisTransaction> txns = new ArrayList<>();
        txns.add(new com.billing.intelligence.model.AnalysisTransaction(1, 7, TxnType.EXPENSE,
                Money.ofMinor(10), 1, 31L, 30L, asOf.atTime(9, 0), "普通支出",
                com.billing.domain.TxnSource.MANUAL, true));
        txns.add(new com.billing.intelligence.model.AnalysisTransaction(2, 7, TxnType.EXPENSE,
                Money.ofMinor(100), 1, 31L, 30L, asOf.atTime(9, 0), "不计统计",
                com.billing.domain.TxnSource.RECURRING, false));
        txns.add(new com.billing.intelligence.model.AnalysisTransaction(3, 7, TxnType.INCOME,
                Money.ofMinor(200), 1, 31L, 30L, asOf.atTime(9, 0), "退款收入",
                com.billing.domain.TxnSource.RECURRING, true));
        txns.add(new com.billing.intelligence.model.AnalysisTransaction(4, 7, TxnType.EXPENSE,
                Money.ofMinor(20), 1, 31L, 30L, asOf.atTime(9, 0), "历史真实固定支出",
                com.billing.domain.TxnSource.RECURRING, true));
        var rule = new com.billing.domain.RecurringRule(9L, "后来改为收入的规则", TxnType.INCOME,
                Money.ofMinor(999), 1L, 31L, 7L, RecurrenceFrequency.DAILY, 1,
                asOf.minusDays(4), null, asOf.plusDays(1), com.billing.domain.RecurringStatus.ACTIVE,
                null, null, null);
        List<com.billing.intelligence.model.AnalysisOccurrence> occurrences = List.of(
                new com.billing.intelligence.model.AnalysisOccurrence(9, asOf.minusDays(4), Money.ofMinor(100),
                        OccurrenceStatus.CONFIRMED, 2L),
                new com.billing.intelligence.model.AnalysisOccurrence(9, asOf.minusDays(3), Money.ofMinor(200),
                        OccurrenceStatus.CONFIRMED, 3L),
                new com.billing.intelligence.model.AnalysisOccurrence(9, asOf.minusDays(2), Money.ofMinor(20),
                        OccurrenceStatus.CONFIRMED, 4L),
                new com.billing.intelligence.model.AnalysisOccurrence(9, asOf.minusDays(1), Money.ofMinor(999),
                        OccurrenceStatus.CONFIRMED, 99L));
        var range = com.billing.domain.DateRange.ofMonth(asOf);
        var data = new com.billing.intelligence.model.PlanningDataset(
                new com.billing.intelligence.model.AnalysisDataset(range, range, txns, List.of()),
                List.of(), List.of(), List.of(new com.billing.intelligence.model.PlanningRule(rule,
                        7L, DataVisibility.PRIVATE)), occurrences, asOf, PlanningTarget.PERSONAL, 7L);
        var scope = new com.billing.intelligence.model.AnalysisScope(1L, 1L, 7L, range,
                Set.of(TxnType.INCOME, TxnType.EXPENSE));
        var generated = asOf.atTime(12, 0);
        var summary = new com.billing.intelligence.engine.MonthlySummaryEngine().analyze(
                new com.billing.intelligence.model.SummaryInputs(data, data.history(),
                        AnalysisResult.unavailable(com.billing.intelligence.model.AnalysisType.MONTH_END_FORECAST,
                                scope, generated, "forecast-v1", AnalysisStatus.INSUFFICIENT_DATA, "合成不足"),
                        AnalysisResult.unavailable(com.billing.intelligence.model.AnalysisType.ANOMALY_CONSUMPTION,
                                scope, generated, "anomaly-v1", AnalysisStatus.INSUFFICIENT_DATA, "合成不足"),
                        AnalysisResult.unavailable(com.billing.intelligence.model.AnalysisType.SUSPECTED_DUPLICATE,
                                scope, generated, "duplicate-v1", AnalysisStatus.INSUFFICIENT_DATA, "合成不足")),
                scope, generated).findings().getFirst();
        assertEquals(Money.ofMinor(20), summary.fixedExpenseDelta().current());
        assertEquals(1, summary.fixedExpenseCount());
        HealthReport health = new com.billing.intelligence.engine.HealthIndicatorEngine()
                .analyze(data, scope, generated).findings().getFirst();
        assertIndicator(health, "health.fixed-expense-rate", 6_666,
                "真实固定支出20 / 全部实际支出30；草稿999、统计排除100和退款200均不计入");
    }

    // ================= 实际与预测的边界 =================

    @Test
    void forecastIsExplicitlyLabeledAndNeverCountedAsActual() {
        try (Fixture fixture = fixture(CLOCK)) {
            for (int month = 4; month <= 9; month++) {
                expense(fixture, fixture.member, fixture.account,
                        LocalDateTime.of(2026, month, 5, 9, 0), DataVisibility.PRIVATE, "100");
            }
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 5, 9, 0),
                    DataVisibility.PRIVATE, "200");

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.parse("200"), finding.expense(),
                    "实际支出只有已发生金额");
            assertTrue(finding.forecast().isPresent(), "历史充足时携带月底预测");
            String text = sectionText(finding, "summary.month.forecast");
            assertTrue(text.contains("预测"), "预测句必须标明是预测：" + text);
            assertTrue(text.contains("非实际"), "预测句必须写明不是实际值：" + text);
            assertTrue(finding.expense().toMinor() < finding.forecast().orElseThrow()
                    .totalExpenseRange().orElseThrow().lower().toMinor() + 1,
                    "预测区间与实际支出分属两个字段，绝不合并");
        }
    }

    @Test
    void refundsStayInIncomeAndDoNotReduceExpense() {
        try (Fixture fixture = fixture(CLOCK)) {
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE,
                    List.of(expense("100", 8), income("30", 9)));

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.parse("100"), finding.expense(),
                    "退款不抵扣支出（现行口径：退款按收入保留）");
            assertEquals(Money.parse("30"), finding.income());
        }
    }

    @Test
    void transfersAndVoidedTxnsAreExcludedFromTotals() {
        try (Fixture fixture = fixture(CLOCK)) {
            long secondAccount = fixture.services.familyFinanceService().createAccount(
                    fixture.member, new AccountService.CreateCommand("总结测试账户二-" + seedCallSequence,
                            AccountType.CASH, Money.parse("100000"), null), DataVisibility.PRIVATE);
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE, List.of(expense("20", 8)));
            fixture.services.familyFinanceService().createTransaction(fixture.member,
                    TransactionCommand.transfer(Money.parse("50"), fixture.account, secondAccount,
                            LocalDateTime.of(2026, 10, 9, 9, 0)).confirmedByUser(),
                    DataVisibility.PRIVATE);
            long voided = expense(fixture, fixture.member, fixture.account,
                    LocalDateTime.of(2026, 10, 10, 9, 0), DataVisibility.PRIVATE, "40");
            fixture.services.familyFinanceService().voidTransaction(fixture.member, voided, "测试作废");

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.parse("20"), finding.expense(), "转账与作废账单都不计入支出");
            assertEquals(Money.ofMinor(0), finding.income());
        }
    }

    @Test
    void crossYearDeltaAndLeapDayAreHandledByCalendarMonths() {
        try (Fixture crossYear = fixture(Clock.fixed(Instant.parse("2026-01-15T08:00:00Z"),
                ZoneId.of("Asia/Shanghai")))) {
            expense(crossYear, crossYear.member, crossYear.account,
                    LocalDateTime.of(2025, 12, 5, 9, 0), DataVisibility.PRIVATE, "40");
            expense(crossYear, crossYear.member, crossYear.account,
                    LocalDateTime.of(2026, 1, 5, 9, 0), DataVisibility.PRIVATE, "10");
            MonthlySummary finding = crossYear.services.intelligenceService()
                    .monthlySummary(crossYear.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Optional.of(-7_500), finding.expenseDelta().percentBasisPoints(),
                    "10 对 40 = −75%，跨年按自然月对比");
            assertTrue(sectionText(finding, "summary.month.deltas").contains("减少"));
        }
        try (Fixture leap = fixture(Clock.fixed(Instant.parse("2024-03-10T08:00:00Z"),
                ZoneId.of("Asia/Shanghai")))) {
            expense(leap, leap.member, leap.account, LocalDateTime.of(2024, 2, 29, 9, 0),
                    DataVisibility.PRIVATE, "29");
            expense(leap, leap.member, leap.account, LocalDateTime.of(2024, 3, 5, 9, 0),
                    DataVisibility.PRIVATE, "10");
            AnalysisResult<HealthReport> health = leap.services.intelligenceService()
                    .healthIndicators(leap.member, PlanningTarget.PERSONAL);
            assertEquals(AnalysisStatus.READY, health.status(), health.conclusion());
            assertEquals("1", health.evidence().facts().get("账本覆盖的完整月数"),
                    "闰月 2 月（含 29 日）算一个完整月；3 月尚未完整");
            MonthlySummary finding = leap.services.intelligenceService()
                    .monthlySummary(leap.member, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.parse("10"), finding.expense(), "2 月 29 日的账单不得混入 3 月总量");
        }
    }

    // ================= 口径隔离与安全 =================

    @Test
    void personalAndFamilySummariesAreDisjoint() {
        try (Fixture fixture = fixture(CLOCK)) {
            List<Long> personalIds = seedCurrentMonth(fixture, fixture.member,
                    DataVisibility.PRIVATE, List.of(expense("10", 8), expense("10", 9)));
            List<Long> familyIds = seedCurrentMonth(fixture, fixture.member,
                    DataVisibility.FAMILY, List.of(expense("30", 8), expense("30", 9)));

            var service = fixture.services.intelligenceService();
            MonthlySummary personal = service
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            MonthlySummary family = service
                    .monthlySummary(fixture.member, PlanningTarget.FAMILY).findings().getFirst();
            assertEquals(Money.parse("20"), personal.expense(), "个人总结只含个人可见账单");
            assertEquals(Money.parse("60"), family.expense(), "家庭总结只含家庭公开账单");
            var healthPersonal = service.healthIndicators(fixture.member, PlanningTarget.PERSONAL);
            var healthFamily = service.healthIndicators(fixture.member, PlanningTarget.FAMILY);
            assertTrue(Set.copyOf(personalIds).containsAll(healthPersonal.evidence().transactionIds()));
            assertTrue(Set.copyOf(familyIds).containsAll(healthFamily.evidence().transactionIds()));
            for (Long id : healthPersonal.evidence().transactionIds()) {
                assertFalse(familyIds.contains(id), "个人证据里不得混入家庭账单");
            }
        }
    }

    @Test
    void familyMonthlySummaryNeverExposesMembersPrivateDataEvenWhenGranted() {
        try (Fixture fixture = fixture(CLOCK)) {
            fixture.services.securitySession().switchTo(fixture.admin);
            List<Long> privateIds = seedCurrentMonth(fixture, fixture.member,
                    DataVisibility.PRIVATE, List.of(expense("10", 8)));
            List<Long> grantIds = privateIds.stream()
                    .map(id -> fixture.services.accessControlService().grantPrivateAccess(
                            fixture.member, fixture.admin.identityId(), SecuredResourceType.TXN, id))
                    .toList();

            var service = fixture.services.intelligenceService();
            MonthlySummary adminFamily = service
                    .monthlySummary(fixture.admin, PlanningTarget.FAMILY).findings().getFirst();
            assertEquals(Money.ofMinor(0), adminFamily.expense(),
                    "管理员的家庭总结不得因临时授权而混入成员私人账单");
            MonthlySummary adminPersonal = service
                    .monthlySummary(fixture.admin, PlanningTarget.PERSONAL).findings().getFirst();
            assertEquals(Money.ofMinor(0), adminPersonal.expense(),
                    "管理员的个人总结也不含成员私人账单（私人授权不改变归属）");
            grantIds.forEach(id -> fixture.services.accessControlService()
                    .revokeGrant(fixture.member, id));
            assertEquals(Money.ofMinor(0), service
                    .monthlySummary(fixture.admin, PlanningTarget.FAMILY).findings().getFirst()
                    .expense(), "撤销授权后依旧看不到");
        }
    }

    @Test
    void summarySurfacesAnomalyAndDuplicateRemindersWithinTargetScope() {
        try (Fixture fixture = fixture(CLOCK)) {
            fixture.services.settings().setInt("txn.amount.warn.minor", 10_000);
            for (int month = 4; month <= 9; month++) {
                for (int day : List.of(6, 13, 20, 27)) {
                    expense(fixture, fixture.member, fixture.account,
                            LocalDateTime.of(2026, month, day, 9, 0), DataVisibility.PRIVATE, "10");
                }
            }
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 6, 9, 0),
                    DataVisibility.PRIVATE, "1000");
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 8, 9, 0),
                    DataVisibility.PRIVATE, "77");
            expense(fixture, fixture.member, fixture.account, LocalDateTime.of(2026, 10, 8, 9, 5),
                    DataVisibility.PRIVATE, "77");

            MonthlySummary finding = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL).findings().getFirst();
            List<String> kinds = finding.reminders().stream().map(item -> item.kindLabel()).toList();
            assertEquals(2, kinds.size(), "1 条异常 + 1 组重复，合计 2 条（上限 3）");
            assertTrue(kinds.contains("异常消费"));
            assertTrue(kinds.contains("疑似重复扣款"));
            assertTrue(sectionText(finding, "summary.month.reminders").contains("[异常消费]"));
        }
    }

    @Test
    void revocationDuringComputationStalesTheSummary() {
        try (Fixture fixture = fixture(CLOCK)) {
            fixture.services.securitySession().switchTo(fixture.admin);
            List<Long> privateIds = seedCurrentMonth(fixture, fixture.member,
                    DataVisibility.PRIVATE, List.of(expense("10", 8)));
            privateIds.forEach(id -> fixture.services.accessControlService().grantPrivateAccess(
                    fixture.member, fixture.admin.identityId(), SecuredResourceType.TXN, id));
            IntelligenceService service = withCompletion(fixture, () -> privateIds.forEach(id ->
                    fixture.services.accessControlService().revokeGrant(fixture.member, id)));
            AnalysisResult<MonthlySummary> summary =
                    service.monthlySummary(fixture.admin, PlanningTarget.PERSONAL);
            assertEquals(AnalysisStatus.STALE, summary.status(), summary.conclusion());
            assertTrue(summary.findings().isEmpty());
            assertEquals(0, summary.evidence().sampleCount());
        }
    }

    @Test
    void memberSwitchDuringComputationStalesBothEngines() {
        try (Fixture fixture = fixture(CLOCK)) {
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE, List.of(expense("10", 8)));
            fixture.services.securitySession().switchTo(fixture.member);
            AtomicInteger cleared = new AtomicInteger();
            fixture.services.securitySession().onClearSensitiveState(cleared::incrementAndGet);
            IntelligenceService service = withCompletion(fixture, () ->
                    fixture.services.securitySession().switchTo(fixture.admin));
            assertUnavailable(service.monthlySummary(fixture.member, PlanningTarget.PERSONAL),
                    AnalysisStatus.STALE);
            // 第一次计算后桌面身份已切到管理员；切回成员再测第二个引擎（每次 switchTo 都清一次敏感状态）
            fixture.services.securitySession().switchTo(fixture.member);
            assertUnavailable(service.healthIndicators(fixture.member, PlanningTarget.PERSONAL),
                    AnalysisStatus.STALE);
            assertEquals(3, cleared.get(),
                    "监听器注册晚于开头的切换，只计：总结完成后 1 次 + 切回成员 1 次 + 健康完成后 1 次");
        }
    }

    @Test
    void logoutAndIdentityMismatchRejectWithNoPermission() {
        try (Fixture fixture = fixture(CLOCK)) {
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE, List.of(expense("10", 8)));
            IntelligenceService logoutService = withCompletion(fixture, () ->
                    fixture.services.authenticationService().logout(fixture.member));
            assertUnavailable(logoutService.monthlySummary(fixture.member, PlanningTarget.PERSONAL),
                    AnalysisStatus.NO_PERMISSION);
        }
        try (Fixture fixture = fixture(CLOCK)) {
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE, List.of(expense("10", 8)));
            fixture.services.securitySession().switchTo(fixture.admin);
            var result = fixture.services.intelligenceService()
                    .monthlySummary(fixture.member, PlanningTarget.PERSONAL);
            assertUnavailable(result, AnalysisStatus.NO_PERMISSION,
                    "桌面当前身份与请求身份不一致时必须拒绝");
        }
    }

    @Test
    void stableFixedClockProducesIdenticalResults() {
        try (Fixture fixture = fixture(CLOCK)) {
            for (int month = 4; month <= 9; month++) {
                expense(fixture, fixture.member, fixture.account,
                        LocalDateTime.of(2026, month, 5, 9, 0), DataVisibility.PRIVATE, "100");
            }
            seedCurrentMonth(fixture, fixture.member, DataVisibility.PRIVATE,
                    List.of(expense("66", 8), income("900", 1)));
            var service = fixture.services.intelligenceService();
            var firstSummary = service.monthlySummary(fixture.member, PlanningTarget.PERSONAL);
            var secondSummary = service.monthlySummary(fixture.member, PlanningTarget.PERSONAL);
            assertEquals(firstSummary, secondSummary, "同一数据 + 同一时钟 + 同一版本必须结果一致");
            var firstHealth = service.healthIndicators(fixture.member, PlanningTarget.PERSONAL);
            var secondHealth = service.healthIndicators(fixture.member, PlanningTarget.PERSONAL);
            assertEquals(firstHealth, secondHealth);
        }
    }

    // ================= 断言与夹具 =================

    private void assertUnavailable(AnalysisResult<?> result, AnalysisStatus status) {
        assertUnavailable(result, status, result.conclusion());
    }

    private void assertUnavailable(AnalysisResult<?> result, AnalysisStatus status, String note) {
        assertEquals(status, result.status(), note);
        assertTrue(result.findings().isEmpty(), note);
        assertEquals(0, result.evidence().sampleCount());
        assertTrue(result.evidence().transactionIds().isEmpty());
    }

    private void assertIndicator(HealthReport report, String key, int expectedBasisPoints,
            String note) {
        HealthIndicator indicator = indicator(report, key);
        assertEquals(HealthIndicator.DataSufficiency.SUFFICIENT, indicator.sufficiency(),
                key + " 应当可用");
        assertEquals(Optional.of(expectedBasisPoints), indicator.valueBasisPoints(),
                key + "：" + note);
    }

    private HealthIndicator indicator(HealthReport report, String key) {
        return report.indicators().stream()
                .filter(item -> item.key().equals(key))
                .findFirst().orElseThrow(() -> new AssertionError("缺少指标：" + key));
    }

    private String sectionText(MonthlySummary summary, String key) {
        return summary.sections().stream()
                .filter(section -> section.key().equals(key))
                .map(SummarySection::text)
                .findFirst().orElse("");
    }

    /** 便捷动作描述：金额 + 日。 */
    private record SeedAction(TxnType type, String amount, int day) {
    }

    private SeedAction expense(String amount, int day) {
        return new SeedAction(TxnType.EXPENSE, amount, day);
    }

    private SeedAction income(String amount, int day) {
        return new SeedAction(TxnType.INCOME, amount, day);
    }

    private List<Long> seedCurrentMonth(Fixture fixture, AccessContext owner,
            DataVisibility visibility, List<SeedAction> actions) {
        List<Long> ids = new ArrayList<>();
        for (SeedAction action : actions) {
            LocalDateTime at = LocalDateTime.of(2026, 10, action.day(), 9, 0);
            if (action.type() == TxnType.EXPENSE) {
                ids.add(expense(fixture, owner, fixture.account, at, visibility, action.amount()));
            } else {
                ids.add(income(fixture, owner, fixture.account, at, visibility, action.amount()));
            }
        }
        return ids;
    }

    private long expense(Fixture fixture, AccessContext owner, long account, LocalDateTime at,
            DataVisibility visibility, String amount) {
        return expenseWithCategory(fixture, owner, account, at, visibility, amount,
                fixture.categoryId);
    }

    private long expenseWithCategory(Fixture fixture, AccessContext owner, long account,
            LocalDateTime at, DataVisibility visibility, String amount, long categoryId) {
        return fixture.services.familyFinanceService().createTransaction(owner,
                TransactionCommand.expense(Money.parse(amount), account, categoryId, at)
                        .withRemark("总结测试账单").confirmedByUser(), visibility).txnId();
    }

    private long income(Fixture fixture, AccessContext owner, long account, LocalDateTime at,
            DataVisibility visibility, String amount) {
        return fixture.services.familyFinanceService().createTransaction(owner,
                TransactionCommand.income(Money.parse(amount), account, fixture.incomeCategoryId, at)
                        .withRemark("总结测试收入").confirmedByUser(), visibility).txnId();
    }

    private IntelligenceService withCompletion(Fixture fixture, Runnable action) {
        return new IntelligenceService(new AuthorizedAnalysisDataSource(
                fixture.services.authorizedFinanceQueries(),
                fixture.services.familyFinanceService(), fixture.services.categoryService()),
                fixture.services.settings(), fixture.clock, fixture.services.securitySession(),
                action);
    }

    private Fixture fixture(Clock clock) {
        AppPaths paths = TempDb.paths(temp.resolve("case-" + fixtureSequence++));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, clock);
        long adminId = services.authenticationService().identities().getFirst().id();
        services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
        AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
        services.securitySession().switchTo(admin);
        long memberId = services.memberService().create("总结测试成员", null);
        long identity = services.authenticationService().registerIdentity(admin, memberId,
                FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identity, "PIN", "135790".toCharArray());
        AccessContext member = services.authenticationService().authenticate(identity, "135790".toCharArray());
        services.securitySession().switchTo(member);
        long root = services.categoryService().create(new CategoryService.CreateCommand(
                "总结测试分类", CategoryType.EXPENSE, null, null));
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "总结测试咖啡", CategoryType.EXPENSE, root, null));
        long incomeCategory = services.categoryService().create(new CategoryService.CreateCommand(
                "总结测试工资", CategoryType.INCOME, null, null));
        seedCallSequence++;
        long account = services.familyFinanceService().createAccount(member,
                new AccountService.CreateCommand("总结测试账户-" + seedCallSequence,
                        AccountType.CASH, Money.parse("100000"), null), DataVisibility.PRIVATE);
        return new Fixture(database, services, admin, member, clock, account, category,
                incomeCategory, root);
    }

    private record Fixture(Database database, AppServices services, AccessContext admin,
                           AccessContext member, Clock clock, long account, long categoryId,
                           long incomeCategoryId, long rootCategoryId) implements AutoCloseable {
        @Override public void close() {
            database.close();
        }
    }
}

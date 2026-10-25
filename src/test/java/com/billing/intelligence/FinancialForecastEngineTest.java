package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.ActiveStatus;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringStatus;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.engine.FinancialForecastEngine;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisOccurrence;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.PlanningBudget;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningRule;
import com.billing.intelligence.model.PlanningTarget;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FinancialForecastEngineTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);
    private static final LocalDateTime GENERATED = TODAY.atTime(12, 0);
    private final FinancialForecastEngine engine = new FinancialForecastEngine();

    @Test
    void emptySingleAndTwoHistoryMonthsDoNotInventPredictions() {
        for (int months = 0; months < 3; months++) {
            List<AnalysisTransaction> history = history(TODAY, new long[months]);
            var result = analyze(dataset(TODAY, history, List.of(), List.of(), List.of()));
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
            assertTrue(result.findings().getFirst().totalExpenseRange().isEmpty());
            assertTrue(result.confidence().isEmpty());
        }
        var single = analyze(dataset(TODAY,
                List.of(txn(1, TxnType.EXPENSE, 123, TODAY, TxnSource.MANUAL, "午饭")),
                List.of(), List.of(), List.of()));
        assertEquals(Money.ofMinor(123), single.findings().getFirst().actualExpense());
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, single.status());
    }

    @Test
    void fewerThanThreeElapsedDaysShowsActualsAndKnownFixedAmountsOnly() {
        LocalDate asOf = LocalDate.of(2026, 10, 2);
        var rule = rule(1, TxnType.EXPENSE, 500, LocalDate.of(2026, 10, 20),
                RecurrenceFrequency.MONTHLY);
        var result = analyze(dataset(asOf, history(asOf, 100, 100, 100),
                List.of(rule), List.of(), List.of()));
        MonthForecast forecast = result.findings().getFirst();
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
        assertEquals(Money.ofMinor(500), forecast.remainingRecurringExpense());
        assertTrue(forecast.futureExpenseRange().isEmpty());
    }

    @Test
    void separatesActualFutureTotalAndNetWithoutGuessingIncome() {
        List<AnalysisTransaction> history = history(TODAY, 100, 200, 300, 400, 500, 600);
        history.add(txn(100, TxnType.EXPENSE, 1_000, TODAY, TxnSource.MANUAL, "购物"));
        history.add(txn(101, TxnType.INCOME, 2_000, TODAY, TxnSource.MANUAL, "已收款"));
        var result = analyze(dataset(TODAY, history,
                List.of(rule(1, TxnType.EXPENSE, 200, TODAY.plusDays(5), RecurrenceFrequency.MONTHLY),
                        rule(2, TxnType.INCOME, 500, TODAY.plusDays(10), RecurrenceFrequency.MONTHLY)),
                List.of(), List.of()));
        MonthForecast forecast = result.findings().getFirst();
        assertEquals(AnalysisStatus.READY, result.status());
        assertEquals(Money.ofMinor(1_000), forecast.actualExpense());
        assertEquals(Money.ofMinor(400), forecast.futureExpenseRange().orElseThrow().lower());
        assertEquals(Money.ofMinor(700), forecast.futureExpenseRange().orElseThrow().upper());
        assertEquals(Money.ofMinor(1_400), forecast.totalExpenseRange().orElseThrow().lower());
        assertEquals(Money.ofMinor(1_700), forecast.totalExpenseRange().orElseThrow().upper());
        assertEquals(Money.ofMinor(2_500), forecast.totalIncomeRange().orElseThrow().upper());
        assertEquals(Money.ofMinor(800), forecast.netRange().orElseThrow().lower());
        assertEquals(Money.ofMinor(1_100), forecast.netRange().orElseThrow().upper());
    }

    @Test
    void threeSamplesUseIntegerMadAndExtremeMonthDoesNotDominateSixSamples() {
        var small = analyze(dataset(TODAY, history(TODAY, 101, 102, 103),
                List.of(), List.of(), List.of())).findings().getFirst();
        assertEquals(Money.ofMinor(101), small.futureExpenseRange().orElseThrow().lower());
        assertEquals(Money.ofMinor(103), small.futureExpenseRange().orElseThrow().upper());
        var robust = analyze(dataset(TODAY, history(TODAY, 100, 100, 100, 100, 100, 50_000_000),
                List.of(), List.of(), List.of())).findings().getFirst();
        assertEquals(Money.ofMinor(100), robust.totalExpenseRange().orElseThrow().upper());
    }

    @Test
    void naturalMonthProgressHandlesLeapDayAndYearBoundary() {
        LocalDate leap = LocalDate.of(2024, 2, 28);
        List<AnalysisTransaction> historical = history(leap, 100, 100, 100);
        var leapRule = rule(1, TxnType.EXPENSE, 600, LocalDate.of(2020, 2, 29),
                RecurrenceFrequency.YEARLY);
        var leapForecast = analyze(dataset(leap, historical, List.of(leapRule), List.of(), List.of()))
                .findings().getFirst();
        assertEquals(1, leapForecast.remainingDays());
        assertEquals(Money.ofMinor(600), leapForecast.remainingRecurringExpense());
        assertEquals(Money.ofMinor(600), leapForecast.totalExpenseRange().orElseThrow().upper());

        LocalDate january = LocalDate.of(2027, 1, 15);
        var januaryForecast = analyze(dataset(january, history(january, 100, 100, 100),
                List.of(), List.of(), List.of())).findings().getFirst();
        assertEquals(YearMonth.of(2027, 1), januaryForecast.month());
        assertEquals(3, januaryForecast.completeHistoryMonths());
        assertEquals(Money.ofMinor(100), januaryForecast.totalExpenseRange().orElseThrow().upper());
    }

    @Test
    void monthEndHasNoFutureVariableOrFixedExpense() {
        LocalDate end = LocalDate.of(2026, 10, 31);
        List<AnalysisTransaction> history = history(end, 100, 200, 300);
        history.add(txn(90, TxnType.EXPENSE, 987, end, TxnSource.MANUAL, "末日消费"));
        var forecast = analyze(dataset(end, history,
                List.of(rule(1, TxnType.EXPENSE, 400, end, RecurrenceFrequency.MONTHLY)),
                List.of(), List.of())).findings().getFirst();
        assertEquals(0, forecast.remainingDays());
        assertEquals(Money.ZERO, forecast.futureExpenseRange().orElseThrow().upper());
        assertEquals(Money.ofMinor(987), forecast.totalExpenseRange().orElseThrow().upper());
    }

    @Test
    void confirmedPrepaymentAndHistoricalRecurringTransactionsAreNotAddedTwice() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        for (int i = 1; i <= 3; i++) {
            history.add(txn(50 + i, TxnType.EXPENSE, 9_000,
                    TODAY.minusMonths(i).withDayOfMonth(25), TxnSource.RECURRING, "固定"));
        }
        history.add(txn(100, TxnType.EXPENSE, 400, TODAY, TxnSource.RECURRING, "固定预付"));
        var rule = rule(1, TxnType.EXPENSE, 400, TODAY.plusDays(5), RecurrenceFrequency.MONTHLY);
        var occurrence = new AnalysisOccurrence(1, TODAY.plusDays(5), Money.ofMinor(400),
                OccurrenceStatus.CONFIRMED, 100L);
        var forecast = analyze(dataset(TODAY, history, List.of(rule), List.of(occurrence), List.of()))
                .findings().getFirst();
        assertEquals(Money.ofMinor(400), forecast.actualExpense());
        assertEquals(Money.ZERO, forecast.remainingRecurringExpense());
        assertEquals(Money.ofMinor(500), forecast.totalExpenseRange().orElseThrow().upper());
    }

    @Test
    void skippedExpiredPausedAndEndedRulesAreExcludedWhilePendingAmountIsUsed() {
        var skipped = rule(1, TxnType.EXPENSE, 100, TODAY.plusDays(1), RecurrenceFrequency.MONTHLY);
        var expired = rule(2, TxnType.EXPENSE, 200, TODAY.plusDays(2), RecurrenceFrequency.MONTHLY);
        var paused = rule(3, TxnType.EXPENSE, 300, TODAY.plusDays(3), RecurrenceFrequency.MONTHLY)
                .withStatus(RecurringStatus.PAUSED);
        var ended = rule(4, TxnType.EXPENSE, 400, TODAY.plusDays(4), RecurrenceFrequency.MONTHLY)
                .withStatus(RecurringStatus.ENDED);
        var pending = rule(5, TxnType.EXPENSE, 500, TODAY.plusDays(5), RecurrenceFrequency.MONTHLY);
        var occurrences = List.of(
                new AnalysisOccurrence(1, TODAY.plusDays(1), Money.ofMinor(100), OccurrenceStatus.SKIPPED, null),
                new AnalysisOccurrence(2, TODAY.plusDays(2), Money.ofMinor(200), OccurrenceStatus.EXPIRED, null),
                new AnalysisOccurrence(5, TODAY.plusDays(5), Money.ofMinor(555), OccurrenceStatus.PENDING, null));
        var forecast = analyze(dataset(TODAY, history(TODAY, 100, 100, 100),
                List.of(skipped, expired, paused, ended, pending), occurrences, List.of()))
                .findings().getFirst();
        assertEquals(Money.ofMinor(555), forecast.remainingRecurringExpense());
    }

    @Test
    void processedScheduleWithoutOccurrenceAndAmbiguousManualPrepaymentAreConservative() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(txn(100, TxnType.EXPENSE, 200, TODAY, TxnSource.MANUAL, "固定消费"));
        var weekly = rule(1, TxnType.EXPENSE, 200, TODAY.plusDays(1), RecurrenceFrequency.WEEKLY);
        var alreadyProcessed = rule(2, TxnType.EXPENSE, 300, TODAY.plusDays(2), RecurrenceFrequency.MONTHLY)
                .withNextDueDate(TODAY.plusMonths(1));
        var forecast = analyze(dataset(TODAY, history, List.of(weekly, alreadyProcessed),
                List.of(), List.of())).findings().getFirst();
        assertEquals(Money.ofMinor(400), forecast.remainingRecurringExpense());
        assertTrue(forecast.explanations().stream().anyMatch(text -> text.contains("保守排除")));
    }

    @Test
    void anEarlierWeeklyPaymentDoesNotCancelLaterWeeks() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(txn(100, TxnType.EXPENSE, 200, LocalDate.of(2026, 10, 1),
                TxnSource.MANUAL, "固定消费"));
        var weekly = rule(1, TxnType.EXPENSE, 200, LocalDate.of(2026, 10, 1),
                RecurrenceFrequency.WEEKLY);
        var forecast = analyze(dataset(TODAY, history, List.of(weekly), List.of(), List.of()))
                .findings().getFirst();
        assertEquals(Money.ofMinor(400), forecast.remainingRecurringExpense(),
                "10/1当期付款不能抵扣10/22与10/29两个未来期次");
    }

    @Test
    void aPaymentOnThePreviousDueDateIsNotTreatedAsNextWeeksPrepayment() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(txn(100, TxnType.EXPENSE, 200, TODAY, TxnSource.MANUAL, "固定消费"));
        var weekly = rule(1, TxnType.EXPENSE, 200, LocalDate.of(2026, 10, 1),
                RecurrenceFrequency.WEEKLY);
        var forecast = analyze(dataset(TODAY, history, List.of(weekly), List.of(), List.of()))
                .findings().getFirst();
        assertEquals(Money.ofMinor(400), forecast.remainingRecurringExpense());
    }

    @Test
    void budgetsUseTheirOwnThresholdsAndDoNotAddTotalAndCategoryBudgets() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(txn(100, TxnType.EXPENSE, 1_000, TODAY, TxnSource.MANUAL, "购物"));
        var total = budget(1, BudgetPeriod.MONTH, "2026-10", null, 1_000, 50, 90, 110);
        var category = budget(2, BudgetPeriod.MONTH, "2026-10", 10L, 2_000, 50, 90, 110);
        var unrelated = budget(3, BudgetPeriod.MONTH, "2026-10", 99L, 1_000, 50, 90, 110);
        var inactive = budget(4, BudgetPeriod.MONTH, "2026-10", null, 1_000, 50, 90, 110)
                .withStatus(ActiveStatus.INACTIVE);
        var previous = budget(5, BudgetPeriod.MONTH, "2026-09", null, 1_000, 50, 90, 110);
        var forecast = analyze(dataset(TODAY, history, List.of(), List.of(),
                List.of(total, category, unrelated, inactive, previous))).findings().getFirst();
        assertEquals(3, forecast.budgetRisks().size());
        assertEquals(ForecastBudgetRisk.Level.SEVERE, forecast.budgetRisks().get(0).level());
        assertEquals(ForecastBudgetRisk.Level.WARNING, forecast.budgetRisks().get(1).level());
        assertEquals(ForecastBudgetRisk.Level.WITHIN_BUDGET, forecast.budgetRisks().get(2).level());
        assertEquals(Money.ofMinor(1_100), forecast.totalExpenseRange().orElseThrow().upper());
        assertEquals(Money.ofMinor(1_100), forecast.budgetRisks().get(1).projectedExpense().upper());
    }

    @Test
    void annualBudgetIsComparedWithYearToCurrentMonthEndRatherThanOneMonthAlone() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(txn(100, TxnType.EXPENSE, 5_000, LocalDate.of(2026, 1, 1), TxnSource.MANUAL, "年度支出"));
        var annual = budget(1, BudgetPeriod.YEAR, "2026", null, 5_000, 80, 100, 120);
        var risk = analyze(dataset(TODAY, history, List.of(), List.of(), List.of(annual)))
                .findings().getFirst().budgetRisks().getFirst();
        assertEquals(Money.ofMinor(5_400), risk.projectedExpense().upper());
        assertEquals(ForecastBudgetRisk.Level.OVER_BUDGET, risk.level());
        assertTrue(risk.explanation().contains("不代表全年预测"));
    }

    @Test
    void transfersExcludedStatisticsAndFutureDatedTransactionsDoNotAffectActuals() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(txn(100, TxnType.INCOME, 222, TODAY, TxnSource.MANUAL, "退款"));
        history.add(txn(101, TxnType.TRANSFER, 999_999, TODAY, TxnSource.MANUAL, "转账"));
        history.add(new AnalysisTransaction(102, 7L, TxnType.EXPENSE, Money.ofMinor(999_999), 1L,
                11L, 10L, TODAY.atStartOfDay(), "不计统计", TxnSource.ADJUSTMENT, false));
        history.add(txn(103, TxnType.EXPENSE, 999_999, TODAY.plusDays(1), TxnSource.MANUAL, "未来日期"));
        var forecast = analyze(dataset(TODAY, history, List.of(), List.of(), List.of()))
                .findings().getFirst();
        assertEquals(Money.ofMinor(222), forecast.actualIncome());
        assertEquals(Money.ZERO, forecast.actualExpense());
        assertEquals(Money.ofMinor(100), forecast.totalExpenseRange().orElseThrow().upper());
        assertEquals(Money.ofMinor(122), forecast.netRange().orElseThrow().lower());
    }

    @Test
    void incompleteLoadedMonthDoesNotCountAsACompleteSample() {
        PlanningDataset full = dataset(TODAY, history(TODAY, 100, 100, 100), List.of(), List.of(), List.of());
        PlanningDataset partial = new PlanningDataset(new AnalysisDataset(full.history().requestedRange(),
                new DateRange(LocalDate.of(2026, 7, 15), TODAY), full.history().transactions(), List.of()),
                full.categories(), full.budgets(), full.rules(), full.occurrences(), TODAY, full.target(), 7L);
        var result = analyze(partial);
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
        assertEquals(2, result.findings().getFirst().completeHistoryMonths());
    }

    @Test
    void identicalInputAndReorderedTransactionsProduceStableResults() {
        List<AnalysisTransaction> history = history(TODAY, 100, 200, 300, 400, 500, 600);
        var original = analyze(dataset(TODAY, history, List.of(), List.of(), List.of()));
        Collections.reverse(history);
        assertEquals(original, analyze(dataset(TODAY, history, List.of(), List.of(), List.of())));
        assertEquals(original, analyze(dataset(TODAY, history, List.of(), List.of(), List.of())));
        assertFalse(original.findings().isEmpty());
    }

    @Test
    void pureEngineDefensivelySeparatesPersonalFamilyAndOtherMembersPrivateScopes() {
        List<AnalysisTransaction> history = history(TODAY, 100, 100, 100);
        history.add(new AnalysisTransaction(100, 8L, TxnType.EXPENSE, Money.ofMinor(9_999), 1L,
                11L, 10L, TODAY.atTime(9, 0), "他人私人", TxnSource.MANUAL, true,
                DataVisibility.PRIVATE));
        history.add(new AnalysisTransaction(101, 7L, TxnType.EXPENSE, Money.ofMinor(555), 1L,
                11L, 10L, TODAY.atTime(9, 0), "家庭", TxnSource.MANUAL, true,
                DataVisibility.FAMILY));
        PlanningDataset mixed = dataset(TODAY, history, List.of(), List.of(), List.of());
        var personal = analyze(mixed);
        assertEquals(Money.ZERO, personal.findings().getFirst().actualExpense());
        assertFalse(personal.evidence().transactionIds().contains(100L));
        assertFalse(personal.evidence().transactionIds().contains(101L));
        PlanningDataset family = new PlanningDataset(mixed.history(), mixed.categories(),
                mixed.budgets(), mixed.rules(), mixed.occurrences(), TODAY, PlanningTarget.FAMILY, 7L);
        var familyResult = analyze(family);
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, familyResult.status());
        assertEquals(Money.ofMinor(555), familyResult.findings().getFirst().actualExpense());
        assertEquals(List.of(101L), familyResult.evidence().transactionIds());
    }

    private AnalysisResult<MonthForecast> analyze(PlanningDataset data) {
        return engine.analyze(data, new AnalysisScope(1L, 1L, 7L,
                DateRange.ofMonth(data.asOf()), Set.of(TxnType.INCOME, TxnType.EXPENSE)), GENERATED);
    }

    private PlanningDataset dataset(LocalDate asOf, List<AnalysisTransaction> txns,
            List<RecurringRule> rules, List<AnalysisOccurrence> occurrences, List<Budget> budgets) {
        AnalysisDataset history = new AnalysisDataset(DateRange.ofMonth(asOf),
                new DateRange(asOf.withDayOfMonth(1).minusMonths(12), asOf), txns, List.of());
        Category root = new Category(10L, "消费", CategoryType.EXPENSE, null, 1,
                ActiveStatus.ACTIVE, false, false, false, 0, null, null, null);
        Category child = new Category(11L, "日常", CategoryType.EXPENSE, 10L, 2,
                ActiveStatus.ACTIVE, false, false, false, 0, null, null, null);
        return new PlanningDataset(history, List.of(root, child),
                budgets.stream().map(budget -> new PlanningBudget(budget, 7L, DataVisibility.PRIVATE)).toList(),
                rules.stream().map(rule -> new PlanningRule(rule, 7L, DataVisibility.PRIVATE)).toList(),
                occurrences, asOf, PlanningTarget.PERSONAL, 7L);
    }

    private List<AnalysisTransaction> history(LocalDate asOf, long... remainderValues) {
        List<AnalysisTransaction> result = new ArrayList<>();
        for (int i = 0; i < remainderValues.length; i++) {
            result.add(txn(i + 1, TxnType.EXPENSE, Math.max(1, remainderValues[i]),
                    YearMonth.from(asOf).minusMonths(remainderValues.length - i).atDay(25),
                    TxnSource.MANUAL, "历史消费"));
        }
        return result;
    }

    private AnalysisTransaction txn(long id, TxnType type, long minor, LocalDate date,
            TxnSource source, String remark) {
        return new AnalysisTransaction(id, 7L, type, Money.ofMinor(minor), 1L, 11L, 10L,
                date.atTime(9, 0), remark, source, true);
    }

    private RecurringRule rule(long id, TxnType type, long minor, LocalDate start,
            RecurrenceFrequency frequency) {
        return new RecurringRule(id, "固定消费", type, Money.ofMinor(minor), 1L, 11L, 7L,
                frequency, 1, start, null, start, RecurringStatus.ACTIVE, "固定消费", null, null);
    }

    private Budget budget(long id, BudgetPeriod period, String key, Long category, long minor,
            int warn, int alert, int severe) {
        return new Budget(id, period, key, category, Money.ofMinor(minor), warn, alert, severe,
                ActiveStatus.ACTIVE, "合成预算", null, null);
    }
}

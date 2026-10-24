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
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.engine.BudgetSuggestionEngine;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisOccurrence;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.BudgetSuggestion;
import com.billing.intelligence.model.PlanningBudget;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningRule;
import com.billing.intelligence.model.PlanningTarget;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BudgetSuggestionEngineTest {
    private static final LocalDate AS_OF = LocalDate.of(2026, 7, 15);
    private static final LocalDateTime GENERATED = AS_OF.atTime(12, 0);
    private final BudgetSuggestionEngine engine = new BudgetSuggestionEngine();

    @Test
    void emptyAndSparseObservedMonthsDoNotInventHistory() {
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, analyze(List.of()).status());
        var sparse = analyze(List.of(expense(1, 1, 30, 10000), expense(2, 6, 30, 10000)));
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, sparse.status());
        assertTrue(sparse.findings().isEmpty());
        assertEquals("2", sparse.evidence().facts().get("实际记录月份"));
    }

    @Test
    void stableCategorySuggestsNextMonthAndRetainsCompleteAmounts() {
        var result = analyze(months(30, 10000, 11000, 12000, 10000, 11000, 12000));
        assertEquals(AnalysisStatus.READY, result.status());
        assertEquals(YearMonth.of(2026, 8), result.findings().getFirst().targetMonth());
        BudgetSuggestion category = category(result, 30);
        assertEquals(Money.ofMinor(11000), category.suggestedAmount());
        assertEquals(6, category.observedMonths());
        assertEquals(10000, category.coverageBasisPoints());
        assertTrue(category.reason().contains("P60"));
    }

    @Test
    void aSingleExtremeMonthDoesNotInflateRecommendation() {
        var result = analyze(months(30, 10000, 10000, 10000, 10000, 10000, 1000000));
        assertEquals(Money.ofMinor(10000), category(result, 30).suggestedAmount());
        assertEquals(1, category(result, 30).extremeMonthsSuppressed());
        assertTrue(category(result, 30).reason().contains("极端高月"));
    }

    @Test
    void higherVariationUsesMedianAndMad() {
        var result = analyze(months(30, 10000, 15000, 20000, 25000, 30000, 35000));
        assertEquals(Money.ofMinor(30000), category(result, 30).suggestedAmount());
        assertTrue(category(result, 30).reason().contains("中位数加 MAD"));
    }

    @Test
    void parentAndChildExpensesAreOnlyCountedOnce() {
        List<AnalysisTransaction> rows = new ArrayList<>();
        for (int month = 1; month <= 6; month++) {
            rows.add(expense(month, month, 30, 10000));
            rows.add(transaction(month + 20, TxnType.EXPENSE, month, 31L, 30L,
                    5000, "午饭", DataVisibility.PRIVATE, 10, true));
        }
        var result = analyze(rows);
        assertEquals(2, result.findings().size());
        assertEquals(Money.ofMinor(15000), result.findings().getFirst().suggestedAmount());
        assertEquals(Money.ofMinor(15000), category(result, 30).suggestedAmount());
        assertFalse(result.findings().stream().anyMatch(row -> Long.valueOf(31).equals(row.categoryId())));
    }

    @Test
    void existingTotalIsComparedIndependentlyAndOnlyForNextMonth() {
        List<PlanningBudget> budgets = List.of(
                budget(null, BudgetPeriod.MONTH, "2026-08", 8000),
                budget(30L, BudgetPeriod.MONTH, "2026-08", 9000),
                budget(null, BudgetPeriod.MONTH, "2026-07", 200000),
                budget(null, BudgetPeriod.YEAR, "2026", 300000));
        var result = analyze(dataset(months(30, 10000, 10000, 10000, 10000, 10000, 10000),
                categories(), budgets, List.of(), List.of(), PlanningTarget.PERSONAL));
        assertEquals(Money.ofMinor(10000), result.findings().getFirst().suggestedAmount());
        assertEquals(Money.ofMinor(8000), result.findings().getFirst().existingBudgetAmount().orElseThrow());
        assertEquals(Money.ofMinor(2000), result.findings().getFirst().difference().orElseThrow());
        assertEquals(Money.ofMinor(1000), category(result, 30).difference().orElseThrow());
    }

    @Test
    void stoppedAndUnclassifiedHistoryRemainInTotalWithoutInvalidCategorySuggestions() {
        List<AnalysisTransaction> rows = new ArrayList<>(months(30, 10000, 10000, 10000, 10000, 10000, 10000));
        rows.addAll(months(50, 20000, 20000, 20000, 20000, 20000, 20000));
        rows.addAll(months(0, 5000, 5000, 5000, 5000, 5000, 5000));
        var result = analyze(dataset(rows, categories(), List.of(), List.of(), List.of(), PlanningTarget.PERSONAL));
        assertEquals(2, result.findings().size());
        assertEquals(Money.ofMinor(35000), result.findings().getFirst().suggestedAmount());
        assertTrue(result.findings().getFirst().coverageBasisPoints() < 10000);
        assertTrue(result.findings().getFirst().reason().contains("总额内"));
    }

    @Test
    void transfersAdjustmentsAndRefundIncomeDoNotChangeExpenseButRefundWarns() {
        List<AnalysisTransaction> rows = new ArrayList<>(months(30, 10000, 10000, 10000, 10000, 10000, 10000));
        rows.add(transaction(100, TxnType.TRANSFER, 6, null, null, 900000, "转账", DataVisibility.PRIVATE, 10, false));
        rows.add(transaction(101, TxnType.EXPENSE, 6, 30L, 30L, 800000, "余额调整", DataVisibility.PRIVATE, 10, false));
        rows.add(transaction(102, TxnType.INCOME, 6, 60L, 60L, 10000, "退款", DataVisibility.PRIVATE, 10, true));
        var result = analyze(rows);
        assertEquals(Money.ofMinor(10000), result.findings().getFirst().suggestedAmount());
        assertTrue(result.evidence().facts().get("退款限制").contains("未从支出中静默抵扣"));
    }

    @Test
    void fixedExpensesAreAFloorRatherThanAnAdditionalHistoricalCharge() {
        var rule = monthlyRule(1, 30L, 10000);
        var result = analyze(dataset(months(30, 10000, 10000, 10000, 10000, 10000, 10000),
                categories(), List.of(), List.of(rule), List.of(), PlanningTarget.PERSONAL));
        assertEquals(Money.ofMinor(10000), category(result, 30).suggestedAmount());
        assertEquals(Money.ofMinor(10000), category(result, 30).fixedExpenseBasis());
        assertTrue(category(result, 30).reason().contains("仅作为建议下限"));
    }

    @Test
    void aNewFixedCategoryContributesToDisjointTotalAndSkippedOccurrencesDoNot() {
        List<Category> categories = new ArrayList<>(categories());
        categories.add(root(70, "房租", ActiveStatus.ACTIVE));
        var rule = monthlyRule(1, 70L, 100000);
        List<AnalysisTransaction> rows = months(30, 10000, 10000, 10000, 10000, 10000, 10000);
        var result = analyze(dataset(rows, categories, List.of(), List.of(rule), List.of(), PlanningTarget.PERSONAL));
        assertEquals(Money.ofMinor(110000), result.findings().getFirst().suggestedAmount());
        var skipped = new AnalysisOccurrence(1, LocalDate.of(2026, 8, 1), Money.ofMinor(100000),
                OccurrenceStatus.SKIPPED, null);
        var afterSkip = analyze(dataset(rows, categories, List.of(), List.of(rule), List.of(skipped), PlanningTarget.PERSONAL));
        assertEquals(Money.ofMinor(10000), afterSkip.findings().getFirst().suggestedAmount());
    }

    @Test
    void personalAndFamilyRemainDisjointEvenForAuthorizedForeignRows() {
        List<AnalysisTransaction> rows = new ArrayList<>(months(30, 10000, 10000, 10000, 10000, 10000, 10000));
        for (int month = 1; month <= 6; month++) {
            rows.add(transaction(month + 100, TxnType.EXPENSE, month, 30L, 30L, 20000,
                    "家庭餐饮", DataVisibility.FAMILY, 20, true));
            rows.add(transaction(month + 200, TxnType.EXPENSE, month, 30L, 30L, 500000,
                    "他人私密", DataVisibility.PRIVATE, 20, true));
        }
        var personal = analyze(rows);
        var family = analyze(dataset(rows, categories(), List.of(), List.of(), List.of(), PlanningTarget.FAMILY));
        assertEquals(Money.ofMinor(10000), personal.findings().getFirst().suggestedAmount());
        assertEquals(Money.ofMinor(20000), family.findings().getFirst().suggestedAmount());
        assertFalse(personal.evidence().transactionIds().contains(201L));
    }

    @Test
    void currentMonthDoesNotLeakIntoCompletedHistoryAndInputOrderIsStable() {
        List<AnalysisTransaction> rows = new ArrayList<>(months(30, 10000, 10000, 10000, 10000, 10000, 10000));
        rows.add(expense(99, 7, 30, 10000000));
        var first = analyze(rows);
        java.util.Collections.reverse(rows);
        assertEquals(first, analyze(rows));
        assertEquals(Money.ofMinor(10000), first.findings().getFirst().suggestedAmount());
    }

    @Test
    void suggestionsOutsideExistingServiceLimitReturnFailure() {
        var rule = monthlyRule(1, 30L, Money.MAX_TXN_MINOR + 1);
        var result = analyze(dataset(months(30, 10000, 10000, 10000, 10000, 10000, 10000),
                categories(), List.of(), List.of(rule), List.of(), PlanningTarget.PERSONAL));
        assertEquals(AnalysisStatus.FAILED, result.status());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void sparseCategoriesDoNotBecomeAZeroTotalOrAMisleadingRangeFailure() {
        List<AnalysisTransaction> rows = new ArrayList<>();
        for (int month = 1; month <= 6; month++) {
            rows.add(expense(month, month, 100 + month % 3, 10000));
        }
        var result = analyze(rows);
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
        assertTrue(result.findings().isEmpty());
        assertTrue(result.conclusion().contains("稀疏"));
    }

    private AnalysisResult<BudgetSuggestion> analyze(List<AnalysisTransaction> rows) {
        return analyze(dataset(rows, categories(), List.of(), List.of(), List.of(), PlanningTarget.PERSONAL));
    }

    private AnalysisResult<BudgetSuggestion> analyze(PlanningDataset data) {
        return engine.analyze(data, new AnalysisScope(1, 1, 10, DateRange.ofMonth(AS_OF),
                Set.of(TxnType.EXPENSE)), GENERATED);
    }

    private PlanningDataset dataset(List<AnalysisTransaction> rows, List<Category> categories,
            List<PlanningBudget> budgets, List<PlanningRule> rules,
            List<AnalysisOccurrence> occurrences, PlanningTarget target) {
        DateRange requested = DateRange.ofMonth(AS_OF);
        return new PlanningDataset(new AnalysisDataset(requested,
                new DateRange(AS_OF.minusYears(1), AS_OF), rows, List.of()), categories,
                budgets, rules, occurrences, AS_OF, target, 10);
    }

    private List<AnalysisTransaction> months(long root, long... values) {
        List<AnalysisTransaction> rows = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            rows.add(expense(root * 10 + i, i + 1, root, values[i]));
        }
        return rows;
    }

    private AnalysisTransaction expense(long id, int month, long root, long value) {
        return transaction(id, TxnType.EXPENSE, month, root == 0 ? null : root,
                root == 0 ? null : root, value, "餐饮", DataVisibility.PRIVATE, 10, true);
    }

    private AnalysisTransaction transaction(long id, TxnType type, int month, Long category,
            Long root, long value, String remark, DataVisibility visibility, long owner, boolean counts) {
        return new AnalysisTransaction(id, owner, type, Money.ofMinor(value), 20, category, root,
                LocalDate.of(2026, month, 5).atTime(9, 0), remark, TxnSource.MANUAL, counts, visibility);
    }

    private List<Category> categories() {
        return List.of(root(30, "餐饮", ActiveStatus.ACTIVE),
                new Category(31L, "午饭", CategoryType.EXPENSE, 30L, 2, ActiveStatus.ACTIVE,
                        false, false, false, 0, null, null, null),
                root(50, "停用分类", ActiveStatus.INACTIVE));
    }

    private Category root(long id, String name, ActiveStatus status) {
        return new Category(id, name, CategoryType.EXPENSE, null, 1, status,
                false, false, false, 0, null, null, null);
    }

    private PlanningBudget budget(Long category, BudgetPeriod period, String key, long value) {
        return new PlanningBudget(Budget.create(period, key, category, Money.ofMinor(value), ""),
                10, DataVisibility.PRIVATE);
    }

    private PlanningRule monthlyRule(long id, Long category, long value) {
        RecurringRule created = RecurringRule.create("固定支出", TxnType.EXPENSE, Money.ofMinor(value),
                20, category, 10L, RecurrenceFrequency.MONTHLY, 1,
                LocalDate.of(2026, 1, 1), null, "");
        RecurringRule rule = new RecurringRule(id, created.name(), created.txnType(), created.amount(),
                created.accountId(), created.categoryId(), created.memberId(), created.frequency(),
                created.intervalCount(), created.startDate(), created.endDate(), created.nextDueDate(),
                created.status(), created.remark(), created.createdAt(), created.updatedAt());
        return new PlanningRule(rule, 10, DataVisibility.PRIVATE);
    }

    private BudgetSuggestion category(AnalysisResult<BudgetSuggestion> result, long id) {
        return result.findings().stream().filter(row -> Long.valueOf(id).equals(row.categoryId()))
                .findFirst().orElseThrow();
    }
}

package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.ActiveStatus;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.PlanningBudget;
import com.billing.intelligence.support.BudgetExecutionCalculator;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class BudgetExecutionCalculatorTest {
    private static final YearMonth MONTH = YearMonth.of(2026, 10);

    @Test
    void oneCategoryKeepsItsOwnThresholds() {
        BudgetExecution result = calculate(List.of(budget(1, 10L, 100, 20, 50, 80)),
                List.of(expense(1, 10, 10, 70)));
        assertEquals(20, result.warnPercent());
        assertEquals(50, result.alertPercent());
        assertEquals(80, result.severePercent());
        assertEquals(ForecastBudgetRisk.Level.OVER_BUDGET, result.level());
        assertEquals(7_000, result.utilizationBasisPoints());
    }

    @Test
    void parentAndChildLimitsAreNotAddedButChildSevereRiskRemainsVisible() {
        BudgetExecution result = calculate(List.of(budget(1, 10L, 1_000, 80, 100, 120),
                        budget(2, 11L, 500, 80, 100, 120)),
                List.of(expense(1, 11, 10, 1_200)));
        assertEquals(Money.ofMinor(1_000), result.budgetAmount());
        assertEquals(Money.ofMinor(1_200), result.countedExpense());
        assertEquals(12_000, result.utilizationBasisPoints());
        assertEquals(2, result.components().size());
        assertEquals(24_000, result.mostSevereComponent().utilizationBasisPoints());
        assertEquals(2, result.mostSevereComponent().budgetId());
        assertEquals(ForecastBudgetRisk.Level.SEVERE, result.level());
    }

    @Test
    void independentCategoryAggregateDoesNotHideOneSeverelyExceededCategory() {
        BudgetExecution result = calculate(List.of(budget(1, 10L, 100, 40, 70, 100),
                        budget(2, 20L, 1_000, 80, 100, 120)),
                List.of(expense(1, 11, 10, 150), expense(2, 20, 20, 100)));
        assertEquals(Money.ofMinor(1_100), result.budgetAmount());
        assertEquals(Money.ofMinor(250), result.countedExpense());
        assertTrue(result.utilizationBasisPoints() < 8_000);
        assertEquals(ForecastBudgetRisk.Level.SEVERE, result.level());
        assertEquals(15_000, result.mostSevereComponent().utilizationBasisPoints());
        assertEquals(100, result.mostSevereComponent().severePercent());
    }

    @Test
    void totalIsNotAddedToCategoryAmountsAndStillExposesCategoryRisk() {
        BudgetExecution result = calculate(List.of(budget(1, null, 1_000, 80, 100, 120),
                        budget(2, 10L, 100, 80, 100, 120)),
                List.of(expense(1, 11, 10, 150)));
        assertTrue(result.totalBudget());
        assertEquals(Money.ofMinor(1_000), result.budgetAmount());
        assertEquals(1_500, result.utilizationBasisPoints());
        assertEquals(ForecastBudgetRisk.Level.SEVERE, result.level());
        assertEquals(15_000, result.mostSevereComponent().utilizationBasisPoints());
    }

    @Test
    void unrelatedChildAndRootBudgetsCanBeSummedWithoutDoubleCounting() {
        BudgetExecution result = calculate(List.of(budget(1, 11L, 500, 80, 100, 120),
                        budget(2, 20L, 1_000, 80, 100, 120)),
                List.of(expense(1, 11, 10, 100), expense(2, 20, 20, 200)));
        assertEquals(Money.ofMinor(1_500), result.budgetAmount());
        assertEquals(Money.ofMinor(300), result.countedExpense());
    }

    @Test
    void legacyCallWithUnknownAncestryDoesNotPretendPotentiallyOverlappingLimitsAreDisjoint() {
        BudgetExecution result = BudgetExecutionCalculator.forMonth(List.of(
                        budget(1, 10L, 1_000, 80, 100, 120), budget(2, 11L, 500, 80, 100, 120)),
                MONTH, Money.ZERO, List.of()).orElseThrow();
        assertTrue(result.budgetAmount().compareTo(Money.ofMinor(1_500)) < 0);
        assertEquals(2, result.components().size());
    }

    private BudgetExecution calculate(List<PlanningBudget> budgets, List<AnalysisTransaction> rows) {
        Money actual = rows.stream().map(AnalysisTransaction::amount).reduce(Money.ZERO, Money::add);
        return BudgetExecutionCalculator.forMonth(budgets, MONTH, actual, rows, List.of(
                category(10L, null), category(11L, 10L), category(20L, null))).orElseThrow();
    }

    private PlanningBudget budget(long id, Long category, long amount, int warn, int alert, int severe) {
        return new PlanningBudget(new Budget(id, BudgetPeriod.MONTH, MONTH.toString(), category,
                Money.ofMinor(amount), warn, alert, severe, ActiveStatus.ACTIVE, null, null, null),
                7L, DataVisibility.PRIVATE);
    }

    private Category category(long id, Long parent) {
        return new Category(id, "合成分类" + id, CategoryType.EXPENSE, parent, parent == null ? 1 : 2,
                ActiveStatus.ACTIVE, false, false, false, 0, null, null, null);
    }

    private AnalysisTransaction expense(long id, long category, long root, long amount) {
        return new AnalysisTransaction(id, 7L, TxnType.EXPENSE, Money.ofMinor(amount), 1L,
                category, root, LocalDateTime.of(2026, 10, 15, 9, 0), "合成消费", TxnSource.MANUAL, true);
    }
}

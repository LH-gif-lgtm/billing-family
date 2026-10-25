package com.billing.intelligence.support;

import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.PlanningBudget;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;

/**
 * 预算执行口径的唯一实现（summary-v1 与 health-v1 共用，算法规范 §9）：
 * 优先总预算；没有总预算时汇总分类预算，且每笔支出只计入一次（命中任一分类预算即计入）。
 * 父分类覆盖其子分类预算时只汇总父分类额度，但所有分项保留自身阈值并分别判断风险。
 */
public final class BudgetExecutionCalculator {
    private BudgetExecutionCalculator() { }

    public static Optional<BudgetExecution> forMonth(List<PlanningBudget> budgets,
            YearMonth month, Money monthExpense, List<AnalysisTransaction> monthTxns) {
        return forMonth(budgets, month, monthExpense, monthTxns, List.of());
    }

    public static Optional<BudgetExecution> forMonth(List<PlanningBudget> budgets,
            YearMonth month, Money monthExpense, List<AnalysisTransaction> monthTxns,
            List<Category> categories) {
        Objects.requireNonNull(budgets);
        Objects.requireNonNull(month);
        Objects.requireNonNull(monthExpense);
        Objects.requireNonNull(monthTxns);
        Objects.requireNonNull(categories);
        String key = BudgetPeriod.MONTH.keyOf(month.atDay(1));
        List<Budget> monthBudgets = budgets.stream()
                .map(PlanningBudget::budget)
                .filter(budget -> budget.periodType() == BudgetPeriod.MONTH)
                .filter(budget -> budget.periodKey().equals(key))
                .filter(Budget::isActive)
                .sorted(Comparator.comparing(budget -> budget.id() == null
                        ? Long.MAX_VALUE : budget.id()))
                .toList();
        if (monthBudgets.isEmpty()) {
            return Optional.empty();
        }
        List<AnalysisTransaction> expenses = monthTxns.stream()
                .filter(AnalysisTransaction::isAnalyzableExpense)
                .filter(txn -> MonthFlow.inMonth(txn, month, month.atEndOfMonth())).toList();
        List<Budget> categoryBudgets = monthBudgets.stream()
                .filter(budget -> !budget.isTotal()).toList();
        List<BudgetExecution> components = categoryBudgets.stream().map(budget -> execution(
                budget.id(), key, false, budget.categoryId(), budget,
                sumCovered(expenses, List.of(budget)))).toList();
        Optional<Budget> total = monthBudgets.stream().filter(Budget::isTotal).findFirst();
        if (total.isPresent()) {
            Budget budget = total.get();
            BudgetExecution main = execution(budget.id(), key, true, null, budget, monthExpense);
            List<BudgetExecution> all = new java.util.ArrayList<>(components);
            all.add(main);
            BudgetExecution worst = worst(all);
            return Optional.of(new BudgetExecution(main.budgetId(), key, true, null,
                    main.budgetAmount(), main.countedExpense(), main.utilizationBasisPoints(),
                    main.warnPercent(), main.alertPercent(), main.severePercent(), worst.level(),
                    components.isEmpty() ? List.of() : all));
        }
        if (components.size() == 1) {
            return Optional.of(components.getFirst());
        }
        Map<Long, Long> roots = new HashMap<>();
        for (Category category : categories) {
            if (category.id() != null) {
                roots.put(category.id(), category.isRoot() ? category.id() : category.parentId());
            }
        }
        for (AnalysisTransaction txn : expenses) {
            if (txn.categoryId() != null && txn.rootCategoryId() != null) {
                roots.putIfAbsent(txn.categoryId(), txn.rootCategoryId());
                roots.putIfAbsent(txn.rootCategoryId(), txn.rootCategoryId());
            }
        }
        BudgetExecution worst = worst(components);
        if (categoryBudgets.stream().anyMatch(budget -> !roots.containsKey(budget.categoryId()))) {
            // Without complete category ancestry there is no evidence the amounts are disjoint.
            return Optional.of(new BudgetExecution(worst.budgetId(), key, false, worst.categoryId(),
                    worst.budgetAmount(), worst.countedExpense(), worst.utilizationBasisPoints(),
                    worst.warnPercent(), worst.alertPercent(), worst.severePercent(), worst.level(),
                    components));
        }
        Set<Long> budgetedCategories = categoryBudgets.stream().map(Budget::categoryId)
                .collect(Collectors.toSet());
        List<Budget> disjoint = categoryBudgets.stream().filter(budget -> {
            Long root = roots.get(budget.categoryId());
            return Objects.equals(root, budget.categoryId()) || !budgetedCategories.contains(root);
        }).toList();
        Money budgetSum = disjoint.stream().map(Budget::amount)
                .reduce(Money.ofMinor(0), Money::add);
        Money counted = sumCovered(expenses, disjoint);
        int utilization = RobustStatistics.scaledRatio(counted.toMinor(), budgetSum.toMinor(),
                10_000);
        return Optional.of(new BudgetExecution(0, key, false, null, budgetSum, counted,
                utilization, worst.warnPercent(), worst.alertPercent(), worst.severePercent(),
                worst.level(), components));
    }

    private static Money sumCovered(List<AnalysisTransaction> expenses, List<Budget> budgets) {
        return expenses.stream().filter(txn -> budgets.stream().anyMatch(budget ->
                Objects.equals(budget.categoryId(), txn.categoryId())
                        || Objects.equals(budget.categoryId(), txn.rootCategoryId())))
                .map(AnalysisTransaction::amount).reduce(Money.ZERO, Money::add);
    }

    private static BudgetExecution worst(List<BudgetExecution> components) {
        return components.stream().max(Comparator
                .comparing((BudgetExecution item) -> item.level().ordinal())
                .thenComparingInt(BudgetExecution::utilizationBasisPoints)
                .thenComparingLong(BudgetExecution::budgetId)).orElseThrow();
    }

    private static BudgetExecution execution(Long budgetId, String key, boolean total,
            Long categoryId, Budget budget, Money spent) {
        int utilization = RobustStatistics.scaledRatio(spent.toMinor(), budget.amount().toMinor(),
                10_000);
        return new BudgetExecution(budgetId, key, total, categoryId, budget.amount(), spent,
                utilization, budget.warnPercent(), budget.alertPercent(), budget.severePercent(),
                riskLevel(utilization, budget.warnPercent(), budget.alertPercent(),
                        budget.severePercent()));
    }

    /** 与 forecast-v1 的风险分级同一口径：沿用预算自身提醒线。 */
    public static ForecastBudgetRisk.Level riskLevel(int utilizationBasisPoints, int warnPercent,
            int alertPercent, int severePercent) {
        if (reachesBasisPoints(utilizationBasisPoints, severePercent)) {
            return ForecastBudgetRisk.Level.SEVERE;
        }
        if (reachesBasisPoints(utilizationBasisPoints, alertPercent)) {
            return ForecastBudgetRisk.Level.OVER_BUDGET;
        }
        if (reachesBasisPoints(utilizationBasisPoints, warnPercent)) {
            return ForecastBudgetRisk.Level.WARNING;
        }
        return ForecastBudgetRisk.Level.WITHIN_BUDGET;
    }

    /**
     * 基点与百分比阈值的比较：1 个百分点 = 100 个基点（万分之一）。
     * 这是百分比单位换算，不是元↔分金额换算；写法与 forecast-v1 的
     * {@code reaches} 相同（BigInteger 乘法，避免散落的乘百运算）。
     */
    private static boolean reachesBasisPoints(int utilizationBasisPoints, int thresholdPercent) {
        return java.math.BigInteger.valueOf(utilizationBasisPoints)
                .compareTo(java.math.BigInteger.valueOf(thresholdPercent)
                        .multiply(java.math.BigInteger.valueOf(100L))) >= 0;
    }
}

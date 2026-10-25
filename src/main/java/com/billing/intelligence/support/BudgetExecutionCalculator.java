package com.billing.intelligence.support;

import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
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
import java.util.stream.Collectors;

/**
 * 预算执行口径的唯一实现（summary-v1 与 health-v1 共用，算法规范 §9）：
 * 优先总预算；没有总预算时汇总分类预算，且每笔支出只计入一次（命中任一分类预算即计入）。
 * 汇总口径的 budgetId 为 0，提醒线采用默认 80/100/120。
 */
public final class BudgetExecutionCalculator {
    private BudgetExecutionCalculator() { }

    public static Optional<BudgetExecution> forMonth(List<PlanningBudget> budgets,
            YearMonth month, Money monthExpense, List<AnalysisTransaction> monthTxns) {
        Objects.requireNonNull(budgets);
        Objects.requireNonNull(month);
        Objects.requireNonNull(monthExpense);
        Objects.requireNonNull(monthTxns);
        String key = BudgetPeriod.MONTH.keyOf(month.atDay(1));
        List<Budget> monthBudgets = budgets.stream()
                .map(PlanningBudget::budget)
                .filter(budget -> budget.periodType() == BudgetPeriod.MONTH)
                .filter(budget -> budget.periodKey().equals(key))
                .filter(Budget::isActive)
                .sorted(Comparator.comparing(budget -> budget.id() == null
                        ? Long.MAX_VALUE : budget.id()))
                .toList();
        Optional<Budget> total = monthBudgets.stream().filter(Budget::isTotal).findFirst();
        if (total.isPresent()) {
            Budget budget = total.get();
            return Optional.of(execution(budget.id(), key, true, null, budget, monthExpense));
        }
        if (monthBudgets.isEmpty()) {
            return Optional.empty();
        }
        List<Budget> categoryBudgets = monthBudgets.stream()
                .filter(budget -> !budget.isTotal()).toList();
        Money budgetSum = categoryBudgets.stream().map(Budget::amount)
                .reduce(Money.ofMinor(0), Money::add);
        Set<Long> coveredIds = monthTxns.stream()
                .filter(txn -> txn.transactionType() == TxnType.EXPENSE)
                .filter(txn -> categoryBudgets.stream().anyMatch(budget ->
                        Objects.equals(budget.categoryId(), txn.categoryId())
                                || Objects.equals(budget.categoryId(), txn.rootCategoryId())))
                .map(AnalysisTransaction::transactionId)
                .collect(Collectors.toSet());
        Money counted = monthTxns.stream()
                .filter(txn -> txn.transactionType() == TxnType.EXPENSE)
                .filter(txn -> coveredIds.contains(txn.transactionId()))
                .map(AnalysisTransaction::amount)
                .reduce(Money.ofMinor(0), Money::add);
        int utilization = RobustStatistics.scaledRatio(counted.toMinor(), budgetSum.toMinor(),
                10_000);
        return Optional.of(new BudgetExecution(0, key, false, null, budgetSum, counted,
                utilization, Budget.DEFAULT_WARN_PERCENT, Budget.DEFAULT_ALERT_PERCENT,
                Budget.DEFAULT_SEVERE_PERCENT,
                riskLevel(utilization, Budget.DEFAULT_WARN_PERCENT,
                        Budget.DEFAULT_ALERT_PERCENT, Budget.DEFAULT_SEVERE_PERCENT)));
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

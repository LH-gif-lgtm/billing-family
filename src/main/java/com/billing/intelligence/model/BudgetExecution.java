package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.util.Objects;
import java.util.List;
import java.util.Comparator;

/**
 * 预算执行情况（summary-v1 / health-v1）。
 *
 * <p>口径（算法规范 §9）：优先总预算；没有总预算时汇总分类预算，且每笔支出只计入一次。
 * 聚合口径下 budgetId 为 0，金额只汇总互不重叠的分类范围；components 保留每条预算自身
 * 的利用率和提醒线。汇总 level 取最严重分项，不能用汇总使用率代替该分项的利用率。
 */
public record BudgetExecution(long budgetId, String periodKey, boolean totalBudget, Long categoryId,
                              Money budgetAmount, Money countedExpense, int utilizationBasisPoints,
                              int warnPercent, int alertPercent, int severePercent,
                              ForecastBudgetRisk.Level level, List<BudgetExecution> components) {
    public BudgetExecution {
        Objects.requireNonNull(periodKey, "预算周期不能为空");
        Objects.requireNonNull(budgetAmount, "预算金额不能为空");
        Objects.requireNonNull(countedExpense, "计入预算的支出不能为空");
        Objects.requireNonNull(level, "预算状态不能为空");
        components = List.copyOf(Objects.requireNonNull(components, "预算分项不能为空"));
    }

    public BudgetExecution(long budgetId, String periodKey, boolean totalBudget, Long categoryId,
            Money budgetAmount, Money countedExpense, int utilizationBasisPoints,
            int warnPercent, int alertPercent, int severePercent, ForecastBudgetRisk.Level level) {
        this(budgetId, periodKey, totalBudget, categoryId, budgetAmount, countedExpense,
                utilizationBasisPoints, warnPercent, alertPercent, severePercent, level, List.of());
    }

    public BudgetExecution mostSevereComponent() {
        return components.stream().max(Comparator
                .comparing((BudgetExecution item) -> item.level().ordinal())
                .thenComparingInt(BudgetExecution::utilizationBasisPoints)
                .thenComparingLong(BudgetExecution::budgetId)).orElse(this);
    }
}

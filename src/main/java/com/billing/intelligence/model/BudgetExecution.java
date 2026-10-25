package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.util.Objects;

/**
 * 预算执行情况（summary-v1 / health-v1）。
 *
 * <p>口径（算法规范 §9）：优先总预算；没有总预算时汇总分类预算，且每笔支出只计入一次。
 * 聚合口径下 budgetId 为 0、thresholds 采用默认提醒线（80/100/120），
 * 文本中必须写明这是多条分类预算的汇总。
 */
public record BudgetExecution(long budgetId, String periodKey, boolean totalBudget, Long categoryId,
                              Money budgetAmount, Money countedExpense, int utilizationBasisPoints,
                              int warnPercent, int alertPercent, int severePercent,
                              ForecastBudgetRisk.Level level) {
    public BudgetExecution {
        Objects.requireNonNull(periodKey, "预算周期不能为空");
        Objects.requireNonNull(budgetAmount, "预算金额不能为空");
        Objects.requireNonNull(countedExpense, "计入预算的支出不能为空");
        Objects.requireNonNull(level, "预算状态不能为空");
    }
}

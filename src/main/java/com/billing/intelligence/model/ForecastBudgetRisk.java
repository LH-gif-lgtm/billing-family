package com.billing.intelligence.model;

import com.billing.domain.BudgetPeriod;
import com.billing.domain.Money;

/** Each visible budget is evaluated separately, so total/category budgets are never summed. */
public record ForecastBudgetRisk(long budgetId, BudgetPeriod periodType, String periodKey,
                                  Long categoryId, Money budgetAmount,
                                  ForecastRange projectedExpense, Level level, String explanation) {
    public enum Level { WITHIN_BUDGET, WARNING, OVER_BUDGET, SEVERE }
}

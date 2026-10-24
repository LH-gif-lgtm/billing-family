package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/** Actuals remain available when the history is insufficient for a reliable forecast. */
public record MonthForecast(YearMonth month, LocalDate asOf, int remainingDays,
                             Money actualIncome, Money actualExpense,
                             Money remainingRecurringIncome, Money remainingRecurringExpense,
                             Optional<ForecastRange> futureExpenseRange,
                             Optional<ForecastRange> totalExpenseRange,
                             Optional<ForecastRange> totalIncomeRange,
                             Optional<ForecastRange> netRange,
                             int completeHistoryMonths, List<ForecastBudgetRisk> budgetRisks,
                             List<String> explanations) {
    public MonthForecast {
        budgetRisks = List.copyOf(budgetRisks);
        explanations = List.copyOf(explanations);
    }
}

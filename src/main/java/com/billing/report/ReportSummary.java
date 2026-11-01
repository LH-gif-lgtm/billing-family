package com.billing.report;

import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;

/** 收支总览报表。 */
public record ReportSummary(
        PeriodTotals totals,
        Money averageIncome,
        Money averageExpense,
        ReportComparison comparison,
        SavingsReport savings) {
}

package com.billing.report;

import com.billing.domain.BudgetLevel;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Money;
import java.util.List;

/** 预算执行与偏差报表；口径与现有 BudgetUsage 一致。 */
public record BudgetVarianceReport(
        BudgetPeriod period,
        String periodKey,
        Money totalBudget,
        Money totalUsed,
        Money totalRemaining,
        List<Row> rows) {

    public record Row(
            long budgetId,
            String name,
            Money budget,
            Money used,
            Money remaining,
            long ratioBasisPoints,
            BudgetLevel level,
            Money variance,
            boolean overBudget) {
    }
}

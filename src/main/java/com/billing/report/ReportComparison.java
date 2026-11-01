package com.billing.report;

import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import java.util.OptionalInt;

/** 当前期间与比较期间的收支差异；百分比在基数为零/负数时不可用。 */
public record ReportComparison(
        ComparisonMode mode,
        DateRange previousRange,
        PeriodTotals current,
        PeriodTotals previous,
        Money incomeDelta,
        Money expenseDelta,
        Money netDelta,
        OptionalInt incomePercent,
        OptionalInt expensePercent,
        OptionalInt netPercent,
        Availability availability,
        String note) {

    public enum Availability {
        NOT_REQUESTED,
        AVAILABLE,
        NO_DATA,
        ZERO_BASE
    }

    public static ReportComparison none(PeriodTotals current) {
        return new ReportComparison(ComparisonMode.NONE, null, current, PeriodTotals.EMPTY,
                Money.ZERO, Money.ZERO, Money.ZERO, OptionalInt.empty(), OptionalInt.empty(),
                OptionalInt.empty(), Availability.NOT_REQUESTED, "未选择比较期");
    }
}

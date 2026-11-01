package com.billing.report;

import com.billing.domain.Money;
import java.util.List;
import java.util.OptionalInt;

/** 成员收支与贡献报表。 */
public record MemberReport(
        Money expenseTotal,
        List<Row> rows) {

    public record Row(
            Long memberId,
            String name,
            Money income,
            Money expense,
            Money net,
            long shareBasisPoints,
            Money previousExpense,
            OptionalInt changePercent) {
    }
}

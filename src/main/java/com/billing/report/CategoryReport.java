package com.billing.report;

import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import java.util.List;
import java.util.OptionalInt;

/** 分类排行报表；TOP N 之外的分类合并为 categoryId=0 的“其他”。 */
public record CategoryReport(
        CategoryType type,
        Money total,
        List<Row> rows,
        boolean otherGrouped) {

    public record Row(
            long categoryId,
            String path,
            Money amount,
            long count,
            long shareBasisPoints,
            Money previousAmount,
            OptionalInt changePercent) {
    }
}

package com.billing.report;

import com.billing.domain.Money;
import java.util.List;

/** 成员×一级分类交叉分析（只汇总当前 actor 可见的支出）。 */
public record MemberCategoryReport(Money total, List<Row> rows) {

    public record Row(Long memberId, String memberName, String categoryPath, Money amount,
                      long count, long shareBasisPoints) {
    }
}

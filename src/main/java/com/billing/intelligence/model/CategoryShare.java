package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.util.Objects;

/**
 * 支出分类占比（summary-v1）。按一级分类聚合；没有分类的支出归入「未分类」（categoryId 为 null）。
 */
public record CategoryShare(Long categoryId, String categoryName, Money amount,
                            int shareBasisPoints, int transactionCount) {
    public CategoryShare {
        Objects.requireNonNull(categoryName, "分类名不能为空");
        Objects.requireNonNull(amount, "分类金额不能为空");
    }
}

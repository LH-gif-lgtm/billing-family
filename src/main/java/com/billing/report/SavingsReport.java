package com.billing.report;

import com.billing.domain.Money;

/**
 * 储蓄率：只由当前期间授权可见的收入与支出计算。
 *
 * <p>{@code savingsRateBasisPoints} 为负表示“支出大于收入”；收入为 0 时
 * {@code available=false}，不把 0 收入算成 0% 或 100%。
 */
public record SavingsReport(
        Money income,
        Money expense,
        Money savings,
        long savingsRateBasisPoints,
        boolean available,
        String note) {
}

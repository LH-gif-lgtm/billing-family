package com.billing.report;

import com.billing.domain.Money;
import java.util.List;

/**
 * 消费时间分布。只统计当前期间授权可见、计入统计的支出。
 *
 * <p>{@code timeOfDayReliable=false} 表示样本里所有支出都落在 00:00:00（常见于只有日期列的
 * 导入文件），此时小时图不能当作真实消费时段。星期与月内日期仍按账单日期计算。
 */
public record TimeDistributionReport(
        List<Bucket> byHour,
        List<Bucket> byWeekday,
        List<Bucket> byMonthDay,
        Money weekdayExpense,
        Money weekendExpense,
        long sampleCount,
        boolean timeOfDayReliable,
        boolean truncated,
        String note) {

    public record Bucket(String label, Money amount, long count, long shareBasisPoints) {
    }
}

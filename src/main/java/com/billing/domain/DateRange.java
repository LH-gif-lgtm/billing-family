package com.billing.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 一段<b>左闭右闭</b>的日期区间（报表与统计的输入）。
 *
 * <p>对外表现为"从 9 月 1 日到 9 月 30 日"，但查询时用的是左闭右<b>开</b>的
 * {@code [from 00:00:00, to+1天 00:00:00)}——这与账单列表的时间筛选口径一致，
 * 也避免了"23:59:59 之后还有没有数据"这类边界疑问（BR-107）。
 *
 * <p>月份的起止由 {@link #ofMonth} 计算，因此 2 月是 28 还是 29 天、月份有 30 还是 31 天，
 * 都不需要调用方关心。
 */
public record DateRange(LocalDate from, LocalDate to) {

    public DateRange {
        Objects.requireNonNull(from, "起始日期不能为空");
        Objects.requireNonNull(to, "结束日期不能为空");
        if (to.isBefore(from)) {
            throw new DomainException(String.format("结束日期（%s）不能早于起始日期（%s）", to, from));
        }
    }

    /** 某一天所在的整月。 */
    public static DateRange ofMonth(LocalDate anyDayInMonth) {
        LocalDate first = anyDayInMonth.withDayOfMonth(1);
        return new DateRange(first, first.withDayOfMonth(first.lengthOfMonth()));
    }

    /** 某个月的整月（{@code 2026-09} 形式的键）。 */
    public static DateRange ofMonth(String periodKey) {
        return ofMonth(BudgetPeriod.MONTH.startOf(periodKey));
    }

    /** 某一年。 */
    public static DateRange ofYear(int year) {
        return new DateRange(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
    }

    /** 最近 N 天（含今天），用于"近 7 天/近 30 天"趋势。 */
    public static DateRange ofLastDays(LocalDate today, int days) {
        int span = Math.max(1, days);
        return new DateRange(today.minusDays(span - 1L), today);
    }

    /** 查询用的开区间上界（结束日的次日零点）。 */
    public LocalDate toExclusive() {
        return to.plusDays(1);
    }

    /** 上一个同等长度的月（仅按"月"语义使用）。 */
    public DateRange previousMonth() {
        return ofMonth(from.minusMonths(1));
    }

    /** 下一个月。 */
    public DateRange nextMonth() {
        return ofMonth(from.plusMonths(1));
    }

    /** 是否包含某一天。 */
    public boolean contains(LocalDate day) {
        return !day.isBefore(from) && !day.isAfter(to);
    }

    /** 区间的天数。 */
    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** 区间内的每一天（日趋势图用）。 */
    public List<LocalDate> eachDay() {
        List<LocalDate> days = new ArrayList<>();
        LocalDate day = from;
        while (!day.isAfter(to)) {
            days.add(day);
            day = day.plusDays(1);
        }
        return days;
    }

    /** 区间内涉及的月份键（如 {@code 2026-08}、{@code 2026-09}）。 */
    public List<String> monthKeys() {
        List<String> keys = new ArrayList<>();
        LocalDate month = from.withDayOfMonth(1);
        LocalDate last = to.withDayOfMonth(1);
        while (!month.isAfter(last)) {
            keys.add(BudgetPeriod.MONTH.keyOf(month));
            month = month.plusMonths(1);
        }
        return keys;
    }

    /** 展示用文案（同年时不重复写年份）。 */
    public String label() {
        if (from.getYear() == to.getYear()) {
            if (from.getMonthValue() == to.getMonthValue()) {
                return String.format("%d 年 %d 月", from.getYear(), from.getMonthValue());
            }
            return String.format("%d 年 %d 月 %d 日 ~ %d 月 %d 日", from.getYear(),
                    from.getMonthValue(), from.getDayOfMonth(), to.getMonthValue(), to.getDayOfMonth());
        }
        return String.format("%s ~ %s", from, to);
    }
}

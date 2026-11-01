package com.billing.report;

import com.billing.domain.DateRange;
import com.billing.domain.DomainException;
import java.time.LocalDate;

/** 报表时间范围预设；CUSTOM 使用调用方提供的起止日期。 */
public enum ReportPeriod {
    THIS_MONTH("本月"),
    LAST_MONTH("上月"),
    THIS_QUARTER("本季度"),
    LAST_QUARTER("上季度"),
    THIS_YEAR("本年"),
    LAST_YEAR("上年"),
    CUSTOM("自定义");

    private final String label;

    ReportPeriod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public DateRange range(LocalDate today, DateRange customRange) {
        return switch (this) {
            case THIS_MONTH -> DateRange.ofMonth(today);
            case LAST_MONTH -> DateRange.ofMonth(today.minusMonths(1));
            case THIS_QUARTER -> quarter(today);
            case LAST_QUARTER -> quarter(today.minusMonths(3));
            case THIS_YEAR -> DateRange.ofYear(today.getYear());
            case LAST_YEAR -> DateRange.ofYear(today.getYear() - 1);
            case CUSTOM -> {
                if (customRange == null) {
                    throw new DomainException("自定义报表范围不能为空");
                }
                yield customRange;
            }
        };
    }

    /** 与当前范围连续的前一个等长周期；CUSTOM 按相同天数向前平移。 */
    public DateRange previousRange(DateRange current) {
        return switch (this) {
            case THIS_MONTH, LAST_MONTH -> DateRange.ofMonth(current.from().minusMonths(1));
            case THIS_QUARTER, LAST_QUARTER -> quarter(current.from().minusMonths(3));
            case THIS_YEAR, LAST_YEAR -> DateRange.ofYear(current.from().getYear() - 1);
            case CUSTOM -> new DateRange(current.from().minusDays(current.days()),
                    current.from().minusDays(1));
        };
    }

    /** 同一日历范围的去年；闰日由 LocalDate 按月末对齐。 */
    public DateRange yearOverYearRange(DateRange current) {
        return new DateRange(current.from().minusYears(1), current.to().minusYears(1));
    }

    public static DateRange quarter(LocalDate anyDay) {
        int firstMonth = ((anyDay.getMonthValue() - 1) / 3) * 3 + 1;
        LocalDate first = LocalDate.of(anyDay.getYear(), firstMonth, 1);
        return new DateRange(first, first.plusMonths(3).minusDays(1));
    }
}

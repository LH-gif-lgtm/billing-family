package com.billing.report;

import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.DomainException;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 报表请求：类型、期间、比较方式和可选维度。
 *
 * <p>actor 不放进请求对象——它由服务方法显式传入，避免请求对象被序列化/传递后身份漂移。
 */
public record ReportRequest(
        ReportType type,
        ReportPeriod period,
        DateRange customRange,
        ComparisonMode comparison,
        CategoryType categoryType,
        Integer topN) {

    public ReportRequest {
        Objects.requireNonNull(type, "报表类型不能为空");
        Objects.requireNonNull(period, "报表期间不能为空");
        if (period == ReportPeriod.CUSTOM && customRange == null) {
            throw new DomainException("自定义报表范围不能为空");
        }
        comparison = comparison == null ? ComparisonMode.NONE : comparison;
        topN = topN == null ? 0 : Math.max(0, topN);
    }

    public DateRange range(LocalDate today) {
        return period.range(today, customRange);
    }

    public DateRange comparisonRange(DateRange current) {
        return switch (comparison) {
            case NONE -> null;
            case PREVIOUS_PERIOD -> period.previousRange(current);
            case YEAR_OVER_YEAR -> period.yearOverYearRange(current);
        };
    }

    public static ReportRequest summary(ReportPeriod period) {
        return new ReportRequest(ReportType.SUMMARY, period, null, ComparisonMode.NONE,
                null, 0);
    }

    public static ReportRequest annual(ReportPeriod period) {
        return new ReportRequest(ReportType.ANNUAL, period, null, ComparisonMode.NONE,
                null, 0);
    }
}

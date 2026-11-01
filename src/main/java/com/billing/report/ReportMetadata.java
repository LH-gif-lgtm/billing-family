package com.billing.report;

import com.billing.domain.DateRange;
import java.time.LocalDateTime;
import java.util.Objects;

/** 报表元数据：名称、范围、比较范围、生成时间与可见范围声明。 */
public record ReportMetadata(
        ReportType type,
        String title,
        DateRange range,
        DateRange comparisonRange,
        LocalDateTime generatedAt,
        long actorIdentityId,
        long actorMemberId,
        String scopeNote,
        String statisticalBasis) {

    public ReportMetadata {
        Objects.requireNonNull(type);
        Objects.requireNonNull(title);
        Objects.requireNonNull(range);
        Objects.requireNonNull(generatedAt);
        Objects.requireNonNull(scopeNote);
        Objects.requireNonNull(statisticalBasis);
    }
}

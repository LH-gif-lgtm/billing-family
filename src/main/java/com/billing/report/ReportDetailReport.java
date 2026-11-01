package com.billing.report;

import com.billing.domain.Money;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 报表导出用的授权账单明细。
 *
 * <p>只包含当前 actor 可见、当前期间内、未作废的账单；转账也在内，但
 * {@code countsInStats=false} 明确表示它不计入收支统计。明细行不包含其他成员的隐藏金额。
 */
public record ReportDetailReport(
        List<Row> rows,
        boolean truncated,
        String note) {

    public record Row(
            long txnId,
            LocalDateTime time,
            String typeLabel,
            Money amount,
            String accountPath,
            String categoryPath,
            String memberName,
            String remark,
            String status,
            String source,
            boolean countsInStats,
            Long importBatchId) {
    }
}

package com.billing.trade.audit;

import com.billing.platform.event.BusinessEventId;
import java.time.LocalDateTime;

/**
 * 商贸审计事件。只保存业务变更摘要，不保存 PIN、密码、密钥或凭据。
 */
public record TradeAuditEvent(
        Long id,
        BusinessEventId businessEventId,
        String actor,
        String action,
        String domain,
        String objectType,
        String objectId,
        String result,
        String reason,
        String requestId,
        String traceId,
        String changeSummary,
        LocalDateTime createdAt) {
}

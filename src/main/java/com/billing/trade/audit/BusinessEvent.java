package com.billing.trade.audit;

import com.billing.platform.event.BusinessEventId;
import java.time.LocalDateTime;

/**
 * 商贸业务事件。与审计记录分开：事件表达“发生了什么”，审计表达“谁在什么结果下做了什么”。
 */
public record BusinessEvent(
        BusinessEventId eventId,
        String eventType,
        String aggregateType,
        String aggregateId,
        String actor,
        String requestId,
        String traceId,
        LocalDateTime occurredAt,
        String status,
        String summary) {
}

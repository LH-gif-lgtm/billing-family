package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.infra.Json;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.repository.TradeAccountingOperationEventRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * P3-A 非单据业务事件服务。
 *
 * <p>收付款、核销、退款、抵销、内部转账和资金冲正不经过单据行，因此不能硬塞进
 * {@code biz_accounting_event}。本服务用稳定 source_type + source_id + event_type 关联，
 * 只写 PENDING 契约，不生成凭证。
 */
public final class TradeAccountingOperationEventService {

    private static final int PAYLOAD_VERSION = 1;

    private final TradeAccountingOperationEventRepository events;
    private final TxManager transactions;

    public TradeAccountingOperationEventService(TradeAccountingOperationEventRepository events,
                                                TxManager transactions) {
        this.events = Objects.requireNonNull(events);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public long record(BusinessEventId parentEventId, String sourceType, long sourceId,
                       String eventType, Long partyId, Long fundAccountId, long amountMinor,
                       String direction, Long reversalOfEventId, Map<String, ?> payload) {
        Objects.requireNonNull(parentEventId);
        requireText(sourceType, "来源类型", 40);
        requireText(eventType, "事件类型", 60);
        if (sourceId <= 0) {
            throw new BusinessException("会计事件来源 ID 必须为正数。");
        }
        if (amountMinor < 0) {
            throw new BusinessException("会计事件金额不能为负数。");
        }
        if (!"IN".equals(direction) && !"OUT".equals(direction)
                && !"NEUTRAL".equals(direction)) {
            throw new BusinessException("会计事件方向只能是 IN/OUT/NEUTRAL。");
        }
        String summary = Json.toAuditJson(payload == null ? Map.of() : payload);
        return transactions.inTransaction(() -> events.insert(parentEventId.value(), sourceType,
                sourceId, eventType, PAYLOAD_VERSION, partyId, fundAccountId, amountMinor,
                direction, "NOT_APPLICABLE", "PENDING", reversalOfEventId, summary));
    }

    public Optional<Long> findEventId(String sourceType, long sourceId, String eventType) {
        return events.findId(sourceType, sourceId, eventType);
    }

    public List<TradeAccountingOperationEventRepository.OperationEvent> findBySource(
            String sourceType, long sourceId) {
        return events.findBySource(sourceType, sourceId);
    }

    public List<TradeAccountingOperationEventRepository.OperationEvent> findAll() {
        return events.findAll();
    }

    private static void requireText(String value, String label, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new BusinessException(label + "不能为空且不能超过 " + maxLength + " 个字符。");
        }
    }
}

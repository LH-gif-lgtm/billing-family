package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.infra.Json;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.repository.TradeAccountingEventRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * F3 多事件服务：把已过账单据拆成每行一条会计事件，供 P3 成本/制证消费。
 *
 * <p>只写事件契约，不生成凭证、不计算成本；事务由调用方（过账）或本服务（独立调用）
 * 包裹。过账、库存、应收应付、会计事件必须同生共死。
 */
public final class TradeAccountingEventService {

    private static final String COST_PENDING = "PENDING";
    private static final String JOURNAL_PENDING = "PENDING";
    private static final int PAYLOAD_VERSION = 1;

    private final TradeAccountingEventRepository events;
    private final TxManager transactions;

    public TradeAccountingEventService(TradeAccountingEventRepository events,
                                       TxManager transactions) {
        this.events = Objects.requireNonNull(events);
        this.transactions = Objects.requireNonNull(transactions);
    }

    /** 过账事件：每个单据行一条，event_type = 子类名 + ".line"。 */
    public void recordPosted(TradeDocument document, BusinessEventId parentEventId) {
        Objects.requireNonNull(document);
        Objects.requireNonNull(parentEventId);
        transactions.inTransaction(() -> {
            for (TradeDocumentLine line : document.lines()) {
                String eventType = postedEventType(document);
                events.insert(parentEventId.value(), document.id(), line.id(), eventType,
                        PAYLOAD_VERSION, line.quantityScaled(), line.amountMinor(),
                        document.sourceDocumentId(), line.sourceLineId(),
                        COST_PENDING, JOURNAL_PENDING, null,
                        payload(document, line, false, null));
            }
            return null;
        });
    }

    /** 撤销事件：逐行生成反向事件，reversal_of_event_id 指向原事件。 */
    public void recordReversal(TradeDocument document, BusinessEventId parentEventId,
                               String reason) {
        Objects.requireNonNull(document);
        Objects.requireNonNull(parentEventId);
        transactions.inTransaction(() -> {
            for (TradeDocumentLine line : document.lines()) {
                String originalType = postedEventType(document);
                long originalId = events.findOriginalEventId(document.id(), line.id(),
                                originalType)
                        .orElseThrow(() -> new BusinessException(
                                "单据行缺少原会计事件，禁止生成撤销事件。"));
                events.insert(parentEventId.value(), document.id(), line.id(),
                        reversalEventType(document), PAYLOAD_VERSION,
                        line.quantityScaled(), line.amountMinor(),
                        document.sourceDocumentId(), line.sourceLineId(),
                        COST_PENDING, JOURNAL_PENDING, Long.toString(originalId),
                        payload(document, line, true, reason));
            }
            return null;
        });
    }

    public List<TradeAccountingEventRepository.AccountingEvent> findByDocument(long documentId) {
        return events.findByDocument(documentId);
    }

    /** 成本引擎完成一行后，把对应单据行事件从 PENDING 置 READY。 */
    public void markCostReady(long documentId, long documentLineId) {
        transactions.inTransaction(() -> {
            events.markCostReady(documentId, documentLineId);
            return null;
        });
    }

    private static String postedEventType(TradeDocument document) {
        return document.documentSubtype().name() + ".line";
    }

    private static String reversalEventType(TradeDocument document) {
        return document.documentSubtype().name() + ".reversal";
    }

    private static String payload(TradeDocument document, TradeDocumentLine line,
                                  boolean reversal, String reason) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("payloadVersion", PAYLOAD_VERSION);
        data.put("documentNo", document.documentNo());
        data.put("documentType", document.documentType().name());
        data.put("documentSubtype", document.documentSubtype().name());
        data.put("lineNo", line.lineNo());
        data.put("skuId", line.skuId());
        data.put("quantityScaled", line.quantityScaled());
        data.put("amountMinor", line.amountMinor());
        if (document.sourceDocumentId() != null) {
            data.put("sourceDocumentId", document.sourceDocumentId());
        }
        if (line.sourceLineId() != null) {
            data.put("sourceLineId", line.sourceLineId());
        }
        data.put("reversal", reversal);
        if (reason != null) {
            data.put("reason", reason);
        }
        return Json.toAuditJson(data);
    }
}

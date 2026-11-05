package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradeOffsetRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/** 人工应收应付抵销：不产生现金/银行流水，只调整双侧往来余额。 */
public final class TradeOffsetService {

    private final TradeOffsetRepository offsets;
    private final TradeSettlementRepository receivables;
    private final TradePayableRepository payables;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;

    public TradeOffsetService(TradeOffsetRepository offsets,
                              TradeSettlementRepository receivables,
                              TradePayableRepository payables,
                              TradePeriodRepository periods,
                              TradeAuthorizationService authorization, TradeAuditService audit,
                              TradeDocumentNumberService numbers, IdempotencyService idempotency,
                              TradeAccountingOperationEventService operationEvents) {
        this.offsets = Objects.requireNonNull(offsets);
        this.receivables = Objects.requireNonNull(receivables);
        this.payables = Objects.requireNonNull(payables);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public long offset(long operatorId, long receivableId, long payableId, TradeAmount amount,
                       String idempotencyKey) {
        if (amount == null || !amount.isPositive()) {
            throw new BusinessException("抵销金额必须大于 0。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.offset", idempotencyKey), "ar_ap.offset",
                "receivable=" + receivableId + ";payable=" + payableId
                        + ";amount=" + amount.toMinor());
        var result = idempotency.execute(request, () -> {
            if (!periods.isOpen(LocalDate.now())) {
                throw new BusinessException("当前业务期间未开放，禁止抵销。");
            }
            if (offsets.findByPair(receivableId, payableId).isPresent()) {
                throw new BusinessException("该应收应付已抵销，不能重复操作。");
            }
            var ar = receivables.findReceivable(receivableId)
                    .orElseThrow(() -> new BusinessException("应收不存在。"));
            var ap = payables.findPayable(payableId)
                    .orElseThrow(() -> new BusinessException("应付不存在。"));
            if (ar.partyId() != ap.partyId()) {
                throw new BusinessException("应收应付不属于同一交易主体。");
            }
            if (amount.toMinor() > ar.balanceMinor() || amount.toMinor() > ap.balanceMinor()) {
                throw new BusinessException("抵销金额超过应收或应付余额。");
            }
            String actor = "operator:" + operatorId;
            String no = numbers.next("OFFSET", "OF", java.time.LocalDate.now());
            BusinessEventId eventId = audit.beginEvent(actor, "ar_ap.offset",
                    "trade.receivable_payable", "OFFSET", no, null, null,
                    Map.of("amountMinor", amount.toMinor()));
            long id = offsets.insert(no, ar.partyId(), receivableId, payableId,
                    amount.toMinor(), operatorId, eventId.value());
            receivables.applyOffset(receivableId, amount.toMinor());
            payables.applyOffset(payableId, amount.toMinor());
            operationEvents.record(eventId, "OFFSET", id, "AR_AP_OFFSET", ar.partyId(),
                    null, amount.toMinor(), "NEUTRAL", null,
                    Map.of("offsetNo", no, "receivableId", receivableId,
                            "payableId", payableId));
            audit.recordAuditForEvent(eventId, actor, "ar_ap.offset",
                    "trade.receivable_payable", "OFFSET", Long.toString(id), null, null,
                    "SUCCESS", null, Map.of("offsetNo", no,
                            "amountMinor", amount.toMinor()));
            return "offset:" + id;
        });
        return Long.parseLong(result.resultReference().substring("offset:".length()));
    }
}

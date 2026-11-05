package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.Map;
import java.util.Objects;

/** 退款执行服务：退货只形成退款义务；实际退钱在这里写资金 OUT。 */
public final class TradeRefundService {

    private final TradeRefundRepository refunds;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;

    public TradeRefundService(TradeRefundRepository refunds,
                              TradeAuthorizationService authorization, TradeAuditService audit,
                              IdempotencyService idempotency,
                              TradeAccountingOperationEventService operationEvents) {
        this.refunds = Objects.requireNonNull(refunds);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public void refund(long refundId, long operatorId, long fundAccountId, TradeAmount amount,
                       String idempotencyKey) {
        Objects.requireNonNull(amount);
        if (!amount.isPositive()) {
            throw new BusinessException("退款金额必须大于 0。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.refund.execute", idempotencyKey),
                "refund.execute",
                "refund=" + refundId + ";fund=" + fundAccountId + ";amount=" + amount.toMinor());
        idempotency.execute(request, () -> {
            TradeRefundRepository.Refund refund = refunds.find(refundId)
                    .orElseThrow(() -> new BusinessException("退款义务不存在。"));
            long remaining = refund.amountMinor() - refund.refundedMinor();
            if (amount.toMinor() > remaining) {
                throw new BusinessException("退款金额超过可退余额。");
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "refund.execute",
                    "trade.receivable_payable", "REFUND", Long.toString(refundId),
                    null, null, Map.of("amountMinor", amount.toMinor()));
            refunds.bindFundAccount(refundId, fundAccountId);
            long ledgerId = refunds.insertFundLedger(fundAccountId, amount.toMinor(), refundId,
                    eventId.value(), refund.refundDirection());
            refunds.applyRefund(refundId, amount.toMinor());
            operationEvents.record(eventId, "REFUND_LEDGER", ledgerId, "REFUND_EXECUTED",
                    refund.partyId(), fundAccountId, amount.toMinor(),
                    refund.refundDirection(), null,
                    Map.of("refundId", refundId, "refundType", refund.refundType()));
            audit.recordAuditForEvent(eventId, actor, "refund.execute",
                    "trade.receivable_payable", "REFUND", Long.toString(refundId),
                    null, null, "SUCCESS", null,
                    Map.of("fundAccountId", fundAccountId, "amountMinor", amount.toMinor()));
            return "refund:" + refundId;
        });
    }

    public TradeRefundRepository.Refund findByReturn(long operatorId, long returnDocumentId) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE);
        return refunds.findByReturnDocument(returnDocumentId)
                .orElseThrow(() -> new BusinessException("该退货单没有退款义务。"));
    }
}

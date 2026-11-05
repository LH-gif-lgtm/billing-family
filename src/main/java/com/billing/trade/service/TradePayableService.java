package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyResult;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 应付、供应商付款与付款核销服务。付款不是采购成本/费用的再次确认。 */
public final class TradePayableService {

    private final TradePayableRepository payables;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;

    public TradePayableService(TradePayableRepository payables,
                               TradeAuthorizationService authorization,
                               TradeAuditService audit, TradeDocumentNumberService numbers,
                               IdempotencyService idempotency,
                               TradeAccountingOperationEventService operationEvents) {
        this.payables = Objects.requireNonNull(payables);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public long recordDisbursement(long operatorId, long partyId, long fundAccountId,
                                   TradeAmount amount, LocalDate paymentDate,
                                   String idempotencyKey) {
        Objects.requireNonNull(amount);
        if (!amount.isPositive()) {
            throw new BusinessException("付款金额必须大于 0。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.CREATE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.disbursement.create", idempotencyKey),
                "disbursement.create",
                "party=" + partyId + ";fund=" + fundAccountId + ";amount=" + amount.toMinor()
                        + ";date=" + paymentDate);
        IdempotencyResult result = idempotency.execute(request, () -> {
            String actor = "operator:" + operatorId;
            String no = numbers.next("DISBURSEMENT", "DS", paymentDate);
            BusinessEventId eventId = audit.beginEvent(actor, "disbursement.create",
                    "trade.receivable_payable", "DISBURSEMENT", no, null, null,
                    Map.of("partyId", partyId, "amountMinor", amount.toMinor()));
            long id = payables.insertDisbursement(no, partyId, fundAccountId, amount.toMinor(),
                    paymentDate, operatorId, eventId.value());
            payables.insertFundLedger(fundAccountId, amount.toMinor(), id, eventId.value());
            operationEvents.record(eventId, "DISBURSEMENT", id, "FUND_DISBURSEMENT",
                    partyId, fundAccountId, amount.toMinor(), "OUT", null,
                    Map.of("disbursementNo", no));
            audit.recordAuditForEvent(eventId, actor, "disbursement.create",
                    "trade.receivable_payable", "DISBURSEMENT", Long.toString(id),
                    null, null, "SUCCESS", null,
                    Map.of("disbursementNo", no, "amountMinor", amount.toMinor()));
            return "disbursement:" + id;
        });
        return Long.parseLong(result.resultReference().substring("disbursement:".length()));
    }

    public void allocate(long operatorId, long disbursementId, long payableId,
                         TradeAmount amount, String idempotencyKey) {
        Objects.requireNonNull(amount);
        if (!amount.isPositive()) {
            throw new BusinessException("付款核销金额必须大于 0。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.disbursement.allocate", idempotencyKey),
                "disbursement.allocate",
                "disbursement=" + disbursementId + ";payable=" + payableId
                        + ";amount=" + amount.toMinor());
        idempotency.execute(request, () -> {
            TradePayableRepository.Disbursement disbursement = payables.findDisbursement(disbursementId)
                    .orElseThrow(() -> new BusinessException("付款单不存在。"));
            TradePayableRepository.Payable payable = payables.findPayable(payableId)
                    .orElseThrow(() -> new BusinessException("应付不存在。"));
            if (disbursement.partyId() != payable.partyId()) {
                throw new BusinessException("付款与应付不属于同一往来单位。");
            }
            long remaining = disbursement.amountMinor() - disbursement.allocatedMinor();
            if (amount.toMinor() > remaining) {
                throw new BusinessException("核销金额超过付款未分配余额。");
            }
            if (amount.toMinor() > payable.balanceMinor()) {
                throw new BusinessException("核销金额超过应付余额。");
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "disbursement.allocate",
                    "trade.receivable_payable", "PAYABLE", Long.toString(payableId),
                    null, null, Map.of("disbursementId", disbursementId,
                            "amountMinor", amount.toMinor()));
            long allocationId = payables.allocate(disbursementId, payableId, amount.toMinor());
            payables.applyAllocation(disbursementId, amount.toMinor());
            payables.applyPayment(payableId, amount.toMinor());
            operationEvents.record(eventId, "PAYABLE_ALLOCATION", allocationId,
                    "PAYABLE_ALLOCATION", payable.partyId(), null, amount.toMinor(),
                    "NEUTRAL", null,
                    Map.of("disbursementId", disbursementId, "payableId", payableId));
            audit.recordAuditForEvent(eventId, actor, "disbursement.allocate",
                    "trade.receivable_payable", "PAYABLE", Long.toString(payableId),
                    null, null, "SUCCESS", null,
                    Map.of("disbursementId", disbursementId, "amountMinor", amount.toMinor()));
            return "disbursement:" + disbursementId;
        });
    }

    public List<TradePayableRepository.Payable> openPayables(long operatorId, long partyId) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE);
        return payables.openPayables(partyId);
    }

    public TradePayableRepository.Disbursement disbursement(long operatorId, long id) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE);
        return payables.findDisbursement(id)
                .orElseThrow(() -> new BusinessException("付款单不存在。"));
    }
}

package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeRefundPaymentRepository;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.repository.TradeReversalRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/**
 * 收款/付款冲正。已分配的资金先逐笔冲回核销，再写反向资金流水并把原单置 VOID；
 * 原资金流水与核销分配永久保留，不删除历史。
 */
public final class TradeReversalService {

    private final TradeReversalRepository reversals;
    private final TradeSettlementRepository receipts;
    private final TradePayableRepository disbursements;
    private final TradeRefundRepository refunds;
    private final TradeRefundPaymentRepository refundPayments;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;

    public TradeReversalService(TradeReversalRepository reversals,
                                TradeSettlementRepository receipts,
                                TradePayableRepository disbursements,
                                TradeRefundRepository refunds,
                                TradeRefundPaymentRepository refundPayments,
                                TradePeriodRepository periods,
                                TradeAuthorizationService authorization, TradeAuditService audit,
                                TradeDocumentNumberService numbers, IdempotencyService idempotency,
                                TradeAccountingOperationEventService operationEvents) {
        this.reversals = Objects.requireNonNull(reversals);
        this.receipts = Objects.requireNonNull(receipts);
        this.disbursements = Objects.requireNonNull(disbursements);
        this.refunds = Objects.requireNonNull(refunds);
        this.refundPayments = Objects.requireNonNull(refundPayments);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public long reverseReceipt(long operatorId, long paymentId, String reason,
                               String idempotencyKey) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        return reverse(operatorId, "PAYMENT", paymentId, reason, idempotencyKey, true);
    }

    public long reverseDisbursement(long operatorId, long disbursementId, String reason,
                                    String idempotencyKey) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        return reverse(operatorId, "DISBURSEMENT", disbursementId, reason, idempotencyKey, false);
    }

    /** 已执行退款冲正：反向资金流水，退款义务恢复，原退款流水保留。 */
    public long reverseRefund(long operatorId, long refundId, String reason,
                              String idempotencyKey) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("冲正必须填写原因。");
        }
        if (reason.length() > 500) {
            throw new BusinessException("冲正原因不能超过 500 个字符。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.refund.reverse", idempotencyKey),
                "refund.reverse", "refund=" + refundId + ";reason=" + reason);
        var result = idempotency.execute(request, () -> {
            if (reversals.findBySource("REFUND", refundId).isPresent()) {
                throw new BusinessException("该笔退款已冲正，不能重复操作。");
            }
            TradeRefundRepository.Refund refund = refunds.find(refundId)
                    .orElseThrow(() -> new BusinessException("退款义务不存在。"));
            if (refundPayments.findAllocationByObligation(refundId).isPresent()) {
                throw new BusinessException("该退款义务已参与合并退款，请冲正退款单。");
            }
            if (refund.refundedMinor() <= 0) {
                throw new BusinessException("该退款尚未执行，无需冲正。");
            }
            if (refund.fundAccountId() == null) {
                throw new BusinessException("退款缺少资金账户，无法冲正。");
            }
            if (!periods.isOpen(refund.createdAt().toLocalDate())) {
                throw new BusinessException("退款日期所在业务期间已关闭，禁止冲正。");
            }
            long amount = refund.refundedMinor();
            String actor = "operator:" + operatorId;
            String no = numbers.next("FUND_REVERSAL", "RV", LocalDate.now());
            BusinessEventId eventId = audit.beginEvent(actor, "refund.reverse", "trade.fund",
                    "REFUND", Long.toString(refundId), null, null,
                    Map.of("amountMinor", amount));
            long id = reversals.insertReversal(no, "REFUND", refundId, amount, reason,
                    operatorId, eventId.value());
            String inverse = "OUT".equals(refund.refundDirection()) ? "IN" : "OUT";
            reversals.insertLedger(id, refund.fundAccountId(), inverse, amount,
                    eventId.value());
            refunds.reverseRefundAmount(refundId, amount);
            operationEvents.record(eventId, "REVERSAL", id, "REFUND_REVERSAL",
                    refund.partyId(), refund.fundAccountId(), amount, inverse, null,
                    Map.of("refundId", refundId, "reason", reason));
            audit.recordAuditForEvent(eventId, actor, "refund.reverse", "trade.fund",
                    "REFUND", Long.toString(id), null, null, "SUCCESS", reason,
                    Map.of("amountMinor", amount));
            return "reversal:" + id;
        });
        return Long.parseLong(result.resultReference().substring("reversal:".length()));
    }

    /** 合并退款单冲正：整笔反向资金流水，逐条恢复义务，保留退款单和分配历史。 */
    public long reverseRefundPayment(long operatorId, long refundPaymentId, String reason,
                                     String idempotencyKey) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("冲正必须填写原因。");
        }
        if (reason.length() > 500) {
            throw new BusinessException("冲正原因不能超过 500 个字符。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.refund.payment.reverse", idempotencyKey),
                "refund.payment.reverse",
                "refundPayment=" + refundPaymentId + ";reason=" + reason);
        var result = idempotency.execute(request, () -> {
            if (refundPayments.findReversal(refundPaymentId).isPresent()) {
                throw new BusinessException("该退款单已冲正，不能重复操作。");
            }
            TradeRefundPaymentRepository.RefundPayment payment = refundPayments
                    .findPayment(refundPaymentId)
                    .orElseThrow(() -> new BusinessException("退款单不存在。"));
            if (!"POSTED".equals(payment.status())) {
                throw new BusinessException("退款单状态不允许冲正。");
            }
            if (!periods.isOpen(payment.refundDate())) {
                throw new BusinessException("退款日期所在业务期间已关闭，禁止冲正。");
            }
            var allocations = refundPayments.allocations(refundPaymentId);
            if (allocations.isEmpty()) {
                throw new BusinessException("退款单没有分配明细，无法冲正。");
            }
            long allocatedSum = 0;
            for (var allocation : allocations) {
                if (allocation.reversedMinor() > 0) {
                    throw new BusinessException("退款分配已冲正，数据不一致。");
                }
                allocatedSum = Math.addExact(allocatedSum, allocation.amountMinor());
            }
            if (allocatedSum != payment.totalAmountMinor()) {
                throw new BusinessException("退款分配合计与退款单金额不一致。");
            }
            String actor = "operator:" + operatorId;
            String no = numbers.next("REFUND_PAYMENT_REVERSAL", "RR", LocalDate.now());
            BusinessEventId eventId = audit.beginEvent(actor, "refund.payment.reverse",
                    "trade.fund", "REFUND_PAYMENT", Long.toString(refundPaymentId),
                    null, null, Map.of("amountMinor", payment.totalAmountMinor(),
                            "reason", reason));
            long reversalId = refundPayments.insertReversal(no, refundPaymentId,
                    payment.totalAmountMinor(), reason, operatorId, eventId.value());
            String inverse = "OUT".equals(payment.refundDirection()) ? "IN" : "OUT";
            long primaryObligation = allocations.get(0).refundObligationId();
            long ledgerId = refundPayments.insertFundLedger(payment.fundAccountId(),
                    payment.totalAmountMinor(), primaryObligation, refundPaymentId,
                    reversalId, eventId.value(), inverse, LocalDate.now());
            for (var allocation : allocations) {
                refundPayments.reverseAllocation(allocation.id(),
                        allocation.amountMinor());
                refunds.reverseRefundAmount(allocation.refundObligationId(),
                        allocation.amountMinor());
            }
            refundPayments.markPaymentVoid(refundPaymentId);
            Long originalEvent = operationEvents.findEventId("REFUND_PAYMENT",
                    refundPaymentId, "REFUND_PAYMENT_POSTED").orElse(null);
            operationEvents.record(eventId, "REFUND_PAYMENT_REVERSAL", reversalId,
                    "REFUND_PAYMENT_REVERSAL", payment.partyId(), payment.fundAccountId(),
                    payment.totalAmountMinor(), inverse, originalEvent,
                    Map.of("refundPaymentId", refundPaymentId,
                            "allocationCount", allocations.size(), "reason", reason));
            audit.recordAuditForEvent(eventId, actor, "refund.payment.reverse", "trade.fund",
                    "REFUND_PAYMENT", Long.toString(reversalId), null, null, "SUCCESS",
                    reason, Map.of("refundNo", payment.refundNo(),
                            "amountMinor", payment.totalAmountMinor(), "ledgerId", ledgerId,
                            "allocationCount", allocations.size()));
            return "reversal:" + reversalId;
        });
        return Long.parseLong(result.resultReference().substring("reversal:".length()));
    }

    private long reverse(long operatorId, String sourceType, long sourceId, String reason,
                         String key, boolean receipt) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("撤销必须填写原因。");
        }
        if (reason.length() > 500) {
            throw new BusinessException("撤销原因不能超过 500 个字符。");
        }
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.fund.reverse", key),
                receipt ? "payment.reverse" : "disbursement.reverse",
                "source=" + sourceId + ";reason=" + reason);
        var result = idempotency.execute(request, () -> {
            if (reversals.findBySource(sourceType, sourceId).isPresent()) {
                throw new BusinessException("该笔资金已冲正，不能重复操作。");
            }
            long amount;
            long fundAccountId;
            LocalDate sourceDate;
            TradeSettlementRepository.Payment payment = null;
            TradePayableRepository.Disbursement disbursement = null;
            if (receipt) {
                payment = receipts.findPayment(sourceId)
                        .orElseThrow(() -> new BusinessException("收款不存在。"));
                if ("VOID".equals(payment.status())) {
                    throw new BusinessException("该收款已撤销。");
                }
                amount = payment.amountMinor();
                fundAccountId = payment.fundAccountId();
                sourceDate = payment.paymentDate();
            } else {
                disbursement = disbursements.findDisbursement(sourceId)
                        .orElseThrow(() -> new BusinessException("付款不存在。"));
                if ("VOID".equals(disbursement.status())) {
                    throw new BusinessException("该付款已撤销。");
                }
                amount = disbursement.amountMinor();
                fundAccountId = disbursement.fundAccountId();
                sourceDate = disbursement.paymentDate();
            }
            if (!periods.isOpen(sourceDate)) {
                throw new BusinessException("原收付款日期所在业务期间已关闭，禁止冲正。");
            }
            String actor = "operator:" + operatorId;
            String no = numbers.next("FUND_REVERSAL", "RV", LocalDate.now());
            BusinessEventId eventId = audit.beginEvent(actor,
                    receipt ? "payment.reverse" : "disbursement.reverse",
                    "trade.fund", sourceType, Long.toString(sourceId), null, null,
                    Map.of("amountMinor", amount));
            int unwound = receipt ? unwindReceipt(payment, eventId)
                    : unwindDisbursement(disbursement, eventId);
            long id = reversals.insertReversal(no, sourceType, sourceId, amount, reason,
                    operatorId, eventId.value());
            reversals.insertLedger(id, fundAccountId, receipt ? "OUT" : "IN", amount,
                    eventId.value());
            Long originalEvent = operationEvents.findEventId(sourceType, sourceId,
                    receipt ? "FUND_RECEIPT" : "FUND_DISBURSEMENT").orElse(null);
            operationEvents.record(eventId, "REVERSAL", id,
                    receipt ? "FUND_REVERSAL_RECEIPT" : "FUND_REVERSAL_DISBURSEMENT",
                    receipt ? payment.partyId() : disbursement.partyId(), fundAccountId,
                    amount, receipt ? "OUT" : "IN", originalEvent,
                    Map.of("reason", reason, "unwoundAllocations", unwound));
            if (receipt) {
                receipts.voidPayment(sourceId);
            } else {
                disbursements.voidDisbursement(sourceId);
            }
            audit.recordAuditForEvent(eventId, actor,
                    receipt ? "payment.reverse" : "disbursement.reverse", "trade.fund",
                    sourceType, Long.toString(id), null, null, "SUCCESS", reason,
                    Map.of("amountMinor", amount, "unwoundAllocations", unwound));
            return "reversal:" + id;
        });
        return Long.parseLong(result.resultReference().substring("reversal:".length()));
    }

    /** 冲回收款的全部核销分配；先校验再逐笔恢复，任何不一致都让整笔事务回滚。 */
    private int unwindReceipt(TradeSettlementRepository.Payment payment,
                              BusinessEventId eventId) {
        long remainingTotal = 0;
        int count = 0;
        for (TradeSettlementRepository.Allocation allocation : receipts.allocations(payment.id())) {
            long remaining = allocation.amountMinor() - allocation.reversedMinor();
            if (remaining > 0) {
                receipts.reverseAllocation(allocation.id(), remaining);
                receipts.restoreReceivableReceived(allocation.receivableId(), remaining);
                Long originalEvent = operationEvents.findEventId("SETTLEMENT_ALLOCATION",
                        allocation.id(), "RECEIVABLE_ALLOCATION").orElse(null);
                operationEvents.record(eventId, "SETTLEMENT_ALLOCATION", allocation.id(),
                        "RECEIVABLE_ALLOCATION_REVERSAL", payment.partyId(), null, remaining,
                        "NEUTRAL", originalEvent,
                        Map.of("paymentId", payment.id(),
                                "receivableId", allocation.receivableId()));
                remainingTotal += remaining;
                count++;
            }
        }
        if (remainingTotal != payment.allocatedMinor()) {
            throw new BusinessException("收款分配数据不一致，无法冲正。");
        }
        if (payment.allocatedMinor() > 0) {
            receipts.releasePaymentAllocated(payment.id());
        }
        return count;
    }

    /** 冲回付款的全部核销分配；先校验再逐笔恢复，任何不一致都让整笔事务回滚。 */
    private int unwindDisbursement(TradePayableRepository.Disbursement disbursement,
                                   BusinessEventId eventId) {
        long remainingTotal = 0;
        int count = 0;
        for (TradePayableRepository.PayableAllocation allocation
                : disbursements.allocations(disbursement.id())) {
            long remaining = allocation.amountMinor() - allocation.reversedMinor();
            if (remaining > 0) {
                disbursements.reverseAllocation(allocation.id(), remaining);
                disbursements.restorePayablePaid(allocation.payableId(), remaining);
                Long originalEvent = operationEvents.findEventId("PAYABLE_ALLOCATION",
                        allocation.id(), "PAYABLE_ALLOCATION").orElse(null);
                operationEvents.record(eventId, "PAYABLE_ALLOCATION", allocation.id(),
                        "PAYABLE_ALLOCATION_REVERSAL", disbursement.partyId(), null, remaining,
                        "NEUTRAL", originalEvent,
                        Map.of("disbursementId", disbursement.id(),
                                "payableId", allocation.payableId()));
                remainingTotal += remaining;
                count++;
            }
        }
        if (remainingTotal != disbursement.allocatedMinor()) {
            throw new BusinessException("付款分配数据不一致，无法冲正。");
        }
        if (disbursement.allocatedMinor() > 0) {
            disbursements.releaseDisbursementAllocated(disbursement.id());
        }
        return count;
    }
}

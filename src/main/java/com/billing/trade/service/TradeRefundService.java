package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeRefundPaymentRepository;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 退款执行服务：退货只形成退款义务；实际退钱在这里写资金 OUT。 */
public final class TradeRefundService {

    private final TradeRefundRepository refunds;
    private final TradeRefundPaymentRepository payments;
    private final TradeMasterDataRepository master;
    private final TradeAuthorizationService authorization;
    private final TradeReadAccess reads;
    private final TradeAuditService audit;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;
    private final TradeDocumentNumberService numbers;
    private final TxManager transactions;

    public TradeRefundService(TradeRefundRepository refunds,
                              TradeRefundPaymentRepository payments,
                              TradeMasterDataRepository master,
                              TradeAuthorizationService authorization, TradeAuditService audit,
                              IdempotencyService idempotency,
                              TradeAccountingOperationEventService operationEvents,
                              TradeDocumentNumberService numbers, TxManager transactions, TradeReadAccess reads) {
        this.refunds = Objects.requireNonNull(refunds);
        this.payments = Objects.requireNonNull(payments);
        this.master = Objects.requireNonNull(master);
        this.authorization = Objects.requireNonNull(authorization);
        this.reads = Objects.requireNonNull(reads);
        this.audit = Objects.requireNonNull(audit);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
        this.numbers = Objects.requireNonNull(numbers);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public void refund(long refundId, long operatorId, long fundAccountId, TradeAmount amount,
                       String idempotencyKey) {
        refund(refundId, operatorId, fundAccountId, amount, null, idempotencyKey);
    }

    public void refund(long refundId, long operatorId, long fundAccountId, TradeAmount amount,
                       String reason, String idempotencyKey) {
        refund(refundId, operatorId, fundAccountId, amount, java.time.LocalDate.now(),
                reason, idempotencyKey);
    }

    public void refund(long refundId, long operatorId, long fundAccountId, TradeAmount amount,
                       java.time.LocalDate refundDate, String reason, String idempotencyKey) {
        Objects.requireNonNull(amount);
        if (!amount.isPositive()) {
            throw new BusinessException("退款金额必须大于 0。");
        }
        if (refundDate == null) {
            throw new BusinessException("退款日期不能为空。");
        }
        String normalizedReason = reason == null ? null : reason.strip();
        if (normalizedReason != null && normalizedReason.length() > 300) {
            throw new BusinessException("退款原因不能超过 300 个字符。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.refund.execute", idempotencyKey),
                "refund.execute",
                "refund=" + refundId + ";fund=" + fundAccountId + ";amount="
                        + amount.toMinor() + ";date=" + refundDate);
        idempotency.execute(request, () -> {
            TradeRefundRepository.Refund refund = refunds.find(refundId)
                    .orElseThrow(() -> new BusinessException("退款义务不存在。"));
            if (payments.findAllocationByObligation(refundId).isPresent()) {
                throw new BusinessException("该退款义务已参与合并退款，请使用合并退款单冲正。");
            }
            master.findFundAccountById(fundAccountId)
                    .filter(a -> "ACTIVE".equals(a.status()))
                    .orElseThrow(() -> new BusinessException("退款资金账户不存在或已停用。"));
            master.findPartyById(refund.partyId())
                    .filter(p -> "ACTIVE".equals(p.status()))
                    .orElseThrow(() -> new BusinessException("退款往来单位不存在或已停用。"));
            long remaining = refund.amountMinor() - refund.refundedMinor();
            if (amount.toMinor() > remaining) {
                throw new BusinessException("退款金额超过可退余额。");
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "refund.execute",
                    "trade.receivable_payable", "REFUND", Long.toString(refundId),
                    null, null, Map.of("amountMinor", amount.toMinor(),
                            "refundDate", refundDate.toString()));
            refunds.bindFundAccount(refundId, fundAccountId);
            long ledgerId = refunds.insertFundLedger(fundAccountId, amount.toMinor(), refundId,
                    eventId.value(), refund.refundDirection(), refundDate);
            refunds.applyRefund(refundId, amount.toMinor());
            operationEvents.record(eventId, "REFUND_LEDGER", ledgerId, "REFUND_EXECUTED",
                    refund.partyId(), fundAccountId, amount.toMinor(),
                    refund.refundDirection(), null,
                    Map.of("refundId", refundId, "refundType", refund.refundType(),
                            "refundDate", refundDate.toString()));
            audit.recordAuditForEvent(eventId, actor, "refund.execute",
                    "trade.receivable_payable", "REFUND", Long.toString(refundId),
                    null, null, "SUCCESS", null,
                    Map.of("fundAccountId", fundAccountId, "amountMinor", amount.toMinor(),
                            "refundDate", refundDate.toString(),
                            "reason", normalizedReason == null ? "" : normalizedReason));
            return "refund:" + refundId;
        });
    }

    public record AllocationLine(long refundObligationId, TradeAmount amount) {
    }

    /** 一笔实际退款分配给同一往来单位的多条退货退款义务。 */
    public long createMergedRefund(long operatorId, String refundType, long partyId,
                                   long fundAccountId, LocalDate refundDate, String reason,
                                   List<AllocationLine> allocations, String idempotencyKey) {
        if (!"CUSTOMER".equals(refundType) && !"SUPPLIER".equals(refundType)) {
            throw new BusinessException("退款类型只能是 CUSTOMER 或 SUPPLIER。");
        }
        if (refundDate == null) {
            throw new BusinessException("退款日期不能为空。");
        }
        if (allocations == null || allocations.isEmpty()) {
            throw new BusinessException("合并退款至少需要一条退款义务。");
        }
        String normalizedReason = reason == null ? null : reason.strip();
        if (normalizedReason != null && normalizedReason.length() > 300) {
            throw new BusinessException("退款原因不能超过 300 个字符。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        String canonical = "type=" + refundType + ";party=" + partyId + ";fund=" + fundAccountId
                + ";date=" + refundDate + ";allocations=" + allocations;
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.refund.payment.create", idempotencyKey),
                "refund.payment.create", canonical);
        var result = idempotency.execute(request, () -> transactions.inTransaction(() -> {
            master.findFundAccountById(fundAccountId)
                    .filter(a -> "ACTIVE".equals(a.status()))
                    .orElseThrow(() -> new BusinessException("退款资金账户不存在或已停用。"));
            master.findPartyById(partyId)
                    .filter(p -> "ACTIVE".equals(p.status()))
                    .orElseThrow(() -> new BusinessException("退款往来单位不存在或已停用。"));
            String expectedRole = "SUPPLIER".equals(refundType) ? "SUPPLIER" : "CUSTOMER";
            if (!master.partyRoles(partyId).contains(expectedRole)) {
                throw new BusinessException("往来单位不具备退款类型对应的角色。");
            }
            long total = 0;
            List<TradeRefundRepository.Refund> obligations = new ArrayList<>();
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (AllocationLine line : allocations) {
                if (line.amount() == null || !line.amount().isPositive()) {
                    throw new BusinessException("退款分配金额必须大于 0。");
                }
                if (!seen.add(line.refundObligationId())) {
                    throw new BusinessException("同一退款义务不能重复分配。");
                }
                TradeRefundRepository.Refund obligation = refunds.find(line.refundObligationId())
                        .orElseThrow(() -> new BusinessException("退款义务不存在。"));
                if (!refundType.equals(obligation.refundType())
                        || obligation.partyId() != partyId) {
                    throw new BusinessException("退款义务与退款类型/往来单位不一致。");
                }
                if (!"PENDING".equals(obligation.status())
                        && !"PARTIAL".equals(obligation.status())) {
                    throw new BusinessException("退款义务状态不允许继续退款。");
                }
                long remaining = obligation.amountMinor() - obligation.refundedMinor();
                if (line.amount().toMinor() > remaining) {
                    throw new BusinessException("退款分配金额超过义务剩余可退金额。");
                }
                total = Math.addExact(total, line.amount().toMinor());
                obligations.add(obligation);
            }
            long allocated = total;
            long unallocated = 0;
            String direction = "SUPPLIER".equals(refundType) ? "IN" : "OUT";
            String refundNo = numbers.next("REFUND_PAYMENT", "RF", refundDate);
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "refund.payment.post",
                    "trade.receivable_payable", "REFUND_PAYMENT", refundNo, null, null,
                    Map.of("refundNo", refundNo, "refundType", refundType,
                            "partyId", partyId, "amountMinor", allocated,
                            "allocationCount", allocations.size(),
                            "refundDate", refundDate.toString()));
            long paymentId = payments.insertPayment(refundNo, refundType, direction, partyId,
                    fundAccountId, refundDate, allocated, allocated, unallocated,
                    operatorId, eventId.value(), normalizedReason);
            long primaryObligation = 0;
            for (int i = 0; i < allocations.size(); i++) {
                AllocationLine line = allocations.get(i);
                TradeRefundRepository.Refund obligation = obligations.get(i);
                if (i == 0) primaryObligation = obligation.id();
                payments.insertAllocation(paymentId, obligation.id(), line.amount().toMinor());
                refunds.applyRefund(obligation.id(), line.amount().toMinor());
            }
            long ledgerId = payments.insertFundLedger(fundAccountId, allocated,
                    primaryObligation, paymentId, null, eventId.value(), direction, refundDate);
            operationEvents.record(eventId, "REFUND_PAYMENT", paymentId,
                    "REFUND_PAYMENT_POSTED", partyId, fundAccountId, allocated, direction,
                    null, Map.of("refundPaymentId", paymentId, "refundType", refundType,
                            "allocationCount", allocations.size(),
                            "refundDate", refundDate.toString()));
            audit.recordAuditForEvent(eventId, actor, "refund.payment.post",
                    "trade.receivable_payable", "REFUND_PAYMENT", Long.toString(paymentId),
                    null, null, "SUCCESS", null,
                    Map.of("refundNo", refundNo, "refundType", refundType,
                            "partyId", partyId, "fundAccountId", fundAccountId,
                            "totalAmountMinor", allocated, "ledgerId", ledgerId,
                            "allocationCount", allocations.size(),
                            "refundDate", refundDate.toString(),
                            "reason", normalizedReason == null ? "" : normalizedReason));
            return "refundPayment:" + paymentId;
        }));
        return Long.parseLong(result.resultReference().substring("refundPayment:".length()));
    }

    public List<TradeRefundPaymentRepository.RefundPayment> payments(long operatorId,
                                                                      Long partyId,
                                                                      String type,
                                                                      String status,
                                                                      LocalDate from,
                                                                      LocalDate to,
                                                                      int offset, int limit) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> payments.searchPayments(partyId, type, status, from, to, offset, limit));
    }

    public long countPayments(long operatorId, Long partyId, String type, String status,
                              LocalDate from, LocalDate to) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> payments.countPayments(partyId, type, status, from, to));
    }

    public TradeRefundPaymentRepository.RefundPayment findPayment(long operatorId,
                                                                  long paymentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> payments.findPayment(paymentId)
                .orElseThrow(() -> new BusinessException("退款单不存在。")));
    }

    public List<TradeRefundPaymentRepository.Allocation> allocations(long operatorId,
                                                                     long paymentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> payments.allocations(paymentId));
    }

    public List<TradeRefundRepository.Refund> openObligations(long operatorId, Long partyId,
                                                               String type) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> refunds.openObligations(partyId, type));
    }

    public List<TradeRefundRepository.Refund> refunds(long operatorId, Long partyId,
                                                       String type, String status,
                                                       java.time.LocalDate from,
                                                       java.time.LocalDate to,
                                                       int offset, int limit) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> refunds.searchRefunds(partyId, type, status, from, to, offset, limit));
    }

    public long countRefunds(long operatorId, Long partyId, String type, String status,
                             java.time.LocalDate from, java.time.LocalDate to) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> refunds.countRefunds(partyId, type, status, from, to));
    }

    public TradeRefundRepository.Refund find(long operatorId, long refundId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> refunds.find(refundId)
                .orElseThrow(() -> new BusinessException("退款义务不存在。")));
    }

    public TradeRefundRepository.Refund findByReturn(long operatorId, long returnDocumentId) {
        return refundForReturn(operatorId, returnDocumentId)
                .orElseThrow(() -> new BusinessException("该退货单没有退款义务。"));
    }

    public java.util.Optional<TradeRefundRepository.Refund> refundForReturn(long operatorId,
                                                                            long returnDocumentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                () -> refunds.findByReturnDocument(returnDocumentId));
    }

    public List<com.billing.trade.audit.TradeAuditEvent> history(long operatorId, long refundId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> {
            refunds.find(refundId).orElseThrow(() -> new BusinessException("退款义务不存在。"));
            return audit.history("REFUND", Long.toString(refundId));
        });
    }

    public boolean hasMergedAllocation(long operatorId, long refundId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                () -> payments.findAllocationByObligation(refundId).isPresent());
    }
}

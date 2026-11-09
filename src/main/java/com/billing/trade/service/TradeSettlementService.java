package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyResult;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 商贸收款/核销服务。
 *
 * <p>收款是独立业务事实，不是“再次确认销售收入”。核销只分配已有收款到已有应收，
 * 不直接改客户欠款字段；所有余额变化在同一事务内完成。
 */
public final class TradeSettlementService {

    private final TradeSettlementRepository settlements;
    private final TradeMasterDataRepository master;
    private final TradeAuthorizationService authorization;
    private final TradeReadAccess reads;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TxManager transactions;
    private final TradeAccountingOperationEventService operationEvents;

    public TradeSettlementService(TradeSettlementRepository settlements,
                                  TradeMasterDataRepository master,
                                  TradeAuthorizationService authorization,
                                  TradeAuditService audit,
                                  TradeDocumentNumberService numbers,
                                  IdempotencyService idempotency,
                                  TxManager transactions,
                                  TradeAccountingOperationEventService operationEvents, TradeReadAccess reads) {
        this.settlements = Objects.requireNonNull(settlements);
        this.master = Objects.requireNonNull(master);
        this.authorization = Objects.requireNonNull(authorization);
        this.reads = Objects.requireNonNull(reads);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public long recordReceipt(long operatorId, long partyId, long fundAccountId,
                              TradeAmount amount, LocalDate paymentDate, String idempotencyKey) {
        return recordReceipt(operatorId, partyId, fundAccountId, amount, paymentDate,
                null, idempotencyKey);
    }

    public long recordReceipt(long operatorId, long partyId, long fundAccountId,
                              TradeAmount amount, LocalDate paymentDate, String note,
                              String idempotencyKey) {
        Objects.requireNonNull(amount);
        if (!amount.isPositive()) {
            throw new com.billing.infra.BusinessException("收款金额必须大于 0。");
        }
        if (paymentDate == null) {
            throw new com.billing.infra.BusinessException("收款日期不能为空。");
        }
        String normalizedNote = note == null ? null : note.strip();
        if (normalizedNote != null && normalizedNote.length() > 500) {
            throw new com.billing.infra.BusinessException("收款备注不能超过 500 个字符。");
        }
        master.findPartyById(partyId)
                .filter(p -> "ACTIVE".equals(p.status()))
                .orElseThrow(() -> new com.billing.infra.BusinessException("客户不存在或已停用。"));
        if (!master.partyRoles(partyId).contains("CUSTOMER")) {
            throw new com.billing.infra.BusinessException("往来单位没有客户角色，不能登记收款。");
        }
        master.findFundAccountById(fundAccountId)
                .filter(a -> "ACTIVE".equals(a.status()))
                .orElseThrow(() -> new com.billing.infra.BusinessException("收款资金账户不存在或已停用。"));
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.CREATE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.payment.create", idempotencyKey),
                "payment.create",
                "party=" + partyId + ";fund=" + fundAccountId + ";amount=" + amount.toMinor()
                        + ";date=" + paymentDate + ";note="
                        + (normalizedNote == null ? "" : normalizedNote));
        IdempotencyResult result = idempotency.execute(request, () -> {
            String actor = "operator:" + operatorId;
            String paymentNo = numbers.next("PAYMENT", "RC", paymentDate);
            BusinessEventId eventId = audit.beginEvent(actor, "payment.create",
                    "trade.receivable_payable", "PAYMENT", paymentNo, null, null,
                    Map.of("partyId", partyId, "amountMinor", amount.toMinor()));
            long paymentId = settlements.insertPayment(paymentNo, partyId, fundAccountId,
                    amount.toMinor(), paymentDate, operatorId, eventId.value());
            settlements.insertFundLedger(fundAccountId, "IN", amount.toMinor(), paymentId,
                    eventId.value());
            operationEvents.record(eventId, "PAYMENT", paymentId, "FUND_RECEIPT",
                    partyId, fundAccountId, amount.toMinor(), "IN", null,
                    Map.of("paymentNo", paymentNo));
            audit.recordAuditForEvent(eventId, actor, "payment.create",
                    "trade.receivable_payable", "PAYMENT", Long.toString(paymentId),
                    null, null, "SUCCESS", null,
                    Map.of("paymentNo", paymentNo, "amountMinor", amount.toMinor(),
                            "note", normalizedNote == null ? "" : normalizedNote));
            return "payment:" + paymentId;
        });
        return Long.parseLong(result.resultReference().substring("payment:".length()));
    }

    public List<TradeSettlementRepository.Receivable> receivables(long operatorId, Long partyId,
                                                                   String status,
                                                                   java.time.LocalDate from,
                                                                   java.time.LocalDate to,
                                                                   int limit) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.listReceivables(partyId, status, from, to, limit));
    }

    public List<TradeSettlementRepository.Payment> payments(long operatorId, Long partyId,
                                                             java.time.LocalDate from,
                                                             java.time.LocalDate to,
                                                             int limit) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.listPayments(partyId, from, to, limit));
    }

    public TradeSettlementRepository.Receivable receivable(long operatorId, long receivableId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.findReceivable(receivableId)
                .orElseThrow(() -> new com.billing.infra.BusinessException("应收不存在。")));
    }

    public java.util.Optional<TradeSettlementRepository.Receivable> receivableByDocument(
            long operatorId, long documentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                () -> settlements.findReceivableByDocument(documentId));
    }

    public List<com.billing.trade.audit.TradeAuditEvent> paymentHistory(long operatorId, long paymentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> {
            settlements.findPayment(paymentId).orElseThrow(() -> new BusinessException("收款不存在。"));
            return audit.history("PAYMENT", Long.toString(paymentId));
        });
    }

    public List<TradeSettlementRepository.Receivable> searchReceivables(long operatorId,
                                                                         Long partyId,
                                                                         String orderNo,
                                                                         String status,
                                                                         java.time.LocalDate from,
                                                                         java.time.LocalDate to,
                                                                         Long minBalance,
                                                                         Long maxBalance,
                                                                         int offset, int limit) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.searchReceivables(partyId, orderNo, status, from, to,
                minBalance, maxBalance, offset, limit));
    }

    public long countReceivables(long operatorId, Long partyId, String orderNo,
                                 String status, java.time.LocalDate from,
                                 java.time.LocalDate to, Long minBalance,
                                 Long maxBalance) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.countReceivables(partyId, orderNo, status, from, to,
                minBalance, maxBalance));
    }

    public List<TradeSettlementRepository.Payment> searchPayments(long operatorId,
                                                                   Long partyId,
                                                                   Long fundAccountId,
                                                                   String status,
                                                                   java.time.LocalDate from,
                                                                   java.time.LocalDate to,
                                                                   int offset, int limit) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.searchPayments(partyId, fundAccountId, status, from, to,
                offset, limit));
    }

    public long countPayments(long operatorId, Long partyId, Long fundAccountId,
                              String status, java.time.LocalDate from,
                              java.time.LocalDate to) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.countPayments(partyId, fundAccountId, status, from, to));
    }

    public List<TradeSettlementRepository.Allocation> allocationsForReceivable(
            long operatorId, long receivableId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.allocationsForReceivable(receivableId));
    }

    /** 一笔收款核销一张应收；多次调用可核销多张，核销额受收款余额与应收余额双约束。 */
    public void allocate(long operatorId, long paymentId, long receivableId,
                         TradeAmount amount, String idempotencyKey) {
        Objects.requireNonNull(amount);
        if (!amount.isPositive()) {
            throw new com.billing.infra.BusinessException("核销金额必须大于 0。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.payment.allocate", idempotencyKey),
                "payment.allocate",
                "payment=" + paymentId + ";receivable=" + receivableId
                        + ";amount=" + amount.toMinor());
        idempotency.execute(request, () -> {
            TradeSettlementRepository.Payment payment = settlements.findPayment(paymentId)
                    .orElseThrow(() -> new com.billing.infra.BusinessException("收款单不存在。"));
            TradeSettlementRepository.Receivable receivable =
                    settlements.findReceivable(receivableId)
                            .orElseThrow(() -> new com.billing.infra.BusinessException("应收不存在。"));
            if (payment.partyId() != receivable.partyId()) {
                throw new com.billing.infra.BusinessException("收款与应收不属于同一往来单位。");
            }
            long paymentRemaining = payment.amountMinor() - payment.allocatedMinor();
            if (amount.toMinor() > paymentRemaining) {
                throw new com.billing.infra.BusinessException("核销金额超过收款未分配余额。");
            }
            if (amount.toMinor() > receivable.balanceMinor()) {
                throw new com.billing.infra.BusinessException("核销金额超过应收余额。");
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "payment.allocate",
                    "trade.receivable_payable", "RECEIVABLE", Long.toString(receivableId),
                    null, null, Map.of("paymentId", paymentId, "amountMinor", amount.toMinor()));
            long allocationId = settlements.allocate(paymentId, receivableId, amount.toMinor());
            settlements.applyAllocation(paymentId, amount.toMinor());
            settlements.applyReceipt(receivableId, amount.toMinor());
            operationEvents.record(eventId, "SETTLEMENT_ALLOCATION", allocationId,
                    "RECEIVABLE_ALLOCATION", payment.partyId(), null, amount.toMinor(),
                    "NEUTRAL", null,
                    Map.of("paymentId", paymentId, "receivableId", receivableId));
            audit.recordAuditForEvent(eventId, actor, "payment.allocate",
                    "trade.receivable_payable", "RECEIVABLE", Long.toString(receivableId),
                    null, null, "SUCCESS", null,
                    Map.of("paymentId", paymentId, "amountMinor", amount.toMinor()));
            return "payment:" + paymentId;
        });
    }

    public List<TradeSettlementRepository.Receivable> openReceivables(long operatorId, long partyId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.openReceivables(partyId));
    }

    public TradeSettlementRepository.Payment payment(long operatorId, long paymentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.findPayment(paymentId)
                .orElseThrow(() -> new com.billing.infra.BusinessException("收款单不存在。")));
    }

    public List<TradeSettlementRepository.Allocation> allocations(long operatorId, long paymentId) {
        return reads.read(operatorId, TradeModule.RECEIVABLE_PAYABLE, () -> settlements.allocations(paymentId));
    }
}

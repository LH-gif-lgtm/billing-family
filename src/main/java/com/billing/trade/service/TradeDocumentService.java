package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.security.SecuritySession;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyResult;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeInventoryOperationRepository;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.repository.TradeQualityRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.repository.TradeStocktakeRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 商贸单据服务：草稿、提交、审核、正式过账、撤销。
 *
 * <p>过账在一个事务内完成：状态校验 → 库存 → 应收 → 待成本/待制证 → 状态历史 → 事件/审计。
 * 幂等键重放不会重复产生库存或应收后果。
 */
public final class TradeDocumentService {

    private static final String DOMAIN = "trade.document";
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private final TradeDocumentRepository documents;
    private final TradeStockRepository stock;
    private final TradeStocktakeRepository stocktakes;
    private final TradeSettlementRepository settlements;
    private final TradePayableRepository payables;
    private final TradeRefundRepository refunds;
    private final TradeQualityRepository qualities;
    private final TradeInventoryOperationRepository inventoryOperations;
    private final TradeOrderRepository orders;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TradeAccountingEventService accountingEvents;
    private final TradeCostService costs;
    private final SecuritySession sessions;

    public TradeDocumentService(TradeDocumentRepository documents, TradeStockRepository stock,
                                TradeStocktakeRepository stocktakes,
                                TradeSettlementRepository settlements,
                                TradePayableRepository payables, TradeRefundRepository refunds,
                                TradeQualityRepository qualities,
                                TradeInventoryOperationRepository inventoryOperations,
                                TradeOrderRepository orders,
                                TradePeriodRepository periods,
                                TradeAuthorizationService authorization, TradeAuditService audit,
                                TradeDocumentNumberService numbers,
                                IdempotencyService idempotency,
                                TradeAccountingEventService accountingEvents,
                                TradeCostService costs,
                                SecuritySession sessions) {
        this.documents = Objects.requireNonNull(documents);
        this.stock = Objects.requireNonNull(stock);
        this.stocktakes = Objects.requireNonNull(stocktakes);
        this.settlements = Objects.requireNonNull(settlements);
        this.payables = Objects.requireNonNull(payables);
        this.refunds = Objects.requireNonNull(refunds);
        this.qualities = Objects.requireNonNull(qualities);
        this.inventoryOperations = Objects.requireNonNull(inventoryOperations);
        this.orders = Objects.requireNonNull(orders);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.accountingEvents = Objects.requireNonNull(accountingEvents);
        this.costs = Objects.requireNonNull(costs);
        this.sessions = sessions;
    }

    /** Inventory documents may only be created/moved by a live, bound operator session. */
    private void requireInventorySession(long operatorId, TradeDocumentType type) {
        if (!isInventoryType(type)) {
            return;
        }
        if (sessions == null) {
            throw new TradeAccessDeniedException("库存单据需要有效的当前登录会话。");
        }
        authorization.requireCurrentOperator(sessions, operatorId);
    }

    private static boolean isInventoryType(TradeDocumentType type) {
        return switch (type) {
            case TRANSFER, MATERIAL_ISSUE, DAMAGE, STOCKTAKE, OTHER_ISSUE, OTHER_RECEIPT -> true;
            default -> false;
        };
    }

    public long createDraft(long operatorId, TradeDocumentCommands.Create command,
                            String idempotencyKey) {
        Objects.requireNonNull(command);
        validateCommand(command);
        requireInventorySession(operatorId, command.documentType());
        authorization.require(operatorId, command.documentType().module(), TradeOperation.CREATE);

        List<PreparedLine> prepared = prepareLines(command.lines());
        TradeAmount total = TradeAmount.ZERO;
        Quantity totalQty = Quantity.ZERO;
        for (PreparedLine line : prepared) {
            total = total.add(line.amount());
            totalQty = totalQty.add(line.command().quantity());
        }
        String canonical = canonical(command, prepared);
        TradeAmount finalTotal = total;
        Quantity finalQty = totalQty;
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.document.create", idempotencyKey),
                "document.create", canonical);
        IdempotencyResult result = idempotency.execute(request, () -> {
            String actor = actor(operatorId);
            String documentNo = numbers.next(command.documentType(), command.documentDate());
            long id = documents.insertHeader(documentNo, command.documentType(),
                    command.documentSubtype(), TradeDocumentStatus.DRAFT, command.documentDate(),
                    command.partyId(), command.warehouseId(), "CNY", finalTotal.toMinor(),
                    finalQty.toScaled(), operatorId, command.sourceDocumentId(), null,
                    command.remark());
            int lineNo = 1;
            for (PreparedLine line : prepared) {
                documents.insertLine(id, lineNo++, line.command().skuId(),
                        line.command().unitId(), line.command().conversionNumerator(),
                        line.command().conversionDenominator(),
                        line.command().quantity().toScaled(),
                        line.command().unitPrice().toScaled(), line.amount().toMinor(),
                        line.command().taxRateBp(), line.command().description(),
                        line.command().sourceLineId());
            }
            audit.recordSuccess(actor, "document.create", DOMAIN,
                    command.documentType().name(), Long.toString(id), null, null,
                    Map.of("documentNo", documentNo,
                            "type", command.documentType().name(),
                            "subtype", command.documentSubtype().name(),
                            "amountMinor", finalTotal.toMinor()));
            return "document:" + id;
        });
        return documentId(result.resultReference());
    }

    public void submit(long documentId, long operatorId, String idempotencyKey) {
        requireInventorySession(operatorId, require(documentId).documentType());
        transition(documentId, operatorId, TradeOperation.EDIT, "document.submit",
                "trade.document." + documentId, idempotencyKey, doc -> {
                    if (doc.status() != TradeDocumentStatus.DRAFT) {
                        throw new BusinessException("只有草稿可以提交。");
                    }
                    String actor = actor(operatorId);
                    BusinessEventId eventId = audit.beginEvent(actor, "document.submit", DOMAIN,
                            doc.documentType().name(), Long.toString(documentId), null, null,
                            Map.of("documentNo", doc.documentNo()));
                    documents.markSubmitted(documentId, doc.version(), operatorId, eventId.value());
                    audit.recordAuditForEvent(eventId, actor, "document.submit", DOMAIN,
                            doc.documentType().name(), Long.toString(documentId), null, null,
                            "SUCCESS", null, Map.of("documentNo", doc.documentNo()));
                    return "document:" + documentId;
                });
    }

    public void approve(long documentId, long operatorId, String idempotencyKey) {
        approve(documentId, operatorId, idempotencyKey, false);
    }

    /**
     * Internal child documents (transfer/issue receipts created by an already-authorized
     * inventory operation) are approved by the executing operator. Never exposed to the UI.
     */
    void approveInternal(long documentId, long operatorId, String idempotencyKey) {
        approve(documentId, operatorId, idempotencyKey, true);
    }

    private void approve(long documentId, long operatorId, String idempotencyKey, boolean internal) {
        requireInventorySession(operatorId, require(documentId).documentType());
        transition(documentId, operatorId, TradeOperation.AUDIT, "document.approve",
                "trade.document." + documentId, idempotencyKey, doc -> {
                    if (doc.status() != TradeDocumentStatus.SUBMITTED) {
                        throw new BusinessException("只有已提交单据可以审核。");
                    }
                    if (!internal && requiresIndependentApproval(doc.documentType())) {
                        Long submitted = documents.submittedOperator(doc.id());
                        if (operatorId == doc.operatorId()
                                || (submitted != null && operatorId == submitted)) {
                            throw new BusinessException("库存单据审核人不能与制单人/提交人相同。");
                        }
                    }
                    String actor = actor(operatorId);
                    BusinessEventId eventId = audit.beginEvent(actor, "document.approve", DOMAIN,
                            doc.documentType().name(), Long.toString(documentId), null, null,
                            Map.of("documentNo", doc.documentNo()));
                    documents.markApproved(documentId, doc.version(), operatorId, eventId.value());
                    audit.recordAuditForEvent(eventId, actor, "document.approve", DOMAIN,
                            doc.documentType().name(), Long.toString(documentId), null, null,
                            "SUCCESS", null, Map.of("documentNo", doc.documentNo()));
                    return "document:" + documentId;
                });
    }

    private static boolean requiresIndependentApproval(TradeDocumentType type) {
        return switch (type) {
            case TRANSFER, MATERIAL_ISSUE, DAMAGE, STOCKTAKE, OTHER_ISSUE, OTHER_RECEIPT -> true;
            default -> false;
        };
    }

    public void post(long documentId, long operatorId, String idempotencyKey) {
        TradeDocument preflight = require(documentId);
        requireInventorySession(operatorId, preflight.documentType());
        authorization.require(operatorId, preflight.documentType().module(),
                TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.document.post", idempotencyKey), "document.post",
                "document=" + documentId);
        idempotency.execute(request, () -> {
            TradeDocument doc = require(documentId);
            authorization.require(operatorId, doc.documentType().module(), TradeOperation.EXECUTE);
            if (doc.status() != TradeDocumentStatus.APPROVED) {
                throw new BusinessException("只有审核通过的单据可以过账。");
            }
            if (!periods.isOpen(doc.documentDate())) {
                throw new BusinessException("单据日期所在业务期间未开放，禁止过账。");
            }
            if (!supportsPosting(doc.documentType())) {
                throw new BusinessException("该单据类型的过账规则尚未实现：" + doc.documentType());
            }
            if (doc.lines().isEmpty()) {
                throw new BusinessException("单据没有明细，禁止过账。");
            }
            if (requiresWarehouse(doc.documentType()) && doc.warehouseId() == null) {
                throw new BusinessException("单据缺少仓库，禁止过账。");
            }
            String actor = actor(operatorId);
            BusinessEventId eventId = audit.beginEvent(actor, "document.post", DOMAIN,
                    doc.documentType().name(), Long.toString(documentId), null, null,
                    Map.of("documentNo", doc.documentNo(),
                            "amountMinor", doc.totalAmountMinor()));
            audit.attachContract(eventId, doc.id(), null,
                    com.billing.infra.Json.toAuditJson(Map.of(
                            "payloadVersion", 1,
                            "eventType", "document.post",
                            "documentNo", doc.documentNo(),
                            "amountMinor", doc.totalAmountMinor())));
            validateReturn(doc);
            switch (doc.documentType()) {
                case PURCHASE -> {
                    if (doc.documentSubtype() == TradeDocumentSubtype.PURCHASE_RETURN) {
                        postStock(doc, "OUT", eventId);
                        TradeDocument source = requireSource(doc);
                        var payable = payables.findPayableByDocument(source.id());
                        if (payable.isPresent()) {
                            TradePayableRepository.Payable p = payable.get();
                            long returnAmount = doc.totalAmountMinor();
                            if (returnAmount > p.originalAmountMinor()) {
                                throw new BusinessException("采购退货金额超过原应付金额。");
                            }
                            long newOriginal = p.originalAmountMinor() - returnAmount;
                            long newReturned = p.returnedMinor() + returnAmount;
                            long newPaid = Math.min(p.paidMinor(), newOriginal);
                            long overpaid = p.paidMinor() - newPaid;
                            payables.applyReturn(p.id(), p.originalAmountMinor(), p.paidMinor(),
                                    p.returnedMinor(), newOriginal, newPaid, newReturned);
                            if (overpaid > 0) {
                                refunds.insertSupplierObligation(doc.id(),
                                        requireParty(doc), overpaid, operatorId, eventId.value());
                            }
                        }
                    } else {
                        postStock(doc, "IN", eventId);
                        if (doc.partyId() != null) {
                            payables.insertPayable(doc.id(), doc.partyId(), doc.totalAmountMinor(),
                                    doc.documentDate().plusDays(30));
                        }
                    }
                }
                case SALE -> {
                    if (doc.documentSubtype() == TradeDocumentSubtype.SALE_RETURN) {
                        postStock(doc, "IN", eventId);
                        applySaleReturn(doc, operatorId, eventId);
                        TradeDocument source = requireSource(doc);
                        qualities.createForReturn(doc.id(), source.id(), doc.warehouseId(),
                                source.warehouseId(), documents.qualityDisposition(doc.id()),
                                operatorId, eventId.value());
                    } else {
                        postStock(doc, "OUT", eventId);
                        settlements.insertReceivable(doc.id(), requireParty(doc),
                                doc.totalAmountMinor(), doc.documentDate().plusDays(30));
                    }
                }
                case TRANSFER -> postTransfer(doc, eventId);
                case OTHER_RECEIPT -> postStock(doc, "IN", eventId);
                case OTHER_ISSUE -> postStock(doc, "OUT", eventId);
                case MATERIAL_ISSUE -> postStock(doc, "OUT", eventId);
                case DAMAGE -> postScrap(doc, eventId);
                case STOCKTAKE -> postStocktake(doc, eventId);
                default -> throw new BusinessException("不支持的过账类型。");
            }
            fulfillOrderIfLinked(doc);
            stock.insertJournalPending(doc.id(), eventId.value(), "自动制证待 P3 会计科目实现");
            documents.markPosted(doc.id(), doc.version(), operatorId, eventId.value(),
                    doc.documentDate());
            documents.insertHistory(doc.id(), TradeDocumentStatus.APPROVED,
                    TradeDocumentStatus.POSTED, "POST", operatorId, null, eventId.value());
            accountingEvents.recordPosted(doc, eventId);
            audit.recordAuditForEvent(eventId, actor, "document.post", DOMAIN,
                    doc.documentType().name(), Long.toString(doc.id()), null, null,
                    "SUCCESS", null, Map.of("documentNo", doc.documentNo(),
                            "amountMinor", doc.totalAmountMinor()));
            return "document:" + doc.id();
        });
    }

    public void voidPosted(long documentId, long operatorId, String reason, String idempotencyKey) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("撤销必须填写原因。");
        }
        TradeDocument preflight = require(documentId);
        requireInventorySession(operatorId, preflight.documentType());
        authorization.require(operatorId, preflight.documentType().module(), TradeOperation.VOID);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.document.void", idempotencyKey), "document.void",
                "document=" + documentId + ";reason=" + reason);
        idempotency.execute(request, () -> {
            TradeDocument doc = require(documentId);
            authorization.require(operatorId, doc.documentType().module(), TradeOperation.VOID);
            if (doc.status() != TradeDocumentStatus.POSTED) {
                throw new BusinessException("只有已过账单据可以撤销。");
            }
            if (!periods.isOpen(doc.documentDate())) {
                throw new BusinessException("单据日期所在业务期间已关闭，禁止撤销。");
            }
            if (doc.documentType() == TradeDocumentType.SALE
                    && doc.documentSubtype() == TradeDocumentSubtype.SALE_RETURN
                    && refunds.findByReturnDocument(doc.id())
                            .filter(refund -> refund.refundedMinor() > 0).isPresent()) {
                throw new BusinessException("客户退款已执行，需先冲正退款才能撤销退货。");
            }
            if (doc.documentType() == TradeDocumentType.SALE
                    && doc.documentSubtype() == TradeDocumentSubtype.SALE_RETURN) {
                qualities.assertReturnReversible(doc.id());
            }
            if (doc.documentType() == TradeDocumentType.TRANSFER
                    && qualities.isQualityTransfer(doc.id())) {
                throw new BusinessException("质检转仓不能直接撤销；请通过质量处置流程处理。");
            }
            String actor = actor(operatorId);
            BusinessEventId eventId = audit.beginEvent(actor, "document.void", DOMAIN,
                    doc.documentType().name(), Long.toString(documentId), null, null,
                    Map.of("documentNo", doc.documentNo(), "reason", reason));
            costs.reverseDocument(doc, eventId);
            switch (doc.documentType()) {
                case PURCHASE -> {
                    if (doc.documentSubtype() == TradeDocumentSubtype.PURCHASE_RETURN) {
                        TradeDocument source = requireSource(doc);
                        var refund = refunds.findByReturnDocument(doc.id());
                        long paidRestore = 0;
                        if (refund.isPresent()) {
                            if (refund.get().refundedMinor() > 0) {
                                throw new BusinessException("供应商退款已执行，需先冲正退款才能撤销退货。");
                            }
                            paidRestore = refund.get().amountMinor();
                        }
                        reverseStock(doc, "IN", eventId);
                        if (refund.isPresent()) {
                            refunds.cancelPendingForReturn(doc.id());
                        }
                        if (payables.findPayableByDocument(source.id()).isPresent()) {
                            payables.restorePayableForReturn(source.id(), doc.totalAmountMinor(),
                                    paidRestore);
                        }
                    } else {
                        reverseStock(doc, "OUT", eventId);
                        if (payables.findPayableByDocument(doc.id()).isPresent()) {
                            payables.voidPayable(doc.id());
                        }
                    }
                }
                case SALE -> {
                    if (doc.documentSubtype() == TradeDocumentSubtype.SALE_RETURN) {
                        TradeDocument source = requireSource(doc);
                        TradeSettlementRepository.Receivable ar = settlements
                                .findReceivableByDocument(source.id())
                                .orElseThrow(() -> new BusinessException(
                                        "销售退货来源没有应收记录，拒绝撤销。"));
                        var refund = refunds.findByReturnDocument(doc.id());
                        long receivedRestore = 0;
                        if (refund.isPresent()) {
                            if (refund.get().refundedMinor() > 0) {
                                throw new BusinessException(
                                        "客户退款已执行，需先冲正退款才能撤销退货。");
                            }
                            receivedRestore = refund.get().amountMinor();
                        }
                        reverseStock(doc, "OUT", eventId);
                        if (refund.isPresent()) {
                            refunds.cancelPendingForReturn(doc.id());
                        }
                        settlements.restoreReceivableForReturn(ar.id(),
                                doc.totalAmountMinor(), receivedRestore);
                        qualities.cancelForReturn(doc.id(), operatorId, reason, eventId.value());
                    } else {
                        if (settlements.findReceivableByDocument(doc.id()).isEmpty()) {
                            throw new BusinessException("销售单据缺少应收记录，拒绝撤销。");
                        }
                        settlements.voidReceivable(doc.id());
                        reverseStock(doc, "IN", eventId);
                    }
                }
                case TRANSFER -> reverseTransfer(doc, eventId);
                case OTHER_RECEIPT -> reverseStock(doc, "OUT", eventId);
                case OTHER_ISSUE, MATERIAL_ISSUE -> reverseStock(doc, "IN", eventId);
                case DAMAGE -> {
                    reverseStock(doc, "IN", eventId);
                    inventoryOperations.voidQualityScrap(doc.id());
                }
                case STOCKTAKE -> throw new BusinessException("盘点调整需使用反向盘点，当前未实现。");
                default -> throw new BusinessException("该类型撤销尚未实现。");
            }
            stock.markPendingFailed(doc.id(), "单据已撤销：" + reason);
            accountingEvents.recordReversal(doc, eventId, reason);
            documents.markVoided(doc.id(), doc.version(), operatorId, reason, eventId.value());
            documents.insertHistory(doc.id(), TradeDocumentStatus.POSTED,
                    TradeDocumentStatus.VOIDED, "VOID", operatorId, reason, eventId.value());
            audit.recordAuditForEvent(eventId, actor, "document.void", DOMAIN,
                    doc.documentType().name(), Long.toString(doc.id()), null, null,
                    "SUCCESS", reason, Map.of("documentNo", doc.documentNo()));
            return "document:" + doc.id();
        });
    }

    public TradeDocument get(long operatorId, long documentId) {
        TradeDocument doc = require(documentId);
        requireInventorySession(operatorId, doc.documentType());
        authorization.require(operatorId, doc.documentType().module(), TradeOperation.BROWSE);
        return doc;
    }

    private void transition(long documentId, long operatorId, TradeOperation operation,
                            String action, String scope, String idempotencyKey,
                            Transition transition) {
        TradeDocument doc = require(documentId);
        authorization.require(operatorId, doc.documentType().module(), operation);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of(scope, idempotencyKey), action,
                "document=" + documentId);
        idempotency.execute(request, () -> transition.apply(require(documentId)));
    }

    private void applySaleReturn(TradeDocument returnDoc, long operatorId,
                                 BusinessEventId eventId) {
        TradeDocument source = requireSource(returnDoc);
        TradeSettlementRepository.Receivable ar = settlements
                .findReceivableByDocument(source.id())
                .orElseThrow(() -> new BusinessException("销售退货来源没有应收记录。"));
        long returnAmount = returnDoc.totalAmountMinor();
        if (returnAmount > ar.originalAmountMinor()) {
            throw new BusinessException("退货金额超过原应收金额。");
        }
        long newOriginal = ar.originalAmountMinor() - returnAmount;
        long newReturned = ar.returnedMinor() + returnAmount;
        long newReceived = Math.min(ar.receivedMinor(), newOriginal);
        long overpaid = ar.receivedMinor() - newReceived;
        settlements.applyReturn(ar.id(), ar.originalAmountMinor(), ar.receivedMinor(),
                ar.returnedMinor(), newOriginal, newReceived, newReturned);
        if (overpaid > 0) {
            refunds.insertObligation(returnDoc.id(), requireParty(returnDoc), overpaid,
                    operatorId, eventId.value());
        }
    }

    private void reverseTransfer(TradeDocument doc, BusinessEventId eventId) {
        Long target = documents.targetWarehouseId(doc.id());
        if (target == null) {
            throw new BusinessException("调拨单缺少目标仓库，无法撤销。");
        }
        for (TradeDocumentLine line : doc.lines()) {
            if (stock.balance(line.skuId(), target) < line.quantityScaled()) {
                throw new BusinessException("目标仓库库存不足，无法撤销调拨。");
            }
            stock.applyDelta(line.skuId(), target, -line.quantityScaled());
            stock.insertLedger(doc.id(), line.id(), line.skuId(), target, "OUT",
                    line.quantityScaled(), eventId.value());
            stock.applyDelta(line.skuId(), doc.warehouseId(), line.quantityScaled());
            stock.insertLedger(doc.id(), line.id(), line.skuId(), doc.warehouseId(), "IN",
                    line.quantityScaled(), eventId.value());
        }
    }

    /** Shared posting guard: even direct generic document posting cannot bypass cumulative limits. */
    void validateScrapQuality(TradeDocument doc) {
        Long qualityId = documents.sourceQualityId(doc.id());
        if (qualityId == null) {
            if (doc.sourceDocumentId() != null) {
                throw new BusinessException("旧报损草稿缺少明确质量来源，请重新创建关联报损。");
            }
            return;
        }
        var quality = qualities.find(qualityId).orElseThrow(() -> new BusinessException("质量记录不存在。"));
        if (!"DAMAGED".equals(quality.status()) && !"UNSALEABLE".equals(quality.status())) {
            throw new BusinessException("仅破损或不可售质量记录可进行质量报损。");
        }
        if (doc.warehouseId() == null || doc.warehouseId() != quality.currentWarehouseId()
                || !Objects.equals(doc.sourceDocumentId(), quality.returnDocumentId())) {
            throw new BusinessException("质量报损的仓库或退货来源不一致。");
        }
        if (require(quality.returnDocumentId()).status() != TradeDocumentStatus.POSTED) {
            throw new BusinessException("质量报损来源退货未生效或已冲正。");
        }
        long requested = 0;
        for (var line : doc.lines()) {
            if (line.skuId() != quality.skuId() || line.quantityScaled() <= 0) {
                throw new BusinessException("质量报损只能包含该质量记录的商品和正数数量。");
            }
            requested = Math.addExact(requested, line.quantityScaled());
        }
        long consumed = inventoryOperations.activeScrappedQuantity(qualityId)
                + inventoryOperations.pendingScrappedQuantity(qualityId, doc.id());
        if (requested <= 0 || consumed > quality.quantityScaled()
                || requested > quality.quantityScaled() - consumed) {
            throw new BusinessException("累计报损数量超过质量记录剩余可报损数量。");
        }
    }

    private void postScrap(TradeDocument doc, BusinessEventId eventId) {
        validateScrapQuality(doc);
        Long qualityId = documents.sourceQualityId(doc.id());
        postStock(doc, "OUT", eventId);
        for (var line : doc.lines()) {
            var entry = costs.entriesForDocument(doc.id()).stream()
                    .filter(e -> e.documentLineId() == line.id() && "OUT".equals(e.direction())
                            && "READY".equals(e.status())).findFirst()
                    .orElseThrow(() -> new BusinessException("报损缺少有效成本依据，操作已回滚。"));
            inventoryOperations.ensureProgress(line.id());
            inventoryOperations.addScrapped(line.id(), line.quantityScaled());
            inventoryOperations.insertMove(doc.id(), line.id(), "SCRAP", line.quantityScaled(),
                    entry.amountMinor(), doc.id(), line.id(), qualityId, eventId.value());
        }
        if (qualityId != null) {
            inventoryOperations.insertQualityScrap(qualityId, doc.id(), doc.totalQuantityScaled());
        }
    }

    private void postStocktake(TradeDocument doc, BusinessEventId eventId) {
        var snapshots = inventoryOperations.snapshots(doc.id());
        if (snapshots.isEmpty()) {
            throw new BusinessException("盘点单缺少可验证的完整快照，请重新盘点。");
        }
        for (var snapshot : snapshots) {
            if (snapshot.ledgerWatermark() == null) {
                throw new BusinessException("旧盘点快照没有库存流水水位，请重新盘点。");
            }
            long current = stock.balance(snapshot.skuId(), snapshot.warehouseId());
            if (current != snapshot.bookQuantityScaled()
                    || stock.ledgerWatermark(snapshot.skuId(), snapshot.warehouseId()) != snapshot.ledgerWatermark()) {
                throw new BusinessException("盘点快照已过期：库存已发生变化，请复盘。");
            }
        }
        var counts = stocktakes.lines(doc.id());
        if (counts.isEmpty()) {
            throw new BusinessException("盘点单缺少账面快照。");
        }
        for (var count : counts) {
            long current = stock.balance(count.skuId(), count.warehouseId());
            if (current != count.bookQuantityScaled()) {
                throw new BusinessException("盘点快照已过期：库存已发生变化。");
            }
            long difference = count.differenceScaled();
            if (difference == 0) {
                continue;
            }
            String direction = difference > 0 ? "IN" : "OUT";
            long quantity = Math.abs(difference);
            stock.applyDelta(count.skuId(), count.warehouseId(), difference);
            stock.insertLedger(doc.id(), count.documentLineId(), count.skuId(),
                    count.warehouseId(), direction, quantity, eventId.value());
            stock.insertCostPending(doc.id(), count.documentLineId(), count.skuId(), quantity,
                    "盘点差异成本处理中");
            TradeDocumentLine line = requireLine(doc, count.documentLineId());
            if (difference > 0) {
                costs.recordInbound(doc, line, count.warehouseId(), eventId);
            } else {
                costs.recordOutbound(doc, line, count.warehouseId(), eventId);
            }
            stock.markCostPendingReady(doc.id(), count.documentLineId());
            accountingEvents.markCostReady(doc.id(), count.documentLineId());
        }
    }

    private void postTransfer(TradeDocument doc, BusinessEventId eventId) {
        Long target = documents.targetWarehouseId(doc.id());
        if (target == null) {
            throw new BusinessException("调拨单缺少目标仓库。");
        }
        if (target == doc.warehouseId()) {
            throw new BusinessException("调拨来源仓库与目标仓库不能相同。");
        }
        for (TradeDocumentLine line : doc.lines()) {
            if (stock.balance(line.skuId(), doc.warehouseId()) < line.quantityScaled()) {
                throw new BusinessException("来源仓库库存不足，禁止调拨。");
            }
            stock.applyDelta(line.skuId(), doc.warehouseId(), -line.quantityScaled());
            stock.insertLedger(doc.id(), line.id(), line.skuId(), doc.warehouseId(), "OUT",
                    line.quantityScaled(), eventId.value());
            stock.applyDelta(line.skuId(), target, line.quantityScaled());
            stock.insertLedger(doc.id(), line.id(), line.skuId(), target, "IN",
                    line.quantityScaled(), eventId.value());
            stock.insertCostPending(doc.id(), line.id(), line.skuId(), line.quantityScaled(),
                    "调拨成本处理中");
            costs.recordTransfer(doc, line, doc.warehouseId(), target, eventId);
            stock.markCostPendingReady(doc.id(), line.id());
            accountingEvents.markCostReady(doc.id(), line.id());
        }
    }

    private void fulfillOrderIfLinked(TradeDocument doc) {
        Long orderId = documents.orderId(doc.id());
        if (orderId == null) {
            return;
        }
        for (TradeDocumentLine line : doc.lines()) {
            Long orderLineId = documents.orderLineId(line.id());
            if (orderLineId == null) {
                throw new BusinessException("订单履约单据行缺少订单行关联。");
            }
            TradeOrderRepository.OrderLine orderLine = orders.findLine(orderLineId)
                    .orElseThrow(() -> new BusinessException("订单行不存在。"));
            if (orderLine.orderId() != orderId) {
                throw new BusinessException("订单行不属于该订单。");
            }
            orders.fulfill(orderLineId, doc.id(), line.id(), line.quantityScaled());
        }
    }

    private void postStock(TradeDocument doc, String direction, BusinessEventId eventId) {        for (TradeDocumentLine line : doc.lines()) {
            long signed = "IN".equals(direction) ? line.quantityScaled() : -line.quantityScaled();
            if (signed < 0 && stock.balance(line.skuId(), doc.warehouseId()) < line.quantityScaled()) {
                throw new BusinessException("库存不足，禁止过账：" + line.skuId());
            }
            stock.applyDelta(line.skuId(), doc.warehouseId(), signed);
            stock.insertLedger(doc.id(), line.id(), line.skuId(), doc.warehouseId(), direction,
                    line.quantityScaled(), eventId.value());
            stock.insertCostPending(doc.id(), line.id(), line.skuId(), line.quantityScaled(),
                    "成本引擎处理中");
            if ("IN".equals(direction)) {
                costs.recordInbound(doc, line, doc.warehouseId(), eventId);
            } else {
                costs.recordOutbound(doc, line, doc.warehouseId(), eventId);
            }
            stock.markCostPendingReady(doc.id(), line.id());
            accountingEvents.markCostReady(doc.id(), line.id());
        }
    }

    private void reverseStock(TradeDocument doc, String direction, BusinessEventId eventId) {
        for (TradeDocumentLine line : doc.lines()) {
            long signed = "IN".equals(direction) ? line.quantityScaled() : -line.quantityScaled();
            if (signed < 0 && stock.balance(line.skuId(), doc.warehouseId()) < line.quantityScaled()) {
                throw new BusinessException("库存不足，无法撤销：" + line.skuId());
            }
            stock.applyDelta(line.skuId(), doc.warehouseId(), signed);
            stock.insertLedger(doc.id(), line.id(), line.skuId(), doc.warehouseId(), direction,
                    line.quantityScaled(), eventId.value());
        }
    }

    private TradeDocumentLine requireLine(TradeDocument doc, long lineId) {
        return doc.lines().stream().filter(line -> line.id() == lineId).findFirst()
                .orElseThrow(() -> new BusinessException("单据行不存在：" + lineId));
    }

    private void validateReturn(TradeDocument doc) {
        boolean purchaseReturn = doc.documentSubtype() == TradeDocumentSubtype.PURCHASE_RETURN;
        boolean saleReturn = doc.documentSubtype() == TradeDocumentSubtype.SALE_RETURN;
        if (!purchaseReturn && !saleReturn) {
            return;
        }
        TradeDocument source = requireSource(doc);
        if (source.status() != TradeDocumentStatus.POSTED) {
            throw new BusinessException("退货来源单据必须已过账。");
        }
        TradeDocumentType expected = purchaseReturn
                ? TradeDocumentType.PURCHASE : TradeDocumentType.SALE;
        if (source.documentType() != expected) {
            throw new BusinessException("退货来源单据类型不匹配。");
        }
        documents.insertLink(doc.id(), source.id(), "RETURN_OF");
        for (TradeDocumentLine line : doc.lines()) {
            if (line.sourceLineId() == null) {
                throw new BusinessException("退货行必须指定来源行。");
            }
            TradeDocumentLine sourceLine = documents.line(line.sourceLineId())
                    .orElseThrow(() -> new BusinessException("退货来源行不存在。"));
            if (sourceLine.documentId() != source.id()) {
                throw new BusinessException("退货来源行不属于来源单据。");
            }
            long already = documents.postedReturnedQuantity(sourceLine.id());
            if (already + line.quantityScaled() > sourceLine.quantityScaled()) {
                throw new BusinessException("退货数量超过来源行可退数量。");
            }
        }
    }

    private TradeDocument requireSource(TradeDocument doc) {
        if (doc.sourceDocumentId() == null) {
            throw new BusinessException("退货单据必须关联来源单据。");
        }
        return documents.find(doc.sourceDocumentId())
                .orElseThrow(() -> new BusinessException("来源单据不存在。"));
    }

    private long requireParty(TradeDocument doc) {
        if (doc.partyId() == null) {
            throw new BusinessException("单据缺少往来单位，禁止形成应收。");
        }
        return doc.partyId();
    }

    private TradeDocument require(long documentId) {
        return documents.find(documentId)
                .orElseThrow(() -> new BusinessException("单据不存在：" + documentId));
    }

    private void validateCommand(TradeDocumentCommands.Create command) {
        if (command.documentType() == null || command.documentSubtype() == null) {
            throw new BusinessException("单据类型和子类型不能为空。");
        }
        if (!command.documentType().businessDocument()) {
            throw new BusinessException("期初伪类型不能创建普通单据。");
        }
        if (command.documentSubtype().documentType() != command.documentType()) {
            throw new BusinessException("单据子类型与主类型不匹配。");
        }
        if (command.documentDate() == null) {
            throw new BusinessException("单据日期不能为空。");
        }
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new BusinessException("单据至少需要一行明细。");
        }
    }

    private List<PreparedLine> prepareLines(List<TradeDocumentCommands.Line> lines) {
        List<PreparedLine> result = new ArrayList<>();
        for (TradeDocumentCommands.Line line : lines) {
            if (line == null || line.quantity() == null || line.unitPrice() == null) {
                throw new BusinessException("单据行数量/单价不能为空。");
            }
            if (!line.quantity().isPositive()) {
                throw new BusinessException("单据行数量必须大于 0。");
            }
            if (line.conversionNumerator() <= 0 || line.conversionDenominator() <= 0) {
                throw new BusinessException("单位换算分子/分母必须大于 0。");
            }
            if (line.taxRateBp() < 0 || line.taxRateBp() > 10000) {
                throw new BusinessException("税率基点必须在 0–10000。");
            }
            TradeAmount amount = line.unitPrice().multiply(line.quantity(), ROUNDING);
            result.add(new PreparedLine(line, amount));
        }
        return result;
    }

    private String canonical(TradeDocumentCommands.Create command, List<PreparedLine> lines) {
        StringBuilder builder = new StringBuilder();
        builder.append("type=").append(command.documentType())
                .append(";subtype=").append(command.documentSubtype())
                .append(";date=").append(command.documentDate())
                .append(";party=").append(command.partyId())
                .append(";warehouse=").append(command.warehouseId())
                .append(";source=").append(command.sourceDocumentId());
        for (PreparedLine line : lines) {
            builder.append(";line=").append(line.command().skuId())
                    .append(',').append(line.command().unitId())
                    .append(',').append(line.command().quantity().toScaled())
                    .append(',').append(line.command().unitPrice().toScaled())
                    .append(',').append(line.command().taxRateBp())
                    .append(',').append(line.amount().toMinor())
                    .append(',').append(line.command().sourceLineId());
        }
        return builder.toString();
    }

    private static boolean requiresWarehouse(TradeDocumentType type) {
        return switch (type) {
            case PURCHASE, SALE, OTHER_RECEIPT, OTHER_ISSUE, MATERIAL_ISSUE,
                    TRANSFER, DAMAGE, STOCKTAKE, PRICE_ADJUSTMENT -> true;
            default -> false;
        };
    }

    private static boolean supportsPosting(TradeDocumentType type) {
        return switch (type) {
            case PURCHASE, SALE, TRANSFER, OTHER_RECEIPT, OTHER_ISSUE, MATERIAL_ISSUE,
                    DAMAGE, STOCKTAKE -> true;
            default -> false;
        };
    }

    private static long documentId(String resultReference) {
        return Long.parseLong(resultReference.substring("document:".length()));
    }

    private static String actor(long operatorId) {
        return "operator:" + operatorId;
    }

    private record PreparedLine(TradeDocumentCommands.Line command, TradeAmount amount) {
    }

    @FunctionalInterface
    private interface Transition {
        String apply(TradeDocument document);
    }
}

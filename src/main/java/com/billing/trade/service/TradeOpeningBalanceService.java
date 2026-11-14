package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeFundTransferRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 空白商贸账套期初建账：一张或多张 `OPENING_BALANCE` 单据 + 期初库存/往来/资金。
 *
 * <p>写入内容：
 * <ul>
 *   <li>库存：单据行 + 库存流水 + 成本池/成本层/成本分录（金额为期初价值）；</li>
 *   <li>应收/应付：每家往来一张期初单据 + 应收/应付子账；</li>
 *   <li>资金：从“期初权益”资金账户转入各资金账户，形成期初资金净额；</li>
 *   <li>总账：每张期初单据/资金转入同步生成一张已过账平衡凭证——
 *       库存 Dr 1201 / Cr 3001；应收 Dr 1101 / Cr 3001；
 *       应付 Dr 3001 / Cr 2001；资金 Dr 1001或1002 / Cr 3001。
 *       凭证分录携带往来/资金/仓维度，可追溯到源单据。</li>
 * </ul>
 *
 * <p>边界：同一日期只允许初始化一次；幂等键重放返回同一结果；全程审计；
 * 失败随事务回滚。不接真实账本，不改 Schema V17。
 */
public final class TradeOpeningBalanceService {

    public record InventoryOpening(long skuId, long unitId, long warehouseId,
                                   long quantityScaled, long amountMinor) {
        public InventoryOpening {
            if (quantityScaled <= 0) throw new BusinessException("期初库存数量必须大于零。");
            if (amountMinor < 0) throw new BusinessException("期初库存金额不能为负。");
        }
    }

    public record PartyOpening(long partyId, long amountMinor, LocalDate dueDate) {
        public PartyOpening {
            if (amountMinor <= 0) throw new BusinessException("期初往来金额必须大于零。");
        }
    }

    public record FundOpening(long fundAccountId, long amountMinor) {
        public FundOpening {
            if (amountMinor <= 0) throw new BusinessException("期初资金金额必须大于零。");
        }
    }

    public record Request(LocalDate openingDate,
                          List<InventoryOpening> inventory,
                          List<PartyOpening> receivables,
                          List<PartyOpening> payables,
                          List<FundOpening> funds,
                          Long equityFundAccountId,
                          String remark) {
        public Request {
            Objects.requireNonNull(openingDate, "期初日期不能为空");
            inventory = List.copyOf(inventory == null ? List.of() : inventory);
            receivables = List.copyOf(receivables == null ? List.of() : receivables);
            payables = List.copyOf(payables == null ? List.of() : payables);
            funds = List.copyOf(funds == null ? List.of() : funds);
        }
    }

    public record OpeningLine(long documentId, long documentLineId, long skuId,
                              long warehouseId, long quantityScaled, long amountMinor) {
    }

    public record Result(long inventoryDocumentId, long inventoryQuantityScaled,
                         long inventoryAmountMinor, List<Long> receivableDocumentIds,
                         List<Long> payableDocumentIds, List<Long> fundTransferIds,
                         long receivableTotalMinor, long payableTotalMinor,
                         long fundTotalMinor, long computedEquityMinor) {
        public Result {
            receivableDocumentIds = List.copyOf(receivableDocumentIds);
            payableDocumentIds = List.copyOf(payableDocumentIds);
            fundTransferIds = List.copyOf(fundTransferIds);
        }
    }

    private final TradeDocumentRepository documents;
    private final TradeStockRepository stock;
    private final TradeCostService costs;
    private final TradeSettlementRepository settlements;
    private final TradePayableRepository payables;
    private final TradeFundTransferRepository fundTransfers;
    private final TradeVoucherService voucherService;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;

    public TradeOpeningBalanceService(TradeDocumentRepository documents,
                                      TradeStockRepository stock,
                                      TradeCostService costs,
                                      TradeSettlementRepository settlements,
                                      TradePayableRepository payables,
                                      TradeFundTransferRepository fundTransfers,
                                      TradeVoucherService voucherService,
                                      TradePeriodRepository periods,
                                      TradeAuthorizationService authorization,
                                      TradeAuditService audit,
                                      TradeDocumentNumberService numbers,
                                      IdempotencyService idempotency) {
        this.documents = Objects.requireNonNull(documents);
        this.stock = Objects.requireNonNull(stock);
        this.costs = Objects.requireNonNull(costs);
        this.settlements = Objects.requireNonNull(settlements);
        this.payables = Objects.requireNonNull(payables);
        this.fundTransfers = Objects.requireNonNull(fundTransfers);
        this.voucherService = Objects.requireNonNull(voucherService);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
    }

    public Result initialize(long operatorId, Request request, String idempotencyKey) {
        Objects.requireNonNull(request, "期初请求不能为空");
        requireText(idempotencyKey, "幂等键");
        for (TradeModule module : List.of(TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.FUND, TradeModule.MASTER_DATA)) {
            authorization.require(operatorId, module, TradeOperation.EXECUTE);
        }
        validateRequest(request);
        IdempotencyRequest idempotencyRequest = IdempotencyRequest.of(
                IdempotencyKey.of("trade.opening.balance.initialize", idempotencyKey),
                "opening.balance.initialize", fingerprint(request));
        var result = idempotency.execute(idempotencyRequest,
                () -> encodeResult(initializeInside(operatorId, request)));
        return buildResult(request, parseResult(result.resultReference()));
    }

    private InternalResult initializeInside(long operatorId, Request request) {
        if (!periods.isOpen(request.openingDate())) {
            throw new BusinessException("期初日期所在业务期间未开放。");
        }
        if (documents.existsOpeningBalance(request.openingDate())) {
            throw new BusinessException("该日期已存在期初建账单据，禁止重复初始化。");
        }
        String actor = "operator:" + operatorId;
        var eventId = audit.beginEvent(actor, "opening.balance.initialize", "trade.opening",
                "OPENING_BALANCE", request.openingDate().toString(), null, null,
                Map.of("inventoryLines", request.inventory().size(),
                        "receivables", request.receivables().size(),
                        "payables", request.payables().size(),
                        "funds", request.funds().size()));
        long inventoryDocumentId = 0;
        long inventoryQuantity = 0;
        long inventoryAmount = 0;
        if (!request.inventory().isEmpty()) {
            long totalAmount = request.inventory().stream()
                    .mapToLong(InventoryOpening::amountMinor).sum();
            long totalQuantity = request.inventory().stream()
                    .mapToLong(InventoryOpening::quantityScaled).sum();
            String no = numbers.next(TradeDocumentType.OPENING_BALANCE, request.openingDate());
            inventoryDocumentId = documents.insertHeader(no, TradeDocumentType.OPENING_BALANCE,
                    TradeDocumentSubtype.OPENING_BALANCE, TradeDocumentStatus.APPROVED,
                    request.openingDate(), null, null, "CNY", totalAmount, totalQuantity,
                    operatorId, null, eventId.value(), request.remark());
            documents.markPosted(inventoryDocumentId, 0, operatorId, eventId.value(),
                    request.openingDate());
            documents.insertHistory(inventoryDocumentId, TradeDocumentStatus.APPROVED,
                    TradeDocumentStatus.POSTED, "OPENING_POST", operatorId, "期初建账",
                    eventId.value());
            int lineNo = 1;
            for (InventoryOpening line : request.inventory()) {
                long lineId = documents.insertLine(inventoryDocumentId, lineNo++, line.skuId(),
                        line.unitId(), 1, 1, line.quantityScaled(), 0, line.amountMinor(),
                        0, "期初库存", null);
                stock.applyDelta(line.skuId(), line.warehouseId(), line.quantityScaled());
                stock.insertLedger(inventoryDocumentId, lineId, line.skuId(), line.warehouseId(),
                        "IN", line.quantityScaled(), eventId.value());
                inventoryQuantity += line.quantityScaled();
                inventoryAmount += line.amountMinor();
            }
            TradeDocument document = documents.find(inventoryDocumentId).orElseThrow();
            int index = 0;
            List<TradeVoucherService.Line> glLines = new ArrayList<>();
            for (TradeDocumentLine line : document.lines()) {
                InventoryOpening opening = request.inventory().get(index++);
                if (line.skuId() != opening.skuId()) {
                    throw new BusinessException("期初库存行与请求顺序不一致，拒绝写入。");
                }
                costs.recordInbound(document, line, opening.warehouseId(), eventId);
                glLines.add(new TradeVoucherService.Line("1201", "DEBIT", line.amountMinor(),
                        null, null, opening.warehouseId(), "期初库存"));
            }
            // 期初库存总账凭证：借 1201 库存商品，贷 3001 期初权益。
            glLines.add(new TradeVoucherService.Line("3001", "CREDIT", inventoryAmount,
                    null, null, null, "期初权益"));
            voucherService.createOrPostOpeningVoucher(operatorId, request.openingDate(),
                    "DOCUMENT", inventoryDocumentId, "OPENING_BALANCE",
                    "DOC_OPENING_INVENTORY_V1", "期初建账-库存", eventId.value(), glLines);
        }
        List<Long> receivableDocs = new ArrayList<>();
        long receivableTotal = 0;
        for (PartyOpening opening : request.receivables()) {
            String no = numbers.next(TradeDocumentType.OPENING_BALANCE, request.openingDate());
            long documentId = documents.insertHeader(no, TradeDocumentType.OPENING_BALANCE,
                    TradeDocumentSubtype.OPENING_BALANCE, TradeDocumentStatus.APPROVED,
                    request.openingDate(), opening.partyId(), null, "CNY", opening.amountMinor(),
                    0, operatorId, null, eventId.value(), "期初应收");
            documents.markPosted(documentId, 0, operatorId, eventId.value(), request.openingDate());
            documents.insertHistory(documentId, TradeDocumentStatus.APPROVED,
                    TradeDocumentStatus.POSTED, "OPENING_POST", operatorId, "期初应收",
                    eventId.value());
            settlements.insertReceivable(documentId, opening.partyId(), opening.amountMinor(),
                    opening.dueDate());
            // 期初应收总账凭证：借 1101 应收账款，贷 3001 期初权益。
            voucherService.createOrPostOpeningVoucher(operatorId, request.openingDate(),
                    "DOCUMENT", documentId, "OPENING_BALANCE", "DOC_OPENING_RECEIVABLE_V1",
                    "期初建账-应收", eventId.value(), List.of(
                            new TradeVoucherService.Line("1101", "DEBIT", opening.amountMinor(),
                                    opening.partyId(), null, null, "期初应收"),
                            new TradeVoucherService.Line("3001", "CREDIT", opening.amountMinor(),
                                    null, null, null, "期初权益")));
            receivableDocs.add(documentId);
            receivableTotal += opening.amountMinor();
        }
        List<Long> payableDocs = new ArrayList<>();
        long payableTotal = 0;
        for (PartyOpening opening : request.payables()) {
            String no = numbers.next(TradeDocumentType.OPENING_BALANCE, request.openingDate());
            long documentId = documents.insertHeader(no, TradeDocumentType.OPENING_BALANCE,
                    TradeDocumentSubtype.OPENING_BALANCE, TradeDocumentStatus.APPROVED,
                    request.openingDate(), opening.partyId(), null, "CNY", opening.amountMinor(),
                    0, operatorId, null, eventId.value(), "期初应付");
            documents.markPosted(documentId, 0, operatorId, eventId.value(), request.openingDate());
            documents.insertHistory(documentId, TradeDocumentStatus.APPROVED,
                    TradeDocumentStatus.POSTED, "OPENING_POST", operatorId, "期初应付",
                    eventId.value());
            payables.insertPayable(documentId, opening.partyId(), opening.amountMinor(),
                    opening.dueDate());
            // 期初应付总账凭证：借 3001 期初权益，贷 2001 应付账款。
            voucherService.createOrPostOpeningVoucher(operatorId, request.openingDate(),
                    "DOCUMENT", documentId, "OPENING_BALANCE", "DOC_OPENING_PAYABLE_V1",
                    "期初建账-应付", eventId.value(), List.of(
                            new TradeVoucherService.Line("3001", "DEBIT", opening.amountMinor(),
                                    null, null, null, "期初权益"),
                            new TradeVoucherService.Line("2001", "CREDIT", opening.amountMinor(),
                                    opening.partyId(), null, null, "期初应付")));
            payableDocs.add(documentId);
            payableTotal += opening.amountMinor();
        }
        List<Long> transferIds = new ArrayList<>();
        long fundTotal = 0;
        if (!request.funds().isEmpty()) {
            if (request.equityFundAccountId() == null) {
                throw new BusinessException("期初资金必须指定期初权益资金账户。");
            }
            for (FundOpening opening : request.funds()) {
                String no = numbers.next("FUND_TRANSFER", "FT", request.openingDate());
                long transferId = fundTransfers.insertTransfer(no, request.equityFundAccountId(),
                        opening.fundAccountId(), opening.amountMinor(), request.openingDate(),
                        operatorId, eventId.value());
                fundTransfers.insertLedger(transferId, request.equityFundAccountId(), "OUT",
                        opening.amountMinor(), eventId.value());
                fundTransfers.insertLedger(transferId, opening.fundAccountId(), "IN",
                        opening.amountMinor(), eventId.value());
                // 期初资金总账凭证：借 1001/1002（按资金账户类型），贷 3001 期初权益。
                voucherService.createOrPostOpeningVoucher(operatorId, request.openingDate(),
                        "FUND_TRANSFER", transferId, "OPENING_BALANCE", "OP_OPENING_FUND_V1",
                        "期初建账-资金", eventId.value(), List.of(
                                new TradeVoucherService.Line(
                                        voucherService.fundAccountGlCode(opening.fundAccountId()),
                                        "DEBIT", opening.amountMinor(), null,
                                        opening.fundAccountId(), null, "期初资金"),
                                new TradeVoucherService.Line("3001", "CREDIT",
                                        opening.amountMinor(), null, null, null, "期初权益")));
                transferIds.add(transferId);
                fundTotal += opening.amountMinor();
            }
        }
        audit.recordAuditForEvent(eventId, actor, "opening.balance.initialize", "trade.opening",
                "OPENING_BALANCE", Long.toString(inventoryDocumentId), null, null, "SUCCESS", null,
                Map.of("inventoryAmountMinor", inventoryAmount,
                        "receivableTotalMinor", receivableTotal,
                        "payableTotalMinor", payableTotal,
                        "fundTotalMinor", fundTotal));
        return new InternalResult(inventoryDocumentId, receivableDocs, payableDocs, transferIds);
    }

    private record InternalResult(long inventoryDocumentId, List<Long> receivableDocumentIds,
                                  List<Long> payableDocumentIds, List<Long> fundTransferIds) {
    }

    private static String encodeResult(InternalResult result) {
        return "opening:" + result.inventoryDocumentId()
                + ";ar=" + result.receivableDocumentIds().stream()
                        .map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("")
                + ";ap=" + result.payableDocumentIds().stream()
                        .map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("")
                + ";ft=" + result.fundTransferIds().stream()
                        .map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("");
    }

    private static InternalResult parseResult(String reference) {
        if (!reference.startsWith("opening:")) {
            throw new IllegalStateException("期初幂等结果引用无效。");
        }
        var parts = reference.substring("opening:".length()).split(";");
        long inventoryDocumentId = Long.parseLong(parts[0].trim());
        var list = new java.util.ArrayList<Long>();
        for (int index = 1; index < parts.length; index++) {
            String[] pair = parts[index].split("=", 2);
            String value = pair.length == 2 ? pair[1].trim() : "";
            if (!value.isEmpty()) {
                for (String id : value.split(",")) {
                    list.add(Long.parseLong(id.trim()));
                }
            }
        }
        List<Long> receivableIds = list.subList(0, countIds(parts.length > 1 ? parts[1] : ""));
        List<Long> payableIds = list.subList(countIds(parts.length > 1 ? parts[1] : ""),
                countIds(parts.length > 1 ? parts[1] : "") + countIds(parts.length > 2 ? parts[2] : ""));
        List<Long> transferIds = list.subList(
                countIds(parts.length > 1 ? parts[1] : "") + countIds(parts.length > 2 ? parts[2] : ""),
                list.size());
        return new InternalResult(inventoryDocumentId, receivableIds, payableIds, transferIds);
    }

    private static int countIds(String assignment) {
        if (assignment == null || !assignment.contains("=")) return 0;
        String value = assignment.substring(assignment.indexOf('=') + 1).trim();
        return value.isEmpty() ? 0 : value.split(",").length;
    }

    private Result buildResult(Request request, InternalResult referenceDocumentId) {
        long inventoryAmount = request.inventory().stream()
                .mapToLong(InventoryOpening::amountMinor).sum();
        long inventoryQuantity = request.inventory().stream()
                .mapToLong(InventoryOpening::quantityScaled).sum();
        long receivableTotal = request.receivables().stream()
                .mapToLong(PartyOpening::amountMinor).sum();
        long payableTotal = request.payables().stream()
                .mapToLong(PartyOpening::amountMinor).sum();
        long fundTotal = request.funds().stream()
                .mapToLong(FundOpening::amountMinor).sum();
        // 引用单据仅用于幂等结果；这里按请求重述各汇总，避免额外查询。
        return new Result(referenceDocumentId.inventoryDocumentId(), inventoryQuantity, inventoryAmount,
                referenceDocumentId.receivableDocumentIds(),
                referenceDocumentId.payableDocumentIds(),
                referenceDocumentId.fundTransferIds(),
                receivableTotal, payableTotal, fundTotal,
                inventoryAmount + receivableTotal + fundTotal - payableTotal);
    }

    // ============================ 期初冲销与重新初始化 ============================

    /** 期初冲销结果：被冲销单据、冲销凭证与被冲销转账。 */
    public record ReversalResult(LocalDate openingDate, List<Long> reversedDocumentIds,
                                 List<Long> reversalVoucherIds, List<Long> reversedTransferIds) {
        public ReversalResult {
            reversedDocumentIds = List.copyOf(reversedDocumentIds);
            reversalVoucherIds = List.copyOf(reversalVoucherIds);
            reversedTransferIds = List.copyOf(reversedTransferIds);
        }
    }

    /**
     * 冲销某日期的整张期初：单据 VOIDED、冲销凭证反向过账、库存/成本池还原、
     * 往来子账置 VOID、资金转账补偿并置 REVERSED。冲销后同一日期可重新期初。
     *
     * <p>下游保护：期初日期及之后存在任何非草稿业务单据、有效收/付款或非期初资金转账时拒绝；
     * 期初应收/应付已被核销或付款时拒绝。全程审计，失败随事务回滚。
     */
    public ReversalResult reverse(long operatorId, LocalDate openingDate, String reason,
                                  String idempotencyKey) {
        Objects.requireNonNull(openingDate, "期初日期不能为空");
        requireText(reason, "冲销原因");
        requireText(idempotencyKey, "幂等键");
        for (TradeModule module : List.of(TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.FUND, TradeModule.MASTER_DATA)) {
            authorization.require(operatorId, module, TradeOperation.EXECUTE);
        }
        IdempotencyRequest idempotencyRequest = IdempotencyRequest.of(
                IdempotencyKey.of("trade.opening.balance.reverse", idempotencyKey),
                "opening.balance.reverse", fingerprintReversal(openingDate));
        var result = idempotency.execute(idempotencyRequest,
                () -> encodeReversalResult(reverseInside(operatorId, openingDate, reason)));
        ReversalInternal internal = parseReversalResult(result.resultReference());
        return new ReversalResult(openingDate, internal.documentIds(), internal.voucherIds(),
                internal.transferIds());
    }

    private ReversalInternal reverseInside(long operatorId, LocalDate openingDate, String reason) {
        if (!periods.isOpen(openingDate)) {
            throw new BusinessException("期初日期所在业务期间未开放，禁止冲销。");
        }
        List<Long> documentIds = documents.findPostedOpeningBalanceDocumentIds(openingDate);
        if (documentIds.isEmpty()) {
            throw new BusinessException("该日期没有可冲销的期初建账单据。");
        }
        List<String> eventIds = documentIds.stream()
                .map(id -> documents.find(id).orElseThrow().businessEventId())
                .distinct().toList();
        if (documents.existsBusinessDocumentOnOrAfter(openingDate)) {
            throw new BusinessException("期初之后已存在业务单据，禁止冲销期初。");
        }
        if (settlements.existsNonVoidPaymentOnOrAfter(openingDate)) {
            throw new BusinessException("期初之后已存在收款，禁止冲销期初。");
        }
        if (payables.existsNonVoidDisbursementOnOrAfter(openingDate)) {
            throw new BusinessException("期初之后已存在付款，禁止冲销期初。");
        }
        if (fundTransfers.existsPostedTransferOnOrAfterExcludingEvents(openingDate, eventIds)) {
            throw new BusinessException("期初之后已存在资金转账，禁止冲销期初。");
        }
        String actor = "operator:" + operatorId;
        var eventId = audit.beginEvent(actor, "opening.balance.reverse", "trade.opening",
                "OPENING_BALANCE", openingDate.toString(), null, null,
                Map.of("documents", documentIds.size(), "reason", reason));
        List<Long> voucherIds = new ArrayList<>();
        for (long documentId : documentIds) {
            TradeDocument document = documents.find(documentId).orElseThrow();
            var receivable = settlements.findReceivableByDocument(documentId);
            var payable = payables.findPayableByDocument(documentId);
            var entries = costs.entriesForDocument(documentId);
            if (receivable.isPresent()) {
                settlements.voidReceivable(documentId);
                if (!"VOID".equals(settlements.findReceivableByDocument(documentId)
                        .orElseThrow().status())) {
                    throw new BusinessException("期初应收已被收款/核销，禁止冲销期初。");
                }
                voucherIds.add(voucherService.createOrPostOpeningReversalVoucher(operatorId,
                        openingDate, "DOCUMENT", documentId, "DOC_OPENING_RECEIVABLE_V1",
                        "DOC_OPENING_RECEIVABLE_REVERSAL_V1", "期初冲销-应收", eventId.value()));
            } else if (payable.isPresent()) {
                payables.voidPayable(documentId);
                if (!"VOID".equals(payables.findPayableByDocument(documentId)
                        .orElseThrow().status())) {
                    throw new BusinessException("期初应付已被付款/核销，禁止冲销期初。");
                }
                voucherIds.add(voucherService.createOrPostOpeningReversalVoucher(operatorId,
                        openingDate, "DOCUMENT", documentId, "DOC_OPENING_PAYABLE_V1",
                        "DOC_OPENING_PAYABLE_REVERSAL_V1", "期初冲销-应付", eventId.value()));
            } else if (!entries.isEmpty()) {
                for (TradeCostRepository.Entry entry : entries) {
                    if (!"IN".equals(entry.direction()) || "REVERSED".equals(entry.status())) {
                        continue;
                    }
                    stock.applyDelta(entry.skuId(), entry.warehouseId(), -entry.quantityScaled());
                    stock.insertLedger(documentId, entry.documentLineId(), entry.skuId(),
                            entry.warehouseId(), "OUT", entry.quantityScaled(), eventId.value());
                }
                costs.reverseDocument(document, eventId);
                voucherIds.add(voucherService.createOrPostOpeningReversalVoucher(operatorId,
                        openingDate, "DOCUMENT", documentId, "DOC_OPENING_INVENTORY_V1",
                        "DOC_OPENING_INVENTORY_REVERSAL_V1", "期初冲销-库存", eventId.value()));
            } else {
                throw new BusinessException("无法识别的期初单据：" + document.documentNo());
            }
            documents.markVoided(documentId, document.version(), operatorId, reason,
                    eventId.value());
            documents.insertHistory(documentId, TradeDocumentStatus.POSTED,
                    TradeDocumentStatus.VOIDED, "OPENING_REVERSE", operatorId, reason,
                    eventId.value());
        }
        List<Long> transferIds = new ArrayList<>();
        for (TradeFundTransferRepository.TransferRow row : fundTransfers
                .findPostedTransfersByEventIds(eventIds)) {
            // 资金补偿以新转账（目标账户 → 期初权益账户）落地；原转账置 REVERSED。
            String no = numbers.next("FUND_TRANSFER", "FT", openingDate);
            long reversalTransferId = fundTransfers.insertTransfer(no, row.toAccountId(),
                    row.fromAccountId(), row.amountMinor(), openingDate, operatorId,
                    eventId.value());
            fundTransfers.insertLedger(reversalTransferId, row.toAccountId(), "OUT",
                    row.amountMinor(), eventId.value());
            fundTransfers.insertLedger(reversalTransferId, row.fromAccountId(), "IN",
                    row.amountMinor(), eventId.value());
            fundTransfers.markReversed(row.id());
            voucherIds.add(voucherService.createOrPostOpeningReversalVoucher(operatorId,
                    openingDate, "FUND_TRANSFER", row.id(), "OP_OPENING_FUND_V1",
                    "OP_OPENING_FUND_REVERSAL_V1", "期初冲销-资金", eventId.value()));
            transferIds.add(row.id());
        }
        audit.recordAuditForEvent(eventId, actor, "opening.balance.reverse", "trade.opening",
                "OPENING_BALANCE", openingDate.toString(), null, null, "SUCCESS", null,
                Map.of("reversedDocuments", documentIds.size(),
                        "reversalVouchers", voucherIds.size(),
                        "reversedTransfers", transferIds.size()));
        return new ReversalInternal(documentIds, voucherIds, transferIds);
    }

    private record ReversalInternal(List<Long> documentIds, List<Long> voucherIds,
                                    List<Long> transferIds) {
    }

    private static String encodeReversalResult(ReversalInternal result) {
        return "opening-reverse:" + result.documentIds().stream().map(String::valueOf)
                .reduce((a, b) -> a + "," + b).orElse("")
                + ";v=" + result.voucherIds().stream().map(String::valueOf)
                        .reduce((a, b) -> a + "," + b).orElse("")
                + ";ft=" + result.transferIds().stream().map(String::valueOf)
                        .reduce((a, b) -> a + "," + b).orElse("");
    }

    private static ReversalInternal parseReversalResult(String reference) {
        if (!reference.startsWith("opening-reverse:")) {
            throw new IllegalStateException("期初冲销幂等结果引用无效。");
        }
        String[] parts = reference.substring("opening-reverse:".length()).split(";");
        List<Long> documentIds = parseIdList(parts.length > 0 ? parts[0] : "");
        List<Long> voucherIds = parseIdList(parts.length > 1 ? parts[1] : "");
        List<Long> transferIds = parseIdList(parts.length > 2 ? parts[2] : "");
        return new ReversalInternal(documentIds, voucherIds, transferIds);
    }

    private static List<Long> parseIdList(String assignment) {
        if (assignment == null || assignment.isBlank()) {
            return List.of();
        }
        String value = assignment.contains("=") ? assignment.substring(assignment.indexOf('=') + 1)
                : assignment;
        List<Long> ids = new ArrayList<>();
        for (String id : value.split(",")) {
            if (!id.isBlank()) {
                ids.add(Long.parseLong(id.trim()));
            }
        }
        return ids;
    }

    private static String fingerprintReversal(LocalDate openingDate) {
        return IdempotencyRequest.sha256("opening.reverse.date=" + openingDate);
    }

    private void validateRequest(Request request) {
        if (request.inventory().isEmpty() && request.receivables().isEmpty()
                && request.payables().isEmpty() && request.funds().isEmpty()) {
            throw new BusinessException("期初建账至少需要一行库存/往来/资金。");
        }
        Set<String> inventoryKeys = new HashSet<>();
        for (InventoryOpening line : request.inventory()) {
            String key = line.skuId() + "@" + line.warehouseId();
            if (!inventoryKeys.add(key)) {
                throw new BusinessException("重复期初库存：" + key);
            }
        }
        Set<Long> receivableParties = new HashSet<>();
        for (PartyOpening line : request.receivables()) {
            if (!receivableParties.add(line.partyId())) {
                throw new BusinessException("重复期初应收往来方：" + line.partyId());
            }
        }
        Set<Long> payableParties = new HashSet<>();
        for (PartyOpening line : request.payables()) {
            if (!payableParties.add(line.partyId())) {
                throw new BusinessException("重复期初应付往来方：" + line.partyId());
            }
        }
        Set<Long> fundAccounts = new HashSet<>();
        for (FundOpening line : request.funds()) {
            if (!fundAccounts.add(line.fundAccountId())) {
                throw new BusinessException("重复期初资金账户：" + line.fundAccountId());
            }
            if (request.equityFundAccountId() != null
                    && line.fundAccountId() == request.equityFundAccountId()) {
                throw new BusinessException("期初权益账户不能同时作为期初资金账户。");
            }
        }
    }

    private String fingerprint(Request request) {
        StringBuilder text = new StringBuilder("date=").append(request.openingDate())
                .append(";inventory=");
        for (InventoryOpening line : request.inventory()) {
            text.append(line.skuId()).append('@').append(line.warehouseId())
                    .append(':').append(line.quantityScaled()).append(':')
                    .append(line.amountMinor()).append(';');
        }
        text.append(";receivable=");
        for (PartyOpening line : request.receivables()) {
            text.append(line.partyId()).append(':').append(line.amountMinor()).append(';');
        }
        text.append(";payable=");
        for (PartyOpening line : request.payables()) {
            text.append(line.partyId()).append(':').append(line.amountMinor()).append(';');
        }
        text.append(";fund=");
        for (FundOpening line : request.funds()) {
            text.append(line.fundAccountId()).append(':').append(line.amountMinor()).append(';');
        }
        text.append(";equity=").append(request.equityFundAccountId());
        return IdempotencyRequest.sha256(text.toString());
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(name + "不能为空。");
        }
    }
}

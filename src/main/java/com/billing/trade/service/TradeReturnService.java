package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 采购/销售退货垂直服务：把“来源单据行可退数量 → 退货草稿 → 提交 → 异人审核 → 过账”包成可复核路径。
 * 库存/成本/应收应付后果仍由 TradeDocumentService 的正式过账事务处理。
 */
public final class TradeReturnService {

    private final TradeDocumentRepository documents;
    private final TradeMasterDataRepository master;
    private final TradeDocumentService documentService;
    private final TxManager transactions;
    private final TradeReadAccess reads;
    private final TradeInventoryAccessService inventory;

    public TradeReturnService(TradeDocumentRepository documents,
                              TradeMasterDataRepository master,
                              TradeDocumentService documentService,
                              TxManager transactions,
                              TradeReadAccess reads, TradeInventoryAccessService inventory) {
        this.documents = Objects.requireNonNull(documents);
        this.master = Objects.requireNonNull(master);
        this.documentService = Objects.requireNonNull(documentService);
        this.transactions = Objects.requireNonNull(transactions);
        this.reads = Objects.requireNonNull(reads);
        this.inventory = inventory;
    }

    public record ReturnLine(long sourceLineId, Quantity quantity) {
    }

    /**
     * 销售退货质量处置。库存模型没有质量字段，使用独立处置仓承载不可售库存：
     * 可售回来源仓；待检/破损/不可售必须进入与来源仓不同的处置仓，库存与成本仍走正式台账。
     */
    public enum QualityDisposition {
        SELLABLE("可售", false),
        PENDING_INSPECTION("待检", true),
        DAMAGED("破损", true),
        UNSALABLE("不可售", true);

        private final String label;
        private final boolean segregated;

        QualityDisposition(String label, boolean segregated) {
            this.label = label;
            this.segregated = segregated;
        }

        public String label() {
            return label;
        }

        public boolean requiresSeparateWarehouse() {
            return segregated;
        }
    }

    public record ReturnableLine(TradeDocumentLine sourceLine, long returnedScaled,
                                 long remainingScaled) {
    }

    public List<TradeDocument> returnableSources(long operatorId, boolean purchase, int limit) {
        return read(operatorId, purchase, () -> documents.searchReturns(operatorId,
                purchase ? TradeDocumentSubtype.PURCHASE_RECEIPT : TradeDocumentSubtype.SALE,
                null, "POSTED", null, null, 0, limit));
    }

    public List<ReturnableLine> returnableLines(long operatorId, long sourceDocumentId,
                                                boolean purchase) {
        return read(operatorId, purchase, () -> {
            requireWarehouse(operatorId, requireSource(sourceDocumentId, purchase));
            List<ReturnableLine> result = new ArrayList<>();
            for (TradeDocumentLine line : documents.lines(sourceDocumentId)) {
                long returned = documents.visiblePostedReturnedQuantity(line.id(), operatorId);
                result.add(new ReturnableLine(line, returned,
                        Math.max(0, line.quantityScaled() - returned)));
            }
            return List.copyOf(result);
        });
    }

    public long createPurchaseReturn(long operatorId, long sourceDocumentId, LocalDate date,
                                     String reason, List<ReturnLine> lines, String key) {
        return createReturn(operatorId, sourceDocumentId, true, date, reason,
                QualityDisposition.SELLABLE, null, lines, key);
    }

    public long createSaleReturn(long operatorId, long sourceDocumentId, LocalDate date,
                                 String reason, List<ReturnLine> lines, String key) {
        return createSaleReturn(operatorId, sourceDocumentId, date, reason,
                QualityDisposition.SELLABLE, null, lines, key);
    }

    public long createSaleReturn(long operatorId, long sourceDocumentId, LocalDate date,
                                 String reason, QualityDisposition disposition,
                                 Long dispositionWarehouseId, List<ReturnLine> lines,
                                 String key) {
        return createReturn(operatorId, sourceDocumentId, false, date, reason,
                disposition, dispositionWarehouseId, lines, key);
    }

    public long createReturn(long operatorId, long sourceDocumentId, boolean purchase,
                             LocalDate date, String reason, List<ReturnLine> lines, String key) {
        return createReturn(operatorId, sourceDocumentId, purchase, date, reason,
                QualityDisposition.SELLABLE, null, lines, key);
    }

    private long createReturn(long operatorId, long sourceDocumentId, boolean purchase,
                              LocalDate date, String reason, QualityDisposition disposition,
                              Long dispositionWarehouseId, List<ReturnLine> lines, String key) {
        TradeDocument source = requireSource(sourceDocumentId, purchase);
        if (purchase && disposition != QualityDisposition.SELLABLE) {
            throw new BusinessException("采购退货不支持销售质量处置仓。");
        }
        if (disposition == null) {
            throw new BusinessException("销售退货必须指定质量处置。");
        }
        long targetWarehouseId = source.warehouseId();
        if (!purchase && disposition.requiresSeparateWarehouse()) {
            if (dispositionWarehouseId == null) {
                throw new BusinessException("待检/破损/不可售退货必须选择独立处置仓。");
            }
            master.findWarehouseById(dispositionWarehouseId)
                    .filter(warehouse -> "ACTIVE".equals(warehouse.status()))
                    .orElseThrow(() -> new BusinessException("质量处置仓不存在或已停用。"));
            if (dispositionWarehouseId == source.warehouseId()) {
                throw new BusinessException("质量处置仓不能与来源仓库相同。");
            }
            targetWarehouseId = dispositionWarehouseId;
        }
        if (date == null) throw new BusinessException("退货日期不能为空。");
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("退货至少需要一行。");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("退货必须填写原因。");
        }
        if (reason.strip().length() > 300) {
            throw new BusinessException("退货原因不能超过 300 个字符。");
        }
        master.findPartyById(source.partyId())
                .filter(party -> "ACTIVE".equals(party.status()))
                .orElseThrow(() -> new BusinessException("来源往来单位不存在或已停用。"));
        master.findWarehouseById(source.warehouseId())
                .filter(warehouse -> "ACTIVE".equals(warehouse.status()))
                .orElseThrow(() -> new BusinessException("来源仓库不存在或已停用。"));
        List<TradeDocumentCommands.Line> commands = new ArrayList<>();
        for (ReturnLine requested : lines) {
            TradeDocumentLine sourceLine = documents.line(requested.sourceLineId())
                    .orElseThrow(() -> new BusinessException("退货来源行不存在。"));
            if (sourceLine.documentId() != source.id()) {
                throw new BusinessException("退货来源行不属于来源单据。");
            }
            if (requested.quantity() == null || !requested.quantity().isPositive()) {
                throw new BusinessException("退货数量必须大于 0。");
            }
            var sku = master.findSkuById(sourceLine.skuId())
                    .filter(value -> "ACTIVE".equals(value.status()))
                    .orElseThrow(() -> new BusinessException("退货 SKU 不存在或已停用。"));
            master.findGoodsById(sku.goodsId())
                    .filter(goods -> "ACTIVE".equals(goods.status()))
                    .orElseThrow(() -> new BusinessException("退货商品不存在或已停用。"));
            long returned = documents.postedReturnedQuantity(sourceLine.id());
            long remaining = sourceLine.quantityScaled() - returned;
            if (requested.quantity().toScaled() > remaining) {
                throw new BusinessException("退货数量超过来源行可退数量。");
            }
            commands.add(new TradeDocumentCommands.Line(sourceLine.skuId(), sourceLine.unitId(),
                    sourceLine.conversionNumerator(), sourceLine.conversionDenominator(),
                    requested.quantity(),
                    com.billing.trade.domain.UnitPrice.ofScaled(sourceLine.unitPriceScaled()),
                    sourceLine.taxRateBp(), reason.strip(), sourceLine.id()));
        }
        TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                purchase ? TradeDocumentType.PURCHASE : TradeDocumentType.SALE,
                purchase ? TradeDocumentSubtype.PURCHASE_RETURN : TradeDocumentSubtype.SALE_RETURN,
                date, source.partyId(), targetWarehouseId, source.id(), reason.strip(),
                commands);
        return transactions.inTransaction(() -> {
            long id = documentService.createDraft(operatorId, command, key);
            if (!purchase) {
                documents.setQualityDisposition(id, disposition.name());
            }
            return id;
        });
    }

    public void submit(long returnDocumentId, long operatorId, String key) {
        documentService.submit(returnDocumentId, operatorId, key);
    }

    /** 退货审核：制单人/提交人不能审核自己的退货。 */
    public void approve(long returnDocumentId, long operatorId, String key) {
        TradeDocument doc = documents.find(returnDocumentId)
                .orElseThrow(() -> new BusinessException("退货单不存在。"));
        if (doc.status() != TradeDocumentStatus.SUBMITTED) {
            throw new BusinessException("只有已提交退货单可以审核。");
        }
        Long submitted = documents.submittedOperator(returnDocumentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("退货审核人不能与制单人/提交人相同。");
        }
        documentService.approve(returnDocumentId, operatorId, key);
    }

    public void post(long returnDocumentId, long operatorId, String key) {
        documentService.post(returnDocumentId, operatorId, key);
    }

    public void voidPosted(long returnDocumentId, long operatorId, String reason, String key) {
        documentService.voidPosted(returnDocumentId, operatorId, reason, key);
    }

    public List<TradeDocument> searchReturns(long operatorId, boolean purchase, Long partyId,
                                             String status, LocalDate from, LocalDate to,
                                             int offset, int limit) {
        return read(operatorId, purchase, () -> documents.searchReturns(operatorId,
                subtype(purchase), partyId, status, from, to, offset, limit));
    }

    public long countReturns(long operatorId, boolean purchase, Long partyId, String status,
                             LocalDate from, LocalDate to) {
        return read(operatorId, purchase, () -> documents.countReturns(operatorId,
                subtype(purchase), partyId, status, from, to));
    }

    public ReturnDetail detail(long returnDocumentId, boolean purchase) {
        long operatorId = reads.operatorId();
        return read(operatorId, purchase, () -> {
            TradeDocument doc = documents.find(returnDocumentId)
                    .filter(d -> d.documentSubtype() == subtype(purchase))
                    .orElseThrow(TradeReturnService::hiddenReturn);
            requireWarehouse(operatorId, doc);
            TradeDocument source = doc.sourceDocumentId() == null ? null
                    : documents.find(doc.sourceDocumentId()).orElseThrow(TradeReturnService::hiddenReturn);
            if (source != null) requireWarehouse(operatorId, source);
            return new ReturnDetail(doc, source, List.copyOf(documents.lines(doc.id())));
        });
    }

    public record ReturnDetail(TradeDocument document, TradeDocument source,
                               List<TradeDocumentLine> lines) {}

    private static TradeDocumentSubtype subtype(boolean purchase) {
        return purchase ? TradeDocumentSubtype.PURCHASE_RETURN : TradeDocumentSubtype.SALE_RETURN;
    }

    private <T> T read(long operatorId, boolean purchase, java.util.function.Supplier<T> query) {
        return reads.read(operatorId, purchase ? TradeModule.PURCHASE : TradeModule.SALES, () -> {
            if (inventory == null) throw hiddenReturn();
            return inventory.readStable(operatorId, query);
        });
    }

    private void requireWarehouse(long operatorId, TradeDocument doc) {
        if (doc.warehouseId() == null
                || !inventory.visibleWarehouseIds(operatorId, InventoryAction.DETAIL).contains(doc.warehouseId())) {
            throw hiddenReturn();
        }
    }

    private static TradeAccessDeniedException hiddenReturn() {
        return new TradeAccessDeniedException("该退货单据不可见。");
    }

    private TradeDocument requireSource(long sourceDocumentId, boolean purchase) {
        TradeDocument source = documents.find(sourceDocumentId)
                .orElseThrow(() -> new BusinessException("来源单据不存在。"));
        if (source.status() != TradeDocumentStatus.POSTED) {
            throw new BusinessException("来源单据必须已过账。");
        }
        if (purchase && source.documentType() != TradeDocumentType.PURCHASE) {
            throw new BusinessException("采购退货必须关联采购入库单。");
        }
        if (!purchase && source.documentType() != TradeDocumentType.SALE) {
            throw new BusinessException("销售退货必须关联销售出库单。");
        }
        return source;
    }
}

package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeInventoryOperationRepository;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.repository.TradeStocktakeRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 盘点：保存账面快照与实盘数量，生成差异单据；过账时检测快照过期。 */
public final class TradeStocktakeService {

    private final TradeStocktakeRepository stocktakes;
    private final TradeInventoryOperationRepository operations;
    private final TradeStockRepository stock;
    private final TradeDocumentRepository documents;
    private final TradeDocumentService documentService;
    private final IdempotencyService idempotency;
    private final TxManager transactions;
    private final TradeCostService costs;
    private final TradeInventoryAccessService access;

    public TradeStocktakeService(TradeStocktakeRepository stocktakes,
                                 TradeInventoryOperationRepository operations,
                                 TradeStockRepository stock,
                                 TradeDocumentRepository documents,
                                 TradeDocumentService documentService,
                                 IdempotencyService idempotency, TxManager transactions,
                                 TradeCostService costs, TradeInventoryAccessService access) {
        this.stocktakes = Objects.requireNonNull(stocktakes);
        this.operations = Objects.requireNonNull(operations);
        this.stock = Objects.requireNonNull(stock);
        this.documents = Objects.requireNonNull(documents);
        this.documentService = Objects.requireNonNull(documentService);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
        this.costs = Objects.requireNonNull(costs);
        this.access = access;
    }

    private TradeInventoryAccessService access() {
        if (access == null) {
            throw new com.billing.trade.security.TradeAccessDeniedException(
                    "库存盘点需要有效的当前登录会话和细粒度库存权限。");
        }
        return access;
    }

    public record Count(long skuId, long unitId, Quantity physicalQuantity, String reason) {
    }

    public long createDraft(long operatorId, long warehouseId, LocalDate date,
                            List<Count> counts, String idempotencyKey) {
        access().require(operatorId,
                com.billing.trade.security.InventoryAction.STOCKTAKE_CREATE, warehouseId);
        if (counts == null || counts.isEmpty()) {
            throw new BusinessException("盘点至少需要一行。");
        }
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.stocktake.create", idempotencyKey), "stocktake.create",
                "warehouse=" + warehouseId + ";date=" + date + ";lines=" + counts.size());
        var result = idempotency.execute(request, () -> transactions.inTransaction(() -> {
            List<TradeDocumentCommands.Line> docLines = new ArrayList<>();
            List<Snapshot> snapshots = new ArrayList<>();
            for (Count count : counts) {
                if (count.physicalQuantity() == null || count.physicalQuantity().isNegative()) {
                    throw new BusinessException("实盘数量不能为负。");
                }
                long book = stock.balance(count.skuId(), warehouseId);
                long physical = count.physicalQuantity().toScaled();
                long difference = physical - book;
                if (difference == 0) {
                    continue;
                }
                docLines.add(new TradeDocumentCommands.Line(count.skuId(), count.unitId(), 1, 1,
                        Quantity.ofScaled(Math.abs(difference)), UnitPrice.ZERO, 0,
                        "盘点差异", null));
                snapshots.add(new Snapshot(count.skuId(), book, physical, difference,
                        count.reason()));
            }
            if (docLines.isEmpty()) {
                throw new BusinessException("盘点没有差异，无需生成单据。");
            }
            TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                    TradeDocumentType.STOCKTAKE, TradeDocumentSubtype.STOCKTAKE, date, null,
                    warehouseId, null, "库存盘点", docLines);
            long docId = documentService.createDraft(operatorId, command,
                    idempotencyKey + ".document");
            for (Count count : counts) {
                long book = stock.balance(count.skuId(), warehouseId);
                long physical = count.physicalQuantity().toScaled();
                var pool = costs.pool(count.skuId(), warehouseId);
                if ((book > 0 && pool.isEmpty())
                        || (pool.isPresent() && pool.get().quantityScaled() != book)) {
                    throw new BusinessException("盘点账面数量与成本池不一致，请先核对库存。");
                }
                operations.insertSnapshot(docId, count.skuId(), warehouseId, book, physical,
                        physical - book, pool
                                .map(com.billing.trade.repository.TradeCostRepository.Pool::amountMinor).orElse(0L),
                        stock.ledgerWatermark(count.skuId(), warehouseId));
            }
            List<TradeDocumentLine> created = documents.lines(docId);
            for (int i = 0; i < snapshots.size(); i++) {
                Snapshot snapshot = snapshots.get(i);
                stocktakes.insertLine(docId, created.get(i).id(), snapshot.skuId(),
                        warehouseId, snapshot.book(), snapshot.physical(),
                        snapshot.difference(), snapshot.reason());
            }
            return "document:" + docId;
        }));
        return Long.parseLong(result.resultReference().substring("document:".length()));
    }

    private record Snapshot(long skuId, long book, long physical, long difference,
                            String reason) {
    }
}

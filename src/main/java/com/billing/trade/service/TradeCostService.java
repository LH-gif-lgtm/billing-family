package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.cost.CostMath;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.repository.TradeCostRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * P3-B 成本引擎：MAVG 与 FIFO，按 SKU+仓库成本池核算。
 *
 * <p>所有成本分录、池、层与单据过账在同一事务中；任何成本不足/数据不一致都会回滚过账。
 * 算法/版本固化在分录上，不覆盖历史。
 */
public final class TradeCostService {

    private final TradeCostRepository costs;
    private final TxManager transactions;

    public TradeCostService(TradeCostRepository costs, TxManager transactions) {
        this.costs = Objects.requireNonNull(costs);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public String algorithm(long skuId) {
        return costs.algorithm(skuId);
    }

    public java.util.List<TradeCostRepository.Entry> entriesForDocument(long documentId) {
        return costs.entriesForDocument(documentId);
    }

    public java.util.Optional<TradeCostRepository.Pool> pool(long skuId, long warehouseId) {
        return costs.findPool(skuId, warehouseId);
    }

    public java.util.List<TradeCostRepository.Layer> layers(long skuId, long warehouseId) {
        return costs.openLayers(skuId, warehouseId);
    }

    public java.util.List<TradeCostRepository.Pool> poolList() {
        return costs.allPools();
    }

    public java.util.List<TradeCostRepository.Entry> recentEntries(int limit) {
        return costs.recentEntries(limit);
    }

    public void setAlgorithm(long skuId, String algorithm, int version) {
        if (!"MOVING_AVERAGE".equals(algorithm) && !"FIFO".equals(algorithm)) {
            throw new BusinessException("成本算法只能是 MOVING_AVERAGE 或 FIFO。");
        }
        if (version <= 0) {
            throw new BusinessException("成本算法版本必须为正数。");
        }
        if (costs.hasCostStock(skuId)) {
            throw new BusinessException("SKU 仍有库存成本，禁止切换成本算法。");
        }
        transactions.inTransaction(() -> {
            costs.upsertConfig(skuId, algorithm, version);
            return null;
        });
    }

    /** 入库：采购/其他入库按行金额；销售退货按原销售成本；盘盈按当前成本。 */
    public void recordInbound(TradeDocument document, TradeDocumentLine line,
                              long warehouseId, BusinessEventId eventId) {
        transactions.inTransaction(() -> {
            String algorithm = costs.algorithm(line.skuId());
            int version = costs.algorithmVersion(line.skuId());
            if (costs.findEntryId(line.id(), "IN", version).isPresent()) {
                return null;
            }
            long amount;
            String layerType;
            if (document.documentSubtype() == TradeDocumentSubtype.SALE_RETURN) {
                amount = sourceSaleReturnCost(document, line);
                layerType = "SALE_RETURN";
            } else if (document.documentSubtype() == TradeDocumentSubtype.STOCKTAKE) {
                amount = currentCostAmount(line.skuId(), warehouseId, line.quantityScaled());
                layerType = "STOCKTAKE_IN";
            } else {
                amount = line.amountMinor();
                layerType = document.documentSubtype() == TradeDocumentSubtype.PURCHASE_RECEIPT
                        ? "PURCHASE" : "OTHER_IN";
            }
            inbound(document, line, warehouseId, eventId, amount, layerType, algorithm, version);
            return null;
        });
    }

    /** 出库：采购退货按来源采购层；销售/领料/报损/盘亏按当前成本。 */
    public void recordOutbound(TradeDocument document, TradeDocumentLine line,
                               long warehouseId, BusinessEventId eventId) {
        transactions.inTransaction(() -> {
            String algorithm = costs.algorithm(line.skuId());
            int version = costs.algorithmVersion(line.skuId());
            if (costs.findEntryId(line.id(), "OUT", version).isPresent()) {
                return null;
            }
            if (document.documentSubtype() == TradeDocumentSubtype.PURCHASE_RETURN) {
                purchaseReturnCost(document, line, warehouseId, eventId, algorithm, version);
            } else {
                outbound(document, line, warehouseId, eventId, algorithm, version);
            }
            return null;
        });
    }

    /** 调拨：源仓按当前成本出库，目标仓按同一金额入库。 */
    public void recordTransfer(TradeDocument document, TradeDocumentLine line,
                               long sourceWarehouseId, long targetWarehouseId,
                               BusinessEventId eventId) {
        transactions.inTransaction(() -> {
            String algorithm = costs.algorithm(line.skuId());
            int version = costs.algorithmVersion(line.skuId());
            var existing = costs.findEntryId(line.id(), "OUT", version);
            if (existing.isPresent()) {
                return null;
            }
            TradeCostRepository.Entry out = costs.isTransitWarehouse(sourceWarehouseId)
                    ? transitOutbound(document, line, sourceWarehouseId, targetWarehouseId,
                            eventId, algorithm, version)
                    : outbound(document, line, sourceWarehouseId, eventId, algorithm, version);
            inboundAtCost(document, line, targetWarehouseId, eventId, out.amountMinor(),
                    "TRANSFER_IN", algorithm, version);
            return null;
        });
    }

    /** 成本调整：只改金额，不改数量；期间由调用方校验。 */
    public long adjust(long skuId, long warehouseId, long amountMinor, String reason,
                       java.time.LocalDate date, long operatorId, BusinessEventId eventId) {
        if (amountMinor == 0) {
            throw new BusinessException("成本调整金额不能为 0。");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("成本调整必须填写原因。");
        }
        return transactions.inTransaction(() -> {
            costs.ensurePool(skuId, warehouseId, costs.algorithm(skuId),
                    costs.algorithmVersion(skuId));
            String algorithm = costs.algorithm(skuId);
            var pool = costs.findPool(skuId, warehouseId).orElseThrow();
            if (amountMinor < 0 && pool.amountMinor() < -amountMinor) {
                throw new BusinessException("成本池金额不足，不能调减。");
            }
            long id = costs.insertAdjustment(skuId, warehouseId, amountMinor, reason, date,
                    operatorId, eventId.value());
            costs.addToPool(skuId, warehouseId, 0, amountMinor);
            if ("FIFO".equals(algorithm)) {
                adjustFifoLayer(skuId, warehouseId, amountMinor);
            }
            return id;
        });
    }

    /**
     * 单据撤销时的成本反做：按分录逆序恢复池/层；已消耗的入库层不能反做。
     * 调用方必须与库存反做在同一事务。
     */
    public void reverseDocument(TradeDocument document, BusinessEventId eventId) {
        transactions.inTransaction(() -> {
            List<TradeCostRepository.Entry> entries = new ArrayList<>(
                    costs.entriesForDocument(document.id()));
            for (int i = entries.size() - 1; i >= 0; i--) {
                TradeCostRepository.Entry entry = entries.get(i);
                if ("REVERSED".equals(entry.status())) {
                    continue;
                }
                if ("IN".equals(entry.direction())) {
                    reverseInbound(entry);
                } else {
                    reverseOutbound(entry);
                }
                costs.markEntryReversed(entry.id());
            }
            return null;
        });
    }

    // ============================ inbound ============================

    private void inbound(TradeDocument document, TradeDocumentLine line, long warehouseId,
                         BusinessEventId eventId, long amount, String layerType,
                         String algorithm, int version) {
        inboundAtCost(document, line, warehouseId, eventId, amount, layerType, algorithm,
                version);
    }

    private long inboundAtCost(TradeDocument document, TradeDocumentLine line, long warehouseId,
                               BusinessEventId eventId, long amount, String layerType,
                               String algorithm, int version) {
        costs.ensurePool(line.skuId(), warehouseId, algorithm, version);
        long unitCost = CostMath.unitCostScaled(amount, line.quantityScaled());
        long layerId = costs.insertLayer(line.skuId(), warehouseId, layerType,
                document.id(), line.id(), line.quantityScaled(), amount, unitCost);
        costs.addToPool(line.skuId(), warehouseId, line.quantityScaled(), amount);
        return costs.insertEntry(document.id(), line.id(), line.skuId(), warehouseId,
                "IN", line.quantityScaled(), amount, unitCost, algorithm, version,
                document.sourceDocumentId(), line.sourceLineId(), layerId,
                eventId.value());
    }

    private long sourceSaleReturnCost(TradeDocument document, TradeDocumentLine line) {
        if (document.sourceDocumentId() == null || line.sourceLineId() == null) {
            throw new BusinessException("销售退货缺少来源单据/行，无法确定成本。");
        }
        var source = costs.findOutEntry(document.sourceDocumentId(), line.sourceLineId())
                .orElseThrow(() -> new BusinessException("销售退货来源行没有出库成本。"));
        if (line.quantityScaled() > source.quantityScaled()) {
            throw new BusinessException("销售退货数量超过来源出库数量。");
        }
        return CostMath.allocate(source.amountMinor(), source.quantityScaled(),
                line.quantityScaled());
    }

    private long currentCostAmount(long skuId, long warehouseId, long quantityScaled) {
        var pool = costs.findPool(skuId, warehouseId);
        if (pool.isPresent() && pool.get().quantityScaled() > 0) {
            return CostMath.allocate(pool.get().amountMinor(), pool.get().quantityScaled(),
                    quantityScaled);
        }
        var latest = costs.latestLayer(skuId, warehouseId);
        if (latest != null) {
            return CostMath.amountAtUnitCost(latest.unitCostScaled(), quantityScaled);
        }
        throw new BusinessException("没有可用成本基础，不能对入库估价。");
    }

    // ============================ outbound ============================

    /** Source allocation for both MAVG and FIFO: the shared transit pool is not a price oracle. */
    private TradeCostRepository.Entry transitOutbound(TradeDocument document, TradeDocumentLine line,
            long transitWarehouseId, long targetWarehouseId, BusinessEventId eventId,
            String algorithm, int version) {
        if (document.sourceDocumentId() == null || line.sourceLineId() == null) {
            throw new BusinessException("在途收货缺少已审核调拨母单与来源行，不能使用其他调拨单的成本。");
        }
        var layers = costs.transitSourceLayers(document.sourceDocumentId(), line.sourceLineId(),
                line.skuId(), transitWarehouseId, targetWarehouseId);
        var progress = costs.transitProgress(line.sourceLineId())
                .orElseThrow(() -> new BusinessException("缺少母单在途进度，不能收货。"));
        long availableQuantity = 0, availableAmount = 0;
        for (var layer : layers) {
            availableQuantity = Math.addExact(availableQuantity, layer.remainingQuantityScaled());
            availableAmount = Math.addExact(availableAmount, layer.remainingAmountMinor());
        }
        if (availableQuantity != progress.quantityScaled() || availableAmount != progress.amountMinor()) {
            throw new BusinessException("调拨来源成本层与在途进度不一致，请先复核历史收货记录；本次未进行自动重估。");
        }
        if (line.quantityScaled() <= 0 || line.quantityScaled() > availableQuantity) {
            throw new BusinessException("调拨母单来源成本数量不足，不能借用其他调拨单的在途库存。");
        }
        long remaining = line.quantityScaled(), total = 0;
        List<long[]> takes = new ArrayList<>();
        for (var layer : layers) {
            if (remaining == 0) break;
            long quantity = Math.min(remaining, layer.remainingQuantityScaled());
            // allocate takes the complete remaining amount on the last piece, including minor-unit tails.
            long amount = CostMath.allocate(layer.remainingAmountMinor(), layer.remainingQuantityScaled(), quantity);
            costs.reduceLayer(layer.id(), quantity, amount);
            takes.add(new long[]{layer.id(), quantity, amount});
            remaining -= quantity;
            total = Math.addExact(total, amount);
        }
        costs.addToPool(line.skuId(), transitWarehouseId, -line.quantityScaled(), -total);
        long entry = costs.insertEntry(document.id(), line.id(), line.skuId(), transitWarehouseId,
                "OUT", line.quantityScaled(), total, CostMath.unitCostScaled(total, line.quantityScaled()),
                algorithm, version, document.sourceDocumentId(), line.sourceLineId(),
                takes.size() == 1 ? takes.get(0)[0] : null, "TRANSFER", null, eventId.value());
        for (long[] take : takes) costs.insertEntryLayer(entry, take[0], take[1], take[2]);
        return costs.entriesForDocument(document.id()).stream().filter(e -> e.id() == entry).findFirst().orElseThrow();
    }

    private TradeCostRepository.Entry outbound(TradeDocument document, TradeDocumentLine line,
                                               long warehouseId, BusinessEventId eventId,
                                               String algorithm, int version) {
        var pool = costs.findPool(line.skuId(), warehouseId)
                .orElseThrow(() -> new BusinessException("没有成本池，不能出库计价。"));
        if (pool.quantityScaled() < line.quantityScaled()) {
            throw new BusinessException("成本池数量不足。");
        }
        if ("FIFO".equals(algorithm)) {
            return fifoOutbound(document, line, warehouseId, eventId, version, pool);
        }
        long amount = CostMath.allocate(pool.amountMinor(), pool.quantityScaled(),
                line.quantityScaled());
        costs.addToPool(line.skuId(), warehouseId, -line.quantityScaled(), -amount);
        long unitCost = CostMath.unitCostScaled(amount, line.quantityScaled());
        long entryId = costs.insertEntry(document.id(), line.id(), line.skuId(), warehouseId,
                "OUT", line.quantityScaled(), amount, unitCost, algorithm, version,
                null, null, null, eventId.value());
        return costs.entriesForDocument(document.id()).stream()
                .filter(e -> e.id() == entryId).findFirst().orElseThrow();
    }

    private TradeCostRepository.Entry fifoOutbound(TradeDocument document,
                                                   TradeDocumentLine line, long warehouseId,
                                                   BusinessEventId eventId, int version,
                                                   TradeCostRepository.Pool pool) {
        long remaining = line.quantityScaled();
        long totalAmount = 0;
        List<long[]> takes = new ArrayList<>();
        for (TradeCostRepository.Layer layer : costs.openLayers(line.skuId(), warehouseId)) {
            if (remaining == 0) {
                break;
            }
            long take = Math.min(remaining, layer.remainingQuantityScaled());
            long amount = take == layer.remainingQuantityScaled()
                    ? layer.remainingAmountMinor()
                    : CostMath.allocate(layer.remainingAmountMinor(),
                            layer.remainingQuantityScaled(), take);
            costs.reduceLayer(layer.id(), take, amount);
            takes.add(new long[]{layer.id(), take, amount});
            remaining -= take;
            totalAmount += amount;
        }
        if (remaining > 0) {
            throw new BusinessException("FIFO 成本层不足，不能出库。");
        }
        costs.addToPool(line.skuId(), warehouseId, -line.quantityScaled(), -totalAmount);
        long unitCost = CostMath.unitCostScaled(totalAmount, line.quantityScaled());
        long entryId = costs.insertEntry(document.id(), line.id(), line.skuId(), warehouseId,
                "OUT", line.quantityScaled(), totalAmount, unitCost, "FIFO", version,
                null, null, takes.size() == 1 ? takes.get(0)[0] : null, eventId.value());
        for (long[] take : takes) {
            costs.insertEntryLayer(entryId, take[0], take[1], take[2]);
        }
        return costs.entriesForDocument(document.id()).stream()
                .filter(e -> e.id() == entryId).findFirst().orElseThrow();
    }

    private void purchaseReturnCost(TradeDocument document, TradeDocumentLine line,
                                    long warehouseId, BusinessEventId eventId,
                                    String algorithm, int version) {
        if (document.sourceDocumentId() == null || line.sourceLineId() == null) {
            throw new BusinessException("采购退货缺少来源单据/行，无法确定成本。");
        }
        var source = costs.findLayerBySource(line.skuId(), warehouseId, "PURCHASE",
                document.sourceDocumentId(), line.sourceLineId())
                .orElseThrow(() -> new BusinessException("采购退货来源行没有采购成本层。"));
        long sourceTake = Math.min(source.remainingQuantityScaled(), line.quantityScaled());
        long totalAmount = 0;
        List<long[]> takes = new ArrayList<>();
        if (sourceTake > 0) {
            long amount = sourceTake == source.remainingQuantityScaled()
                    ? source.remainingAmountMinor()
                    : CostMath.allocate(source.remainingAmountMinor(),
                            source.remainingQuantityScaled(), sourceTake);
            costs.reduceLayer(source.id(), sourceTake, amount);
            takes.add(new long[]{source.id(), sourceTake, amount});
            totalAmount += amount;
        }
        long fallbackQty = line.quantityScaled() - sourceTake;
        String basis = "SOURCE";
        String fallbackReason = null;
        if (fallbackQty > 0) {
            if ("FIFO".equals(algorithm)) {
                long remaining = fallbackQty;
                for (TradeCostRepository.Layer layer : costs.openLayers(line.skuId(),
                        warehouseId)) {
                    if (remaining == 0) {
                        break;
                    }
                    if (layer.id() == source.id()) {
                        continue;
                    }
                    long take = Math.min(remaining, layer.remainingQuantityScaled());
                    long amount = take == layer.remainingQuantityScaled()
                            ? layer.remainingAmountMinor()
                            : CostMath.allocate(layer.remainingAmountMinor(),
                                    layer.remainingQuantityScaled(), take);
                    costs.reduceLayer(layer.id(), take, amount);
                    takes.add(new long[]{layer.id(), take, amount});
                    totalAmount += amount;
                    remaining -= take;
                }
                if (remaining > 0) {
                    throw new BusinessException("采购退货来源层不足，且当前 FIFO 层不足以计价。");
                }
                basis = "CURRENT_FIFO";
                fallbackReason = "来源采购层已被消耗，剩余数量按当前 FIFO 层成本计价。";
            } else {
                var pool = costs.findPool(line.skuId(), warehouseId)
                        .orElseThrow(() -> new BusinessException("采购退货没有成本池。"));
                if (pool.quantityScaled() < fallbackQty) {
                    throw new BusinessException("采购退货来源层不足，且当前成本池数量不足。");
                }
                long amount = CostMath.allocate(pool.amountMinor(), pool.quantityScaled(),
                        fallbackQty);
                totalAmount += amount;
                basis = "CURRENT_MAVG";
                fallbackReason = "来源采购层已被消耗，剩余数量按当前移动平均成本计价。";
            }
        }
        costs.addToPool(line.skuId(), warehouseId, -line.quantityScaled(), -totalAmount);
        long unitCost = CostMath.unitCostScaled(totalAmount, line.quantityScaled());
        long entryId = costs.insertEntry(document.id(), line.id(), line.skuId(), warehouseId,
                "OUT", line.quantityScaled(), totalAmount, unitCost, algorithm, version,
                document.sourceDocumentId(), line.sourceLineId(),
                fallbackQty == 0 ? source.id() : null, basis, fallbackReason,
                eventId.value());
        if (fallbackQty > 0) {
            for (long[] take : takes) {
                costs.insertEntryLayer(entryId, take[0], take[1], take[2]);
            }
        }
    }

    // ============================ reversal ============================

    private void reverseInbound(TradeCostRepository.Entry entry) {
        var pool = costs.findPool(entry.skuId(), entry.warehouseId())
                .orElseThrow(() -> new BusinessException("成本池不存在，无法反做。"));
        if (pool.quantityScaled() < entry.quantityScaled()
                || pool.amountMinor() < entry.amountMinor()) {
            throw new BusinessException("成本池不足，入库成本不能反做。");
        }
        if (entry.sourceLayerId() != null) {
            var layer = costs.findLayer(entry.sourceLayerId())
                    .orElseThrow(() -> new BusinessException("成本层不存在，无法反做。"));
            if (layer.remainingQuantityScaled() != entry.quantityScaled()
                    || layer.remainingAmountMinor() != entry.amountMinor()) {
                throw new BusinessException("入库成本层已被消耗，不能撤销。");
            }
            costs.reverseLayer(entry.sourceLayerId());
        }
        costs.addToPool(entry.skuId(), entry.warehouseId(), -entry.quantityScaled(),
                -entry.amountMinor());
    }

    private void reverseOutbound(TradeCostRepository.Entry entry) {
        costs.addToPool(entry.skuId(), entry.warehouseId(), entry.quantityScaled(),
                entry.amountMinor());
        if (entry.sourceLayerId() != null) {
            costs.restoreLayer(entry.sourceLayerId(), entry.quantityScaled(), entry.amountMinor());
            return;
        }
        for (TradeCostRepository.EntryLayer layer : costs.entryLayers(entry.id())) {
            costs.restoreLayer(layer.layerId(), layer.quantityScaled(), layer.amountMinor());
        }
    }

    private void adjustFifoLayer(long skuId, long warehouseId, long amountMinor) {
        var layers = costs.openLayers(skuId, warehouseId);
        if (layers.isEmpty()) {
            return;
        }
        TradeCostRepository.Layer layer = layers.get(0);
        costs.adjustLayerAmount(layer.id(), amountMinor);
    }
}

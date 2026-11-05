package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.repository.TradeCostRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 库存数量与成本池/成本层双重对账；P3-D 结账前检查复用。 */
public final class TradeCostReconciliationService {

    private final TradeCostRepository costs;

    public TradeCostReconciliationService(TradeCostRepository costs) {
        this.costs = Objects.requireNonNull(costs);
    }

    public List<Issue> reconcile() {
        List<Issue> issues = new ArrayList<>();
        for (TradeCostRepository.StockPair pair : costs.stockPairs()) {
            var pool = costs.findPool(pair.skuId(), pair.warehouseId());
            if (pool.isEmpty()) {
                if (pair.quantityScaled() != 0) {
                    issues.add(new Issue(pair.skuId(), pair.warehouseId(), "MISSING_COST_POOL",
                            "库存数量 " + pair.quantityScaled() + " 但没有成本池"));
                }
                continue;
            }
            if (pool.get().quantityScaled() != pair.quantityScaled()) {
                issues.add(new Issue(pair.skuId(), pair.warehouseId(), "QUANTITY_MISMATCH",
                        "库存 " + pair.quantityScaled() + " ≠ 成本池 "
                                + pool.get().quantityScaled()));
            }
            long entryNet = costs.readyEntryNetAmount(pair.skuId(), pair.warehouseId());
            if (entryNet != pool.get().amountMinor()) {
                issues.add(new Issue(pair.skuId(), pair.warehouseId(),
                        "ENTRY_AMOUNT_MISMATCH",
                        "成本池金额 " + pool.get().amountMinor() + " ≠ 成本分录净额 "
                                + entryNet));
            }
            if ("FIFO".equals(pool.get().algorithm())) {
                var totals = costs.layerTotals(pair.skuId(), pair.warehouseId());
                if (totals.quantityScaled() != pool.get().quantityScaled()) {
                    issues.add(new Issue(pair.skuId(), pair.warehouseId(),
                            "FIFO_LAYER_QUANTITY_MISMATCH",
                            "成本池数量 " + pool.get().quantityScaled() + " ≠ 成本层 "
                                    + totals.quantityScaled()));
                }
                if (totals.amountMinor() != pool.get().amountMinor()) {
                    issues.add(new Issue(pair.skuId(), pair.warehouseId(),
                            "FIFO_LAYER_AMOUNT_MISMATCH",
                            "成本池金额 " + pool.get().amountMinor() + " ≠ 成本层 "
                                    + totals.amountMinor()));
                }
            }
        }
        return issues;
    }

    public void requireReconciled() {
        List<Issue> issues = reconcile();
        if (!issues.isEmpty()) {
            Issue first = issues.get(0);
            throw new BusinessException("库存成本对账失败：" + first.message());
        }
    }

    public record Issue(long skuId, long warehouseId, String code, String message) {
    }
}

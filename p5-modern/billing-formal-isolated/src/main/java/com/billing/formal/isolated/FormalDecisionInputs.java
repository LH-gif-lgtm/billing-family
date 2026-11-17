package com.billing.formal.isolated;

import com.billing.app.TradeServices;
import com.billing.integration.contract.Contracts.AccessDeniedException;
import com.billing.integration.contract.Contracts.ErrorCode;
import com.billing.infra.BusinessException;
import com.billing.trade.repository.TradeInventoryLedgerRepository;
import com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billingmodern.inventory.DecisionFacts;
import com.billingmodern.inventory.InventoryIntelligence;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * V4.7 智能库存数据基础（正式侧）：从正式 Service/Repository 构建决策事实。
 *
 * <p>来源全部为正式查询：
 * <ul>
 *   <li>库存现状/锁定/待检/破损/不可售/成本池 → {@code TradeInventoryLedgerService.overview}；</li>
 *   <li>需求历史（OUT 流水按 documentDate 归位）与最后销售日 → {@code ledger}（有记录日才算覆盖，
 *       缺记录日不解释为真实零销量）；</li>
 *   <li>采购在途与价格基线 → 采购订单（未完成行 + 行价中位数）；</li>
 *   <li>数据质量 → 负库存/成本缺失/成本不一致/覆盖率；</li>
 *   <li>商品分级 → 按成本池金额的 ABC 累计占比（70/90）。</li>
 * </ul>
 * <p>供应商交货统计在正式模型中不存在 → 事实如实传 null（参数不足），不虚构。
 */
public final class FormalDecisionInputs {
    private static final int MAX_LEDGER_ROWS = 20_000;
    private static final int PAGE = 100;

    private final TradeServices trade;
    private final long operatorId;

    public FormalDecisionInputs(TradeServices trade, long operatorId) {
        if (trade == null) throw new IllegalArgumentException("TradeServices 不能为空。");
        if (operatorId <= 0) throw new IllegalArgumentException("operatorId 无效。");
        this.trade = trade;
        this.operatorId = operatorId;
    }

    /** 单次构建结果：输入、事实、分级、数据截止日。 */
    public record Built(List<InventoryIntelligence.Input> inputs, Map<String, DecisionFacts.Facts> facts,
                        Map<String, String> classifications, LocalDate dataCutoff,
                        Map<String, Long> skuIds, Map<String, Long> warehouseIds,
                        Map<String, Long> partyIds, Map<String, Long> unitIds) {}

    public Built build() {
        require(TradeModule.INVENTORY, TradeOperation.BROWSE);
        boolean costVisible = costVisible();
        var today = LocalDate.now();
        var skus = new HashMap<Long, String>();
        var unitBySku = new HashMap<Long, Long>();
        for (var sku : trade.masterData().listSkus()) {
            skus.put(sku.id(), sku.skuCode());
            unitBySku.put(sku.id(), sku.baseUnitId());
        }
        var warehouses = new HashMap<Long, String>();
        for (var warehouse : trade.masterData().listWarehouses()) {
            warehouses.put(warehouse.id(), warehouse.name());
        }
        var parties = new HashMap<Long, String>();
        for (var party : trade.masterData().listParties()) {
            parties.put(party.id(), party.name());
        }
        var goodsActive = new HashMap<Long, Boolean>();
        for (var goods : trade.masterData().listGoods()) {
            goodsActive.put(goods.id(), "ACTIVE".equals(goods.status()));
        }
        var skuGoods = new HashMap<Long, Long>();
        for (var sku : trade.masterData().listSkus()) skuGoods.put(sku.id(), sku.goodsId());

        // 库存总览（全量分页）
        var rows = new ArrayList<OverviewRow>();
        long total = -1;
        int offset = 0;
        while (true) {
            var page = trade.inventoryLedgerService().overview(operatorId,
                    TradeInventoryLedgerRepository.Filter.empty(), offset, PAGE);
            if (total < 0) total = page.total();
            rows.addAll(page.rows());
            offset += PAGE;
            if (rows.size() >= total || page.rows().isEmpty() || rows.size() > MAX_LEDGER_ROWS) break;
        }

        // 采购在途 + 价格基线 + 供应商（正式采购订单）
        var incoming = new HashMap<String, Integer>();
        var pricesBySku = new HashMap<String, List<BigDecimal>>();
        var supplierBySku = new HashMap<String, String>();
        var orderDateBySku = new HashMap<String, LocalDate>();
        for (var order : trade.orders().searchVisible(operatorId, "PURCHASE", null, null, null,
                null, null, null, null, 0, 100_000)) {
            if ("CANCELLED".equals(order.status())) continue;
            String supplier = parties.getOrDefault(order.partyId(), "");
            String warehouseName = warehouses.getOrDefault(order.warehouseId(), "");
            for (var line : trade.orders().lines(order.id())) {
                String skuCode = skus.get(line.skuId());
                if (skuCode == null) continue;
                BigDecimal price = BigDecimal.valueOf(line.unitPriceScaled(), 4);
                if (price.signum() > 0) {
                    var prices = pricesBySku.computeIfAbsent(skuCode, unused -> new ArrayList<>());
                    prices.add(price);
                    orderDateBySku.merge(skuCode, order.orderDate(), (a, b) -> b.isAfter(a) ? b : a);
                    if (!supplier.isBlank()) supplierBySku.merge(skuCode, supplier,
                            (older, newer) -> older);
                }
                int remaining = units(line.orderedQuantityScaled() - line.fulfilledQuantityScaled());
                if (remaining > 0 && !"COMPLETED".equals(order.status())) {
                    incoming.merge(skuCode + "@" + warehouseName, remaining, Integer::sum);
                }
            }
        }

        var inputs = new ArrayList<InventoryIntelligence.Input>();
        var factsByKey = new LinkedHashMap<String, DecisionFacts.Facts>();
        var classifications = new LinkedHashMap<String, String>();
        var skuIds = new LinkedHashMap<String, Long>();
        var warehouseIds = new LinkedHashMap<String, Long>();
        var partyIds = new LinkedHashMap<String, Long>();
        var unitIds = new LinkedHashMap<String, Long>();
        // 供应商名 → partyId（默认取最后一个使用该供应商的采购订单，供采纳用）
        var partyIdByName = new HashMap<String, Long>();
        for (var entry : parties.entrySet()) partyIdByName.putIfAbsent(entry.getValue(), entry.getKey());

        var historyDays = 90;
        var start = today.minusDays(historyDays - 1L);
        for (var row : rows) {
            String skuCode = row.skuCode();
            String warehouseName = row.warehouseName();
            String key = skuCode + "@" + warehouseName;
            int[] history = new int[historyDays];
            boolean[] daySeen = new boolean[historyDays];
            int coveredDays = 0;
            LocalDate lastOutDate = null;
            int ledgerOffset = 0;
            while (true) {
                var page = trade.inventoryLedgerService().ledger(operatorId, row.skuId(),
                        row.warehouseId(), null, null, null, null, null, ledgerOffset, PAGE);
                for (var item : page.rows()) {
                    if (item.documentDate() == null) continue;
                    LocalDate date;
                    try {
                        date = LocalDate.parse(item.documentDate().substring(0, 10));
                    } catch (RuntimeException ignored) {
                        continue;
                    }
                    if (!date.isBefore(start)) {
                        int index = (int) ChronoUnit.DAYS.between(start, date);
                        if (index >= 0 && index < historyDays && !daySeen[index]) {
                            daySeen[index] = true;
                            coveredDays++;
                        }
                    }
                    if ("OUT".equals(item.direction())) {
                        if (lastOutDate == null || date.isAfter(lastOutDate)) lastOutDate = date;
                        if (!date.isBefore(start)) {
                            int index = (int) ChronoUnit.DAYS.between(start, date);
                            if (index >= 0 && index < historyDays) {
                                history[index] += Math.max(0, units(item.quantityScaled()));
                            }
                        }
                    }
                }
                ledgerOffset += PAGE;
                if (page.rows().isEmpty() || ledgerOffset >= page.total() || ledgerOffset > MAX_LEDGER_ROWS) {
                    break;
                }
            }
            // 覆盖天数：历史窗口内"有 ledger 记录"的日数（含 IN/OUT/调整），不再额外查询：
            // 用"窗口内出现 OUT 的天数 + 窗口外无记录"作保守近似 —— 有 OUT 即有记录；
            // 全无记录时 coveredDays=0 → 质量告警覆盖率不足（如实）。
            BigDecimal unitCost = null;
            if (costVisible && row.costQuantityScaled() > 0) {
                unitCost = BigDecimal.valueOf(row.costAmountMinor(), 2)
                        .divide(BigDecimal.valueOf(row.costQuantityScaled(), 4), 2, RoundingMode.HALF_UP);
            }
            boolean goodsOk = skuGoods.get(row.skuId()) == null
                    || Boolean.TRUE.equals(goodsActive.get(skuGoods.get(row.skuId())));
            Integer daysSinceLastSale = lastOutDate == null ? null
                    : (int) Math.max(0, ChronoUnit.DAYS.between(lastOutDate, today));
            Double leadMean = null, leadSigma = null; // 正式模型无供应商交货统计：如实缺失
            var facts = new DecisionFacts.Facts(units(row.reservedScaled()), goodsOk, daysSinceLastSale,
                    lastPurchasePrice(pricesBySku.get(skuCode), orderDateBySku.get(skuCode)),
                    leadMean, leadSigma, coveredDays, historyDays,
                    !row.status().contains("COST_MISMATCH"));
            inputs.add(new InventoryIntelligence.Input(skuCode, warehouseName, history,
                    units(row.onHandScaled()), incoming.getOrDefault(key, 0), 7, 2.0, 1, 1,
                    unitCost, supplierBySku.getOrDefault(skuCode, ""), units(row.pendingInspectionScaled()),
                    units(row.damagedScaled()), units(row.unsaleableScaled()),
                    priceChangePct(pricesBySku.get(skuCode))));
            factsByKey.put(key, facts);
            skuIds.putIfAbsent(skuCode, row.skuId());
            warehouseIds.putIfAbsent(warehouseName, row.warehouseId());
            unitIds.putIfAbsent(skuCode, unitBySku.getOrDefault(row.skuId(), 0L));
        }

        // ABC 分级：按成本池金额（COST 可见时），累计 70/90 分级
        if (costVisible) {
            var bySku = new LinkedHashMap<String, Long>();
            for (var row : rows) {
                bySku.merge(row.skuCode(), row.costAmountMinor(), Long::sum);
            }
            long totalValue = bySku.values().stream().mapToLong(Long::longValue).sum();
            var sorted = bySku.entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed()).toList();
            long cumulative = 0;
            for (var entry : sorted) {
                double before = totalValue == 0 ? 0 : cumulative * 100.0 / totalValue;
                cumulative += entry.getValue();
                classifications.put(entry.getKey(), before < 70 ? "A" : before < 90 ? "B" : "C");
            }
        } else {
            for (var row : rows) classifications.put(row.skuCode(), "未分级");
        }

        // 供应商 partyId 映射（采纳采购草稿用）
        for (var order : trade.orders().searchVisible(operatorId, "PURCHASE", null, null, null,
                null, null, null, null, 0, 100_000)) {
            String supplier = parties.getOrDefault(order.partyId(), "");
            if (!supplier.isBlank()) partyIds.putIfAbsent(supplier, order.partyId());
        }
        return new Built(inputs, factsByKey, classifications, today, skuIds, warehouseIds,
                partyIds, unitIds);
    }

    private BigDecimal lastPurchasePrice(List<BigDecimal> prices, LocalDate ignored) {
        if (prices == null || prices.isEmpty()) return null;
        return prices.getLast();
    }

    private Double priceChangePct(List<BigDecimal> prices) {
        if (prices == null || prices.size() < 2) return 0.0;
        var sorted = new ArrayList<>(prices);
        sorted.sort(Comparator.naturalOrder());
        BigDecimal median = sorted.get(sorted.size() / 2);
        BigDecimal latest = prices.getLast();
        if (median.signum() <= 0) return 0.0;
        return latest.subtract(median).divide(median, 4, RoundingMode.HALF_UP).doubleValue();
    }

    private static int units(long scaled) {
        return (int) Math.round(scaled / 10_000.0);
    }

    private boolean costVisible() {
        try {
            return trade.inventoryAccessService() != null
                    && trade.inventoryAccessService().can(operatorId, InventoryAction.COST);
        } catch (RuntimeException denied) {
            return false;
        }
    }

    private void require(TradeModule module, TradeOperation operation) {
        try {
            trade.authorization().require(operatorId, module, operation);
        } catch (TradeAccessDeniedException error) {
            throw new AccessDeniedException(ErrorCode.MODULE_DENIED, error.getMessage());
        }
    }
}

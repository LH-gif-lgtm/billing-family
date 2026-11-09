package com.billing.trade.service;

import com.billing.trade.repository.TradeInventoryReconcileRepository;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.security.InventoryAction;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Independent inventory reconciler. It starts from separate ledger, cost-entry, layer,
 * progress, move, quality and transit facts; it never calls the balance or cost-pool
 * algorithms it is checking. Read-only: it reports differences and never adjusts data.
 */
public final class TradeInventoryReconcileService {

    public record Check(String code, String status, long expected, long actual, String detail) {
    }

    public record Report(String status, LocalDateTime generatedAt, List<Check> checks) {
        public long differences() {
            return checks.stream().filter(c -> "DIFFERENCE".equals(c.status())).count();
        }
        public long unverified() {
            return checks.stream().filter(c -> "UNVERIFIED".equals(c.status())).count();
        }
    }

    private final TradeStockRepository stock;
    private final TradeInventoryReconcileRepository facts;
    private final TradeInventoryAccessService access;

    public TradeInventoryReconcileService(TradeStockRepository stock,
                                          TradeInventoryReconcileRepository facts,
                                          TradeInventoryAccessService access) {
        this.stock = stock;
        this.facts = facts;
        this.access = access;
    }

    public Report run(long operatorId) {
        return access.readStable(operatorId, () -> {
            access.requireGlobalCostScope(operatorId);
            List<Check> checks = stock.read(connection -> checks(connection, true));
            boolean difference = checks.stream().anyMatch(c -> "DIFFERENCE".equals(c.status()));
            return new Report(difference ? "DIFFERENCE" : "PASS", LocalDateTime.now(), checks);
        });
    }

    private List<Check> checks(java.sql.Connection connection, boolean includeCost) {
        List<Check> result = new ArrayList<>();
        List<TradeInventoryReconcileRepository.BalanceFact> balances =
                facts.balances(connection);
        Map<String, Long> balanceBySkuWarehouse = new HashMap<>();
        for (var fact : balances) {
            balanceBySkuWarehouse.put(key(fact.skuId(), fact.warehouseId()),
                    fact.balanceScaled());
            result.add(new Check("BALANCE_LEDGER_NET", equal(fact.balanceScaled(),
                    fact.ledgerNetScaled()), fact.balanceScaled(), fact.ledgerNetScaled(),
                    "SKU " + fact.skuId() + " × 仓库 " + fact.warehouseId()
                            + "：结存必须等于流水净额。"));
        }
        for (var orphan : facts.orphanLedger(connection)) {
            result.add(new Check("ORPHAN_LEDGER", "DIFFERENCE", 0,
                    orphan.ledgerNetScaled(), "SKU " + orphan.skuId() + " × 仓库 "
                            + orphan.warehouseId() + " 有流水但没有结存行。"));
        }

        Map<String, TradeInventoryReconcileRepository.PoolFact> pools = new HashMap<>();
        if (includeCost) {
        for (var pool : facts.pools(connection)) {
            pools.put(key(pool.skuId(), pool.warehouseId()), pool);
            long balance = balanceBySkuWarehouse.getOrDefault(
                    key(pool.skuId(), pool.warehouseId()), 0L);
            result.add(new Check("COST_POOL_QUANTITY", equal(balance,
                    pool.poolQuantityScaled()), balance, pool.poolQuantityScaled(),
                    "成本池数量必须等于库存结存数量。"));
            result.add(new Check("COST_POOL_ENTRY_NET", equal(pool.poolAmountMinor(),
                    pool.entryNetAmountMinor()), pool.poolAmountMinor(),
                    pool.entryNetAmountMinor(), "成本池金额必须等于有效成本分录净额。"));
        }
        for (var balance : balances) {
            if (balance.balanceScaled() == 0) {
                continue;
            }
            String key = key(balance.skuId(), balance.warehouseId());
            if (!pools.containsKey(key)) {
                result.add(new Check("COST_POOL_MISSING", "DIFFERENCE",
                        balance.balanceScaled(), 0,
                        "有库存但没有成本池：SKU " + balance.skuId() + " × 仓库 "
                                + balance.warehouseId()));
            }
        }

        }
        Map<String, TradeInventoryReconcileRepository.LayerFact> layers = new HashMap<>();
        if (includeCost) {
        for (var layer : facts.layers(connection)) {
            layers.put(key(layer.skuId(), layer.warehouseId()), layer);
        }
        for (var entry : layers.entrySet()) {
            var pool = pools.get(entry.getKey());
            if (pool == null) {
                result.add(new Check("COST_LAYER_ORPHAN", "DIFFERENCE", 0,
                        entry.getValue().layerAmountMinor(), "有成本层但没有成本池。"));
                continue;
            }
            if (!"FIFO".equals(pool.algorithm())) {
                continue;
            }
            result.add(new Check("COST_LAYER_QUANTITY", equal(pool.poolQuantityScaled(),
                    entry.getValue().layerQuantityScaled()), pool.poolQuantityScaled(),
                    entry.getValue().layerQuantityScaled(),
                    "FIFO 打开层数量必须等于成本池数量。"));
            result.add(new Check("COST_LAYER_AMOUNT", equal(pool.poolAmountMinor(),
                    entry.getValue().layerAmountMinor()), pool.poolAmountMinor(),
                    entry.getValue().layerAmountMinor(),
                    "FIFO 打开层金额必须等于成本池金额。"));
        }

        }
        Map<Long, long[]> moves = new HashMap<>();
        for (var move : facts.moves(connection)) {
            long[] values = moves.computeIfAbsent(move.parentLineId(), id -> new long[5]);
            int index = switch (move.moveType()) {
                case "SHIP" -> 0;
                case "RECEIVE" -> 1;
                case "ISSUE" -> 2;
                case "RETURN" -> 3;
                case "SCRAP" -> 4;
                default -> -1;
            };
            if (index >= 0) {
                values[index] = Math.addExact(values[index], move.quantityScaled());
            }
        }
        for (var progress : facts.progress(connection)) {
            long[] actual = moves.getOrDefault(progress.documentLineId(), new long[5]);
            result.add(new Check("PROGRESS_SHIP", equal(progress.shipped(), actual[0]),
                    progress.shipped(), actual[0], "行 " + progress.documentLineId()));
            result.add(new Check("PROGRESS_RECEIVE", equal(progress.received(), actual[1]),
                    progress.received(), actual[1], "行 " + progress.documentLineId()));
            result.add(new Check("PROGRESS_ISSUE", equal(progress.issued(), actual[2]),
                    progress.issued(), actual[2], "行 " + progress.documentLineId()));
            result.add(new Check("PROGRESS_RETURN", equal(progress.returned(), actual[3]),
                    progress.returned(), actual[3], "行 " + progress.documentLineId()));
            result.add(new Check("PROGRESS_SCRAP", equal(progress.scrapped(), actual[4]),
                    progress.scrapped(), actual[4], "行 " + progress.documentLineId()));
        }
        long orphanMoves = facts.movesWithoutProgress(connection);
        result.add(new Check("MOVE_WITHOUT_PROGRESS", orphanMoves == 0 ? "PASS" : "DIFFERENCE",
                0, orphanMoves, "每次移动必须有行进度。"));

        for (var quality : facts.qualities(connection)) {
            result.add(new Check("QUALITY_SCRAP_LIMIT",
                    quality.activeScrapScaled() <= quality.qualityScaled()
                            ? "PASS" : "DIFFERENCE",
                    quality.qualityScaled(), quality.activeScrapScaled(),
                    "质量记录 " + quality.qualityId() + "：累计报损不得超过质量数量。"));
        }
        for (var scrap : facts.qualityScrapDocuments(connection)) {
            result.add(new Check("QUALITY_SCRAP_DOCUMENT", equal(scrap.scrapScaled(),
                    scrap.documentScaled()), scrap.scrapScaled(), scrap.documentScaled(),
                    "质量报损记录 " + scrap.scrapId() + " 与单据总数量必须一致。"));
        }

        Map<Long, Long> transitBalance = new HashMap<>();
        for (var fact : facts.transitBalances(connection)) {
            transitBalance.put(fact.skuId(), fact.quantityScaled());
        }
        Map<Long, Long> openTransit = new HashMap<>();
        Set<Long> transferSkus = new HashSet<>();
        for (var line : facts.transferLines(connection)) {
            transferSkus.add(line.skuId());
        }
        for (var progress : facts.progress(connection)) {
            long open = progress.shipped() - progress.received();
            if (open > 0) {
                // Parent line to SKU is resolved from the transfer-line map below.
                openTransit.merge(progress.documentLineId(), open, Long::sum);
            }
        }
        for (var line : facts.transferLines(connection)) {
            Long open = openTransit.get(line.lineId());
            if (open != null) {
                transitBalance.merge(line.skuId(), -open, Long::sum);
            }
        }
        for (var entry : transitBalance.entrySet()) {
            result.add(new Check("TRANSIT_BALANCE", entry.getValue() == 0
                    ? "PASS" : "DIFFERENCE", 0, entry.getValue(),
                    "SKU " + entry.getKey() + " 在途仓余额必须等于未调入进度。"));
        }

        if (includeCost) {
            long missingCost = facts.ledgerWithoutCostEntry(connection);
            result.add(new Check("LEDGER_COST_ENTRY", missingCost == 0 ? "PASS" : "DIFFERENCE",
                    0, missingCost, "每条库存流水必须有有效成本分录。"));
        } else {
            result.add(new Check("COST_PERMISSION", "UNVERIFIED", 0, 0,
                    "当前身份没有库存成本查看权限，成本复算未执行。"));
        }
        return result;
    }

    private static String equal(long expected, long actual) {
        return expected == actual ? "PASS" : "DIFFERENCE";
    }

    private static String key(long skuId, long warehouseId) {
        return skuId + ":" + warehouseId;
    }
}

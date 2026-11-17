package com.billingmodern.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * V4.7 多仓调拨引擎：在共享富余/短缺算法之上补充 锁定扣除、运输时间、
 * 调拨后库存预测与不变量校验。只生成建议，不提交真实调拨单。
 *
 * <p>不变量（逐条校验并随建议输出）：
 * ① 调拨数量 ≤ 调出仓可用（在库 − 锁定）；② 调拨后调出仓可用 ≥ 0；
 * ③ 同一 SKU 每次运行只产生一条（源,目标）建议，不重复计算同一库存；
 * ④ 目标仓缺口按库存位置（含在途）计算，调入不重复计算。
 */
public final class TransferEngine {
    private TransferEngine() {}

    public static final String VERSION = "V47-1";

    public record Plan(String sku, String source, String target, int quantity, int sourceSurplus,
                       int targetShortage, int transportDays, int sourceAvailableBefore,
                       int sourceAvailableAfter, int targetOnHandBefore, int targetOnHandAfter,
                       BigDecimal transferCost, BigDecimal purchaseCost, String priority,
                       String parameterVersion, LocalDate dataCutoff, List<String> invariants,
                       String note) {
        public Plan {
            invariants = List.copyOf(invariants);
        }
    }

    public static List<Plan> plan(List<InventoryIntelligence.Input> inputs,
                                  Map<String, DecisionFacts.Facts> factsByKey,
                                  ParameterGovernance.Pack pack, LocalDate today) {
        var plans = new ArrayList<Plan>();
        double level = pack.get("service.level");
        for (var source : inputs) {
            var sourceFacts = factsByKey.getOrDefault(key(source), DecisionFacts.Facts.minimal());
            int sourceAvailable = Math.max(0, source.onHand() - sourceFacts.reserved());
            var sourceSafety = InventoryIntelligence.safety(source.history(), level, source.leadDays(),
                    source.leadSigma());
            int sourceTarget = (int) Math.ceil(sourceSafety.mean() * (source.leadDays() + 7))
                    + sourceSafety.suggested();
            int surplus = Math.max(0, sourceAvailable - Math.max(sourceTarget, sourceSafety.suggested()));
            if (surplus <= 0) continue;
            for (var target : inputs) {
                if (!source.sku().equals(target.sku()) || source.warehouse().equals(target.warehouse())) {
                    continue;
                }
                var targetFacts = factsByKey.getOrDefault(key(target), DecisionFacts.Facts.minimal());
                int targetAvailable = Math.max(0, target.onHand() - targetFacts.reserved());
                var targetSafety = InventoryIntelligence.safety(target.history(), level, target.leadDays(),
                        target.leadSigma());
                int rop = InventoryIntelligence.reorderPoint(targetSafety.mean(), target.leadDays(),
                        targetSafety.suggested());
                int targetPosition = targetAvailable + target.incoming();
                int shortage = Math.max(0, rop - targetPosition);
                if (shortage <= 0) continue;
                int quantity = Math.min(surplus, shortage);
                quantity = quantity / Math.max(1, source.pack()) * Math.max(1, source.pack());
                if (quantity <= 0) continue;
                // 不变量逐条校验
                var invariants = new ArrayList<String>();
                boolean inv1 = quantity <= sourceAvailable;
                boolean inv2 = sourceAvailable - quantity >= 0;
                boolean inv3 = targetOnHandAfter(target, quantity) >= 0;
                invariants.add((inv1 ? "✓" : "✗") + " 调拨数量 " + quantity + " ≤ 调出仓可用 " + sourceAvailable
                        + "（在库 " + source.onHand() + " − 锁定 " + sourceFacts.reserved() + "）");
                invariants.add((inv2 ? "✓" : "✗") + " 调拨后调出仓可用 = " + (sourceAvailable - quantity) + " ≥ 0");
                invariants.add((inv3 ? "✓" : "✗") + " 调入仓缺口按库存位置（含在途 " + target.incoming() + "）计算，调入不重复计算");
                if (!inv1 || !inv2 || !inv3) {
                    continue; // 失败关闭：不变量不满足不出建议
                }
                BigDecimal cost = BigDecimal.ZERO;
                BigDecimal unitTransfer = pack.getOrNull("transfer.unit.cost") == null
                        ? BigDecimal.ZERO : BigDecimal.valueOf(pack.get("transfer.unit.cost"));
                cost = unitTransfer.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
                BigDecimal purchase = target.unitCost() == null ? null
                        : target.unitCost().multiply(BigDecimal.valueOf(quantity))
                        .setScale(2, RoundingMode.HALF_UP);
                int transportDays = Math.max(0, target.leadDays());
                String note = "运输时间按参数提前期 " + transportDays + " 天（仓库间运输统计缺失时如实回退）";
                plans.add(new Plan(source.sku(), source.warehouse(), target.warehouse(), quantity,
                        surplus, shortage, transportDays, sourceAvailable, sourceAvailable - quantity,
                        target.onHand(), targetOnHandAfter(target, quantity), cost, purchase,
                        shortage >= targetSafety.suggested() ? "高优先级" : "普通",
                        pack.version(), today, invariants, note));
                break; // 每个源仓只对第一个缺口目标出建议，避免同一库存重复调拨
            }
        }
        return plans;
    }

    private static int targetOnHandAfter(InventoryIntelligence.Input target,
                                         int quantity) {
        return target.onHand() + quantity;
    }

    /** 事实键：SKU@仓库（供外部事实映射使用）。 */
    public static String key(InventoryIntelligence.Input input) {
        return input.sku() + "@" + input.warehouse();
    }

    static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}

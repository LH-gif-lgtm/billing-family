package com.billingmodern.inventory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * V4.7 智能库存引擎门面：把 数据质量 / 动态安全库存 / 补货 / 预测 / 异常 / 健康
 * 组装为单条"可解释建议"，并输出调拨计划。算法版本统一登记，输入摘要用于追溯。
 */
public final class DecisionEngines {
    private DecisionEngines() {}

    /** 算法版本：任何公式/规则语义变化必须升级该版本（进入决策追溯）。 */
    public static final String ALGORITHM_VERSION = "V47-1";

    public record Advice(String sku, String warehouse, DecisionFacts.Quality quality,
                         SafetyEngine.Result safety, ReplenishmentEngine.Result replenishment,
                         ForecastEngine.Result forecast, List<AnomalyEngine.Anomaly> anomalies,
                         HealthEngine.Health health, String inputDigest, String classification) {
        public Advice {
            anomalies = List.copyOf(anomalies);
        }
    }

    public static Advice advise(InventoryIntelligence.Input input,
                                DecisionFacts.Facts facts, String classification,
                                ParameterGovernance.Pack pack, LocalDate today) {
        var quality = DecisionFacts.assess(input, facts);
        var safety = SafetyEngine.compute(input, facts, classification, pack, today);
        var replenishment = ReplenishmentEngine.compute(input, facts, classification, pack, today);
        var forecast = ForecastEngine.compute(input, facts, pack, today);
        var anomalies = AnomalyEngine.detect(input, facts, pack, today);
        var health = HealthEngine.compute(input, facts, classification, pack, today);
        return new Advice(input.sku(), input.warehouse(), quality, safety, replenishment, forecast,
                anomalies, health, DecisionTrace.digest(input), classification);
    }

    public static List<TransferEngine.Plan> planTransfers(
            List<InventoryIntelligence.Input> inputs,
            Map<String, DecisionFacts.Facts> factsByKey, ParameterGovernance.Pack pack,
            LocalDate today) {
        return TransferEngine.plan(inputs, factsByKey, pack, today);
    }

    /** 大批量计算（性能验收用）：全量建议 + 调拨，单次遍历。 */
    public static List<Advice> adviseAll(List<InventoryIntelligence.Input> inputs,
                                         Map<String, DecisionFacts.Facts> factsByKey,
                                         java.util.function.UnaryOperator<String> classificationOf,
                                         ParameterGovernance.Pack pack, LocalDate today) {
        var advice = new ArrayList<Advice>(inputs.size());
        for (var input : inputs) {
            advice.add(advise(input,
                    factsByKey.getOrDefault(TransferEngine.key(input), DecisionFacts.Facts.minimal()),
                    classificationOf == null ? null : classificationOf.apply(input.sku()), pack, today));
        }
        return advice;
    }
}

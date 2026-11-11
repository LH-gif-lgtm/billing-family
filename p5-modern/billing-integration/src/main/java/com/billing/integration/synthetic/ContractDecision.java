package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 契约验证用简化决策（非 R10 完整引擎）：证明输入协议可驱动预测/补货/风险。 */
public final class ContractDecision {
    private ContractDecision() {}

    public static double averageDaily(int[] history) {
        return history.length == 0 ? 0 : java.util.Arrays.stream(history).average().orElse(0);
    }

    public static int safetyStock(DecisionInput input, double serviceFactor) {
        int window = Math.min(90, input.history().length);
        if (window < 7) return 20;
        int[] tail = java.util.Arrays.copyOfRange(input.history(), input.history().length - window,
                input.history().length);
        double mean = averageDaily(tail);
        double variance = 0;
        for (int value : tail) variance += (value - mean) * (value - mean);
        double sigma = Math.sqrt(variance / Math.max(1, window - 1));
        return (int) Math.ceil(serviceFactor * sigma * Math.sqrt(input.leadDays()));
    }

    public static ReplenishmentSuggestion replenish(DecisionInput input, boolean costVisible) {
        int safety = safetyStock(input, 1.65);
        int ip = input.onHand() + input.incoming();
        int rop = (int) Math.ceil(averageDaily(input.history()) * input.leadDays()) + safety;
        int quantity = 0;
        if (ip < rop) {
            int target = (int) Math.ceil(averageDaily(input.history()) * (input.leadDays() + 7)) + safety;
            int needed = Math.max(0, target - ip);
            int pack = Math.max(1, input.pack());
            quantity = (int) Math.ceil(needed / (double) pack) * pack;
            if (quantity < input.moq()) quantity = (int) Math.ceil(input.moq() / (double) pack) * pack;
            quantity = Math.min(quantity, Math.max(0, 2000 - input.onHand()));
        }
        BigDecimal capital = quantity == 0 || !costVisible || input.unitCost() == null ? null
                : input.unitCost().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
        String priority = quantity == 0 ? "暂不补货" : ip < safety ? "紧急补货" : "普通补货";
        return new ReplenishmentSuggestion(input.sku(), input.warehouse(), ip, safety, quantity, capital,
                input.supplier(), priority);
    }

    public static ForecastView forecast(DecisionInput input, int horizon) {
        int[] history = input.history();
        int window = Math.min(7, history.length);
        double daily = window == 0 ? 0 : java.util.Arrays.stream(
                java.util.Arrays.copyOfRange(history, history.length - window, history.length))
                .average().orElse(0);
        int total = (int) Math.round(daily * horizon);
        double mae = 0;
        int points = 0;
        for (int t = Math.max(window, history.length - 14); t < history.length; t++) {
            double predicted = java.util.Arrays.stream(java.util.Arrays.copyOfRange(history, t - window, t))
                    .average().orElse(0);
            mae += Math.abs(predicted - history[t]);
            points++;
        }
        mae = points == 0 ? 0 : mae / points;
        return new ForecastView(input.sku(), input.warehouse(), horizon, total, "移动平均 7 天", mae,
                history.length < 14 ? "历史不足" : "契约演示");
    }
}

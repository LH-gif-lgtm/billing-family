package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.DecisionInput;
import com.billing.integration.synthetic.ContractDecision;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R11 适配器与决策输入的合成微基准；不代表真实生产性能。 */
class IntegrationPerformanceTest {
    private static double percentile(List<Long> values, double p) {
        var sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int index = (int) Math.ceil(p * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, index)));
    }

    @Test void tenThousandDecisionInputsStayWithinBounds() {
        int count = 10_000;
        var inputs = new ArrayList<DecisionInput>(count);
        for (int i = 0; i < count; i++) {
            int[] history = new int[180];
            for (int day = 0; day < history.length; day++) {
                history[day] = (int) Math.max(0, Math.round(5 + 2.5 * Math.sin((day + i) / 11.0)
                        + (day % 7 == 5 ? 4 : 0)));
            }
            inputs.add(new DecisionInput("SKU-" + (i % 8), i % 2 == 0 ? "A · 星港主仓" : "B · 云桥分仓",
                    history, 20 + i % 60, i % 3 * 5, 5 + i % 3 * 4, 1.5, 10, 5,
                    BigDecimal.valueOf(10 + i % 30), "北屿物料"));
        }
        var runs = new ArrayList<Long>();
        int safetySum = 0, quantitySum = 0;
        for (int repeat = 0; repeat < 3; repeat++) {
            long start = System.nanoTime();
            for (var input : inputs) {
                safetySum += ContractDecision.safetyStock(input, 0.95);
                quantitySum += ContractDecision.replenish(input, true).suggestedQuantity();
                ContractDecision.forecast(input, 30);
            }
            runs.add((System.nanoTime() - start) / 1_000_000);
        }
        System.out.println("PERF integration-10k runs=" + runs + " p50=" + percentile(runs, 0.50)
                + "ms p95=" + percentile(runs, 0.95) + "ms");
        assertTrue(safetySum > 0);
        assertTrue(quantitySum > 0);
        assertTrue(percentile(runs, 0.95) < 20_000, "万级决策输入超过 20 秒");
    }

    @Test void adapterQueriesAreFastAtCurrentScale() {
        var world = new SyntheticWorld();
        var sessions = new SyntheticSessions.Store();
        sessions.switchTo(SyntheticSessions.identities().getFirst());
        var adapters = new SyntheticAdapters(world, sessions);
        long start = System.nanoTime();
        for (int i = 0; i < 2_000; i++) {
            adapters.new InventoryAdapter().balances(com.billing.integration.contract.Contracts.BusinessQuery.all());
            adapters.new PurchaseAdapter().search(com.billing.integration.contract.Contracts.BusinessQuery.all());
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        System.out.println("PERF integration-adapter-2000x2 " + ms + " ms");
        assertTrue(ms < 10_000, "适配器查询过慢：" + ms);
    }
}

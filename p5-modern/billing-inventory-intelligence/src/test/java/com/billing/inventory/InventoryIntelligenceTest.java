package com.billingmodern.inventory;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R12-02 共享算法金标准与跨模块一致性。 */
class InventoryIntelligenceTest {
    private static final int[] ALT = alternating(30);

    private static int[] alternating(int days) {
        int[] series = new int[days];
        for (int i = 0; i < days; i++) series[i] = i % 2 == 0 ? 8 : 12;
        return series;
    }

    private static InventoryIntelligence.Input input(int[] history) {
        return new InventoryIntelligence.Input("SKU-01", "A · 星港主仓", history, 20, 5,
                16, 1.5, 10, 5, new BigDecimal("12.00"), "北屿物料");
    }

    @Test void zTableMatchesStandardNormal() {
        assertEquals(1.2816, InventoryIntelligence.z(0.90), 0.0002);
        assertEquals(1.6449, InventoryIntelligence.z(0.95), 0.0002);
        assertEquals(1.9600, InventoryIntelligence.z(0.975), 0.0002);
        assertEquals(2.3263, InventoryIntelligence.z(0.99), 0.0002);
        assertEquals(0.0, InventoryIntelligence.z(0.5), 1e-9);
    }

    @Test void safetyStockGoldenCases() {
        var modelB = InventoryIntelligence.safety(ALT, 0.95, 16, 0);
        assertEquals("B · 需求波动", modelB.model());
        assertEquals(10.0, modelB.mean(), 1e-9);
        assertEquals(Math.sqrt(120.0 / 29), modelB.sigma(), 1e-9);
        assertEquals(14, modelB.suggested());
        int[] constant = new int[30];
        java.util.Arrays.fill(constant, 10);
        var modelC = InventoryIntelligence.safety(constant, 0.95, 9, 2);
        assertEquals("C · 需求与提前期共同波动", modelC.model());
        assertEquals(33, modelC.suggested());
        var fallback = InventoryIntelligence.safety(new int[]{5, 7, 9}, 0.95, 9, 1);
        assertEquals("A · 固定安全库存", fallback.model());
        assertEquals(20, fallback.suggested());
        assertFalse(fallback.sufficient());
    }

    @Test void reorderAndPurchaseConstraints() {
        assertEquals(125, InventoryIntelligence.reorderPoint(10.2, 9, 33));
        assertEquals(72, InventoryIntelligence.purchaseQuantity(100, 30, 20, 6));
        assertEquals(0, InventoryIntelligence.purchaseQuantity(10, 40, 20, 6));
        assertEquals(20, InventoryIntelligence.purchaseQuantity(10, 7, 20, 10));
    }

    @Test void forecastBacktestUsesOnlyPastData() {
        int[] series = new int[60];
        java.util.Arrays.fill(series, 0, 46, 5);
        java.util.Arrays.fill(series, 46, 60, 100);
        var result = InventoryIntelligence.forecast(input(series), 7, "自动选择");
        assertTrue(result.backtest().valid());
        assertTrue(result.backtest().bias() < 0, "跳升后预测必须低于实际");
        assertEquals(7, result.dailyValues().length);
        int[] zero = new int[60];
        var zeroForecast = InventoryIntelligence.forecast(input(zero), 30, "自动选择");
        assertEquals(0, zeroForecast.total());
        assertEquals("无有效需求历史", zeroForecast.sufficiency());
        assertTrue(Double.isNaN(InventoryIntelligence.backtest("移动平均", zero).wape()));
    }

    @Test void seasonalModelChosenOnlyWithEnoughHistory() {
        int[] pattern = {10, 10, 10, 10, 10, 30, 0};
        int[] series = new int[70];
        for (int i = 0; i < series.length; i++) series[i] = pattern[i % 7];
        assertEquals("季节朴素", InventoryIntelligence.chooseModel(series));
        assertEquals(80, InventoryIntelligence.forecast(input(series), 7, "自动选择").total());
        assertEquals("移动平均", InventoryIntelligence.chooseModel(java.util.Arrays.copyOf(series, 40)));
    }

    @Test void replenishmentRespectsPackMoqAndCapacity() {
        var suggestion = InventoryIntelligence.replenish(input(ALT), 0.95, 2000);
        assertTrue(suggestion.quantity() >= 0);
        if (suggestion.quantity() > 0) {
            assertEquals(0, suggestion.quantity() % 5);
            assertTrue(suggestion.quantity() >= 10);
        }
        var capped = InventoryIntelligence.replenish(new InventoryIntelligence.Input("SKU-02", "B", ALT,
                20, 5, 16, 1.5, 10, 5, new BigDecimal("10.00"), "北屿物料"), 0.95, 100);
        assertEquals(75, capped.quantity());
        assertTrue(capped.note().contains("容量"));
    }

    @Test void transfersConserveSourceSafetyAndSkipSameWarehouse() {
        var source = new InventoryIntelligence.Input("SKU-01", "A", ALT, 300, 0, 16, 1.5,
                10, 5, new BigDecimal("12.00"), "北屿物料");
        var target = new InventoryIntelligence.Input("SKU-01", "B", ALT, 0, 0, 16, 1.5,
                10, 5, new BigDecimal("12.00"), "北屿物料");
        var transfers = InventoryIntelligence.transfers(List.of(source, target), 0.95, new BigDecimal("1.50"));
        assertFalse(transfers.isEmpty());
        var transfer = transfers.getFirst();
        assertTrue(transfer.quantity() > 0);
        assertTrue(transfer.quantity() <= transfer.sourceSurplus());
        assertNotEquals(transfer.source(), transfer.target());
        var sameWarehouse = InventoryIntelligence.transfers(List.of(source), 0.95, new BigDecimal("1.50"));
        assertTrue(sameWarehouse.isEmpty());
    }

    @Test void riskAndCapitalUseSameInputs() {
        var inputs = List.of(input(ALT), new InventoryIntelligence.Input("SKU-02", "B", ALT, 0, 0,
                16, 1.5, 10, 5, null, "澄禾包装"));
        var risks = InventoryIntelligence.risks(inputs, 0.95, true);
        assertFalse(risks.isEmpty());
        var ids = new java.util.HashSet<String>();
        risks.forEach(risk -> assertTrue(ids.add(risk.id())));
        var capital = InventoryIntelligence.capital(inputs, 0.95, new BigDecimal("1.50"));
        assertTrue(capital.totalValue().signum() > 0);
        assertFalse(capital.abc().isEmpty());
        assertEquals(1.0, capital.abc().stream().mapToDouble(InventoryIntelligence.Abc::share).sum(), 1e-9);
    }

    @Test void snapshotIsDeterministicAndMutableInputIsIsolated() {
        int[] history = ALT.clone();
        var input = input(history);
        history[0] = 999;
        assertNotEquals(999, input.historyCopy()[0], "输入必须复制历史数组");
        var first = InventoryIntelligence.snapshot(List.of(input), 0.95, 30, 2000, BigDecimal.ONE);
        var second = InventoryIntelligence.snapshot(List.of(input), 0.95, 30, 2000, BigDecimal.ONE);
        assertEquals(first.risks().size(), second.risks().size());
        assertEquals(first.suggestions().getFirst().quantity(), second.suggestions().getFirst().quantity());
        assertEquals(first.forecasts().getFirst().total(), second.forecasts().getFirst().total());
    }
}

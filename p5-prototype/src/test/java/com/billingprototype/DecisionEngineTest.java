package com.billingprototype;

import static com.billingprototype.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** P5-R10：安全库存/预测/补货/调拨/资金 的数学金标准、业务不变量与权限负向测试。 */
class DecisionEngineTest {
    private final SyntheticSessionProvider session = new SyntheticSessionProvider();
    private final SyntheticBusinessRepository repo = open(Role.ADMIN);

    private SyntheticBusinessRepository open(Role role) {
        session.switchTo(role);
        return new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), session);
    }

    private static void buildSeries(int count) {
        new ArrayList<int[]>(count);
    }

    private static int[] alternating(int days) {
        int[] series = new int[days];
        for (int i = 0; i < days; i++) series[i] = i % 2 == 0 ? 8 : 12;
        return series;
    }

    @Test void zValuesMatchStandardNormalTable() {
        assertEquals(1.2816, DecisionMath.z(0.90), 0.0002);
        assertEquals(1.6449, DecisionMath.z(0.95), 0.0002);
        assertEquals(1.9600, DecisionMath.z(0.975), 0.0002);
        assertEquals(2.3263, DecisionMath.z(0.99), 0.0002);
        assertThrows(IllegalArgumentException.class, () -> DecisionMath.z(1.0));
        assertThrows(IllegalArgumentException.class, () -> DecisionMath.z(0));
    }

    @Test void safetyStockModelBMatchesHandCalculation() {
        // 30 天交替 8/12：均值 10，样本方差 120/29 → 标准差 2.03419；
        // L=16，Z=1.64485 → SS = ceil(1.64485×2.03419×4) = ceil(13.384) = 14。
        var result = DecisionMath.safetyStock(alternating(30), 0.95, 16, 0, null);
        assertEquals("B · 需求波动", result.model());
        assertEquals(10.0, result.meanDaily(), 1e-9);
        assertEquals(Math.sqrt(120.0 / 29), result.sigmaDaily(), 1e-9);
        assertEquals(14, result.suggested());
        assertTrue(result.sufficient());
    }

    @Test void safetyStockModelCMatchesHandCalculation() {
        // 30 天恒定 10：σd=0，d̄=10，L=9，σL=2，Z=1.64485
        // SS = ceil(1.64485×sqrt(0+100×4)) = ceil(32.897) = 33。
        int[] series = new int[30];
        java.util.Arrays.fill(series, 10);
        var result = DecisionMath.safetyStock(series, 0.95, 9, 2, null);
        assertEquals("C · 需求与提前期共同波动", result.model());
        assertEquals(33, result.suggested());
    }

    @Test void safetyStockFallsBackWhenSampleInsufficient() {
        var result = DecisionMath.safetyStock(new int[]{5, 7, 9}, 0.95, 9, 1, null);
        assertEquals("A · 固定安全库存", result.model());
        assertEquals(20, result.suggested());
        assertFalse(result.sufficient());
        assertTrue(result.note().contains("样本不足"));
        var intermittent = new int[60];
        intermittent[0] = 4;
        intermittent[30] = 6;
        var sparse = DecisionMath.safetyStock(intermittent, 0.95, 9, 1, null);
        assertEquals("A · 固定安全库存", sparse.model());
    }

    @Test void reorderPointAndPurchaseQuantityFollowConstraints() {
        assertEquals(125, DecisionMath.reorderPoint(10.2, 9, 33));
        assertEquals(72, DecisionMath.purchaseQuantity(100, 30, 20, 6));
        assertEquals(0, DecisionMath.purchaseQuantity(10, 40, 20, 6));
        assertEquals(20, DecisionMath.purchaseQuantity(10, 7, 20, 10));
        assertEquals(0, DecisionMath.purchaseQuantity(0, 100, 20, 6));
        assertEquals(0.0, DecisionMath.z(0.5), 1e-9);
    }

    @Test void forecastBacktestRespectsTimeOrder() {
        int[] series = new int[60];
        java.util.Arrays.fill(series, 0, 46, 5);
        java.util.Arrays.fill(series, 46, 60, 100);
        var result = DecisionForecast.forecast("SKU", "A", series, 7, "自动选择");
        assertTrue(result.backtest().valid());
        assertTrue(result.backtest().bias() < 0, "跳升后预测应低于实际（未泄漏未来）");
        assertTrue(result.total() >= 0);
        assertEquals(7, result.daily().length);
        var zero = new int[60];
        var zeroForecast = DecisionForecast.forecast("SKU", "A", zero, 30, "自动选择");
        assertEquals(0, zeroForecast.total());
        assertEquals("无有效需求历史", zeroForecast.sufficiency());
        assertTrue(Double.isNaN(DecisionForecast.backtest("移动平均", zero).wape()));
    }

    @Test void seasonalModelWinsOnWeeklyPattern() {
        int[] pattern = {10, 10, 10, 10, 10, 30, 0};
        int[] series = new int[70];
        for (int i = 0; i < series.length; i++) series[i] = pattern[i % 7];
        assertEquals("季节朴素", DecisionForecast.chooseModel(series));
        var result = DecisionForecast.forecast("SKU", "A", series, 7, "自动选择");
        assertEquals(80, result.total());
        assertTrue(result.seasonal());
        var insufficient = java.util.Arrays.copyOf(series, 40);
        assertEquals(DecisionForecast.MA, DecisionForecast.chooseModel(insufficient));
    }

    @Test void engineProducesCompleteEvidenceBackedRisks() {
        var engine = new DecisionEngine(repo);
        var risks = engine.risks(0.95);
        assertFalse(risks.isEmpty());
        var ids = new HashSet<String>();
        for (var risk : risks) {
            assertTrue(ids.add(risk.id()), risk.id());
            assertFalse(risk.evidence().isBlank());
            assertFalse(risk.threshold().isBlank());
            assertFalse(risk.action().isBlank());
            assertTrue(List.of("提示", "一般", "重要", "紧急").contains(risk.severity()));
        }
        assertTrue(risks.stream().anyMatch(r -> r.type().equals("LOW-SAFETY") || r.evidence().contains("低于")));
    }

    @Test void replenishmentAndTransfersRespectInvariants() {
        var engine = new DecisionEngine(repo);
        var plan = engine.replenishment(0.95);
        for (var row : plan.rows()) {
            assertTrue(row.quantity() >= 0);
            if (row.quantity() > 0) {
                assertEquals(0, row.quantity() % row.profile().pack(), row.profile().sku());
                if (row.note().isEmpty()) assertTrue(row.quantity() >= row.profile().moq());
            }
            if (row.capital() != null) assertTrue(row.capital().signum() >= 0);
        }
        BigDecimal sum = plan.rows().stream().map(r -> r.capital() == null ? BigDecimal.ZERO : r.capital())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, sum.compareTo(plan.totalCapital()));
        for (var transfer : engine.transfers(0.95, 2)) {
            assertTrue(transfer.quantity() > 0);
            assertTrue(transfer.source() != transfer.target());
            assertTrue(transfer.quantity() <= transfer.sourceSurplus());
            var source = engine.safetyStock(0.95).stream()
                    .filter(row -> row.profile().sku().equals(transfer.sku())
                            && row.profile().warehouse() == transfer.source()).findFirst().orElseThrow();
            assertTrue(transfer.source().ordinal() != transfer.target().ordinal());
            assertTrue(transfer.quantity() <= source.profile().onHand() - source.result().suggested(),
                    "调拨后来源仓不得低于安全库存");
        }
    }

    @Test void scenarioModifiersChangeDecisionInputsDeterministically() {
        session.switchTo(Role.ADMIN);
        repo.switchScenario(DemoScenario.SEASONAL);
        var seasonal = DecisionData.build(repo);
        var first = seasonal.profiles().getFirst();
        int[] series = seasonal.series(first);
        int early = DecisionMath.sum(java.util.Arrays.copyOfRange(series, 0, 90));
        int late = DecisionMath.sum(java.util.Arrays.copyOfRange(series, 275, 365));
        assertTrue(late > early * 1.2, "季节性增长应使后段需求更高：" + early + " → " + late);
        repo.switchScenario(DemoScenario.SUPPLIER_DELAY);
        var delayed = DecisionData.build(repo);
        assertTrue(delayed.profiles().getFirst().leadDays() >= 10);
        repo.switchScenario(DemoScenario.LOW_HISTORY);
        var shortHistory = DecisionData.build(repo);
        assertEquals(0, DecisionMath.sum(java.util.Arrays.copyOfRange(
                shortHistory.series(shortHistory.profiles().getFirst()), 0, 345)));
        repo.switchScenario(DemoScenario.INTERMITTENT);
        var intermittent = DecisionData.build(repo);
        int zeros = 0;
        for (int value : intermittent.series(intermittent.profiles().getFirst())) if (value == 0) zeros++;
        assertTrue(zeros > 200, "间歇需求应大量为零：" + zeros);
        repo.switchScenario(DemoScenario.NORMAL);
    }

    @Test void permissionBoundariesAndCapitalDenial() {
        var noCost = open(Role.NO_COST);
        var noCostEngine = new DecisionEngine(noCost);
        assertThrows(SecurityException.class, () -> noCostEngine.capital(0.95));
        assertThrows(SecurityException.class, () -> noCostEngine.datasetRows("inventory-capital", 0.95));
        var replenishment = noCostEngine.replenishment(0.95);
        assertTrue(replenishment.rows().stream().allMatch(row -> row.capital() == null));
        var warehouseA = open(Role.A);
        var engineA = new DecisionEngine(warehouseA);
        assertTrue(engineA.input().profiles().stream()
                .allMatch(p -> p.warehouse() == Warehouse.A));
        assertTrue(engineA.transfers(0.95, 2).isEmpty(), "单仓角色不应生成跨仓调拨");
        var readOnly = open(Role.READ_ONLY);
        assertFalse(readOnly.exportable());
    }

    @Test void tenThousandSkuBatchStaysWithinBounds() {
        int count = 10_000;
        buildSeries(count);
        var seriesList = new ArrayList<int[]>(count);
        for (int i = 0; i < count; i++) {
            int[] series = new int[365];
            for (int day = 0; day < 365; day++) {
                series[day] = (int) Math.max(0, Math.round(4 + 3 * Math.sin((day + i) / 9.0)
                        + (day % 7 == 5 ? 3 : 0)));
            }
            seriesList.add(series);
        }
        long start = System.nanoTime();
        int safetySum = 0;
        var safetyRuns = new ArrayList<Long>();
        var forecastRuns = new ArrayList<Long>();
        for (int repeat = 0; repeat < 3; repeat++) {
            long runStart = System.nanoTime();
            for (var series : seriesList) {
                DecisionMath.safetyStock(series, 0.95, 9, 1.5, null);
            }
            safetyRuns.add((System.nanoTime() - runStart) / 1_000_000);
        }
        for (var series : seriesList) {
            safetySum += DecisionMath.safetyStock(series, 0.95, 9, 1.5, null).suggested();
        }
        long safetyMs = (System.nanoTime() - start) / 1_000_000;
        start = System.nanoTime();
        int forecastTotal = 0;
        for (var series : seriesList) {
            forecastTotal += DecisionForecast.forecast("SKU", "A", series, 30, "自动选择").total();
        }
        long forecastMs = (System.nanoTime() - start) / 1_000_000;
        for (int repeat = 0; repeat < 3; repeat++) {
            long runStart = System.nanoTime();
            for (var series : seriesList) {
                DecisionForecast.forecast("SKU", "A", series, 30, "自动选择");
            }
            forecastRuns.add((System.nanoTime() - runStart) / 1_000_000);
        }
        System.out.println("PERF decision-10k safety=" + safetyMs + "ms forecast=" + forecastMs + "ms"
                + " safetyRepeat=" + safetyRuns + " forecastRepeat=" + forecastRuns);
        assertTrue(safetySum > 0);
        assertTrue(forecastTotal > 0);
        assertTrue(safetyMs < 5_000, "安全库存批量超时：" + safetyMs);
        assertTrue(forecastMs < 30_000, "预测批量超时：" + forecastMs);
    }
}

package com.billingmodern.inventory;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * V4.7 智能库存引擎单元测试：正例/反例/边界/数据不足/异常输入/参数变化/版本兼容。
 * 预期值独立计算；引擎状态语义（COMPUTED/INSUFFICIENT_DATA/COLD_START/FAILED）逐项验证。
 */
class DecisionEnginesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);

    /** 60 天全天有销量（8/12 交替，均值 10，非零 60 天）。 */
    private static int[] richHistory() {
        int[] series = new int[60];
        for (int i = 0; i < series.length; i++) series[i] = i % 2 == 0 ? 8 : 12;
        return series;
    }

    private static InventoryIntelligence.Input input(int[] history) {
        return new InventoryIntelligence.Input("SKU-01", "A · 星港主仓", history, 20, 5,
                7, 2.0, 1, 1, new BigDecimal("10.00"), "供应商甲");
    }

    private static ParameterGovernance.Pack pack() {
        return ParameterGovernance.provisional(FROM);
    }

    // ---------- 数据质量 ----------

    @Test void qualitySeparatesHardErrorsFromInformationalGaps() {
        // 低覆盖 = 间歇性需求（正常业务形态）：仅提示，不阻断
        var sparse = DecisionFacts.assess(input(richHistory()),
                new DecisionFacts.Facts(0, true, 3, null, null, null, 40, 90, true));
        assertTrue(sparse.reliable(), "低覆盖不得判为不可靠（间歇性需求是正常形态）");
        assertTrue(sparse.hasProblem("覆盖不足"));
        var fine = DecisionFacts.assess(input(richHistory()),
                new DecisionFacts.Facts(0, true, 3, null, null, null, 85, 90, true));
        assertTrue(fine.reliable());
        // 硬数据错误：负库存 / 锁超 / 流水不一致 → 不可靠
        var negative = DecisionFacts.assess(new InventoryIntelligence.Input("SKU-01", "仓",
                richHistory(), -5, 0, 7, 2.0, 1, 1, null, "供应商甲"), DecisionFacts.Facts.minimal());
        assertFalse(negative.reliable(), "负库存必须不可靠");
        assertTrue(negative.hasProblem("负库存"));
        var mismatch = DecisionFacts.assess(input(richHistory()),
                new DecisionFacts.Facts(0, true, 3, null, null, null, 90, 90, false));
        assertFalse(mismatch.reliable(), "流水不一致必须不可靠");
        assertTrue(mismatch.hasProblem("不一致"));
        var costMissing = DecisionFacts.assess(new InventoryIntelligence.Input("SKU-01", "仓",
                richHistory(), 10, 0, 7, 2.0, 1, 1, null, "供应商甲"), DecisionFacts.Facts.minimal());
        assertTrue(costMissing.reliable(), "仅缺成本不阻止安全库存/预测");
        assertTrue(costMissing.hasProblem("成本缺失"));
    }

    // ---------- 动态安全库存 ----------

    @Test void safetyComputesWithStepsAndVersions() {
        var result = SafetyEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(),
                "A", pack(), TODAY);
        assertEquals(SafetyEngine.STATUS_COMPUTED, result.status());
        assertEquals("PROVISIONAL-1", result.parameterVersion());
        assertTrue(result.suggested() > 0);
        assertTrue(result.steps().stream().anyMatch(s -> s.contains("需求样本 60 天")));
        assertTrue(result.steps().stream().anyMatch(s -> s.contains("Z 1.6")));
        assertTrue(result.steps().stream().anyMatch(s -> s.contains("建议安全库存")));
        assertTrue(result.note().contains("非零"));
    }

    @Test void safetyInsufficientDataNeverPretendsTraining() {
        int[] poor = new int[10];
        for (int i = 0; i < poor.length; i++) poor[i] = i % 2;
        var result = SafetyEngine.compute(input(poor), DecisionFacts.Facts.minimal(), null, pack(), TODAY);
        assertEquals(SafetyEngine.STATUS_INSUFFICIENT_DATA, result.status());
        assertEquals(20, result.suggested(), "样本不足回退固定 20");
        assertTrue(result.steps().stream().anyMatch(s -> s.contains("不得视为历史训练结果")));
    }

    @Test void safetyClassificationUsesPerClassServiceLevel() {
        var leveled = ParameterGovernance.withParameter(pack(), "service.level.A", 0.99, "测试分级");
        var a = SafetyEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(), "A",
                leveled, TODAY);
        var b = SafetyEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(), "B",
                leveled, TODAY);
        assertTrue(a.z() > b.z(), "A 分级 0.99 的 Z 必须高于 0.95");
        assertTrue(a.suggested() > b.suggested(), "更高服务水平必须有更高安全库存");
        assertTrue(a.steps().stream().anyMatch(s -> s.contains("0.99")));
    }

    @Test void safetyUsesSupplierLeadStatisticsWhenPresentOtherwiseParameter() {
        var withStats = SafetyEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(0, true, null, null, 14.0, 1.5, 90, 90, true), null, pack(), TODAY);
        assertEquals(14, withStats.leadDays());
        assertTrue(withStats.leadSource().contains("供应商交货统计"));
        var withoutStats = SafetyEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(),
                null, pack(), TODAY);
        assertEquals(7, withoutStats.leadDays());
        assertTrue(withoutStats.leadSource().contains("参数"));
        assertTrue(withoutStats.steps().stream().anyMatch(s -> s.contains("供应商交货统计缺失")));
    }

    @Test void safetyExpiredParameterPackFailsClosed() {
        var expired = new ParameterGovernance.Pack(pack().id(), pack().version(), pack().source(),
                pack().status(), FROM, TODAY.minusDays(1), pack().params());
        var result = SafetyEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(),
                null, expired, TODAY);
        assertEquals(SafetyEngine.STATUS_FAILED, result.status());
        assertTrue(result.note().contains("过期"));
    }

    @Test void safetyBlankSkuIsRejectedNotComputed() {
        var bad = new InventoryIntelligence.Input(" ", "仓", richHistory(), 10, 0, 7, 2.0, 1, 1,
                null, null);
        var result = SafetyEngine.compute(bad, DecisionFacts.Facts.minimal(), null, pack(), TODAY);
        assertEquals(SafetyEngine.STATUS_INSUFFICIENT_DATA, result.status());
    }

    // ---------- 补货 ----------

    @Test void replenishmentCountsInTransitOnceAndLocksSeparately() {
        // ROP ≈ ceil(10×7)+SS；SS（0.95, σ≈2）≈ ceil(1.96×√(7×2.66)) ≈ 8；ROP ≈ 78
        var result = ReplenishmentEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(4, true, null, null, null, null, 90, 90, true), null, pack(), TODAY);
        assertEquals(16, result.available(), "可用 = 20 在库 − 4 锁定");
        assertEquals(21, result.position(), "库存位置 = 可用 16 + 在途 5（在途仅计一次）");
        assertTrue(result.basis().stream().anyMatch(s -> s.contains("锁定")));
        assertTrue(result.basis().stream().anyMatch(s -> s.contains("在途仅计一次")));
    }

    @Test void replenishmentSuggestsWhenBelowReorderPoint() {
        var low = new InventoryIntelligence.Input("SKU-01", "仓", richHistory(), 10, 0,
                7, 2.0, 1, 1, new BigDecimal("10.00"), "供应商甲");
        var result = ReplenishmentEngine.compute(low, DecisionFacts.Facts.minimal(), null, pack(), TODAY);
        assertEquals(ReplenishmentEngine.STATUS_SUGGESTED, result.status());
        assertTrue(result.quantity() >= 1);
        assertEquals(0, result.capital().compareTo(new BigDecimal("10.00").multiply(
                BigDecimal.valueOf(result.quantity()))));
        assertEquals(TODAY, result.suggestOrderDate());
        assertEquals(TODAY.plusDays(7), result.eta(), "预计到货 = 下单 + 提前期");
        assertEquals("PROVISIONAL-1", result.parameterVersion());
        assertEquals(TODAY, result.dataCutoff());
        assertEquals("紧急", result.riskLevel(), "位置 10 < 安全库存 → 紧急");
        assertTrue(result.basis().stream().anyMatch(s -> s.contains("MOQ")));
        assertTrue(result.basis().stream().anyMatch(s -> s.contains("预计到货")));
    }

    @Test void replenishmentRespectsMoqAndPackMultiples() {
        var leveled = ParameterGovernance.withParameter(
                ParameterGovernance.withParameter(pack(), "moq.default", 12, "测试 MOQ"),
                "pack.default", 5, "测试包装");
        var result = ReplenishmentEngine.compute(input(richHistory()),
                DecisionFacts.Facts.minimal(), null, leveled, TODAY);
        assertEquals(ReplenishmentEngine.STATUS_SUGGESTED, result.status());
        assertTrue(result.quantity() >= 12, "不得低于 MOQ");
        assertEquals(0, result.quantity() % 5, "必须为包装倍数");
    }

    @Test void replenishmentNeverNegativeAndNoNeedAboveReorderPoint() {
        var plenty = new InventoryIntelligence.Input("SKU-01", "仓", richHistory(), 500, 50,
                7, 2.0, 1, 1, new BigDecimal("10.00"), "供应商甲");
        var result = ReplenishmentEngine.compute(plenty, DecisionFacts.Facts.minimal(), null, pack(), TODAY);
        assertEquals(ReplenishmentEngine.STATUS_NO_NEED, result.status());
        assertEquals(0, result.quantity());
    }

    @Test void replenishmentDisabledGoodsNeverSuggested() {
        var result = ReplenishmentEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(0, false, null, null, null, null, 90, 90, true), null, pack(), TODAY);
        assertEquals(ReplenishmentEngine.STATUS_DISABLED_GOODS, result.status());
        assertEquals(0, result.quantity());
        assertTrue(result.reason().contains("停用"));
    }

    @Test void replenishmentRefusesWhenDataUnreliable() {
        var result = ReplenishmentEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(0, true, null, null, null, null, 90, 90, false), null, pack(), TODAY);
        assertEquals(ReplenishmentEngine.STATUS_INSUFFICIENT_DATA, result.status());
        assertEquals(0, result.quantity(), "数据不可靠必须拒绝生成数量");
        assertTrue(result.basis().stream().anyMatch(s -> s.contains("拒绝")));
    }

    @Test void replenishmentBudgetTruncatesByPackMultiple() {
        var leveled = ParameterGovernance.withParameter(
                ParameterGovernance.withParameter(pack(), "budget.capital", 80, "测试预算"),
                "pack.default", 3, "包装 3");
        var result = ReplenishmentEngine.compute(input(richHistory()),
                DecisionFacts.Facts.minimal(), null, leveled, TODAY);
        assertEquals(ReplenishmentEngine.STATUS_SUGGESTED, result.status());
        assertTrue(result.note() != null && result.note().contains("预算"));
        assertEquals(0, result.capital().doubleValue() <= 80.0 ? 0 : 1, "截断后金额不超预算");
        assertEquals(0, result.quantity() % 3, "截断仍保持包装倍数");
    }

    @Test void replenishmentCapacityTruncates() {
        var capped = ParameterGovernance.withParameter(pack(), "capacity.default", 25, "测试容量");
        var result = ReplenishmentEngine.compute(input(richHistory()),
                DecisionFacts.Facts.minimal(), null, capped, TODAY);
        assertTrue(result.quantity() <= 25 - 20, "建议不得使在库超过容量");
        assertTrue(result.note() == null || !result.note().isEmpty());
    }

    // ---------- 预测 ----------

    @Test void forecastComputesIntervalCoverageAndSamples() {
        var result = ForecastEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(),
                pack(), TODAY);
        assertEquals(ForecastEngine.STATUS_COMPUTED, result.status());
        assertEquals(30, result.horizon());
        assertEquals(60, result.samples());
        assertEquals(60, result.activeDays());
        assertTrue(result.intervalHigh() >= result.total());
        assertTrue(result.intervalLow() >= 0);
        assertTrue(result.coverage() >= 0 && result.coverage() <= 1.0);
        assertNotNull(result.backtest());
        assertTrue(result.backtest().valid());
        assertTrue(result.note().contains("时间顺序"), "回测必须为时间顺序");
    }

    @Test void forecastColdStartNeverFakesNumbers() {
        int[] zeros = new int[90];
        var result = ForecastEngine.compute(input(zeros), DecisionFacts.Facts.minimal(), pack(), TODAY);
        assertEquals(ForecastEngine.STATUS_COLD_START, result.status());
        assertEquals(0, result.total());
        assertTrue(result.note().contains("不用默认值伪装预测"));
        assertNull(result.backtest());
    }

    @Test void forecastRefusesUnreliableData() {
        var result = ForecastEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(0, true, null, null, null, null, 90, 90, false), pack(), TODAY);
        assertEquals(ForecastEngine.STATUS_INSUFFICIENT_DATA, result.status());
        assertEquals(0, result.total());
    }

    @Test void forecastIntermittentDemandFlaggedConservative() {
        int[] sparse = new int[90];
        for (int i = 0; i < sparse.length; i += 15) sparse[i] = 5;
        var result = ForecastEngine.compute(input(sparse), DecisionFacts.Facts.minimal(), pack(), TODAY);
        assertEquals(ForecastEngine.STATUS_COMPUTED, result.status());
        assertTrue(result.activeDays() < 10);
        assertTrue(result.note().contains("间歇性需求"));
    }

    // ---------- 异常 ----------

    @Test void anomaliesDistinguishRealSeasonalDataErrorAndInsufficient() {
        var facts = new DecisionFacts.Facts(0, true, 90, new BigDecimal("15.00"), 14.0, 8.0,
                90, 90, true);
        var anomalies = AnomalyEngine.detect(input(richHistory()), facts, pack(), TODAY);
        assertTrue(anomalies.stream().anyMatch(a -> a.type().equals("LONG_ZERO_DEMAND")
                && a.classification() == AnomalyEngine.Classification.REAL_ANOMALY
                && a.severity().equals("一般") && a.evidence().contains("90")), anomalies.toString());
        assertTrue(anomalies.stream().anyMatch(a -> a.type().equals("COST_ANOMALY")
                        && a.classification() == AnomalyEngine.Classification.REAL_ANOMALY),
                "最近采购价 15 vs 成本 10 差 50% > 25% → 告警");
        assertTrue(anomalies.stream().anyMatch(a -> a.type().equals("LEAD_TIME_ANOMALY")
                && a.classification() == AnomalyEngine.Classification.REAL_ANOMALY), "σ 8 / 均值 14 → CV>0.5");
        assertTrue(anomalies.stream().allMatch(a -> a.detectedOn().equals(TODAY)));
        assertTrue(anomalies.stream().allMatch(a -> a.basis() != null && !a.basis().isBlank()));
        // 采购价 12 vs 成本 10（20% < 25% 阈值）→ 无成本异常
        var within = new DecisionFacts.Facts(0, true, 90, new BigDecimal("12.00"), null, null,
                90, 90, true);
        assertTrue(AnomalyEngine.detect(input(richHistory()), within, pack(), TODAY).stream()
                .noneMatch(a -> a.type().equals("COST_ANOMALY")));
        var clean = AnomalyEngine.detect(input(richHistory()), DecisionFacts.Facts.minimal(), pack(), TODAY);
        assertTrue(clean.stream().noneMatch(a -> a.type().equals("LONG_ZERO_DEMAND")), "有近期销售不判呆滞");
        assertTrue(clean.stream().noneMatch(a -> a.type().equals("LEAD_TIME_ANOMALY")));
    }

    @Test void anomaliesMarkDataErrorsFirst() {
        var negative = new InventoryIntelligence.Input("SKU-01", "仓", richHistory(), -3, 0,
                7, 2.0, 1, 1, null, null);
        var anomalies = AnomalyEngine.detect(negative,
                new DecisionFacts.Facts(0, true, 3, null, null, null, 90, 90, false), pack(), TODAY);
        assertTrue(anomalies.stream().anyMatch(a -> a.classification() == AnomalyEngine.Classification.DATA_ERROR
                && a.type().equals("DATA_NEGATIVE_STOCK")));
        assertTrue(anomalies.stream().anyMatch(a -> a.classification() == AnomalyEngine.Classification.DATA_ERROR
                && a.type().equals("DATA_LEDGER_MISMATCH")));
    }

    @Test void weeklyCyclicalSpikeClassifiedSeasonalNotReal() {
        // 严格周模式：槽位 0 全部 20，其余 0；近期尖峰落在惯常槽位 → 季节性波动
        int[] seasonal = new int[56];
        for (int t = 0; t < seasonal.length; t++) seasonal[t] = t % 7 == 0 ? 20 : 0;
        seasonal[49] = 80; // 近 7 天窗口内的槽位 0（惯常高峰日）4× 尖峰
        var seasonalAnomalies = AnomalyEngine.detect(
                new InventoryIntelligence.Input("SKU-01", "仓", seasonal, 30, 0, 7, 2.0, 1, 1,
                        new BigDecimal("1.00"), null),
                new DecisionFacts.Facts(0, true, 2, null, null, null, 56, 56, true), pack(), TODAY);
        var spikes = seasonalAnomalies.stream().filter(a -> a.type().equals("DEMAND_SPIKE")).toList();
        assertEquals(1, spikes.size(), seasonalAnomalies.toString());
        assertEquals(AnomalyEngine.Classification.SEASONAL_PATTERN, spikes.getFirst().classification());
        // 同样幅度的尖峰落在非惯常日（槽位 3）→ 真实异常
        int[] irregular = new int[56];
        for (int t = 0; t < irregular.length; t++) irregular[t] = t % 7 == 0 ? 20 : 0;
        irregular[49] = 20;
        irregular[52] = 80; // 非惯常槽位
        var realAnomalies = AnomalyEngine.detect(
                new InventoryIntelligence.Input("SKU-01", "仓", irregular, 30, 0, 7, 2.0, 1, 1,
                        new BigDecimal("1.00"), null),
                new DecisionFacts.Facts(0, true, 2, null, null, null, 56, 56, true), pack(), TODAY);
        var realSpikes = realAnomalies.stream().filter(a -> a.type().equals("DEMAND_SPIKE")).toList();
        assertEquals(1, realSpikes.size(), realAnomalies.toString());
        assertEquals(AnomalyEngine.Classification.REAL_ANOMALY, realSpikes.getFirst().classification());
    }

    @Test void missingLeadTimeStatisticsRecordedAsInsufficientData() {
        var anomalies = AnomalyEngine.detect(input(richHistory()), DecisionFacts.Facts.minimal(),
                pack(), TODAY);
        assertTrue(anomalies.stream().anyMatch(a -> a.type().equals("LEAD_TIME_UNKNOWN")
                && a.classification() == AnomalyEngine.Classification.INSUFFICIENT_DATA));
    }

    // ---------- 健康 / 呆滞 ----------

    @Test void healthFlagsDeadStockAndCapitalUsesCostPool() {
        var health = HealthEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(0, true, 90, null, null, null, 90, 90, true), "A", pack(), TODAY);
        assertTrue(health.dead());
        assertEquals(90, health.deadDays());
        assertEquals(0, health.capitalValue().compareTo(new BigDecimal("200.00")));
        assertTrue(health.note().contains("呆滞"));
        var fresh = HealthEngine.compute(input(richHistory()),
                new DecisionFacts.Facts(0, true, 3, null, null, null, 90, 90, true), null, pack(), TODAY);
        assertFalse(fresh.dead());
        var unknown = HealthEngine.compute(input(richHistory()), DecisionFacts.Facts.minimal(),
                null, pack(), TODAY);
        assertEquals(HealthEngine.STATUS_NOT_ENOUGH_DATA, unknown.status());
        assertFalse(unknown.dead(), "无销售记录不得虚构呆滞");
    }

    @Test void healthOverstockUsesTargetTwiceRule() {
        var plenty = new InventoryIntelligence.Input("SKU-01", "仓", richHistory(), 400, 0,
                7, 2.0, 1, 1, new BigDecimal("1.00"), null);
        var health = HealthEngine.compute(plenty, DecisionFacts.Facts.minimal(), null, pack(), TODAY);
        assertTrue(health.overstock());
    }

    // ---------- 调拨 ----------

    @Test void transferRespectsInvariantsAndPackMultiples() {
        // 均值 10、提前期 7 → 源目标 ≈ 151；源在库 200 → 富余 ≈ 49；目标缺口 = ROP−10 ≈ 71
        var source = new InventoryIntelligence.Input("SKU-01", "A 仓", richHistory(), 200, 0,
                7, 2.0, 1, 5, new BigDecimal("10.00"), null);
        var target = new InventoryIntelligence.Input("SKU-01", "B 仓", richHistory(), 10, 0,
                7, 2.0, 1, 5, new BigDecimal("10.00"), null);
        var plans = DecisionEngines.planTransfers(List.of(source, target),
                Map.of("SKU-01@A 仓", new DecisionFacts.Facts(0, true, null, null, null, null, 90, 90, true),
                        "SKU-01@B 仓", DecisionFacts.Facts.minimal()),
                pack(), TODAY);
        assertEquals(1, plans.size(), "同一源仓只出一条建议");
        var plan = plans.getFirst();
        assertEquals("A 仓", plan.source());
        assertEquals("B 仓", plan.target());
        assertTrue(plan.quantity() > 0);
        assertEquals(0, plan.quantity() % 5, "包装倍数");
        assertEquals(200, plan.sourceAvailableBefore());
        assertTrue(plan.quantity() <= plan.sourceAvailableBefore(), "不变量①：不超过调出可用");
        assertTrue(plan.sourceAvailableAfter() >= 0, "不变量②：调后非负");
        assertEquals(10 + plan.quantity(), plan.targetOnHandAfter(), "调拨后目标仓预测");
        assertEquals(7, plan.transportDays(), "运输时间按参数提前期");
        assertEquals("PROVISIONAL-1", plan.parameterVersion());
        assertTrue(plan.invariants().stream().allMatch(s -> s.startsWith("✓")));
    }

    @Test void transferDeductsReservedFromSurplus() {
        var source = new InventoryIntelligence.Input("SKU-01", "A 仓", richHistory(), 200, 0,
                7, 2.0, 1, 1, new BigDecimal("10.00"), null);
        var target = new InventoryIntelligence.Input("SKU-01", "B 仓", richHistory(), 10, 0,
                7, 2.0, 1, 1, new BigDecimal("10.00"), null);
        var reserved = Map.of("SKU-01@A 仓", new DecisionFacts.Facts(90, true, null, null, null, null, 90, 90, true),
                "SKU-01@B 仓", DecisionFacts.Facts.minimal());
        var plans = DecisionEngines.planTransfers(List.of(source, target), reserved, pack(), TODAY);
        assertTrue(plans.isEmpty(), "可用 200−90=110 < 源目标 151 → 无富余，不得建议调拨");
        var noReserve = DecisionEngines.planTransfers(List.of(source, target),
                Map.of("SKU-01@A 仓", DecisionFacts.Facts.minimal(), "SKU-01@B 仓", DecisionFacts.Facts.minimal()),
                pack(), TODAY);
        assertEquals(1, noReserve.size(), "无锁定时有富余");
        assertTrue(noReserve.getFirst().quantity() > 0);
    }

    @Test void transferSkippedWhenSourceShortageReal() {
        var source = new InventoryIntelligence.Input("SKU-01", "A 仓", richHistory(), 10, 0,
                7, 2.0, 1, 1, new BigDecimal("10.00"), null);
        var target = new InventoryIntelligence.Input("SKU-01", "B 仓", richHistory(), 10, 0,
                7, 2.0, 1, 1, new BigDecimal("10.00"), null);
        var plans = DecisionEngines.planTransfers(List.of(source, target),
                Map.of("SKU-01@A 仓", DecisionFacts.Facts.minimal(),
                        "SKU-01@B 仓", DecisionFacts.Facts.minimal()), pack(), TODAY);
        assertTrue(plans.isEmpty(), "两仓都低于安全库存时不得互相调拨");
    }

    // ---------- 参数治理 ----------

    @Test void provisionalPackMatchesDocumentedDefaults() {
        var pack = pack();
        assertEquals("PROVISIONAL-1", pack.version());
        assertEquals(ParameterGovernance.NON_PRODUCTION_PROVISIONAL, pack.status());
        assertEquals(0.95, pack.get("service.level"));
        assertEquals(7, pack.get("lead.days"));
        assertEquals(2.0, pack.get("lead.sigma"));
        assertEquals(90, pack.get("history.days"));
        assertEquals(30, pack.get("horizon.days"));
        assertFalse(pack.expiredOn(TODAY));
    }

    @Test void parameterChangesCreateNewVersionAndDiffExplains() {
        var next = ParameterGovernance.withParameter(pack(), "lead.days", 14, "供应商延迟（场景 C）");
        assertEquals("PROVISIONAL-2", next.version());
        assertEquals(14, next.get("lead.days"));
        assertEquals(0.95, next.get("service.level"), "其余参数不变");
        var diff = next.diff(pack());
        assertTrue(diff.stream().anyMatch(s -> s.contains("lead.days：7.0 → 14.0")), diff.toString());
        assertTrue(diff.stream().anyMatch(s -> s.contains("PROVISIONAL-1")));
    }

    @Test void approvedPackOnlyViaExplicitApprovalAndImmutable() {
        var approved = ParameterGovernance.approve(pack(), "用户", "Q9 批准（测试模拟）");
        assertEquals(ParameterGovernance.APPROVED_STATUS, approved.status());
        assertEquals(ParameterGovernance.Source.APPROVED_POLICY, approved.source());
        assertThrows(IllegalArgumentException.class, () -> ParameterGovernance.approve(pack(), "", ""));
        assertThrows(IllegalStateException.class,
                () -> ParameterGovernance.withParameter(approved, "lead.days", 14, "尝试改"),
                "已批准参数不可直接修改");
    }

    @Test void missingParameterFailsClosed() {
        assertThrows(IllegalStateException.class, () -> pack().get("no.such.param"));
        assertNull(pack().getOrNull("no.such.param"));
    }

    // ---------- 追溯 ----------

    @Test void traceIsAppendOnlyAndRecomputeNeverOverwrites() {
        var store = new DecisionTrace.Store();
        var first = store.append("补货", "SKU-01", "A 仓", TODAY, "PROVISIONAL-1",
                "建议采购 20 件", "低于补货点", "紧急", "digest-1");
        assertNotNull(first.decisionId());
        var second = store.append("补货", "SKU-01", "A 仓", TODAY.plusDays(1), "PROVISIONAL-2",
                "建议采购 30 件", "参数变更后重算", "紧急", "digest-2");
        assertNotEquals(first.decisionId(), second.decisionId(), "重算产生新决策");
        assertEquals(2, store.all().size());
        assertEquals("建议采购 20 件", store.find(first.decisionId()).summary(),
                "历史决策不被覆盖");
        var acted = store.act(first.decisionId(), DecisionTrace.ACTION_ADOPT,
                TODAY.plusDays(1).atTime(9, 0));
        assertEquals(DecisionTrace.ACTION_ADOPT, acted.action());
        assertNotNull(acted.actedAt());
        assertThrows(IllegalArgumentException.class,
                () -> store.act(second.decisionId(), "伪造操作", TODAY.atTime(9, 0)));
        assertThrows(IllegalArgumentException.class, () -> store.act("DEC-补货-999999", "忽略", TODAY.atTime(9, 0)));
    }

    @Test void traceStaleMarkingAndPending() {
        var store = new DecisionTrace.Store();
        store.append("补货", "SKU-01", "A 仓", TODAY, "PROVISIONAL-1", "建议 20 件", "低", "紧急", "d1");
        store.advanceGeneration();
        store.append("补货", "SKU-01", "A 仓", TODAY, "PROVISIONAL-2", "建议 30 件", "重算", "紧急", "d2");
        var pending = store.pending();
        assertEquals(1, pending.size(), "旧代次建议必须标记过期");
        assertTrue(store.all().getFirst().stale());
        assertFalse(store.all().getLast().stale());
    }

    @Test void digestStableAndSensitiveToInputs() {
        var base = DecisionTrace.digest(input(richHistory()));
        assertEquals(base, DecisionTrace.digest(input(richHistory())), "同输入摘要稳定");
        var changed = new InventoryIntelligence.Input("SKU-01", "A · 星港主仓", richHistory(), 30, 5,
                7, 2.0, 1, 1, new BigDecimal("10.00"), "供应商甲");
        assertNotEquals(base, DecisionTrace.digest(changed), "不同 onHand 必须改变摘要");
    }

    // ---------- 门面 ----------

    @Test void adviceAssemblesAllEnginesWithClassification() {
        var advice = DecisionEngines.advise(input(richHistory()), DecisionFacts.Facts.minimal(),
                "A", pack(), TODAY);
        assertEquals("SKU-01", advice.sku());
        assertTrue(advice.quality().reliable());
        assertEquals(SafetyEngine.STATUS_COMPUTED, advice.safety().status());
        assertNotNull(advice.replenishment());
        assertNotNull(advice.forecast());
        assertNotNull(advice.health());
        assertEquals("A", advice.classification());
        assertTrue(advice.inputDigest().length() == 16);
    }

    @Test void adviseAllHandlesTwoThousandSkusQuickly() {
        var inputs = new java.util.ArrayList<InventoryIntelligence.Input>();
        for (int i = 0; i < 2000; i++) {
            inputs.add(new InventoryIntelligence.Input("SKU-" + i, "仓" + (i % 3), richHistory(),
                    10 + i % 50, i % 5, 7, 2.0, 1, 1, new BigDecimal("10.00"), "供应商"));
        }
        long start = System.nanoTime();
        var advice = DecisionEngines.adviseAll(inputs, Map.of(), sku -> "A", pack(), TODAY);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertEquals(2000, advice.size());
        assertTrue(elapsedMs < 15_000, "2000 SKU 全量计算应在 15 秒内（实测 " + elapsedMs + "ms）");
    }
}

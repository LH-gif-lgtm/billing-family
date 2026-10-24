package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DateRange;
import com.billing.intelligence.engine.DuplicateDetectionEngine;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.support.RemarkNormalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class DuplicateDetectionEngineTest {
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 10, 20, 8, 0);
    private final DuplicateDetectionEngine engine = new DuplicateDetectionEngine();

    @Test
    void detectsTrueDuplicateWithExplainableHighConfidenceScore() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = List.of(
                IntelligenceTestData.expenseAt(1, 2_880, LocalDateTime.of(2026, 10, 8, 9, 0),
                        "咖啡店 订单 123456"),
                IntelligenceTestData.expenseAt(2, 2_880, LocalDateTime.of(2026, 10, 8, 9, 5),
                        "咖啡店 订单 654321"));

        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new DuplicateDetectionEngine.Config(72));
        var repeated = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new DuplicateDetectionEngine.Config(72));

        assertEquals(AnalysisStatus.READY, result.status());
        assertEquals(1, result.findings().size());
        assertEquals(Confidence.HIGH, result.findings().getFirst().confidence());
        assertEquals(100, result.findings().getFirst().score());
        assertTrue(result.findings().getFirst().reason().contains("金额完全相同"));
        assertEquals(result, repeated, "同一输入与固定时间必须得到完全相同的结果");
    }

    @Test
    void normalRepeatedSameAmountPatternIsDowngradedRatherThanBlindlyHigh() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = new ArrayList<>();
        rows.add(IntelligenceTestData.expenseAt(1, 1_500,
                LocalDateTime.of(2026, 10, 3, 12, 0), "公交充值"));
        rows.add(IntelligenceTestData.expenseAt(2, 1_500,
                LocalDateTime.of(2026, 10, 3, 12, 2), "公交充值"));
        rows.add(IntelligenceTestData.expenseAt(3, 1_500,
                LocalDateTime.of(2026, 10, 10, 12, 0), "公交充值"));
        rows.add(IntelligenceTestData.expenseAt(4, 1_500,
                LocalDateTime.of(2026, 10, 10, 12, 2), "公交充值"));

        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new DuplicateDetectionEngine.Config(72));

        assertEquals(AnalysisStatus.READY, result.status());
        assertFalse(result.findings().isEmpty());
        assertTrue(result.findings().stream().noneMatch(item -> item.confidence() == Confidence.HIGH));
        assertTrue(result.findings().stream().allMatch(item -> item.score() <= 70));
    }

    @Test
    void differentAmountsAndTransfersAreNotPaired() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = List.of(
                IntelligenceTestData.expenseAt(1, 1_000,
                        LocalDateTime.of(2026, 10, 8, 9, 0), "超市"),
                IntelligenceTestData.expenseAt(2, 1_001,
                        LocalDateTime.of(2026, 10, 8, 9, 1), "超市"),
                IntelligenceTestData.transfer(3, 1_000, LocalDate.of(2026, 10, 8)));

        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new DuplicateDetectionEngine.Config(72));

        assertEquals(AnalysisStatus.READY, result.status());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void sameDaySameAmountAtDifferentMerchantsDoesNotTriggerADuplicate() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var rows = List.of(
                IntelligenceTestData.expenseAt(1, 2_000, LocalDateTime.of(2026, 10, 8, 9, 0), "早餐包子铺"),
                IntelligenceTestData.expenseAt(2, 2_000, LocalDateTime.of(2026, 10, 8, 9, 1), "地铁交通充值"),
                IntelligenceTestData.expenseAt(3, 2_000, LocalDateTime.of(2026, 10, 8, 18, 0), "蔬菜超市"));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(72));
        assertEquals(AnalysisStatus.READY, result.status());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void missingRemarksNeedTwoMinuteProximityAndRemainLowConfidence() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var rows = List.of(
                IntelligenceTestData.expenseAt(1, 2_000, LocalDateTime.of(2026, 10, 8, 9, 0), ""),
                IntelligenceTestData.expenseAt(2, 2_000, LocalDateTime.of(2026, 10, 8, 9, 2), ""),
                IntelligenceTestData.expenseAt(3, 2_000, LocalDateTime.of(2026, 10, 8, 10, 0), ""));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(72));
        assertEquals(1, result.findings().size());
        assertEquals(Confidence.LOW, result.findings().getFirst().confidence());
        assertEquals(69, result.findings().getFirst().score());
        assertEquals(1L, result.findings().getFirst().firstTransactionId());
        assertEquals(2L, result.findings().getFirst().secondTransactionId());
    }

    @Test
    void respectsTimeWindowAndInputOrderAcrossTheYearBoundary() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2027, 1, 1));
        List<AnalysisTransaction> rows = new ArrayList<>(List.of(
                IntelligenceTestData.expenseAt(1, 2_000, LocalDateTime.of(2026, 12, 31, 9, 0), "网络扣费"),
                IntelligenceTestData.expenseAt(2, 2_000, LocalDateTime.of(2027, 1, 3, 9, 0), "网络扣费")));
        var expected = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(72));
        assertEquals(1, expected.findings().size());
        Collections.reverse(rows);
        var actual = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(72));
        assertEquals(expected, actual);
        var narrower = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(71));
        assertTrue(narrower.findings().isEmpty());
    }

    @Test
    void normalizedReferencesMatchButShortSubstringsDoNotFakeHighSimilarity() {
        assertEquals("coffee", RemarkNormalizer.normalize(" ＣＯＦＦＥＥ 订单：１２３４５６ "));
        assertEquals(100, RemarkNormalizer.similarityPercent("咖啡店 订单 123456", "咖啡店 流水654321"));
        assertTrue(RemarkNormalizer.similarityPercent("超市", "旅行途中大型超市日常采购") < 50);
    }

    @Test
    void emptyAndSingleExpenseAreInsufficient() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var empty = engine.analyze(IntelligenceTestData.dataset(range, List.of()),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(72));
        var one = engine.analyze(IntelligenceTestData.dataset(range,
                        List.of(IntelligenceTestData.expense(1, 1_000, LocalDate.of(2026, 10, 8), "餐饮"))),
                IntelligenceTestData.scope(range), GENERATED, new DuplicateDetectionEngine.Config(72));
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, empty.status());
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, one.status());
    }
}

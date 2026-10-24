package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnSource;
import com.billing.intelligence.engine.AnomalyDetectionEngine;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.Confidence;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnomalyDetectionEngineTest {
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 10, 20, 8, 0);
    private final AnomalyDetectionEngine engine = new AnomalyDetectionEngine();

    @Test
    void emptyAndInsufficientHistoryReturnInsufficientInsteadOfFakeNormal() {
        DateRange range = new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
        var empty = engine.analyze(IntelligenceTestData.dataset(range, List.of()),
                IntelligenceTestData.scope(range), GENERATED,
                new AnomalyDetectionEngine.Config(2_000, 2));
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, empty.status());

        var one = engine.analyze(IntelligenceTestData.dataset(range,
                        List.of(IntelligenceTestData.expense(1, 20_000, LocalDate.of(2026, 10, 10), "餐饮"))),
                IntelligenceTestData.scope(range), GENERATED,
                new AnomalyDetectionEngine.Config(2_000, 2));
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, one.status());
    }

    @Test
    void detectsExtremeExpenseAgainstSixCompleteMonthsWithStableExplanation() {
        DateRange range = new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
        List<AnalysisTransaction> rows = new ArrayList<>();
        long id = 1;
        for (int month = 4; month <= 9; month++) {
            rows.add(IntelligenceTestData.expense(id++, 1_000 + month * 10L,
                    LocalDate.of(2026, month, 4), "日常餐饮"));
            rows.add(IntelligenceTestData.expense(id++, 1_100 + month * 10L,
                    LocalDate.of(2026, month, 18), "日常餐饮"));
            rows.add(IntelligenceTestData.expense(id++, 1_200 + month * 10L,
                    LocalDate.of(2026, month, 25), "日常餐饮"));
            rows.add(IntelligenceTestData.expense(id++, 1_300 + month * 10L,
                    LocalDate.of(2026, month, 27), "日常餐饮"));
        }
        rows.add(IntelligenceTestData.expense(99, 20_000, LocalDate.of(2026, 10, 8), "日常餐饮"));
        var first = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new AnomalyDetectionEngine.Config(2_000, 2));
        var second = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new AnomalyDetectionEngine.Config(2_000, 2));

        assertEquals(AnalysisStatus.READY, first.status());
        assertEquals(1, first.findings().size());
        assertEquals(Confidence.HIGH, first.findings().getFirst().confidence());
        assertEquals(99L, first.findings().getFirst().transactionId());
        assertEquals(first, second, "同一输入与固定时间必须得到完全相同的结果");
        assertTrue(first.findings().getFirst().reason().contains("中位数"));
    }

    @Test
    void excludesTransfersNonStatisticalRowsAndConfirmedRecurringExpense() {
        DateRange range = new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
        List<AnalysisTransaction> rows = new ArrayList<>();
        long id = 1;
        for (int month = 4; month <= 9; month++) {
            rows.add(IntelligenceTestData.expense(id++, 1_000, LocalDate.of(2026, month, 5), "房租"));
            rows.add(IntelligenceTestData.expense(id++, 1_000, LocalDate.of(2026, month, 15), "房租"));
        }
        rows.add(IntelligenceTestData.transfer(70, 90_000, LocalDate.of(2026, 10, 2)));
        rows.add(IntelligenceTestData.income(69, 90_000, LocalDate.of(2026, 10, 2)));
        rows.add(IntelligenceTestData.expense(71, 10L, 20L, 30L, 90_000,
                LocalDate.of(2026, 10, 3), "余额调整", TxnSource.ADJUSTMENT, false));
        rows.add(IntelligenceTestData.expense(72, 10L, 20L, 30L, 20_000,
                LocalDate.of(2026, 10, 5), "房租", TxnSource.RECURRING, true));

        var result = engine.analyze(IntelligenceTestData.dataset(range, rows,
                        List.of(IntelligenceTestData.monthlyRule(5, 20_000, "房租"))),
                IntelligenceTestData.scope(range), GENERATED,
                new AnomalyDetectionEngine.Config(2_000, 2));

        assertEquals(AnalysisStatus.READY, result.status());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void findingsAreStableWhenTheAuthorizedInputOrderChanges() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = flatBaseline();
        rows.add(IntelligenceTestData.expense(91, 20_000, LocalDate.of(2026, 10, 8), "餐饮"));
        rows.add(IntelligenceTestData.expense(90, 30_000, LocalDate.of(2026, 10, 8), "餐饮"));
        var expected = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new AnomalyDetectionEngine.Config(2_000, 2));
        Collections.reverse(rows);
        var actual = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new AnomalyDetectionEngine.Config(2_000, 2));
        assertEquals(List.of(90L, 91L), actual.findings().stream().map(item -> item.transactionId()).toList());
        assertEquals(expected, actual);
    }

    @Test
    void zeroMadDoesNotClaimHighConfidenceAndOversizedThresholdDoesNotOverflowMoney() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = flatBaseline();
        rows.add(IntelligenceTestData.expense(99, 20_000, LocalDate.of(2026, 10, 8), "餐饮"));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new AnomalyDetectionEngine.Config(2_000, 2));
        assertEquals(Confidence.MEDIUM, result.findings().getFirst().confidence());
        assertEquals(0, result.findings().getFirst().robustZHundredths());

        var highThreshold = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED,
                new AnomalyDetectionEngine.Config(Money.MAX_BALANCE_MINOR + 1, Integer.MAX_VALUE));
        assertEquals(AnalysisStatus.READY, highThreshold.status());
        assertTrue(highThreshold.findings().isEmpty());
    }

    @Test
    void mixedHistoryDoesNotDescribeUnevaluatedCategoriesAsNormal() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = flatBaseline();
        rows.add(IntelligenceTestData.expense(90, 1_000, LocalDate.of(2026, 10, 8), "餐饮"));
        rows.add(IntelligenceTestData.expense(91, 10L, 20L, 40L, 20_000,
                LocalDate.of(2026, 10, 8), "新分类", TxnSource.MANUAL, true));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new AnomalyDetectionEngine.Config(2_000, 2));
        assertEquals(AnalysisStatus.READY, result.status());
        assertTrue(result.findings().isEmpty());
        assertEquals("1", result.evidence().facts().get("已评估候选"));
        assertEquals("1", result.evidence().facts().get("暂未判断候选"));
        assertTrue(result.conclusion().contains("暂未判断"));
    }

    @Test
    void insufficientEvidenceDescribesOneActualBaselineRatherThanCombiningGroups() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            rows.add(IntelligenceTestData.expense(index + 1, 1_000, LocalDate.of(2026, 9, 5), "餐饮"));
        }
        for (int index = 0; index < 7; index++) {
            rows.add(IntelligenceTestData.expense(index + 30, 10L, 20L, 40L, 1_000,
                    LocalDate.of(2026, index % 2 == 0 ? 8 : 9, 5), "服务", TxnSource.MANUAL, true));
        }
        rows.add(IntelligenceTestData.expense(90, 10_000, LocalDate.of(2026, 10, 8), "餐饮"));
        rows.add(IntelligenceTestData.expense(91, 10L, 20L, 40L, 20_000,
                LocalDate.of(2026, 10, 8), "服务", TxnSource.MANUAL, true));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED, new AnomalyDetectionEngine.Config(2_000, 2));
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
        assertEquals("7 笔 / 2 个自然月", result.evidence().facts().get("当前最佳样本"));
    }

    private List<AnalysisTransaction> flatBaseline() {
        List<AnalysisTransaction> rows = new ArrayList<>();
        long id = 1;
        for (int month = 4; month <= 9; month++) {
            for (int day : List.of(4, 12, 18, 25)) {
                rows.add(IntelligenceTestData.expense(id++, 1_000, LocalDate.of(2026, month, day), "餐饮"));
            }
        }
        return rows;
    }
}

package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DateRange;
import com.billing.domain.TxnType;
import com.billing.intelligence.engine.RecurringExpenseDetectionEngine;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisRecurringRule;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.RecurringCadence;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecurringExpenseDetectionEngineTest {
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 10, 20, 8, 0);
    private final RecurringExpenseDetectionEngine engine = new RecurringExpenseDetectionEngine();

    @Test
    void recognizesMonthEndSequenceAcrossLeapFebruaryAndDateOffsets() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 4, 1));
        var rows = List.of(
                IntelligenceTestData.expense(1, 50_000, LocalDate.of(2024, 1, 31), "月租"),
                IntelligenceTestData.expense(2, 50_000, LocalDate.of(2024, 2, 29), "月租"),
                IntelligenceTestData.expense(3, 51_000, LocalDate.of(2024, 3, 31), "月租"),
                IntelligenceTestData.expense(4, 50_500, LocalDate.of(2024, 4, 29), "月租"));

        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED);

        assertEquals(AnalysisStatus.READY, result.status());
        assertEquals(1, result.findings().size());
        assertEquals(RecurringCadence.MONTHLY, result.findings().getFirst().cadence());
        assertEquals(Confidence.HIGH, result.findings().getFirst().confidence());
    }

    @Test
    void recognizesQuarterlyAndLeapYearAnnualCadences() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var quarterly = List.of(
                IntelligenceTestData.expense(1, 9_900, LocalDate.of(2026, 1, 31), "季度服务费"),
                IntelligenceTestData.expense(2, 9_900, LocalDate.of(2026, 4, 30), "季度服务费"),
                IntelligenceTestData.expense(3, 9_900, LocalDate.of(2026, 7, 31), "季度服务费"));
        var yearly = List.of(
                IntelligenceTestData.expense(11, 88_000, LocalDate.of(2024, 2, 29), "年度会员"),
                IntelligenceTestData.expense(12, 88_000, LocalDate.of(2025, 2, 28), "年度会员"));

        var quarterResult = engine.analyze(IntelligenceTestData.dataset(range, quarterly),
                IntelligenceTestData.scope(range), GENERATED);
        var yearResult = engine.analyze(IntelligenceTestData.dataset(range, yearly),
                IntelligenceTestData.scope(range), GENERATED);

        assertEquals(RecurringCadence.QUARTERLY, quarterResult.findings().getFirst().cadence());
        assertEquals(Confidence.HIGH, quarterResult.findings().getFirst().confidence());
        assertEquals(RecurringCadence.YEARLY, yearResult.findings().getFirst().cadence());
        assertEquals(Confidence.LOW, yearResult.findings().getFirst().confidence());
    }

    @Test
    void excludesExistingRuleAndRejectsUnstableAmounts() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 4, 1));
        var stable = List.of(
                IntelligenceTestData.expense(1, 20_000, LocalDate.of(2026, 1, 5), "宽带"),
                IntelligenceTestData.expense(2, 20_000, LocalDate.of(2026, 2, 5), "宽带"),
                IntelligenceTestData.expense(3, 20_000, LocalDate.of(2026, 3, 5), "宽带"));
        var covered = engine.analyze(IntelligenceTestData.dataset(range, stable,
                        List.of(IntelligenceTestData.monthlyRule(50, 20_000, "宽带"))),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(AnalysisStatus.READY, covered.status());
        assertTrue(covered.findings().isEmpty());

        var unstable = List.of(
                IntelligenceTestData.expense(11, 10_000, LocalDate.of(2026, 1, 5), "服务费"),
                IntelligenceTestData.expense(12, 50_000, LocalDate.of(2026, 2, 5), "服务费"),
                IntelligenceTestData.expense(13, 90_000, LocalDate.of(2026, 3, 5), "服务费"));
        var rejected = engine.analyze(IntelligenceTestData.dataset(range, unstable),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(AnalysisStatus.READY, rejected.status());
        assertTrue(rejected.findings().isEmpty());
        assertTrue(rejected.conclusion().contains("金额波动"));
        assertEquals("0", rejected.evidence().facts().get("已有规则排除"));
        assertEquals("1", rejected.evidence().facts().get("金额不稳定排除"));
    }

    @Test
    void emptyAndSingleTransactionAreInsufficientAndOutputIsStable() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var one = List.of(IntelligenceTestData.expense(1, 1_000,
                LocalDate.of(2026, 10, 1), "单条"));
        var first = engine.analyze(IntelligenceTestData.dataset(range, one),
                IntelligenceTestData.scope(range), GENERATED);
        var second = engine.analyze(IntelligenceTestData.dataset(range, one),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, first.status());
        assertEquals(first, second);
    }

    @Test
    void recognizesWeeklyExpensesAcrossTheYearBoundary() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2027, 1, 1));
        var rows = List.of(
                IntelligenceTestData.expense(1, 5_000, LocalDate.of(2026, 12, 19), "每周保洁"),
                IntelligenceTestData.expense(2, 5_000, LocalDate.of(2026, 12, 26), "每周保洁"),
                IntelligenceTestData.expense(3, 5_000, LocalDate.of(2027, 1, 2), "每周保洁"),
                IntelligenceTestData.expense(4, 5_000, LocalDate.of(2027, 1, 10), "每周保洁"));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(1, result.findings().size());
        assertEquals(RecurringCadence.WEEKLY, result.findings().getFirst().cadence());
        assertEquals(Confidence.HIGH, result.findings().getFirst().confidence());
    }

    @Test
    void monthlyAnchorAcceptsSmallOffsetsAcrossMonthAndYearBoundaries() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2027, 2, 1));
        var rows = List.of(
                IntelligenceTestData.expense(1, 5_000, LocalDate.of(2026, 11, 30), "月末订阅"),
                IntelligenceTestData.expense(2, 5_000, LocalDate.of(2027, 1, 2), "月末订阅"),
                IntelligenceTestData.expense(3, 5_000, LocalDate.of(2027, 1, 31), "月末订阅"));
        var result = engine.analyze(IntelligenceTestData.dataset(range, rows),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(1, result.findings().size());
        assertEquals(RecurringCadence.MONTHLY, result.findings().getFirst().cadence());
    }

    @Test
    void monthlyAndYearlyOffsetsCannotAccumulateAwayFromTheirOriginalAnchor() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var monthly = List.of(
                IntelligenceTestData.expense(1, 5_000, LocalDate.of(2026, 1, 5), "月订阅"),
                IntelligenceTestData.expense(2, 5_000, LocalDate.of(2026, 2, 10), "月订阅"),
                IntelligenceTestData.expense(3, 5_000, LocalDate.of(2026, 3, 15), "月订阅"));
        var yearly = List.of(
                IntelligenceTestData.expense(11, 5_000, LocalDate.of(2023, 5, 1), "年订阅"),
                IntelligenceTestData.expense(12, 5_000, LocalDate.of(2024, 5, 8), "年订阅"),
                IntelligenceTestData.expense(13, 5_000, LocalDate.of(2025, 5, 15), "年订阅"));
        var monthResult = engine.analyze(IntelligenceTestData.dataset(range, monthly),
                IntelligenceTestData.scope(range), GENERATED);
        var yearResult = engine.analyze(IntelligenceTestData.dataset(range, yearly),
                IntelligenceTestData.scope(range), GENERATED);
        assertTrue(monthResult.findings().isEmpty());
        assertTrue(yearResult.findings().isEmpty());
    }

    @Test
    void incomeRuleDoesNotSuppressExpenseAndOutputIgnoresInputOrdering() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2027, 2, 1));
        List<AnalysisTransaction> rows = new ArrayList<>(List.of(
                IntelligenceTestData.expense(1, 5_000, LocalDate.of(2026, 11, 5), "服务费"),
                IntelligenceTestData.expense(2, 5_000, LocalDate.of(2026, 12, 5), "服务费"),
                IntelligenceTestData.expense(3, 5_000, LocalDate.of(2027, 1, 5), "服务费")));
        var original = IntelligenceTestData.monthlyRule(7, 5_000, "服务费");
        var income = new AnalysisRecurringRule(original.ruleId(), original.ownerMemberId(),
                TxnType.INCOME, original.amount(), original.accountId(), original.categoryId(),
                original.rootCategoryId(), original.frequency(), original.intervalCount(),
                original.startDate(), original.status(), original.normalizedRemark());
        var expected = engine.analyze(IntelligenceTestData.dataset(range, rows, List.of(income)),
                IntelligenceTestData.scope(range), GENERATED);
        Collections.reverse(rows);
        var actual = engine.analyze(IntelligenceTestData.dataset(range, rows, List.of(income)),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(1, actual.findings().size());
        assertEquals(RecurringCadence.MONTHLY, actual.findings().getFirst().cadence());
        assertEquals(expected, actual);
    }

    @Test
    void emptyHistoryIsExplicitlyInsufficient() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        var result = engine.analyze(IntelligenceTestData.dataset(range, List.of()),
                IntelligenceTestData.scope(range), GENERATED);
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
        assertTrue(result.findings().isEmpty());
    }
}

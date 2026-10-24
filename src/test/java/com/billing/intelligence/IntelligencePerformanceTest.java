package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DateRange;
import com.billing.intelligence.engine.AnomalyDetectionEngine;
import com.billing.intelligence.engine.DuplicateDetectionEngine;
import com.billing.intelligence.engine.RecurringExpenseDetectionEngine;
import com.billing.intelligence.model.AnalysisTransaction;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("perf")
class IntelligencePerformanceTest {
    @Test
    void representativeHistorySizesCompleteWithinFiveSecondsPerRun() {
        DateRange requested = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        for (int size : new int[]{10_000, 50_000, 100_000}) {
            var dataset = IntelligenceTestData.dataset(requested, history(size));
            var scope = IntelligenceTestData.scope(requested);
            LocalDateTime generated = LocalDateTime.of(2026, 10, 20, 8, 0);
            long[] elapsedNanos = new long[5];
            for (int run = 0; run < elapsedNanos.length; run++) {
                long started = System.nanoTime();
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                    new AnomalyDetectionEngine().analyze(dataset, scope, generated,
                            new AnomalyDetectionEngine.Config(100_000, 10));
                    new DuplicateDetectionEngine().analyze(dataset, scope, generated,
                            new DuplicateDetectionEngine.Config(72));
                    new RecurringExpenseDetectionEngine().analyze(dataset, scope, generated);
                });
                elapsedNanos[run] = System.nanoTime() - started;
            }
            Arrays.sort(elapsedNanos);
            System.out.printf(Locale.ROOT,
                    "phase4B engine benchmark rows=%d runs=5 p50Ms=%.3f p95Ms=%.3f%n",
                    size, elapsedNanos[2] / 1_000_000.0, elapsedNanos[4] / 1_000_000.0);
        }
    }

    private List<AnalysisTransaction> history(int size) {
        List<AnalysisTransaction> rows = new ArrayList<>(size);
        LocalDate start = LocalDate.of(2023, 11, 1);
        for (int i = 0; i < size; i++) {
            LocalDate day = start.plusDays(i % 1_096);
            long owner = 10L + i % 5;
            long account = 20L + i % 20;
            long root = 30L + i % 40;
            long minor = 500L + (i % 1_000);
            rows.add(IntelligenceTestData.expense(i + 1L, owner, account, root, minor, day,
                    "性能样本 " + (i % 200), com.billing.domain.TxnSource.MANUAL, true));
        }
        return rows;
    }

    @Test
    void denseDuplicateWindowStillUsesBoundedNeighborComparisons() {
        DateRange requested = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
        List<AnalysisTransaction> rows = new ArrayList<>(100_000);
        LocalDateTime moment = LocalDateTime.of(2026, 10, 8, 9, 0);
        for (int i = 0; i < 100_000; i++) {
            rows.add(IntelligenceTestData.expenseAt(i + 1L, 2_880L, moment,
                    "密集候选 " + i));
        }
        var dataset = IntelligenceTestData.dataset(requested, rows);

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            var result = new DuplicateDetectionEngine().analyze(dataset,
                        IntelligenceTestData.scope(requested),
                        LocalDateTime.of(2026, 10, 20, 8, 0),
                        new DuplicateDetectionEngine.Config(72));
            assertTrue(result.findings().size() <= 1_000);
        });
    }
}

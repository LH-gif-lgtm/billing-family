package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.Txn;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportStatus;
import com.billing.report.ReportType;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * H4 可重复性能矩阵：1K / 10K / 100K 隔离账本，每项操作重复测量并给出中位数/P95。
 *
 * <p>显式运行：
 * {@code mvn -B -Dtest=ReportPerformanceMatrixTest -Dperf.groups=perf -Dperf.excluded.groups= test}
 */
@Tag("perf")
class ReportPerformanceMatrixTest {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-11-01T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    @Test
    @DisplayName("H4：1K/10K/100K 报表读取中位数与 P95")
    void reportPerformanceMatrix() {
        for (int rows : List.of(1_000, 10_000, 100_000)) {
            runSize(rows);
        }
    }

    private void runSize(int rows) {
        Path root = temp.resolve("size-" + rows);
        AppPaths paths = TempDb.paths(root);
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
            long identity = services.authenticationService().identities().getFirst().id();
            services.authenticationService().initializeCredential(identity, "PIN",
                    "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(identity,
                    "482913".toCharArray());
            long accountId = services.accounts().findByName("现金").orElseThrow().id();
            long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                    .orElseThrow().id();
            long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                    .orElseThrow().id();
            seed(services, database.transactions(), admin, accountId, food, rent, rows);
            System.out.printf("PERF-MATRIX size=%d heapUsedMb=%d%n", rows, heapUsedMb());

            ReportQueryService reports = services.reportQueryService();
            ReportRequest summaryRequest = new ReportRequest(ReportType.SUMMARY,
                    ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, null, 10);
            ReportRequest expenseRequest = new ReportRequest(ReportType.CATEGORY,
                    ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, CategoryType.EXPENSE, 10);
            ReportRequest memberRequest = new ReportRequest(ReportType.MEMBER,
                    ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, null, 10);
            ReportRequest structureRequest = new ReportRequest(ReportType.STRUCTURE,
                    ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, null, 10);
            ReportRequest accountRequest = new ReportRequest(ReportType.ACCOUNT_FLOW,
                    ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, null, 10);
            ReportRequest annualRequest = new ReportRequest(ReportType.ANNUAL,
                    ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, null, 10);

            long gcCountBefore = gcCount();
            long gcTimeBefore = gcTimeMs();
            PeakHeap peakHeap = new PeakHeap();
            peakHeap.start();
            long coldStart = System.nanoTime();
            var coldSummary = reports.summary(admin, summaryRequest);
            System.out.printf("PERF-MATRIX size=%d coldSummaryMs=%d%n", rows,
                    (System.nanoTime() - coldStart) / 1_000_000);
            assertEquals(ReportStatus.READY, coldSummary.status());
            print(rows, "summary", measures(5, () -> reports.summary(admin, summaryRequest)));
            print(rows, "category", measures(5, () -> reports.categories(admin, expenseRequest)));
            print(rows, "member", measures(5, () -> reports.members(admin, memberRequest)));
            print(rows, "structural", measures(3, () -> reports.structural(admin, structureRequest)));
            print(rows, "accounts", measures(3, () -> reports.accountFlows(admin, accountRequest)));
            print(rows, "annual", measures(3, () -> reports.annual(admin, annualRequest)));
            peakHeap.stop();
            System.out.printf("PERF-MATRIX size=%d gcCountDelta=%d gcTimeMsDelta=%d peakHeapUsedMb=%d%n",
                    rows, gcCount() - gcCountBefore, gcTimeMs() - gcTimeBefore,
                    peakHeap.peakMb());

            assertEquals(ReportStatus.READY, reports.summary(admin, summaryRequest).status());
            assertTrue(reports.summary(admin, summaryRequest).data().totals().expense().isPositive());
            System.out.printf("PERF-MATRIX size=%d complete heapUsedMb=%d%n", rows, heapUsedMb());
        }
    }

    private static void seed(AppServices services, com.billing.db.TxManager transactions,
            AccessContext admin, long accountId, long food, long rent, int rows) {
        long start = System.nanoTime();
        LocalDate base = LocalDate.of(2026, 11, 1);
        transactions.inTransaction(() -> {
            for (int index = 0; index < rows; index++) {
                LocalDateTime time = base.minusDays(index % 365).atTime(8 + index % 12, 0);
                Txn txn = Txn.expense(Money.ofMinor(100 + index % 700), accountId,
                        index % 2 == 0 ? food : rent, time).withMember(admin.memberId())
                        .withRemark("PERF-MATRIX-" + index);
                long id = services.txns().insert(txn);
                services.familySecurity().saveAccess(SecuredResourceType.TXN, id,
                        admin.householdId(), admin.memberId(), DataVisibility.PRIVATE,
                        LocalDateTime.now(CLOCK));
            }
            return null;
        });
        long elapsed = (System.nanoTime() - start) / 1_000_000;
        System.out.printf("PERF-MATRIX size=%d seedMs=%d%n", rows, elapsed);
    }

    private static List<Sample> measures(int runs, Supplier<?> action) {
        action.get(); // warm-up
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        boolean cpuSupported = threads.isCurrentThreadCpuTimeSupported();
        List<Sample> values = new ArrayList<>();
        for (int index = 0; index < runs; index++) {
            long wallStart = System.nanoTime();
            long cpuStart = cpuSupported ? threads.getCurrentThreadCpuTime() : 0;
            action.get();
            long wallMs = (System.nanoTime() - wallStart) / 1_000_000;
            long cpuMs = cpuSupported
                    ? (threads.getCurrentThreadCpuTime() - cpuStart) / 1_000_000 : wallMs;
            values.add(new Sample(wallMs, cpuMs));
        }
        return values;
    }

    private static void print(int rows, String name, List<Sample> values) {
        List<Long> wall = values.stream().map(Sample::wallMs).sorted().toList();
        List<Long> cpu = values.stream().map(Sample::cpuMs).sorted().toList();
        System.out.printf("PERF-MATRIX size=%d op=%s medianMs=%d p95Ms=%d "
                        + "medianCpuMs=%d p95CpuMs=%d runsWall=%s%n",
                rows, name, median(wall), p95(wall), median(cpu), p95(cpu), wall);
    }

    private static long median(List<Long> values) {
        return values.get(values.size() / 2);
    }

    private static long p95(List<Long> values) {
        return values.get(Math.min(values.size() - 1,
                (int) Math.ceil(values.size() * 0.95) - 1));
    }

    private static long gcCount() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(bean -> Math.max(0, bean.getCollectionCount())).sum();
    }

    private static long gcTimeMs() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(bean -> Math.max(0, bean.getCollectionTime())).sum();
    }

    private record Sample(long wallMs, long cpuMs) { }

    private static final class PeakHeap {
        private volatile boolean running;
        private volatile long peak;
        private Thread thread;

        void start() {
            running = true;
            thread = new Thread(() -> {
                Runtime runtime = Runtime.getRuntime();
                while (running) {
                    long used = runtime.totalMemory() - runtime.freeMemory();
                    if (used > peak) {
                        peak = used;
                    }
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }, "perf-peak-heap");
            thread.setDaemon(true);
            thread.start();
        }

        void stop() {
            running = false;
            if (thread != null) {
                try {
                    thread.join(1000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        long peakMb() {
            return peak / (1024 * 1024);
        }
    }

    private static long heapUsedMb() {
        Runtime runtime = Runtime.getRuntime();
        System.gc();
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
    }
}

package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.infra.Formatters;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.CategoryRequest;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.support.TempDb;
import com.billing.ui.FxBackgroundTasks;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import javafx.application.Platform;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real temporary SQLite, real authorized services, actual FX background dispatch and heap samples. */
@Tag("perf")
class Phase4FPerformanceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDate TODAY = LocalDate.now(CLOCK);
    private static boolean toolkitAvailable;
    @TempDir Path temp;

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (Throwable unavailable) {
            toolkitAvailable = false;
        }
    }

    @Test
    void allModulesAtZeroOneHundredOneThousandAndTenThousandRealSqliteRows() throws Exception {
        Assumptions.assumeTrue(toolkitAvailable, "需要真实 JavaFX 工具包测量事件队列响应");
        for (int rows : new int[]{0, 100, 1_000, 10_000}) {
            AppPaths paths = TempDb.paths(temp.resolve("size-" + rows));
            try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
                AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
                long identityId = services.authenticationService().identities().getFirst().id();
                char[] syntheticPin = {'7', '2', '4', '8', '1', '6'};
                AccessContext actor;
                try {
                    services.authenticationService().initializeCredential(identityId, "PIN", syntheticPin);
                    actor = services.authenticationService().authenticate(identityId, syntheticPin);
                } finally {
                    Arrays.fill(syntheticPin, '\0');
                }
                services.securitySession().switchTo(actor);
                long account = services.familyFinanceService().createAccount(actor,
                        new AccountService.CreateCommand("阶段F隔离性能账户", AccountType.CASH,
                                Money.parse("1000000"), null), DataVisibility.PRIVATE);
                long category = services.categories().findByType(CategoryType.EXPENSE).stream()
                        .filter(value -> value.isSelectable() && !value.excludeFromStats())
                        .map(Category::id).findFirst().orElseThrow();
                seed(database, actor, account, category, rows);
                services.accountService().recalculateBalances();
                assertEquals(rows, services.authorizedFinanceQueries().countTransactions(actor,
                        TxnQuery.builder().build()), "不能用空快照冒充大账本性能");
                var service = services.intelligenceService();
                measure("risks", rows, 5_000, () -> service.analyzeRisks(actor,
                        DateRange.ofMonth(TODAY), PlanningTarget.PERSONAL).allResults());
                measure("category", rows, 5_000, () -> List.of(service.recommendCategories(actor,
                        new CategoryRequest(com.billing.domain.TxnType.EXPENSE,
                                Money.ofMinor(1000), "合成商户", "合成商户"))));
                measure("forecast", rows, 5_000,
                        () -> List.of(service.forecastMonth(actor, PlanningTarget.PERSONAL)));
                measure("budget", rows, 5_000,
                        () -> List.of(service.suggestBudgets(actor, PlanningTarget.PERSONAL)));
                measure("summary", rows, 30_000,
                        () -> List.of(service.monthlySummary(actor, PlanningTarget.PERSONAL)));
                measure("health", rows, 30_000,
                        () -> List.of(service.healthIndicators(actor, PlanningTarget.PERSONAL)));
            }
        }
    }

    private void measure(String module, int rows, long limitMillis,
            Supplier<List<AnalysisResult<?>>> action) throws Exception {
        AtomicLong peakHeap = new AtomicLong(ManagementFactory.getMemoryMXBean()
                .getHeapMemoryUsage().getUsed());
        AtomicLong maxFxDelayNanos = new AtomicLong();
        AtomicLong heartbeats = new AtomicLong();
        var sampler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "phase4f-performance-sampler");
            thread.setDaemon(true);
            return thread;
        });
        sampler.scheduleAtFixedRate(() -> {
            peakHeap.accumulateAndGet(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),
                    Math::max);
            long enqueued = System.nanoTime();
            Platform.runLater(() -> {
                maxFxDelayNanos.accumulateAndGet(System.nanoTime() - enqueued, Math::max);
                heartbeats.incrementAndGet();
            });
        }, 0, 20, TimeUnit.MILLISECONDS);
        CompletableFuture<List<AnalysisResult<?>>> completion = new CompletableFuture<>();
        long started = System.nanoTime();
        try {
            FxBackgroundTasks.submit(() -> {
                assertFalse(Platform.isFxApplicationThread(), "分析必须运行在受控后台线程");
                return action.get();
            }, completion::complete, completion::completeExceptionally);
            List<AnalysisResult<?>> result = completion.get(35, TimeUnit.SECONDS);
            long millis = (System.nanoTime() - started) / 1_000_000L;
            CountDownLatch finalPulse = new CountDownLatch(1);
            Platform.runLater(finalPulse::countDown);
            assertTrue(finalPulse.await(1, TimeUnit.SECONDS), "分析后 JavaFX 事件队列仍应响应");
            assertTrue(millis < limitMillis, module + " 超过既有 " + limitMillis + "ms 门禁");
            result.forEach(item -> {
                assertFalse(item.status() == AnalysisStatus.FAILED
                        || item.status() == AnalysisStatus.NO_PERMISSION
                        || item.status() == AnalysisStatus.STALE, item.conclusion());
                if (rows >= 100) {
                    assertEquals(AnalysisStatus.READY, item.status(), module + " 应有足够真实历史");
                }
            });
            assertTrue(heartbeats.get() > 0, "必须实际观测到 JavaFX 线程探针");
            assertTrue(maxFxDelayNanos.get() < 1_000_000_000L, "FX 事件响应超过 1 秒");
            System.out.printf(Locale.ROOT,
                    "phase4F performance module=%s sqliteRows=%d elapsedMs=%d sampledHeapPeakBytes=%d fxMaxDelayMs=%.3f fxHeartbeats=%d%n",
                    module, rows, millis, peakHeap.get(), maxFxDelayNanos.get() / 1_000_000.0,
                    heartbeats.get());
        } finally {
            sampler.shutdownNow();
        }
    }

    private void seed(Database database, AccessContext actor, long account, long category, int rows) {
        String sql = "INSERT INTO txn(txn_type,amount_minor,account_id,category_id,member_id,"
                + "txn_time,remark,status,source,created_at,updated_at) "
                + "VALUES('EXPENSE',1000,?,?,?,?,?,'NORMAL','MANUAL',?,?)";
        String accessSql = "INSERT INTO resource_access(resource_type,resource_id,household_id,"
                + "owner_member_id,visibility,created_at,updated_at) "
                + "SELECT 'TXN',id,?,?,'PRIVATE',created_at,updated_at FROM txn WHERE account_id=?";
        String stamp = Formatters.toDb(LocalDateTime.now(CLOCK));
        database.transactions().inTransaction(() -> {
            try (PreparedStatement statement = database.connections().writeConnection().prepareStatement(sql)) {
                for (int index = 0; index < rows; index++) {
                    statement.setLong(1, account);
                    statement.setLong(2, category);
                    statement.setLong(3, actor.memberId());
                    // 13 条独立备注的每月 5 日支出（2025-10..2026-10）为周期引擎
                    // 提供真实可检验序列；其余记录仍分布全年，覆盖稳健基线与预测。
                    // 均匀铺满日期只会形成约四日间隔，不能冒充周/月周期样本。
                    LocalDate date;
                    String remark;
                    if (index < 13) {
                        date = TODAY.minusMonths(12L - index).withDayOfMonth(5);
                        remark = "每月合成账单";
                    } else {
                        int remainingRows = rows - 13;
                        long offset = remainingRows <= 1 ? 0
                                : (long) (index - 13) * 384L / (remainingRows - 1);
                        date = LocalDate.of(2025, 10, 1).plusDays(offset);
                        remark = "合成商户";
                    }
                    statement.setString(4, Formatters.toDb(date.atTime(9, 0)));
                    statement.setString(5, remark);
                    statement.setString(6, stamp);
                    statement.setString(7, stamp);
                    statement.addBatch();
                    if ((index + 1) % 1000 == 0) statement.executeBatch();
                }
                statement.executeBatch();
            } catch (SQLException e) {
                throw new IllegalStateException("隔离性能账本写入失败", e);
            }
            try (PreparedStatement statement = database.connections().writeConnection().prepareStatement(accessSql)) {
                statement.setLong(1, actor.householdId());
                statement.setLong(2, actor.memberId());
                statement.setLong(3, account);
                assertEquals(rows, statement.executeUpdate());
            } catch (SQLException e) {
                throw new IllegalStateException("隔离性能权限写入失败", e);
            }
        });
    }
}

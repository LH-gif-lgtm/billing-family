package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.infra.Formatters;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real SQLite authorization, input loading and all three engines; no real ledger is opened. */
@Tag("perf")
class IntelligenceSqlPerformanceTest {
    private static final int ROWS = 10_000;
    private static final int RUNS = 5;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));

    @TempDir
    Path temp;

    @Test
    void tenThousandAuthorizedSqliteTransactionsAnalyzeWithinFiveSecondsPerRun() {
        AppPaths paths = TempDb.paths(temp);
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
            long identityId = services.authenticationService().identities().getFirst().id();
            // Synthetic credential exists only in this @TempDir database.
            char[] syntheticPin = {'7', '2', '4', '8', '1', '6'};
            AccessContext actor;
            try {
                services.authenticationService().initializeCredential(identityId, "PIN", syntheticPin);
                actor = services.authenticationService().authenticate(identityId, syntheticPin);
            } finally {
                Arrays.fill(syntheticPin, '\0');
            }
            long accountId = services.familyFinanceService().createAccount(actor,
                    new AccountService.CreateCommand("隔离性能样本账户", AccountType.CASH,
                            Money.parse("1000000"), null), DataVisibility.PRIVATE);
            List<Long> categoryIds = services.categories().findByType(CategoryType.EXPENSE)
                    .stream().filter(category -> category.isSelectable() && category.level() == 2)
                    .map(category -> category.id()).toList();
            assertTrue(!categoryIds.isEmpty(), "必须使用真实且合法的支出分类");
            seed(database, actor, accountId, categoryIds);
            services.accountService().recalculateBalances();

            DateRange range = DateRange.ofMonth(LocalDate.of(2026, 10, 1));
            TxnQuery authorizedHistory = TxnQuery.builder()
                    .dateRange(range.from().minusYears(3), range.to())
                    .types(EnumSet.of(TxnType.EXPENSE))
                    .statuses(EnumSet.of(TxnStatus.NORMAL)).build();
            assertEquals(ROWS, services.authorizedFinanceQueries()
                    .countTransactions(actor, authorizedHistory),
                    "性能前提：1 万笔样本确实落入同一授权历史范围");

            long[] elapsedNanos = new long[RUNS];
            for (int run = 0; run < RUNS; run++) {
                long started = System.nanoTime();
                var result = services.intelligenceService().analyzeRisks(actor, range);
                elapsedNanos[run] = System.nanoTime() - started;
                System.out.printf(Locale.ROOT,
                        "phase4B sqlite benchmark rows=%d run=%d elapsedMs=%.3f%n",
                        ROWS, run + 1, elapsedNanos[run] / 1_000_000.0);
                assertTrue(result.allResults().stream().noneMatch(item ->
                                item.status() == AnalysisStatus.FAILED
                                        || item.status() == AnalysisStatus.NO_PERMISSION
                                        || item.status() == AnalysisStatus.STALE),
                        "不能用失败或无权限结果冒充快速分析");
                assertEquals(ROWS, result.duplicates().evidence().sampleCount(),
                        "分析必须实际处理全部授权账单");
                assertTrue(elapsedNanos[run] < 5_000_000_000L,
                        "真实 SQLite 全链路应少于 5 秒，实际 "
                                + elapsedNanos[run] / 1_000_000.0 + "ms");
            }
            Arrays.sort(elapsedNanos);
            System.out.printf(Locale.ROOT,
                    "phase4B sqlite benchmark rows=%d runs=%d p50Ms=%.3f p95Ms=%.3f%n",
                    ROWS, RUNS, elapsedNanos[RUNS / 2] / 1_000_000.0,
                    elapsedNanos[RUNS - 1] / 1_000_000.0);
        }
    }

    /** Seed speed is excluded; SQL batching is restricted to the isolated test database. */
    private void seed(Database database, AccessContext actor, long accountId,
            List<Long> categoryIds) {
        String transactionSql = "INSERT INTO txn(txn_type,amount_minor,account_id,category_id,"
                + "member_id,txn_time,remark,status,source,created_at,updated_at) "
                + "VALUES('EXPENSE',?,?,?,?,?,?,'NORMAL','MANUAL',?,?)";
        String accessSql = "INSERT INTO resource_access(resource_type,resource_id,household_id,"
                + "owner_member_id,visibility,created_at,updated_at) "
                + "SELECT 'TXN',id,?,?,'PRIVATE',created_at,updated_at FROM txn WHERE account_id=?";
        LocalDate start = LocalDate.of(2024, 1, 1);
        String stamp = Formatters.toDb(LocalDateTime.now(CLOCK));
        database.transactions().inTransaction(() -> {
            try (PreparedStatement transaction = database.connections().writeConnection()
                    .prepareStatement(transactionSql)) {
                for (int index = 0; index < ROWS; index++) {
                    transaction.setLong(1, 500L + index % 1_000);
                    transaction.setLong(2, accountId);
                    transaction.setLong(3, categoryIds.get(index % categoryIds.size()));
                    transaction.setLong(4, actor.memberId());
                    transaction.setString(5, Formatters.toDb(start.plusDays(index % 1_020)
                            .atTime(9, 0).plusMinutes(index % 480)));
                    transaction.setString(6, "合成性能样本 " + index % 200);
                    transaction.setString(7, stamp);
                    transaction.setString(8, stamp);
                    transaction.addBatch();
                    if ((index + 1) % 1_000 == 0) {
                        transaction.executeBatch();
                    }
                }
                transaction.executeBatch();
            } catch (SQLException e) {
                throw new IllegalStateException("写入隔离性能样本失败", e);
            }
            try (PreparedStatement access = database.connections().writeConnection()
                    .prepareStatement(accessSql)) {
                access.setLong(1, actor.householdId());
                access.setLong(2, actor.memberId());
                access.setLong(3, accountId);
                assertEquals(ROWS, access.executeUpdate(), "每笔样本均须有真实权限归属记录");
            } catch (SQLException e) {
                throw new IllegalStateException("写入隔离性能样本权限失败", e);
            }
        });
    }
}

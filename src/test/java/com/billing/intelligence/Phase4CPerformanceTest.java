package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.infra.Formatters;
import com.billing.intelligence.engine.BudgetSuggestionEngine;
import com.billing.intelligence.engine.CategoryRecommendationEngine;
import com.billing.intelligence.engine.FinancialForecastEngine;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.CategoryRequest;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Repeatable synthetic in-memory and isolated SQLite performance evidence for phase 4C. */
@Tag("perf")
class Phase4CPerformanceTest {
    private static final int RUNS = 5;
    private static final LocalDate AS_OF = LocalDate.of(2026, 10, 20);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final LocalDateTime GENERATED = LocalDateTime.now(CLOCK);
    private static final CategoryRequest REQUEST = new CategoryRequest(TxnType.EXPENSE,
            Money.ofMinor(1000), "性能商户0", "性能商户0");

    @TempDir
    Path temp;

    @Test
    void threeAlgorithmsAtTenFiftyAndOneHundredThousandRows() {
        DateRange requested = DateRange.ofMonth(AS_OF);
        var scope = new AnalysisScope(1, 1, 10, requested, Set.of(TxnType.EXPENSE, TxnType.INCOME));
        List<Category> categories = List.of(root(30), child(31, 30), root(40), child(41, 40),
                root(50), child(51, 50), root(60), child(61, 60));
        for (int size : new int[]{10_000, 50_000, 100_000}) {
            List<AnalysisTransaction> rows = new ArrayList<>(size);
            LocalDate start = AS_OF.minusYears(1);
            for (int i = 0; i < size; i++) {
                long root = 30 + i % 4 * 10;
                rows.add(new AnalysisTransaction(i + 1L, 10, TxnType.EXPENSE,
                        Money.ofMinor(500 + i % 1000), 20 + i % 20, root + 1, root,
                        start.plusDays(i % 365).atTime(9, 0), "性能商户" + i % 200,
                        TxnSource.MANUAL, true, DataVisibility.PRIVATE));
            }
            AnalysisDataset history = new AnalysisDataset(requested,
                    new DateRange(start, AS_OF), rows, List.of());
            PlanningDataset planning = new PlanningDataset(history, categories, List.of(), List.of(),
                    List.of(), AS_OF, PlanningTarget.PERSONAL, 10);
            benchmark("category", size, () -> new CategoryRecommendationEngine()
                    .recommend(history, categories, REQUEST, scope, GENERATED));
            benchmark("forecast", size, () -> new FinancialForecastEngine()
                    .analyze(planning, scope, GENERATED));
            benchmark("budget", size, () -> new BudgetSuggestionEngine()
                    .analyze(planning, scope, GENERATED));
        }
    }

    @Test
    void tenThousandSqliteRowsPassThroughAllThreeAuthorizedServiceCalls() {
        final int rows = 10_000;
        AppPaths paths = TempDb.paths(temp);
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
            long identity = services.authenticationService().identities().getFirst().id();
            char[] syntheticPin = {'7', '2', '4', '8', '1', '6'};
            AccessContext actor;
            try {
                services.authenticationService().initializeCredential(identity, "PIN", syntheticPin);
                actor = services.authenticationService().authenticate(identity, syntheticPin);
            } finally {
                Arrays.fill(syntheticPin, '\0');
            }
            long accountId = services.familyFinanceService().createAccount(actor,
                    new AccountService.CreateCommand("阶段C隔离性能账户", AccountType.CASH,
                            Money.parse("1000000"), null), DataVisibility.PRIVATE);
            List<Long> categories = services.categories().findByType(CategoryType.EXPENSE).stream()
                    .filter(category -> category.isSelectable() && category.level() == 2)
                    .map(Category::id).toList();
            assertTrue(!categories.isEmpty());
            seed(database, actor, accountId, categories, rows);
            services.accountService().recalculateBalances();
            TxnQuery query = TxnQuery.builder().dateRange(AS_OF.minusYears(1), AS_OF)
                    .types(EnumSet.of(TxnType.EXPENSE)).statuses(EnumSet.of(TxnStatus.NORMAL)).build();
            assertEquals(rows, services.authorizedFinanceQueries().countTransactions(actor, query));
            benchmark("sqlite-category", rows, () -> {
                var result = services.intelligenceService().recommendCategories(actor, REQUEST);
                assertEquals(rows, result.evidence().sampleCount(), "必须实际加载全部授权历史");
                return result;
            });
            benchmark("sqlite-forecast", rows, () -> {
                var result = services.intelligenceService().forecastMonth(actor, PlanningTarget.PERSONAL);
                assertEquals(rows, result.evidence().sampleCount(), "必须实际加载全部授权历史");
                return result;
            });
            benchmark("sqlite-budget", rows, () -> services.intelligenceService()
                    .suggestBudgets(actor, PlanningTarget.PERSONAL));
        }
    }

    private void benchmark(String name, int size, Supplier<? extends AnalysisResult<?>> action) {
        long[] elapsedNanos = new long[RUNS];
        for (int run = 0; run < RUNS; run++) {
            long started = System.nanoTime();
            AnalysisResult<?> result = assertTimeoutPreemptively(Duration.ofSeconds(5), action::get);
            elapsedNanos[run] = System.nanoTime() - started;
            assertEquals(AnalysisStatus.READY, result.status(),
                    "不能用失败、无权限或数据不足冒充完成性能分析：" + name + " / " + result.conclusion());
            assertTrue(!result.findings().isEmpty());
        }
        Arrays.sort(elapsedNanos);
        System.out.printf(Locale.ROOT,
                "phase4C benchmark module=%s rows=%d runs=%d p50Ms=%.3f p95Ms=%.3f%n",
                name, size, RUNS, elapsedNanos[RUNS / 2] / 1_000_000.0,
                elapsedNanos[RUNS - 1] / 1_000_000.0);
    }

    private Category root(long id) {
        return new Category(id, "性能分类" + id, CategoryType.EXPENSE, null, 1, ActiveStatus.ACTIVE,
                false, false, false, 0, null, null, null);
    }

    private Category child(long id, long parent) {
        return new Category(id, "性能子类" + id, CategoryType.EXPENSE, parent, 2, ActiveStatus.ACTIVE,
                false, false, false, 0, null, null, null);
    }

    private void seed(Database database, AccessContext actor, long accountId,
            List<Long> categoryIds, int rows) {
        String sql = "INSERT INTO txn(txn_type,amount_minor,account_id,category_id,"
                + "member_id,txn_time,remark,status,source,created_at,updated_at) "
                + "VALUES('EXPENSE',?,?,?,?,?,?,'NORMAL','MANUAL',?,?)";
        String accessSql = "INSERT INTO resource_access(resource_type,resource_id,household_id,"
                + "owner_member_id,visibility,created_at,updated_at) "
                + "SELECT 'TXN',id,?,?,'PRIVATE',created_at,updated_at FROM txn WHERE account_id=?";
        String stamp = Formatters.toDb(GENERATED);
        database.transactions().inTransaction(() -> {
            try (PreparedStatement transaction = database.connections().writeConnection().prepareStatement(sql)) {
                for (int index = 0; index < rows; index++) {
                    transaction.setLong(1, 500 + index % 1000);
                    transaction.setLong(2, accountId);
                    transaction.setLong(3, categoryIds.get(index % categoryIds.size()));
                    transaction.setLong(4, actor.memberId());
                    transaction.setString(5, Formatters.toDb(AS_OF.minusYears(1)
                            .plusDays(index % 365).atTime(9, 0).plusMinutes(index % 480)));
                    transaction.setString(6, "性能商户" + index % categoryIds.size());
                    transaction.setString(7, stamp);
                    transaction.setString(8, stamp);
                    transaction.addBatch();
                    if ((index + 1) % 1000 == 0) {
                        transaction.executeBatch();
                    }
                }
                transaction.executeBatch();
            } catch (SQLException e) {
                throw new IllegalStateException("写入隔离性能数据失败", e);
            }
            try (PreparedStatement access = database.connections().writeConnection().prepareStatement(accessSql)) {
                access.setLong(1, actor.householdId());
                access.setLong(2, actor.memberId());
                access.setLong(3, accountId);
                assertEquals(rows, access.executeUpdate());
            } catch (SQLException e) {
                throw new IllegalStateException("写入隔离性能权限失败", e);
            }
        });
    }
}

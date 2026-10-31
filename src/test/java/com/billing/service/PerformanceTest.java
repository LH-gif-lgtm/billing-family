package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnQuery;
import com.billing.support.TempDb;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * 性能测试（TEST_PLAN §9 的 T-Perf-01 ~ T-Perf-07）。
 *
 * <p>默认<b>不跑</b>（{@code @Tag("perf")}，surefire 里配了 excludedGroups）——
 * 生成 10 万笔账单要几秒钟，日常开发没必要每次都等。需要时：
 * <pre>mvn verify -Dgroups=perf</pre>
 *
 * <h2>数据是怎么造出来的</h2>
 * 用 {@code addBatch/executeBatch} 直接批量写入 10 万行（绕开 Service），
 * 然后调 {@code recalculateBalances} 把余额缓存修好——因为本类测的是<b>查询</b>性能，
 * 不是写入性能；如果走 Service 逐笔写入，光造数据就要几分钟，而结果与查询速度无关。
 *
 * <p>阈值刻意定得宽松（见各用例的毫秒数）：性能测试在共享 CI 机器上很容易因为一次
 * GC 或杀毒扫描而抖动，定得太紧会变成"随机失败"，然后被人无视。
 * 这些阈值的价值在于<b>发现量级问题</b>（例如"从 50ms 变成 5s"），而不是精确测量。
 */
@Tag("perf")
class PerformanceTest extends ServiceTestBase {

    /** 账单总条数（与验收标准里的"10 万笔"一致）。 */
    private static final int TXN_COUNT = 100_000;

    /** 造好的数据在整类测试间复用一次，避免每个用例都重新生成。 */
    private static boolean seeded;

    /** 数据准备一次即可（跨用例复用），因此它不随 @BeforeEach 重建。 */
    private static boolean seededInThisJvm() {
        return seeded;
    }

    @Test
    @DisplayName("T-Perf-01：10 万笔下列表分页仍然很快（首页与末页都一样）")
    void pagingIsFast() {
        seedIfNeeded();

        long first = timeOf(() -> txns.search(page(1)));
        long last = timeOf(() -> txns.search(page(TXN_COUNT / 50)));

        assertTrue(first < 500, "首页查询应当远快于 500ms，实际 " + first + "ms");
        assertTrue(last < 500, "深翻页也应当快（id 次级排序保证稳定），实际 " + last + "ms");
    }

    @Test
    @DisplayName("T-Perf-02：月度收支合计在 10 万笔下仍然可用")
    void monthlyStatsAreFast() {
        seedIfNeeded();

        long millis = timeOf(() -> reportService.totals(DateRange.ofMonth(LocalDate.now())));

        assertTrue(millis < 1000, "月度合计应当快于 1000ms，实际 " + millis + "ms");
    }

    @Test
    @DisplayName("T-Perf-03：年度分类排行（含子分类归并）在 10 万笔下仍然可用")
    void yearlyCategoryReportIsFast() {
        seedIfNeeded();

        long millis = timeOf(() -> reportService.categoryStats(DateRange.ofYear(LocalDate.now().getYear()),
                CategoryType.EXPENSE));

        assertTrue(millis < 2000, "年度分类报表应当快于 2000ms，实际 " + millis + "ms");
    }

    @Test
    @DisplayName("T-Perf-04：12 个月趋势与 30 天日趋势在 10 万笔下仍然可用")
    void trendsAreFast() {
        seedIfNeeded();

        long monthly = timeOf(() -> reportService.recentMonthsTrend(LocalDate.now(), 12));
        long daily = timeOf(() -> reportService.dailyTrend(DateRange.ofLastDays(LocalDate.now(), 30)));

        assertTrue(monthly < 1000, "月趋势应当快于 1000ms，实际 " + monthly + "ms");
        assertTrue(daily < 1000, "日趋势应当快于 1000ms，实际 " + daily + "ms");
    }

    @Test
    @DisplayName("T-Perf-05：总览快照（6 卡 + 4 图）在 10 万笔下仍然可用")
    void dashboardSnapshotIsFast() {
        seedIfNeeded();

        long millis = timeOf(() -> dashboardService.snapshot(LocalDate.now()));

        assertTrue(millis < 3000, "总览快照应当快于 3000ms，实际 " + millis + "ms");
    }

    @Test
    @DisplayName("T-Perf-06：预算已用额（分类含子分类）在 10 万笔下仍然可用")
    void budgetUsageIsFast() {
        seedIfNeeded();
        budgetService.save(adminActor(), BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(LocalDate.now()),
                foodParentId, Money.parse("3000"), 80, 100, 120, null);

        long millis = timeOf(() -> budgetService.list(BudgetPeriod.MONTH,
                BudgetPeriod.MONTH.keyOf(LocalDate.now())));

        assertTrue(millis < 1500, "预算已用额应当快于 1500ms，实际 " + millis + "ms");
    }

    @Test
    @DisplayName("T-Perf-07（BR-919）：导出 10 万行不 OOM（SXSSF 只保留 100 行在内存里）")
    void exportHandlesHundredThousandRows() throws Exception {
        seedIfNeeded();
        Path dir = temp.resolve("perf-export");

        long millis = timeOf(() -> exportService.exportXlsx(
                TxnQuery.builder().includeVoided(true).pageSize(TxnQuery.MAX_PAGE_SIZE).build(), dir));

        Path file = Files.list(dir).findFirst().orElseThrow();
        assertTrue(Files.size(file) > 1024 * 1024, "10 万行的 xlsx 应当有数 MB，实际 "
                + Files.size(file) + " 字节");
        // 内存峰值不做断言：JVM 里的"峰值内存"测量噪声极大，容易变成随机失败。
        // 结构性保证是 SXSSFWorkbook(100) —— 只有 100 行留在内存、其余溢出到临时文件。
        assertTrue(millis < 120_000, "导出应当在两分钟内完成，实际 " + millis + "ms");
    }

    // ================= 数据准备 =================

    private void seedIfNeeded() {
        if (seededInThisJvm()) {
            return;
        }
        seedBulkTxns();
        accountService.recalculateBalances();
        seeded = true;
        // "数据确实造出来了"的断言：否则下面的 0ms 可能只是"查了一张空表"——
        // 那是性能测试最容易被自己骗到的地方
        long actual = txns.count(TxnQuery.builder().includeVoided(true).build());
        assertEquals(TXN_COUNT, actual,
                "性能测试的前提是表里真的有 " + TXN_COUNT + " 笔账单，实际 " + actual + " 笔");
    }

    /** 批量写入 10 万笔账单（直接 JDBC 批处理，绕开 Service 的逐笔效应）。 */
    private void seedBulkTxns() {
        long bankId = accounts.insert(Account.create("储蓄卡", AccountType.BANK_CARD,
                Money.parse("1000000")));
        List<Long> categoryIds = new ArrayList<>();
        categories.findByType(CategoryType.EXPENSE).stream()
                .filter(category -> category.isSelectable())
                .forEach(category -> categoryIds.add(category.id()));
        List<Long> incomeCategoryIds = new ArrayList<>();
        categories.findByType(CategoryType.INCOME).stream()
                .filter(category -> category.isSelectable())
                .forEach(category -> incomeCategoryIds.add(category.id()));
        String insertSql = "INSERT INTO txn(txn_type, amount_minor, account_id, category_id, member_id, txn_time, remark, status, source, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)";
        java.time.format.DateTimeFormatter stamp =
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            LocalDateTime start = LocalDate.now().minusYears(2).atStartOfDay().plusHours(9);
            for (int index = 0; index < TXN_COUNT; index++) {
                // 每 20 笔里放一笔收入：收入行必须配收入分类（数据库触发器会拦下不一致的组合，
                // 造数时就得守规矩——这也是那条触发器存在的意义）
                boolean income = index % 20 == 0;
                ps.setString(1, income ? "INCOME" : "EXPENSE");
                ps.setLong(2, 100 + (index % 50_000));
                ps.setLong(3, bankId);
                ps.setLong(4, income
                        ? incomeCategoryIds.get((index / 20) % incomeCategoryIds.size())
                        : categoryIds.get(index % categoryIds.size()));
                ps.setLong(5, meId);
                // 均匀铺满两年，让"月度/年度/趋势"三类查询都有真实的数据分布
                ps.setString(6, start.plusMinutes(index * 10L).format(stamp));
                ps.setString(7, "性能测试第 " + index + " 笔");
                ps.setString(8, "NORMAL");
                ps.setString(9, "MANUAL");
                ps.setString(10, start.format(stamp));
                ps.setString(11, start.format(stamp));
                ps.addBatch();
                if (index % 5000 == 0) {
                    ps.executeBatch();
                }
            }
            ps.executeBatch();
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("造性能测试数据失败：" + e.getMessage(), e);
        }
    }

    private TxnQuery page(int pageNumber) {
        return TxnQuery.builder().includeVoided(true)
                .sort(TxnQuery.SortField.TIME, true)
                .page(pageNumber).pageSize(50).build();
    }

    /**
     * 执行并返回耗时（毫秒），同时打印出来。
     *
     * <p>打印是刻意的：性能测试的价值一半在"是否通过"，另一半在"实测是多少"。
     * 阶段门与文档里记的就是这些数字，靠 assertion 的阈值是记不下来的。
     */
    private long timeOf(Runnable action) {
        long start = System.nanoTime();
        action.run();
        long millis = (System.nanoTime() - start) / 1_000_000;
        System.out.printf("[perf] %s：%d ms%n",
                StackWalker.getInstance().walk(frames -> frames.skip(1).findFirst()
                        .map(frame -> frame.getMethodName()).orElse("?")), millis);
        return millis;
    }
}

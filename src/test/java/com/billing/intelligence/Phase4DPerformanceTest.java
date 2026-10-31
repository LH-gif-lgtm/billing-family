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
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.HealthIndicator;
import com.billing.intelligence.model.HealthReport;
import com.billing.intelligence.model.MonthlySummary;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 第四阶段 D 性能验证：约一万笔账单下总结与健康指标的一次完成时间。
 *
 * <p>断言的是工程约束而非精确基准：在固定时钟、临时库、一万行合成数据的条件下，
 * 两个引擎必须整批完成且结果正确（金额分毫不差），单次耗时不超过 30 秒——
 * 实测值打印到标准输出并记录在验收报告里，作为后续优化的基线。
 * 数据写入走生产服务（逐笔校验 + 记账），写入耗时单独计量、不计入引擎耗时。
 */
class Phase4DPerformanceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private static final long TIME_BUDGET_MILLIS = 30_000;
    private static final int HISTORY_MONTHS = 12;
    private static final int EXPENSES_PER_HISTORY_MONTH = 700;
    private static final int CURRENT_MONTH_EXPENSES = 300;

    @TempDir
    Path temp;

    @Test
    void tenThousandTxnsCompleteWithinBudgetWithExactTotals() {
        AppPaths paths = TempDb.paths(temp.resolve("perf"));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        try {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
            long adminId = services.authenticationService().identities().getFirst().id();
            services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
            AccessContext admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
            services.securitySession().switchTo(admin);
            long memberId = services.memberService().create("性能测试成员", null);
            long identity = services.authenticationService().registerIdentity(admin, memberId,
                    FamilyRole.MEMBER);
            services.authenticationService().initializeCredential(identity, "PIN", "135790".toCharArray());
            AccessContext member = services.authenticationService().authenticate(identity, "135790".toCharArray());
            services.securitySession().switchTo(member);
            long root = services.categoryService().create(new CategoryService.CreateCommand(
                    "性能测试分类", CategoryType.EXPENSE, null, null));
            long incomeCategory = services.categoryService().create(new CategoryService.CreateCommand(
                    "性能测试收入", CategoryType.INCOME, null, null));
            long account = services.familyFinanceService().createAccount(member,
                    new AccountService.CreateCommand("性能测试账户", AccountType.CASH,
                            Money.parse("10000000"), null), DataVisibility.PRIVATE);
            FamilyFinanceSeed seeder = new FamilyFinanceSeed(services, member, account, root,
                    incomeCategory);

            long seedStarted = System.nanoTime();
            int seeded = seeder.seedAll();
            long seedMillis = (System.nanoTime() - seedStarted) / 1_000_000L;
            System.out.printf("[性能] 写入 %d 笔账单耗时 %d ms%n", seeded, seedMillis);

            var service = services.intelligenceService();

            long summaryStarted = System.nanoTime();
            AnalysisResult<MonthlySummary> summary = service.monthlySummary(member,
                    PlanningTarget.PERSONAL);
            long summaryMillis = (System.nanoTime() - summaryStarted) / 1_000_000L;

            long healthStarted = System.nanoTime();
            AnalysisResult<HealthReport> health = service.healthIndicators(member,
                    PlanningTarget.PERSONAL);
            long healthMillis = (System.nanoTime() - healthStarted) / 1_000_000L;

            System.out.printf("[性能] monthlySummary=%d ms，healthIndicators=%d ms（预算 %d ms）%n",
                    summaryMillis, healthMillis, TIME_BUDGET_MILLIS);

            assertEquals(AnalysisStatus.READY, summary.status(), summary.conclusion());
            MonthlySummary finding = summary.findings().getFirst();
            assertEquals(CURRENT_MONTH_EXPENSES * 1_000L,
                    finding.expense().toMinor(),
                    "本月 300 笔 ¥10 支出 = 300,000 分，必须分毫不差");
            assertEquals(30 * 1_000L, finding.income().toMinor(),
                    "本月 30 笔 ¥10 收入 = 30,000 分，必须分毫不差");
            assertTrue(summaryMillis <= TIME_BUDGET_MILLIS,
                    "总结耗时 " + summaryMillis + "ms 超出预算 " + TIME_BUDGET_MILLIS + "ms");

            assertEquals(AnalysisStatus.READY, health.status(), health.conclusion());
            HealthReport report = health.findings().getFirst();
            assertEquals(HealthIndicator.DataSufficiency.SUFFICIENT,
                    report.indicators().stream()
                            .filter(item -> item.key().equals("health.expense-trend"))
                            .findFirst().orElseThrow().sufficiency(),
                    "12 个完整月足够支撑趋势指标");
            assertTrue(healthMillis <= TIME_BUDGET_MILLIS,
                    "健康指标耗时 " + healthMillis + "ms 超出预算");
        } finally {
            database.close();
        }
    }

    /** 逐笔走生产记账服务的批量写夹具。 */
    private record FamilyFinanceSeed(AppServices services, AccessContext member, long account,
                                     long categoryId, long incomeCategoryId) {
        int seedAll() {
            int count = 0;
            // 2025-10..2026-09 共 12 个完整月，每月 700 笔支出 + 70 笔收入
            for (int back = HISTORY_MONTHS; back >= 1; back--) {
                var month = java.time.YearMonth.from(java.time.LocalDate.of(2026, 10, 20)
                        .minusMonths(back));
                for (int day = 1; day <= EXPENSES_PER_HISTORY_MONTH; day++) {
                    seed(services, member, account, month.atDay(Math.min(day,
                            month.lengthOfMonth())).atTime(9, 0), TxnType.EXPENSE, "10",
                            categoryId);
                    count++;
                }
                for (int day = 1; day <= 70; day++) {
                    seed(services, member, account, month.atDay(Math.min(day,
                            month.lengthOfMonth())).atTime(10, 0), TxnType.INCOME, "10",
                            incomeCategoryId);
                    count++;
                }
            }
            // 本月：300 笔支出 + 30 笔收入
            for (int day = 1; day <= CURRENT_MONTH_EXPENSES; day++) {
                seed(services, member, account, java.time.LocalDate.of(2026, 10,
                        Math.min(day, 20)).atTime(9, 0), TxnType.EXPENSE, "10", categoryId);
                count++;
            }
            for (int day = 1; day <= 30; day++) {
                seed(services, member, account, java.time.LocalDate.of(2026, 10,
                        Math.min(day, 20)).atTime(10, 0), TxnType.INCOME, "10", incomeCategoryId);
                count++;
            }
            return count;
        }

        private static void seed(AppServices services, AccessContext member, long account,
                LocalDateTime at, TxnType type, String amount, long categoryId) {
            TransactionCommand command = type == TxnType.EXPENSE
                    ? TransactionCommand.expense(Money.parse(amount), account, categoryId, at)
                    : TransactionCommand.income(Money.parse(amount), account, categoryId, at);
            services.familyFinanceService().createTransaction(member,
                    command.withRemark("性能测试账单").confirmedByUser(), DataVisibility.PRIVATE);
        }
    }
}

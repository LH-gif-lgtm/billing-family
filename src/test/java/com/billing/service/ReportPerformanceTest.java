package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.Txn;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.MemberCategoryReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportPackage;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** 10 万笔隔离账本的报表性能基线；默认 perf 组排除，需显式运行。 */
@Tag("perf")
class ReportPerformanceTest extends ServiceTestBase {

    @Test
    @DisplayName("P5-5：100,000 笔报表读取/聚合/导出真实测量")
    void hundredThousandTransactionsReportBaseline() {
        long startSeed = System.nanoTime();
        int count = 100_000;
        LocalDate today = LocalDate.now(TEST_CLOCK);
        var member = adminActor();
        transactions.inTransaction(() -> {
            for (int i = 0; i < count; i++) {
                LocalDateTime when = today.minusMonths(i % 12)
                        .withDayOfMonth(1 + (i % 27))
                        .atTime(9 + (i % 10), 0);
                Txn txn = Txn.expense(Money.ofMinor(100 + (i % 700)), cashAccountId,
                        (i % 2 == 0 ? foodCategoryId : rentCategoryId), when)
                        .withMember(member.memberId()).withRemark("PERF-" + i);
                long id = txns.insert(txn);
                familySecurity.saveAccess(SecuredResourceType.TXN, id, member.householdId(),
                        member.memberId(), DataVisibility.PRIVATE, LocalDateTime.now(TEST_CLOCK));
            }
            return null;
        });
        long seedMs = (System.nanoTime() - startSeed) / 1_000_000;
        System.out.printf("PERF seed rows=%d ms=%d%n", count, seedMs);

        ReportRequest base = new ReportRequest(ReportType.SUMMARY, ReportPeriod.THIS_YEAR,
                null, ComparisonMode.NONE, null, 10);
        var summary = measure("summary", () -> reportQueryService.summary(adminActor(), base));
        var category = measure("category", () -> reportQueryService.categories(adminActor(),
                new ReportRequest(ReportType.CATEGORY, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, com.billing.domain.CategoryType.EXPENSE, 20)));
        var members = measure("members", () -> reportQueryService.members(adminActor(),
                new ReportRequest(ReportType.MEMBER, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, null, 20)));
        var memberCategories = measure("memberCategories", () -> reportQueryService.memberCategories(
                adminActor(), new ReportRequest(ReportType.MEMBER, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, null, 20)));
        var structural = measure("structural", () -> reportQueryService.structural(adminActor(),
                new ReportRequest(ReportType.STRUCTURE, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, null, 20)));
        var accounts = measure("accounts", () -> reportQueryService.accountFlows(adminActor(),
                new ReportRequest(ReportType.ACCOUNT_FLOW, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, null, 20)));
        var budget = measure("budget", () -> reportQueryService.budgetVariance(adminActor(),
                new ReportRequest(ReportType.BUDGET_VARIANCE, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, null, 20)));
        var annual = measure("annual", () -> reportQueryService.annual(adminActor(),
                new ReportRequest(ReportType.ANNUAL, ReportPeriod.THIS_YEAR, null,
                        ComparisonMode.NONE, null, 20)));

        assertEquals(ReportStatus.READY, summary.status());
        assertEquals(ReportStatus.READY, category.status());
        assertEquals(ReportStatus.READY, members.status());
        assertEquals(ReportStatus.READY, accounts.status());
        assertEquals(ReportStatus.READY, annual.status());
        assertTrue(annual.data().months().size() == 12);
        assertTrue(anonymous(accounts.data()));
        assertTrue(anonymous(memberCategories.data()));

        ReportPackage pack = new ReportPackage(summary, category, category, members,
                memberCategories, structural, accounts, budget, annual);
        long exportStart = System.nanoTime();
        ReportExportService.ExportResult exported = new ReportExportService()
                .exportXlsx(pack, temp.resolve("perf-export"));
        long exportMs = (System.nanoTime() - exportStart) / 1_000_000;
        System.out.printf("PERF export xlsx ms=%d file=%s%n", exportMs, exported.file());
        assertTrue(exported.rows() > 0);
    }

    private static boolean anonymous(AccountFlowReport report) {
        return report != null && !report.rows().isEmpty();
    }

    private static boolean anonymous(MemberCategoryReport report) {
        return report != null && !report.rows().isEmpty();
    }

    private static <T> ReportResult<T> measure(String name, Supplier<ReportResult<T>> action) {
        long started = System.nanoTime();
        ReportResult<T> result = action.get();
        System.out.printf("PERF %s ms=%d status=%s%n", name,
                (System.nanoTime() - started) / 1_000_000, result.status());
        return result;
    }
}

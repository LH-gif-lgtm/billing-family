package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.MemberReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportQueryServiceTest extends ServiceTestBase {

    @Test
    @DisplayName("P5-1：汇总、比较期、分类 TOP N、成员、账户流、预算偏差、年度报告")
    void buildsProfessionalReportModelsFromAuthorizedData() {
        long savingsId = familyFinanceService.createAccount(adminActor(),
                new AccountService.CreateCommand("测试储蓄", AccountType.BANK_CARD, Money.ZERO, null),
                DataVisibility.PRIVATE);
        LocalDate today = LocalDate.now(TEST_CLOCK);
        LocalDate previousDay = today.minusMonths(1).withDayOfMonth(5);

        createIncome(previousDay.atTime(9, 0), "500");
        createExpense(previousDay.atTime(12, 0), "100", foodCategoryId);
        createIncome(today.withDayOfMonth(5).atTime(9, 0), "1000");
        createExpense(today.withDayOfMonth(6).atTime(12, 0), "300", foodCategoryId);
        createExpense(today.withDayOfMonth(7).atTime(12, 0), "200", rentCategoryId);
        familyFinanceService.createTransaction(adminActor(),
                TransactionCommand.transfer(Money.parse("100"), cashAccountId, savingsId,
                        today.withDayOfMonth(8).atTime(12, 0)).confirmedByUser(),
                DataVisibility.PRIVATE);
        familyFinanceService.adjustBalance(adminActor(), cashAccountId,
                accounts.findById(cashAccountId).orElseThrow().balanceMinor()
                        .add(Money.parse("50")), "对账");

        ReportRequest summaryRequest = new ReportRequest(ReportType.SUMMARY,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.PREVIOUS_PERIOD, null, 0);
        ReportResult<ReportSummary> summary = reportQueryService.summary(adminActor(), summaryRequest);
        assertEquals(ReportStatus.READY, summary.status());
        assertNotNull(summary.data());
        assertEquals(Money.parse("1000"), summary.data().totals().income());
        assertEquals(Money.parse("500"), summary.data().totals().expense());
        assertEquals(Money.parse("500"), summary.data().totals().net());
        assertEquals(1, summary.data().totals().incomeCount());
        assertEquals(2, summary.data().totals().expenseCount());
        assertEquals(Money.parse("1000"), summary.data().averageIncome());
        assertEquals(Money.parse("250"), summary.data().averageExpense());
        ReportComparison comparison = summary.data().comparison();
        assertEquals(ReportComparison.Availability.AVAILABLE, comparison.availability());
        assertEquals(Money.parse("500"), comparison.incomeDelta());
        assertEquals(100, comparison.incomePercent().getAsInt(),
                "当前 1000 / 上期 500，增长 100%");

        ReportRequest categoryRequest = new ReportRequest(ReportType.CATEGORY,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, CategoryType.EXPENSE, 1);
        ReportResult<CategoryReport> category = reportQueryService.categories(adminActor(), categoryRequest);
        assertEquals(ReportStatus.READY, category.status());
        assertEquals(Money.parse("500"), category.data().total());
        assertEquals(2, category.data().rows().size(), "TOP 1 + 其他");
        assertEquals(foodParentId, category.data().rows().get(0).categoryId(),
                "分类报表按一级分类归并");
        assertEquals(Money.parse("300"), category.data().rows().get(0).amount());
        assertEquals(6000, category.data().rows().get(0).shareBasisPoints());
        assertEquals(0, category.data().rows().get(1).categoryId());
        assertEquals(Money.parse("200"), category.data().rows().get(1).amount(), "其他必须合计正确");

        ReportRequest memberRequest = new ReportRequest(ReportType.MEMBER,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.PREVIOUS_PERIOD, null, 0);
        ReportResult<MemberReport> members = reportQueryService.members(adminActor(), memberRequest);
        assertEquals(ReportStatus.READY, members.status());
        MemberReport.Row member = members.data().rows().get(0);
        assertEquals(Money.parse("500"), member.expense());
        assertEquals(10000, member.shareBasisPoints());
        assertEquals(400, member.changePercent().getAsInt(), "500 相对 100 增长 400%");

        var memberCategories = reportQueryService.memberCategories(adminActor(),
                new ReportRequest(ReportType.MEMBER, ReportPeriod.THIS_MONTH, null,
                        ComparisonMode.NONE, null, 0));
        assertEquals(ReportStatus.READY, memberCategories.status());
        assertEquals(Money.parse("500"), memberCategories.data().total());
        assertEquals(2, memberCategories.data().rows().size(), "餐饮 + 居住");
        assertEquals(Money.parse("500"), memberCategories.data().rows().stream()
                .map(com.billing.report.MemberCategoryReport.Row::amount)
                .reduce(Money.ZERO, Money::add));

        ReportRequest accountRequest = new ReportRequest(ReportType.ACCOUNT_FLOW,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0);
        ReportResult<AccountFlowReport> account = reportQueryService.accountFlows(adminActor(), accountRequest);
        assertEquals(ReportStatus.READY, account.status());
        AccountFlowReport.Row cash = account.data().rows().stream()
                .filter(row -> row.accountName().equals("现金")).findFirst().orElseThrow();
        assertEquals(Money.parse("500"), cash.expense());
        assertEquals(Money.parse("100"), cash.transferOut());
        assertEquals(Money.parse("50"), cash.adjustment());
        assertFalse(cash.periodComplete(), "可见流水不能证明完整账户对账");
        AccountFlowReport.Row savings = account.data().rows().stream()
                .filter(row -> row.accountName().equals("测试储蓄")).findFirst().orElseThrow();
        assertEquals(Money.parse("100"), savings.transferIn());

        familyFinanceService.saveBudget(adminActor(), BudgetPeriod.MONTH,
                BudgetPeriod.MONTH.keyOf(today), null, Money.parse("100"), 80, 100, 120,
                null, DataVisibility.PRIVATE);
        ReportRequest budgetRequest = new ReportRequest(ReportType.BUDGET_VARIANCE,
                ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 0);
        ReportResult<BudgetVarianceReport> budget = reportQueryService.budgetVariance(adminActor(),
                budgetRequest);
        assertEquals(ReportStatus.READY, budget.status());
        assertEquals(Money.parse("100"), budget.data().totalBudget());
        assertEquals(Money.parse("500"), budget.data().totalUsed());
        assertTrue(budget.data().rows().get(0).overBudget());

        ReportRequest annualRequest = new ReportRequest(ReportType.ANNUAL,
                ReportPeriod.THIS_YEAR, null, ComparisonMode.NONE, null, 5);
        ReportResult<AnnualReport> annual = reportQueryService.annual(adminActor(), annualRequest);
        assertEquals(ReportStatus.READY, annual.status());
        assertEquals(today.getYear(), annual.data().year());
        assertEquals(12, annual.data().months().size());
        assertEquals(Money.parse("1500"), annual.data().summary().totals().income());
        assertEquals(Money.parse("600"), annual.data().summary().totals().expense());
        assertEquals(annual.data().summary().totals(),
                annual.data().months().stream().map(AnnualReport.MonthRow::totals)
                        .reduce(com.billing.domain.PeriodTotals.EMPTY,
                                com.billing.domain.PeriodTotals::plus));

        // 即使页头选的是“本月”，年度页签也必须是完整自然年，不能把本月合计当成年合计。
        ReportResult<AnnualReport> annualFromMonth = reportQueryService.annual(adminActor(),
                new ReportRequest(ReportType.ANNUAL, ReportPeriod.THIS_MONTH, null,
                        ComparisonMode.NONE, null, 5));
        assertEquals(Money.parse("1500"), annualFromMonth.data().summary().totals().income());
        assertEquals(Money.parse("600"), annualFromMonth.data().summary().totals().expense());
        assertEquals(12, annualFromMonth.data().months().size());
    }

    private void createIncome(java.time.LocalDateTime when, String amount) {
        familyFinanceService.createTransaction(adminActor(),
                TransactionCommand.income(Money.parse(amount), cashAccountId, salaryCategoryId, when)
                        .confirmedByUser(), DataVisibility.PRIVATE);
    }

    private void createExpense(java.time.LocalDateTime when, String amount, long categoryId) {
        familyFinanceService.createTransaction(adminActor(),
                TransactionCommand.expense(Money.parse(amount), cashAccountId, categoryId, when)
                        .confirmedByUser(), DataVisibility.PRIVATE);
    }
}

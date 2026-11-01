package com.billing.ui.viewmodel;

import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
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
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.security.AccessContext;
import com.billing.service.ReportQueryService;

/**
 * P5-2 报表工作台的数据装载。UI 线程只负责展示；本类可在后台线程调用。
 *
 * <p>一次装载六个报表结果，所有请求使用同一个 period/custom/comparison/topN。
 * 报表数据本身不做缓存；切换身份/范围后必须重新装载。
 */
public final class ReportCenterViewModel {
    private final ReportQueryService reports;

    public ReportCenterViewModel(ReportQueryService reports) {
        this.reports = reports;
    }

    public ReportPackage load(AccessContext actor, ReportPeriod period, DateRange customRange,
            ComparisonMode comparison, int topN) {
        ReportRequest summary = new ReportRequest(ReportType.SUMMARY, period, customRange,
                comparison, null, topN);
        ReportRequest expense = new ReportRequest(ReportType.CATEGORY, period, customRange,
                comparison, CategoryType.EXPENSE, topN);
        ReportRequest income = new ReportRequest(ReportType.CATEGORY, period, customRange,
                comparison, CategoryType.INCOME, topN);
        ReportRequest member = new ReportRequest(ReportType.MEMBER, period, customRange,
                comparison, null, topN);
        ReportRequest memberCategory = new ReportRequest(ReportType.MEMBER, period, customRange,
                comparison, null, topN);
        ReportRequest structural = new ReportRequest(ReportType.STRUCTURE, period, customRange,
                ComparisonMode.NONE, null, topN);
        ReportRequest account = new ReportRequest(ReportType.ACCOUNT_FLOW, period, customRange,
                ComparisonMode.NONE, null, topN);
        ReportRequest budget = new ReportRequest(ReportType.BUDGET_VARIANCE, period, customRange,
                ComparisonMode.NONE, null, topN);
        ReportRequest annual = new ReportRequest(ReportType.ANNUAL, period, customRange,
                comparison, null, topN);
        var summaryResult = reports.summary(actor, summary);
        ensureActive();
        var expenseResult = reports.categories(actor, expense);
        ensureActive();
        var incomeResult = reports.categories(actor, income);
        ensureActive();
        var memberResult = reports.members(actor, member);
        ensureActive();
        var memberCategoryResult = reports.memberCategories(actor, memberCategory);
        ensureActive();
        var structuralResult = reports.structural(actor, structural);
        ensureActive();
        var accountResult = reports.accountFlows(actor, account);
        ensureActive();
        var budgetResult = reports.budgetVariance(actor, budget);
        ensureActive();
        var annualResult = reports.annual(actor, annual);
        return new ReportPackage(summaryResult, expenseResult, incomeResult, memberResult,
                memberCategoryResult, structuralResult, accountResult, budgetResult, annualResult);
    }

    private static void ensureActive() {
        if (Thread.currentThread().isInterrupted()) {
            throw new java.util.concurrent.CancellationException("报表查询已取消");
        }
    }

}

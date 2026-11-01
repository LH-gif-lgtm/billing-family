package com.billing.report;

/** 一次报表装载的完整结果包；供工作台展示与报表级导出共用。 */
public record ReportPackage(
        ReportResult<ReportSummary> summary,
        ReportResult<CategoryReport> expenseCategories,
        ReportResult<CategoryReport> incomeCategories,
        ReportResult<MemberReport> members,
        ReportResult<MemberCategoryReport> memberCategories,
        ReportResult<StructuralReport> structural,
        ReportResult<AccountFlowReport> accounts,
        ReportResult<BudgetVarianceReport> budget,
        ReportResult<AnnualReport> annual) {
}

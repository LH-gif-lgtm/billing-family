package com.billing.report;

import com.billing.domain.PeriodTotals;
import java.util.List;

/** 年度报告：年度总览、12 个月、分类/成员/账户/预算结构。 */
public record AnnualReport(
        int year,
        ReportSummary summary,
        List<MonthRow> months,
        CategoryReport expenseCategories,
        CategoryReport incomeCategories,
        MemberReport members,
        AccountFlowReport accountFlows,
        BudgetVarianceReport annualBudget) {

    public record MonthRow(String label, PeriodTotals totals) {
    }
}

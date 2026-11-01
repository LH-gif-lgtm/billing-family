package com.billing.report;

/** 结构分析：固定/弹性支出、储蓄率、消费时间分布与预算超支归因。 */
public record StructuralReport(
        ExpenseStructureReport expenseStructure,
        SavingsReport savings,
        TimeDistributionReport timeDistribution,
        BudgetAttributionReport budgetAttribution) {
}

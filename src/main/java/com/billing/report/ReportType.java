package com.billing.report;

/** 第五阶段专业报表类型。 */
public enum ReportType {
    SUMMARY("财务总览"),
    CATEGORY("分类分析"),
    MEMBER("成员分析"),
    STRUCTURE("结构分析"),
    ACCOUNT_FLOW("账户资金流"),
    BUDGET_VARIANCE("预算偏差"),
    ANNUAL("年度报告"),
    DETAIL("授权明细");

    private final String label;

    ReportType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

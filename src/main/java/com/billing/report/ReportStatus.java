package com.billing.report;

/** 报表结果状态。无权限、数据不足和空数据不能在界面上混成 0。 */
public enum ReportStatus {
    READY,
    EMPTY,
    INSUFFICIENT_DATA,
    NO_PERMISSION,
    FAILED
}

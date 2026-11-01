package com.billing.report;

/** 报表结果；data 在 NO_PERMISSION/FAILED 时可以为 null。 */
public record ReportResult<T>(
        ReportMetadata metadata,
        ReportStatus status,
        T data,
        String message) {

    public static <T> ReportResult<T> ready(ReportMetadata metadata, T data) {
        return new ReportResult<>(metadata, ReportStatus.READY, data, "");
    }

    public static <T> ReportResult<T> empty(ReportMetadata metadata, T data) {
        return new ReportResult<>(metadata, ReportStatus.EMPTY, data, "当前范围没有可用数据");
    }

    public static <T> ReportResult<T> insufficient(ReportMetadata metadata, String message) {
        return new ReportResult<>(metadata, ReportStatus.INSUFFICIENT_DATA, null, message);
    }

    public static <T> ReportResult<T> noPermission(ReportMetadata metadata) {
        return new ReportResult<>(metadata, ReportStatus.NO_PERMISSION, null,
                "当前身份无权读取该报表。");
    }

    public static <T> ReportResult<T> failed(ReportMetadata metadata, String message) {
        return new ReportResult<>(metadata, ReportStatus.FAILED, null, message);
    }

    public boolean isReady() {
        return status == ReportStatus.READY || status == ReportStatus.EMPTY;
    }
}

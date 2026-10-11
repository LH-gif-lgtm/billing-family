package com.billing.domain;

import java.time.LocalDateTime;

/**
 * 操作日志条目（对应表 {@code audit_log}）。
 *
 * <p>它是"数据变了吗、谁改的、改前改后是什么"的唯一权威记录（见 docs/DESIGN.md §15.4）：
 * 成功写入与业务变更在<b>同一个事务</b>里落库（BR-1010），因此不存在"数据改了但没日志"
 * 或"日志写了但数据回滚了"这两种情况。
 *
 * <p>{@code beforeJson} / {@code afterJson} 由 {@code Json.toAuditJson} 生成：过长时自动转为
 * 合法摘要，而不是产生无法解析的截断 JSON。
 */
public record AuditLog(
        Long id,
        LocalDateTime eventTime,
        AuditAction action,
        String targetType,
        Long targetId,
        String beforeJson,
        String afterJson,
        AuditResult result,
        String errorCode,
        String message,
        String operator,
        String appVersion,
        LocalDateTime createdAt) {

    /** 本地单机使用（预留多用户场景）。 */
    public static final String OPERATOR_LOCAL = "local";

    /** 目标对象类型（与 {@code targetId} 一起构成"这次操作动了谁"）。 */
    public static final class TargetType {
        public static final String TXN = "TXN";
        public static final String ACCOUNT = "ACCOUNT";
        public static final String CATEGORY = "CATEGORY";
        public static final String MEMBER = "MEMBER";
        public static final String BUDGET = "BUDGET";
        public static final String RECURRING_RULE = "RECURRING_RULE";
        public static final String RECURRING_OCCURRENCE = "RECURRING_OCCURRENCE";
        public static final String IMPORT_BATCH = "IMPORT_BATCH";
        public static final String SETTING = "SETTING";
        public static final String DB = "DB";

        private TargetType() {
        }
    }

    /** 审计结果。 */
    public enum AuditResult {
        SUCCESS("成功"),
        FAILURE("失败");

        private final String label;

        AuditResult(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public String dbValue() {
            return name();
        }

        public static AuditResult fromDb(String value) {
            return EnumValues.parse(AuditResult.class, value, "审计结果");
        }
    }
}

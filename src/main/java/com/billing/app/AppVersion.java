package com.billing.app;

/**
 * 程序版本与数据库 schema 版本的唯一来源。
 *
 * <p>schema 版本用于迁移与降级检测（见 docs/DATABASE_DESIGN.md §6）：数据库版本高于本常量时
 * 必须拒绝启动，绝不允许"降级写坏数据"。
 */
public final class AppVersion {

    /** 产品名（用于窗口标题、日志、关于页）。 */
    public static final String APP_NAME = "Billing";

    /** 程序版本。 */
    public static final String VERSION = "2.0.0-phase2";

    /** 本程序支持的最高数据库 schema 版本。 */
    public static final int SCHEMA_VERSION = 2;

    /** 数据库文件名（固定，不随版本变化）。 */
    public static final String DATABASE_FILE_NAME = "billing.db";

    /** 单实例锁文件名（位于数据目录内）。 */
    public static final String LOCK_FILE_NAME = ".billing.lock";

    private AppVersion() {
    }

    /** 形如 "Billing 0.1.0 (schema v1)"，用于日志与关于页。 */
    public static String describe() {
        return APP_NAME + " " + VERSION + " (schema v" + SCHEMA_VERSION + ")";
    }
}

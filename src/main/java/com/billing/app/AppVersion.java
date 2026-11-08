package com.billing.app;

import java.io.IOException;
import java.util.Properties;

/**
 * 程序版本读取构建时由 POM 注入的资源；数据库 schema 独立维护。
 *
 * <p>schema 版本用于迁移与降级检测（见 docs/DATABASE_DESIGN.md §6）：数据库版本高于本常量时
 * 必须拒绝启动，绝不允许"降级写坏数据"。
 */
public final class AppVersion {

    /** 产品名（用于窗口标题、日志、关于页）。 */
    public static final String APP_NAME = "Billing";

    /** 程序版本。 */
    public static final String VERSION = readBuildVersion();

    /** 本程序支持的最高数据库 schema 版本。 */
    public static final int SCHEMA_VERSION = 16;

    /** 数据库文件名（固定，不随版本变化）。 */
    public static final String DATABASE_FILE_NAME = "billing.db";

    /** 单实例锁文件名（位于数据目录内）。 */
    public static final String LOCK_FILE_NAME = ".billing.lock";

    private AppVersion() {
    }

    /** 软件版本与 schema 版本分别表达，用于状态栏、日志和关于页。 */
    public static String describe() {
        return APP_NAME + " " + VERSION + " (schema v" + SCHEMA_VERSION + ")";
    }

    private static String readBuildVersion() {
        Properties properties = new Properties();
        try (var input = AppVersion.class.getResourceAsStream("/billing-version.properties")) {
            if (input == null) {
                throw new IllegalStateException("缺少构建版本资源，请重新构建应用。");
            }
            properties.load(input);
        } catch (IOException ex) {
            throw new IllegalStateException("无法读取构建版本。", ex);
        }
        String version = properties.getProperty("version", "").trim();
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[A-Za-z0-9.-]+)?")) {
            throw new IllegalStateException("构建版本无效，请使用 Maven 构建应用。");
        }
        return version;
    }
}

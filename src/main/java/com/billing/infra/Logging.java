package com.billing.infra;

import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 日志初始化（implementation of docs/DESIGN.md §15.5）。
 *
 * <p><b>调用时机是硬约束</b>：必须在任何 {@code LoggerFactory.getLogger(...)} 之前调用
 * {@link #configure(Path, String)}。Logback 在第一次取 logger 时读取 {@code logback.xml}，
 * 之后再设置系统属性不会生效（日志会写到错误的目录）。因此启动流程把它放在
 * {@code Launcher.main()} 里、{@code Application.launch()} 之前执行。
 *
 * <p>三类日志（application / error / audit）的滚动与保留策略配置在 {@code logback.xml} 中。
 */
public final class Logging {

    /** 日志目录的系统属性名（logback.xml 通过它定位输出目录）。 */
    public static final String PROP_LOG_DIR = "billing.logs.dir";

    /** 日志级别的系统属性名。 */
    public static final String PROP_LOG_LEVEL = "billing.log.level";

    /** 审计日志 logger 名：{@code Logging.audit().info(...)} 会写入 audit.log。 */
    public static final String AUDIT_LOGGER = "AUDIT";

    private Logging() {
    }

    /**
     * 设置日志目录与级别。只设置系统属性，不主动创建 logger，避免过早触发 Logback 初始化。
     *
     * @param logDir 日志目录（不存在时由 Logback 自动创建）
     * @param level  TRACE / DEBUG / INFO / WARN / ERROR
     */
    public static void configure(Path logDir, String level) {
        System.setProperty(PROP_LOG_DIR, logDir.toAbsolutePath().normalize().toString());
        System.setProperty(PROP_LOG_LEVEL, level == null || level.isBlank() ? "INFO" : level);
    }

    /** 审计 logger。数据库中的 {@code audit_log} 表是权威记录，本 logger 只是便于数据库打不开时排查。 */
    public static Logger audit() {
        return LoggerFactory.getLogger(AUDIT_LOGGER);
    }
}

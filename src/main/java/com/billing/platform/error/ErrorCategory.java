package com.billing.platform.error;

/**
 * 面向界面/CLI/日志的稳定错误分类。
 *
 * <p>异常类本身表达“哪一层失败”；本枚举表达“调用方应如何处置”。两者分开后，
 * 界面不需要逐个 {@code instanceof} 具体异常，也不会把数据库错误当成输入错误展示。
 */
public enum ErrorCategory {

    /** 输入字段不合法，用户改输入即可。 */
    VALIDATION,
    /** 输入合法但业务规则不允许（余额不足、状态不允许、重复单据等）。 */
    BUSINESS_RULE,
    /** 未登录、凭据错误、会话失效。 */
    AUTHENTICATION,
    /** 已登录但无权限。 */
    AUTHORIZATION,
    /** 所有权、路径隔离、Windows 安全边界失败。 */
    SECURITY,
    /** 数据库/文件持久化失败；通常可重试或需恢复。 */
    PERSISTENCE,
    /** 配置/路径/环境不满足。 */
    CONFIGURATION,
    /** 数据量/资源上限。 */
    LIMIT,
    /** 未分类异常；必须记录技术细节，不得直接把堆栈给用户。 */
    UNEXPECTED
}

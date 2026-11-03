package com.billing.security.windows;

/**
 * 启动守卫发现数据路径/ACL/owner 不符合隔离基线。
 *
 * <p>这是阻断错误：调用方必须停止打开账本，并显示可操作的修复指引。
 */
public class IsolationException extends RuntimeException {

    public IsolationException(String message) {
        super(message);
    }

    public IsolationException(String message, Throwable cause) {
        super(message, cause);
    }
}

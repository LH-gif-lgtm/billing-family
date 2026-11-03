package com.billing.app;

/**
 * 目录布局/数据路径不符合安全基线时抛出。
 *
 * <p>这是启动阻断错误：调用方必须停止打开账本并显示明确原因，绝不能回退到程序目录或
 * 静默使用默认路径。
 */
public class AppPathsException extends RuntimeException {

    public AppPathsException(String message) {
        super(message);
    }

    public AppPathsException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.billing.security.windows;

/**
 * Windows 原生安全信息读取失败。
 *
 * <p>调用方必须把它当作阻断错误：读不到 owner/DACL 时无法证明数据只属于当前用户。
 */
public class WindowsSecurityException extends RuntimeException {

    public WindowsSecurityException(String message) {
        super(message);
    }

    public WindowsSecurityException(String message, Throwable cause) {
        super(message, cause);
    }
}

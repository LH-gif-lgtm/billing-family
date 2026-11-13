package com.billing.integration.migration.mdb;

/** 只读旧库访问失败：带稳定错误码，调用方不得吞掉并回退到伪造数据。 */
public final class MdbAccessException extends RuntimeException {
    private final String code;

    public MdbAccessException(String code, String message) {
        super(message);
        this.code = code;
    }

    public MdbAccessException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String code() {
        return code;
    }
}

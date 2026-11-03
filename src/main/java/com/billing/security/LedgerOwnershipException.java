package com.billing.security;

/** 数据库所有权标记缺失、损坏或不匹配。 */
public class LedgerOwnershipException extends RuntimeException {

    public LedgerOwnershipException(String message) {
        super(message);
    }

    public LedgerOwnershipException(String message, Throwable cause) {
        super(message, cause);
    }
}

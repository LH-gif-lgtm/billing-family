package com.billing.security;

/** 数据库属于另一个 Windows 用户/SID。 */
public class OwnershipMismatchException extends LedgerOwnershipException {

    public OwnershipMismatchException(String message) {
        super(message);
    }
}

package com.billing.security;

/** 历史数据库没有所有权标记，必须走受控迁移，不能自动认领。 */
public class UnknownOwnerException extends LedgerOwnershipException {

    public UnknownOwnerException(String message) {
        super(message);
    }
}

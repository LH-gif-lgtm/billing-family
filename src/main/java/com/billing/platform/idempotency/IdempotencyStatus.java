package com.billing.platform.idempotency;

/** 幂等请求的持久化状态。 */
public enum IdempotencyStatus {
    PENDING,
    COMPLETED,
    FAILED
}

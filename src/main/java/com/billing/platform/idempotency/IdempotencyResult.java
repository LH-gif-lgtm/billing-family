package com.billing.platform.idempotency;

/** 幂等执行结果。 */
public record IdempotencyResult(String resultReference, boolean replayed) {
}

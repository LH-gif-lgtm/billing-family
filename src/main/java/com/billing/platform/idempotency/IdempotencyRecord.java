package com.billing.platform.idempotency;

import java.time.Instant;
import java.util.Objects;

/**
 * 一次已登记幂等请求的结果引用。
 *
 * @param key                幂等键
 * @param operation          业务操作名，如 `purchase.post`
 * @param requestFingerprint 请求内容的规范化指纹（SHA-256 hex）
 * @param resultReference    结果引用（如单据 ID/事件 ID）；尚未完成时可为 null
 * @param createdAt          首次登记时间
 */
public record IdempotencyRecord(
        IdempotencyKey key,
        String operation,
        String requestFingerprint,
        String resultReference,
        Instant createdAt) {

    public IdempotencyRecord {
        Objects.requireNonNull(key, "幂等键不能为空");
        Objects.requireNonNull(operation, "操作名不能为空");
        Objects.requireNonNull(requestFingerprint, "请求指纹不能为空");
        Objects.requireNonNull(createdAt, "创建时间不能为空");
        if (operation.isBlank()) {
            throw new IllegalArgumentException("操作名不能为空");
        }
        if (!requestFingerprint.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("请求指纹必须是 64 位小写 SHA-256");
        }
    }
}

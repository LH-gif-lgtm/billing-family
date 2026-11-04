package com.billing.platform.idempotency;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 一次幂等请求的持久化记录。
 *
 * @param key                幂等键（含作用域）
 * @param operation          业务操作名，如 `purchase.post`
 * @param requestFingerprint 请求内容的规范化 SHA-256（64 位小写十六进制）
 * @param status             当前状态
 * @param resultReference    完成后的结果引用（如单据 ID/事件 ID）；未完成时可为 null
 * @param createdAt          首次登记时间
 * @param updatedAt          最近状态变更时间
 */
public record IdempotencyRecord(
        IdempotencyKey key,
        String operation,
        String requestFingerprint,
        IdempotencyStatus status,
        String resultReference,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public IdempotencyRecord {
        Objects.requireNonNull(key, "幂等键不能为空");
        Objects.requireNonNull(operation, "操作名不能为空");
        Objects.requireNonNull(requestFingerprint, "请求指纹不能为空");
        Objects.requireNonNull(status, "幂等状态不能为空");
        Objects.requireNonNull(createdAt, "创建时间不能为空");
        Objects.requireNonNull(updatedAt, "更新时间不能为空");
        if (operation.isBlank() || operation.length() > 80) {
            throw new IllegalArgumentException("操作名必须为 1–80 字符");
        }
        if (!requestFingerprint.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("请求指纹必须是 64 位小写 SHA-256");
        }
        if (status == IdempotencyStatus.COMPLETED
                && (resultReference == null || resultReference.isBlank())) {
            throw new IllegalArgumentException("已完成的幂等记录必须有结果引用");
        }
        if (resultReference != null && resultReference.length() > 200) {
            throw new IllegalArgumentException("结果引用不能超过 200 字符");
        }
    }
}

package com.billing.platform.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * 幂等请求：键 + 操作 + 请求指纹。
 *
 * <p>指纹由调用方传入规范化请求文本计算；同一键携带不同指纹时，服务必须拒绝，不能覆盖。
 */
public record IdempotencyRequest(
        IdempotencyKey key,
        String operation,
        String requestFingerprint) {

    public IdempotencyRequest {
        Objects.requireNonNull(key, "幂等键不能为空");
        Objects.requireNonNull(operation, "操作名不能为空");
        Objects.requireNonNull(requestFingerprint, "请求指纹不能为空");
        if (operation.isBlank() || operation.length() > 80) {
            throw new IllegalArgumentException("操作名必须为 1–80 字符");
        }
        if (!requestFingerprint.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("请求指纹必须是 64 位小写 SHA-256");
        }
    }

    /** 由规范化请求文本构造；文本必须由调用方按稳定字段顺序生成。 */
    public static IdempotencyRequest of(IdempotencyKey key, String operation, String canonicalRequest) {
        Objects.requireNonNull(canonicalRequest, "请求内容不能为空");
        return new IdempotencyRequest(key, operation, sha256(canonicalRequest));
    }

    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("运行环境缺少 SHA-256 支持", e);
        }
    }
}

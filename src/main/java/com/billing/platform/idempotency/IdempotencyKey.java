package com.billing.platform.idempotency;

import java.util.Objects;

/**
 * 幂等键：同一业务请求重试时保持不变。
 *
 * <p>由调用方在“用户点击提交”时生成并随请求传递；重试复用同一个键，而不是每次重试新生成。
 * 只允许可安全写入日志/数据库的可见 ASCII 字符，避免控制字符与分隔符污染。
 */
public record IdempotencyKey(String value) {

    private static final int MAX_LENGTH = 200;

    public IdempotencyKey {
        Objects.requireNonNull(value, "幂等键不能为空");
        String normalized = value.strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("幂等键不能为空");
        }
        if (normalized.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("幂等键过长（最多 " + MAX_LENGTH + " 字符）");
        }
        if (!normalized.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("幂等键只能包含字母、数字、点、下划线、冒号和连字符");
        }
        value = normalized;
    }

    public static IdempotencyKey of(String value) {
        return new IdempotencyKey(value);
    }
}

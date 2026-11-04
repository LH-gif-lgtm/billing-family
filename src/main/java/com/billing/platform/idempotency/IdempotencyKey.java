package com.billing.platform.idempotency;

import java.util.Objects;

/**
 * 幂等键：同一业务请求重试时保持不变。
 *
 * <p>键由“作用域 + 值”组成。作用域隔离不同业务域（例如 `trade.purchase` 与 `trade.sales`），
 * 避免两个模块碰巧使用同一个键时互相误判。只允许可安全写入日志/数据库的可见 ASCII 字符。
 */
public record IdempotencyKey(String scope, String value) {

    private static final int MAX_SCOPE_LENGTH = 32;
    private static final int MAX_VALUE_LENGTH = 200;

    public IdempotencyKey {
        Objects.requireNonNull(scope, "幂等作用域不能为空");
        Objects.requireNonNull(value, "幂等键不能为空");
        String normalizedScope = scope.strip();
        String normalizedValue = value.strip();
        if (normalizedScope.isEmpty()) {
            throw new IllegalArgumentException("幂等作用域不能为空");
        }
        if (normalizedScope.length() > MAX_SCOPE_LENGTH) {
            throw new IllegalArgumentException("幂等作用域过长（最多 " + MAX_SCOPE_LENGTH + " 字符）");
        }
        if (!normalizedScope.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("幂等作用域只能包含字母、数字、点、下划线、冒号和连字符");
        }
        if (normalizedValue.isEmpty()) {
            throw new IllegalArgumentException("幂等键不能为空");
        }
        if (normalizedValue.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("幂等键过长（最多 " + MAX_VALUE_LENGTH + " 字符）");
        }
        if (!normalizedValue.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("幂等键只能包含字母、数字、点、下划线、冒号和连字符");
        }
        scope = normalizedScope;
        value = normalizedValue;
    }

    /** 默认作用域；仅用于兼容 P0 调用。新业务应显式传作用域。 */
    public static IdempotencyKey of(String value) {
        return new IdempotencyKey("default", value);
    }

    public static IdempotencyKey of(String scope, String value) {
        return new IdempotencyKey(scope, value);
    }
}

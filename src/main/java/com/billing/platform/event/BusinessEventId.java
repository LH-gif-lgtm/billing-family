package com.billing.platform.event;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * 业务事件 ID：一次不可变业务动作的稳定标识。
 *
 * <p>与数据库自增主键分开：主键只保证表内唯一；事件 ID 用于跨单据、库存、往来、审计、
 * 幂等与迁移对账关联。使用标准 UUID 文本，便于日志、JSON 与外部对账。
 */
public record BusinessEventId(String value) {

    public BusinessEventId {
        Objects.requireNonNull(value, "业务事件 ID 不能为空");
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        try {
            UUID.fromString(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("业务事件 ID 必须是 UUID：" + value, ex);
        }
        value = normalized;
    }

    public static BusinessEventId newId() {
        return new BusinessEventId(UUID.randomUUID().toString());
    }

    public static BusinessEventId parse(String value) {
        return new BusinessEventId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}

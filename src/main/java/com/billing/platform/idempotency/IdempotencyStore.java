package com.billing.platform.idempotency;

import java.util.Optional;

/**
 * 幂等存储接口。
 *
 * <p>实现必须在**业务写事务内**完成“查重 + 登记”，否则两个并发重试都可能通过查重。
 * P0 只定义接口；SQLite 实现随 V3 迁移落地（表 `platform_idempotency`），在此之前
 * 不提供内存实现冒充持久化。
 */
public interface IdempotencyStore {

    /** 查找已登记请求；不存在时返回空。 */
    Optional<IdempotencyRecord> find(IdempotencyKey key);

    /**
     * 登记请求结果。重复键必须抛出冲突，而不是覆盖原记录。
     */
    void save(IdempotencyRecord record);
}

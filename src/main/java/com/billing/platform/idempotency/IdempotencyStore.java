package com.billing.platform.idempotency;

import java.util.Optional;

/**
 * 幂等存储接口。
 *
 * <p>实现必须在**业务写事务内**完成“查重 + 登记”，否则两个并发重试都可能通过查重。
 * 本接口不做内存实现冒充持久化；SQLite 实现见
 * {@code com.billing.platform.idempotency.repository.SqliteIdempotencyStore}。
 */
public interface IdempotencyStore {

    /** 查找已登记请求；不存在时返回空。 */
    Optional<IdempotencyRecord> find(IdempotencyKey key);

    /** 登记 PENDING；重复键必须抛出冲突，而不是覆盖原记录。 */
    void insertPending(IdempotencyRecord record);

    /** 将 PENDING 标记为 COMPLETED 并保存结果引用。 */
    void markCompleted(IdempotencyKey key, String resultReference, java.time.LocalDateTime updatedAt);

    /** 将 PENDING 标记为 FAILED。 */
    void markFailed(IdempotencyKey key, String failureReason, java.time.LocalDateTime updatedAt);
}

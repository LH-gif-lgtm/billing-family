package com.billing.platform.idempotency;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 事务化幂等执行器。
 *
 * <p>语义：
 * <ul>
 *   <li>首次请求：在同一事务内写 PENDING → 执行动作 → 写 COMPLETED → 提交；</li>
 *   <li>动作抛异常：整个事务回滚，PENDING 不会残留，客户端可用同一个键重试；</li>
 *   <li>相同键 + 相同操作/指纹且已完成：直接返回保存的结果，不重复执行；</li>
 *   <li>相同键 + 不同操作/指纹：明确拒绝，不覆盖；</li>
 *   <li>相同键仍在处理：拒绝并提示稍后重试；</li>
 *   <li>相同键已失败：拒绝并提示使用新键（不做隐式重放）。</li>
 * </ul>
 *
 * <p>并发安全由 {@link TxManager} 的写事务串行化保证；存储层唯一键是第二道防线。
 */
public final class IdempotencyService {

    private final IdempotencyStore store;
    private final TxManager transactions;
    private final Clock clock;

    public IdempotencyService(IdempotencyStore store, TxManager transactions, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.transactions = Objects.requireNonNull(transactions);
        this.clock = Objects.requireNonNull(clock);
    }

    public IdempotencyResult execute(IdempotencyRequest request, Supplier<String> action) {
        Objects.requireNonNull(request, "幂等请求不能为空");
        Objects.requireNonNull(action, "幂等动作不能为空");
        return transactions.inTransaction(() -> {
            LocalDateTime now = now();
            Optional<IdempotencyRecord> existing = store.find(request.key());
            if (existing.isPresent()) {
                return replayOrReject(existing.get(), request);
            }
            store.insertPending(new IdempotencyRecord(request.key(), request.operation(),
                    request.requestFingerprint(), IdempotencyStatus.PENDING, null, now, now));
            String resultReference = action.get();
            if (resultReference == null || resultReference.isBlank()) {
                throw new BusinessException("幂等操作没有返回结果引用，拒绝登记为已完成。");
            }
            store.markCompleted(request.key(), resultReference, now());
            return new IdempotencyResult(resultReference, false);
        });
    }

    private IdempotencyResult replayOrReject(IdempotencyRecord existing, IdempotencyRequest request) {
        if (!existing.operation().equals(request.operation())
                || !existing.requestFingerprint().equals(request.requestFingerprint())) {
            throw new BusinessException("同一个幂等键已被用于不同请求，已拒绝本次提交。",
                    "请为新请求生成新的幂等键；不要复用旧键。");
        }
        return switch (existing.status()) {
            case COMPLETED -> new IdempotencyResult(existing.resultReference(), true);
            case PENDING -> throw new BusinessException("同一请求正在处理中，请稍后重试。");
            case FAILED -> throw new BusinessException("该请求上次执行失败，请使用新的幂等键重试。",
                    "失败记录不会被静默覆盖。");
        };
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }
}

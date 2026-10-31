package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.PageResult;
import com.billing.infra.Json;
import com.billing.repository.AuditLogRepository;
import com.billing.security.AccessContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 操作日志服务。
 *
 * <p><b>成功记录与业务写入同事务</b>（BR-1010）：{@link #success} 必须在 Service 的事务内调用，
 * 它通过 {@code TxManager} 的嵌套复用加入外层事务。这样就不会出现"数据改了但没日志"
 * 或"日志写了但数据回滚了"这两种情况。
 *
 * <p><b>失败记录必须独立成事务</b>（BR-1011）：失败发生时外层事务已经回滚，若沿用同一个事务，
 * 这条"失败日志"也会被一起回滚掉——那正是最需要留痕的时候。因此 {@link #failure} 自己开一个事务，
 * 且失败写日志本身再失败时只记 WARN，绝不掩盖原始错误。
 */
public final class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogRepository repository;
    private final TxManager transactions;
    private final String appVersion;

    public AuditService(AuditLogRepository repository, TxManager transactions, String appVersion) {
        this.repository = repository;
        this.transactions = transactions;
        this.appVersion = appVersion;
    }

    /** 记录一次成功的业务变更（含变更前后快照）。必须在业务事务内调用。 */
    public void success(AuditAction action, String targetType, Long targetId,
                        Object before, Object after) {
        success(null, action, targetType, targetId, before, after);
    }

    /**
     * 记录一次成功的业务变更，并归属到通过授权检查的操作身份（AUDIT-OPERATOR-P1）。
     *
     * <p>{@code actor} 必须来自本次操作实际通过守卫校验的同一上下文（入口捕获、显式传递），
     * 不允许在审计时刻回读会话。{@code actor == null} 仅用于真正无成员身份的系统上下文
     * （如启动自动备份），落库为 {@code local}。
     */
    public void success(AccessContext actor, AuditAction action, String targetType, Long targetId,
                        Object before, Object after) {
        write(actor, action, targetType, targetId, before, after, AuditLog.AuditResult.SUCCESS,
                null, null);
    }

    /** 记录一次成功的业务变更（只有变更后状态），归属到操作身份。 */
    public void success(AccessContext actor, AuditAction action, String targetType, Long targetId,
                        Object after) {
        success(actor, action, targetType, targetId, null, after);
    }

    /** 记录一次成功的业务变更（只有变更后状态）。 */
    public void success(AuditAction action, String targetType, Long targetId, Object after) {
        success(action, targetType, targetId, null, after);
    }

    /**
     * 记录一次失败（独立事务），并归属到触发操作的身份。
     *
     * @param errorCode 已分配的错误编号，便于与 {@code logs/error.log} 互相检索
     */
    public void failure(AccessContext actor, AuditAction action, String targetType, Long targetId,
                        String errorCode, String message) {
        try {
            transactions.inTransaction(() -> {
                write(actor, action, targetType, targetId, null, null,
                        AuditLog.AuditResult.FAILURE, errorCode, message);
                return null;
            });
        } catch (RuntimeException e) {
            // 写失败日志再失败：只记录，绝不掩盖原始错误
            log.warn("写入失败审计记录时出错（已忽略，不影响原始错误上报）：{}", e.getMessage());
        }
    }

    /**
     * 记录一次失败（独立事务）。
     *
     * @param errorCode 已分配的错误编号，便于与 {@code logs/error.log} 互相检索
     */
    public void failure(AuditAction action, String targetType, Long targetId,
                        String errorCode, String message) {
        failure(null, action, targetType, targetId, errorCode, message);
    }

    /** 查询操作日志（时间范围、动作、目标对象可选）。 */
    public PageResult<AuditLog> query(LocalDate dateFrom, LocalDate dateTo, AuditAction action,
                                      String targetType, Long targetId, int page, int pageSize) {
        return repository.search(dateFrom, dateTo, action, targetType, targetId, page, pageSize);
    }

    /** 某个对象的操作历史（账单/账户详情页的"修改轨迹"）。 */
    public List<AuditLog> historyOf(String targetType, long targetId) {
        return repository.findByTarget(targetType, targetId);
    }

    public Optional<AuditLog> findById(long id) {
        return repository.findById(id);
    }

    public long count() {
        return repository.count();
    }

    private void write(AccessContext actor, AuditAction action, String targetType, Long targetId,
                       Object before, Object after, AuditLog.AuditResult result, String errorCode,
                       String message) {
        AuditLog entry = new AuditLog(null, now(), action, targetType, targetId,
                Json.toAuditJson(before), Json.toAuditJson(after), result, errorCode, message,
                operatorOf(actor), appVersion, now());
        repository.insert(entry);
    }

    /**
     * AUDIT-OPERATOR-P1：operator 只允许两种取值——
     * {@code identity:<identityId>}（成员操作，id 来自通过守卫校验的 AccessContext，
     * 由调用链显式传入，不从线程/当前会话推断）与 {@code local}（真正无成员身份的系统
     * 上下文，如启动自动备份）。不写姓名、PIN、凭据散列、会话令牌。
     */
    private static String operatorOf(AccessContext actor) {
        return actor == null ? AuditLog.OPERATOR_LOCAL : "identity:" + actor.identityId();
    }

    private static LocalDateTime now() {
        return com.billing.infra.Formatters.now();
    }
}

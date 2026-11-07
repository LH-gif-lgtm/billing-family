package com.billing.trade.audit;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.infra.Json;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.repository.TradeAuditRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;

/**
 * 商贸审计服务：业务事件 + 审计记录在同一事务内写入。
 *
 * <p>敏感字段（pin/password/secret/credential/token/private_key/apikey/authorization）
 * 在写库前拒绝；不把凭据写进审计。审计只保存业务变更摘要，不保存完整请求体。
 */
public final class TradeAuditService {

    private static final String[] SENSITIVE_KEY_PARTS = {
            "password", "passwd", "secret", "credential", "token",
            "privatekey", "apikey", "authorization"
    };

    private final TradeAuditRepository repository;
    private final TxManager transactions;
    private final Clock clock;

    public TradeAuditService(TradeAuditRepository repository, TxManager transactions, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.transactions = Objects.requireNonNull(transactions);
        this.clock = Objects.requireNonNull(clock);
    }

    public java.util.List<TradeAuditEvent> history(String objectType, String objectId) {
        return repository.findAuditsForObject(objectType, objectId);
    }

    public BusinessEventId recordSuccess(String actor, String action, String domain,
                                         String objectType, String objectId, String requestId,
                                         String traceId, Map<String, ?> changes) {
        requireSafe(changes);
        String summary = Json.toAuditJson(changes);
        return record(actor, action, domain, objectType, objectId, requestId, traceId,
                "SUCCESS", null, "COMMITTED", summary);
    }

    public BusinessEventId recordFailure(String actor, String action, String domain,
                                         String objectType, String objectId, String requestId,
                                         String traceId, String result, String reason,
                                         Map<String, ?> changes) {
        requireSafe(changes);
        if (!"FAILURE".equals(result) && !"DENIED".equals(result)) {
            throw new IllegalArgumentException("失败审计结果只能是 FAILURE 或 DENIED");
        }
        String summary = Json.toAuditJson(changes);
        return record(actor, action, domain, objectType, objectId, requestId, traceId,
                result, reason, "FAILED", summary);
    }

    /**
     * 先登记业务事件，供后续业务行引用（库存/应收/收款的外键要求事件先存在）。
     * 调用方必须在同一外层事务中完成业务写入；失败时事件随事务回滚。
     */
    public BusinessEventId beginEvent(String actor, String action, String domain,
                                      String objectType, String objectId, String requestId,
                                      String traceId, Map<String, ?> changes) {
        requireSafe(changes);
        requireText(actor, "操作员", 120);
        requireText(action, "操作类型", 80);
        requireText(domain, "业务域", 40);
        String summary = Json.toAuditJson(changes);
        BusinessEventId eventId = BusinessEventId.newId();
        BusinessEvent event = new BusinessEvent(eventId, action, domain, objectId, actor,
                requestId, traceId, now(), "COMMITTED", summary);
        transactions.inTransaction(() -> {
            repository.insertEvent(event);
            return null;
        });
        return eventId;
    }

    /** 为已登记事件追加来源/行/版本化负载契约（P3 消费）。 */
    public void attachContract(BusinessEventId eventId, Long sourceDocumentId, Long sourceLineId,
                               String eventPayload) {
        transactions.inTransaction(() -> {
            repository.attachContract(eventId, sourceDocumentId, sourceLineId, eventPayload);
            return null;
        });
    }

    /** 为已登记事件追加审计；与 {@link #beginEvent} 配合，仍在同一事务内。 */
    public void recordAuditForEvent(BusinessEventId eventId, String actor, String action,
                                    String domain, String objectType, String objectId,
                                    String requestId, String traceId, String result,
                                    String reason, Map<String, ?> changes) {
        requireSafe(changes);
        requireText(actor, "操作员", 120);
        requireText(action, "操作类型", 80);
        requireText(domain, "业务域", 40);
        if (reason != null && reason.length() > 500) {
            throw new IllegalArgumentException("失败原因不能超过 500 字符");
        }
        String summary = Json.toAuditJson(changes);
        TradeAuditEvent audit = new TradeAuditEvent(null, eventId, actor, action, domain,
                objectType, objectId, result, reason, requestId, traceId, summary, now());
        transactions.inTransaction(() -> {
            repository.insertAudit(audit);
            return null;
        });
    }

    private BusinessEventId record(String actor, String action, String domain, String objectType,
                                   String objectId, String requestId, String traceId, String result,
                                   String reason, String eventStatus, String summary) {
        requireText(actor, "操作员", 120);
        requireText(action, "操作类型", 80);
        requireText(domain, "业务域", 40);
        if (requestId != null && requestId.length() > 80) {
            throw new IllegalArgumentException("请求标识不能超过 80 字符");
        }
        if (traceId != null && traceId.length() > 80) {
            throw new IllegalArgumentException("追踪标识不能超过 80 字符");
        }
        if (reason != null && reason.length() > 500) {
            throw new IllegalArgumentException("失败原因不能超过 500 字符");
        }
        LocalDateTime now = now();
        BusinessEventId eventId = BusinessEventId.newId();
        BusinessEvent event = new BusinessEvent(eventId, action, domain, objectId, actor,
                requestId, traceId, now, eventStatus, summary);
        TradeAuditEvent audit = new TradeAuditEvent(null, eventId, actor, action, domain,
                objectType, objectId, result, reason, requestId, traceId, summary, now);
        transactions.inTransaction(() -> {
            repository.insertEvent(event);
            repository.insertAudit(audit);
            return null;
        });
        return eventId;
    }

    private static void requireText(String value, String label, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(label + "必须为 1–" + maxLength + " 字符");
        }
    }

    private static void requireSafe(Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey()).toLowerCase(java.util.Locale.ROOT);
                String normalized = key.replaceAll("[^a-z0-9]", "");
                boolean pinField = normalized.equals("pin") || normalized.endsWith("pin")
                        || normalized.startsWith("pincode");
                boolean sensitive = pinField;
                for (String part : SENSITIVE_KEY_PARTS) {
                    if (normalized.contains(part)) {
                        sensitive = true;
                        break;
                    }
                }
                if (sensitive) {
                    throw new BusinessException("审计变更摘要不能包含敏感凭据字段。",
                            "请只记录业务字段；凭据/密钥不得进入审计。");
                }
                requireSafe(entry.getValue());
            }
            return;
        }
        if (value instanceof Collection<?> collection) {
            collection.forEach(TradeAuditService::requireSafe);
            return;
        }
        if (value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            for (int i = 0; i < length; i++) {
                requireSafe(java.lang.reflect.Array.get(value, i));
            }
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }
}

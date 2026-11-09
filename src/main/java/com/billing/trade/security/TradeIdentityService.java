package com.billing.trade.security;

import com.billing.db.TxManager;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeOperatorRepository;
import java.util.Map;
import java.util.Objects;

/**
 * 可信商贸身份绑定：Billing 登录身份 -> 商贸操作员。
 *
 * <p>UI/调用方只能提交“当前会话”，不能提交可信 operatorId。操作员通过
 * {@code biz_operator.identity_id} 绑定到 {@code user_identity.id}；未绑定、停用、
 * 非当前会话一律拒绝。
 */
public final class TradeIdentityService {

    /** 生产环境传 {@code securitySession::requireCurrent}；测试可注入固定会话。 */
    @FunctionalInterface
    public interface SessionValidator {
        AccessContext requireCurrent();
    }

    private final TradeOperatorRepository operators;
    private final TradeAuthorizationService authorization;
    private final TxManager transactions;
    private final TradeAuditService audit;
    private final SessionValidator sessions;
    private final com.billing.trade.service.TradeInventoryAccessService inventoryAccess;

    public TradeIdentityService(TradeOperatorRepository operators,
                                TradeAuthorizationService authorization,
                                TxManager transactions,
                                TradeAuditService audit,
                                SessionValidator sessions) {
        this(operators, authorization, transactions, audit, sessions, null);
    }

    public TradeIdentityService(TradeOperatorRepository operators,
                                TradeAuthorizationService authorization,
                                TxManager transactions,
                                TradeAuditService audit,
                                SessionValidator sessions,
                                com.billing.trade.service.TradeInventoryAccessService inventoryAccess) {
        this.operators = Objects.requireNonNull(operators);
        this.authorization = Objects.requireNonNull(authorization);
        this.transactions = Objects.requireNonNull(transactions);
        this.audit = Objects.requireNonNull(audit);
        this.sessions = Objects.requireNonNull(sessions);
        this.inventoryAccess = inventoryAccess;
    }

    /** 当前登录身份必须已绑定且启用的商贸操作员。 */
    public TradeOperator currentOperator() {
        AccessContext context = sessions.requireCurrent();
        return operators.findByIdentityId(context.identityId())
                .filter(operator -> "ACTIVE".equals(operator.status()))
                .orElseThrow(() -> new TradeAccessDeniedException(
                        "当前登录身份未绑定有效的商贸操作员。"));
    }

    /** 校验调用方提交的 operatorId 就是当前会话绑定操作员；用于旧服务适配层。 */
    public TradeOperator requireOperator(long submittedOperatorId) {
        TradeOperator current = currentOperator();
        if (current.id() != submittedOperatorId) {
            throw new TradeAccessDeniedException("不得冒用其他商贸操作员身份。");
        }
        authorization.require(current.id(), TradeModule.SYSTEM, TradeOperation.BROWSE);
        return current;
    }

    /**
     * 将当前 Billing 管理员身份绑定为商贸操作员。只有 FamilyRole.ADMIN 可执行。
     * 已绑定则幂等返回，不重复授权。
     */
    public TradeOperator bindCurrent(String code, String name, boolean fullManager) {
        AccessContext context = sessions.requireCurrent();
        if (context.role() != FamilyRole.ADMIN) {
            throw new TradeAccessDeniedException("只有家庭管理员可以绑定商贸操作员。");
        }
        return transactions.inTransaction(() -> {
            var existing = operators.findByIdentityId(context.identityId());
            if (existing.isPresent()) {
                return existing.get();
            }
            long id = operators.insert(code, name, context.identityId());
            grant(id, fullManager);
            if (inventoryAccess != null) {
                inventoryAccess.grantDefaults(id, fullManager);
            }
            String actor = "identity:" + context.identityId();
            var event = audit.beginEvent(actor, "trade.operator.bind", "trade.security",
                    "TRADE_OPERATOR", Long.toString(id), null, null,
                    Map.of("code", code, "identityId", Long.toString(context.identityId())));
            audit.recordAuditForEvent(event, actor, "trade.operator.bind", "trade.security",
                    "TRADE_OPERATOR", Long.toString(id), null, null, "SUCCESS", null,
                    Map.of("fullManager", Boolean.toString(fullManager)));
            return operators.findById(id).orElseThrow();
        });
    }

    private void grant(long operatorId, boolean fullManager) {
        for (TradeModule module : TradeModule.values()) {
            for (TradeOperation operation : TradeOperation.values()) {
                boolean allowed = fullManager || allowedForOperator(module, operation);
                operators.grant(operatorId, module, operation, allowed);
            }
        }
    }

    private static boolean allowedForOperator(TradeModule module, TradeOperation operation) {
        return switch (module) {
            case MASTER_DATA -> operation == TradeOperation.BROWSE
                    || operation == TradeOperation.CREATE || operation == TradeOperation.EDIT;
            case PURCHASE -> operation == TradeOperation.BROWSE
                    || operation == TradeOperation.CREATE || operation == TradeOperation.EDIT
                    || operation == TradeOperation.EXECUTE;
            case INVENTORY, RECEIVABLE_PAYABLE -> operation == TradeOperation.BROWSE;
            case REPORT_PURCHASE, REPORT_SALES, REPORT_INVENTORY,
                    REPORT_RECEIVABLE_PAYABLE, REPORT_FINANCE -> operation == TradeOperation.BROWSE;
            default -> false;
        };
    }
}

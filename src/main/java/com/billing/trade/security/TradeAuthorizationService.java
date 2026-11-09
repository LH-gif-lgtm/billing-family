package com.billing.trade.security;

import com.billing.trade.repository.TradeOperatorRepository;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.security.SecuritySession;

/** 商贸服务层授权入口。所有业务 Service 必须在动作前调用 require。 */
public final class TradeAuthorizationService {

    private final TradeOperatorRepository operators;

    public TradeAuthorizationService(TradeOperatorRepository operators) {
        this.operators = operators;
    }

    public void require(long operatorId, TradeModule module, TradeOperation operation) {
        TradeOperator operator = operators.findById(operatorId)
                .orElseThrow(() -> new TradeAccessDeniedException("商贸操作员不存在。"));
        if (!"ACTIVE".equals(operator.status())) {
            throw new TradeAccessDeniedException("商贸操作员已停用。");
        }
        if (!operators.hasPermission(operatorId, module, operation)) {
            throw new TradeAccessDeniedException(
                    "操作员没有权限执行 " + module.displayName() + " / " + operation.displayName() + "。");
        }
    }

    public TradeOperator operator(long operatorId) {
        return operators.findById(operatorId)
                .orElseThrow(() -> new TradeAccessDeniedException("商贸操作员不存在。"));
    }

    public TradeOperator currentOperator(SecuritySession sessions) {
        if (sessions == null) {
            throw new TradeAccessDeniedException("商贸读取需要有效的当前登录会话。");
        }
        AccessContext context;
        try {
            context = sessions.requireCurrent();
        } catch (com.billing.infra.BusinessException denied) {
            throw new TradeAccessDeniedException("当前登录会话无效，请重新登录。");
        }
        return operators.findByIdentityId(context.identityId())
                .filter(operator -> "ACTIVE".equals(operator.status()))
                .orElseThrow(() -> new TradeAccessDeniedException("当前身份未绑定有效商贸操作员。"));
    }

    /** Strict boundary for R5 services. A caller-supplied operator is never a login. */
    public AccessContext requireCurrentOperator(SecuritySession sessions, long operatorId) {
        if (sessions == null) {
            throw new TradeAccessDeniedException("商贸操作需要有效的当前登录会话。");
        }
        AccessContext context;
        try {
            context = sessions.requireCurrent();
        } catch (com.billing.infra.BusinessException denied) {
            throw new TradeAccessDeniedException("当前登录会话无效，请重新登录。");
        }
        TradeOperator operator = operator(operatorId);
        if (!"ACTIVE".equals(operator.status()) || operator.identityId() == null
                || operator.identityId() != context.identityId()) {
            throw new TradeAccessDeniedException("当前身份未绑定该有效商贸操作员，不能冒用操作员。");
        }
        return context;
    }

    public AccessContext requireBound(SecuritySession sessions, long operatorId,
                                      TradeModule module, TradeOperation operation) {
        AccessContext context = requireCurrentOperator(sessions, operatorId);
        if (context.role() == FamilyRole.GUEST && switch (operation) {
            case BROWSE, PRINT, PRINT_CUSTOM, EXPORT -> false;
            default -> true;
        }) {
            throw new TradeAccessDeniedException("访客仅可执行已授权的只读操作。");
        }
        require(operatorId, module, operation);
        return context;
    }

    /** Recheck after acquiring a transaction lock, including switching away and back. */
    public void requireUnchangedSession(SecuritySession sessions, long operatorId,
                                         AccessContext expected, long generation) {
        AccessContext current = requireCurrentOperator(sessions, operatorId);
        if (sessions.generation() != generation || !current.sessionId().equals(expected.sessionId())) {
            throw new TradeAccessDeniedException("操作期间登录身份已改变，请重新执行。");
        }
    }
}

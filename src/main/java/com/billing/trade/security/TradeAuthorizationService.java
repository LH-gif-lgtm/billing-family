package com.billing.trade.security;

import com.billing.trade.repository.TradeOperatorRepository;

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
}

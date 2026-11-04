package com.billing.trade.security;

/** 商贸操作员/权限拒绝。与家庭隐私拒绝分开，便于服务层分别审计。 */
public final class TradeAccessDeniedException extends com.billing.infra.BusinessException {

    public TradeAccessDeniedException(String message) {
        super(message, "请由有权限的操作员授权后再执行。");
    }
}

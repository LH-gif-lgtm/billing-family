package com.billing.trade.security;

/** 商贸操作员。identityId 可为空（测试/待绑定家庭身份）；不建跨域外键。 */
public record TradeOperator(
        long id,
        String code,
        String name,
        Long identityId,
        String status) {
}

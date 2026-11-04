package com.billing.trade.domain;

/** 统一交易主体；客户/供应商角色在 {@code biz_party_role} 中多对多表达。 */
public record Party(
        long id,
        String code,
        String name,
        String contact,
        String phone,
        String address,
        String taxNo,
        String status) {
}

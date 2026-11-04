package com.billing.trade.domain;

/** 商贸资金账户基础结构；余额/流水属于 P2。 */
public record FundAccount(
        long id,
        String code,
        String name,
        String accountType,
        String currency,
        boolean defaultAccount,
        String status,
        String remark) {
}

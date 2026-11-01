package com.billing.domain;

/** 账户余额分布的一项（总览饼图/报表共用，不依赖旧 DashboardService）。 */
public record BalanceShare(String accountName, Money balance, long shareBasisPoints) {

    public int sharePercent() {
        return Money.basisPointsToPercent(shareBasisPoints);
    }

    public String label() {
        return String.format("%s %s（%d%%）", accountName, balance.format(), sharePercent());
    }
}

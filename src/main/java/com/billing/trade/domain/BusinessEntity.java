package com.billing.trade.domain;

/**
 * 单一商贸经营主体。数据库层用 {@code id = 1} 保证只有一行。
 */
public record BusinessEntity(
        long id,
        String name,
        String baseCurrency,
        String accountingStandard,
        int fiscalYearStartMonth,
        String status) {

    public static BusinessEntity create(String name) {
        return new BusinessEntity(1, name, "CNY", "SMALL_BUSINESS", 1, "ACTIVE");
    }
}

package com.billing.trade.domain;

/** 商品/服务主数据。 */
public record Goods(
        long id,
        String code,
        String name,
        String goodsType,
        long baseUnitId,
        int taxRateBp,
        String status,
        String remark) {
}

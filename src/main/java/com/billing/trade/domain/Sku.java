package com.billing.trade.domain;

/** 规格/SKU；商品与 SKU 分离，为未来多规格扩展保留稳定身份。 */
public record Sku(
        long id,
        long goodsId,
        String skuCode,
        String spec,
        long baseUnitId,
        String status) {
}

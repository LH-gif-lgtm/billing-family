package com.billing.trade.domain;

/** 单据行只读模型；数量/单价保留交易时快照的 scaled 值。 */
public record TradeDocumentLine(
        long id,
        long documentId,
        int lineNo,
        long skuId,
        long unitId,
        long conversionNumerator,
        long conversionDenominator,
        long quantityScaled,
        long unitPriceScaled,
        long amountMinor,
        int taxRateBp,
        String descriptionSnapshot,
        Long sourceLineId) {

    public Quantity quantity() {
        return Quantity.ofScaled(quantityScaled);
    }

    public UnitPrice unitPrice() {
        return UnitPrice.ofScaled(unitPriceScaled);
    }

    public TradeAmount amount() {
        return TradeAmount.ofMinor(amountMinor);
    }
}

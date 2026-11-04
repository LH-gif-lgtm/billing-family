package com.billing.trade.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 单据只读模型（头 + 行）。 */
public record TradeDocument(
        long id,
        String documentNo,
        TradeDocumentType documentType,
        TradeDocumentSubtype documentSubtype,
        TradeDocumentStatus status,
        LocalDate documentDate,
        LocalDate postingDate,
        Long partyId,
        Long warehouseId,
        String currency,
        long totalAmountMinor,
        long totalQuantityScaled,
        long operatorId,
        Long sourceDocumentId,
        String businessEventId,
        String remark,
        LocalDateTime postedAt,
        Long postedBy,
        LocalDateTime voidedAt,
        Long voidedBy,
        String voidReason,
        int version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<TradeDocumentLine> lines) {

    public TradeAmount totalAmount() {
        return TradeAmount.ofMinor(totalAmountMinor);
    }
}

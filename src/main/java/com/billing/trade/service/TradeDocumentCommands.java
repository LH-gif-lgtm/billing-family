package com.billing.trade.service;

import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.UnitPrice;
import java.time.LocalDate;
import java.util.List;

/** 创建单据的命令；数量/单价使用 P0 精确值对象。 */
public final class TradeDocumentCommands {

    private TradeDocumentCommands() {
    }

    public record Line(
            long skuId,
            long unitId,
            long conversionNumerator,
            long conversionDenominator,
            Quantity quantity,
            UnitPrice unitPrice,
            int taxRateBp,
            String description,
            Long sourceLineId) {
    }

    public record Create(
            TradeDocumentType documentType,
            TradeDocumentSubtype documentSubtype,
            LocalDate documentDate,
            Long partyId,
            Long warehouseId,
            Long sourceDocumentId,
            String remark,
            List<Line> lines) {
    }
}

package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeOrderRepository;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 订单履约：把采购收货/销售出库单据与订单行关联，并在过账事务内更新履约数量。
 * 订单本身不改变库存；只有这里的正式单据过账才改变库存/应收/应付。
 */
public final class TradeOrderFulfillmentService {

    private final TradeOrderRepository orders;
    private final TradeDocumentRepository documents;
    private final TradeDocumentService documentService;
    private final IdempotencyService idempotency;
    private final TxManager transactions;

    public TradeOrderFulfillmentService(TradeOrderRepository orders,
                                        TradeDocumentRepository documents,
                                        TradeDocumentService documentService,
                                        IdempotencyService idempotency, TxManager transactions) {
        this.orders = Objects.requireNonNull(orders);
        this.documents = Objects.requireNonNull(documents);
        this.documentService = Objects.requireNonNull(documentService);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public record FulfillLine(long orderLineId, Quantity quantity) {
    }

    public long receive(long orderId, long operatorId, LocalDate date,
                        List<FulfillLine> lines, String idempotencyKey) {
        return fulfill(orderId, operatorId, date, lines, idempotencyKey, true);
    }

    public long ship(long orderId, long operatorId, LocalDate date,
                     List<FulfillLine> lines, String idempotencyKey) {
        return fulfill(orderId, operatorId, date, lines, idempotencyKey, false);
    }

    private long fulfill(long orderId, long operatorId, LocalDate date,
                         List<FulfillLine> lines, String idempotencyKey, boolean purchase) {
        TradeOrderRepository.Order order = orders.find(orderId)
                .orElseThrow(() -> new BusinessException("订单不存在。"));
        String expected = purchase ? "PURCHASE" : "SALES";
        if (!expected.equals(order.orderType())) {
            throw new BusinessException("订单类型与履约动作不匹配。");
        }
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("履约至少需要一行。");
        }
        List<TradeDocumentCommands.Line> docLines = new ArrayList<>();
        List<Long> orderLineIds = new ArrayList<>();
        long total = 0;
        for (FulfillLine requested : lines) {
            TradeOrderRepository.OrderLine line = orders.findLine(requested.orderLineId())
                    .orElseThrow(() -> new BusinessException("订单行不存在。"));
            if (line.orderId() != orderId) {
                throw new BusinessException("订单行不属于该订单。");
            }
            if (requested.quantity() == null || !requested.quantity().isPositive()) {
                throw new BusinessException("履约数量必须大于 0。");
            }
            docLines.add(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                    line.conversionNumerator(), line.conversionDenominator(),
                    requested.quantity(), UnitPrice.ofScaled(line.unitPriceScaled()),
                    line.taxRateBp(), line.description(), null));
            orderLineIds.add(line.id());
            total += requested.quantity().toScaled();
        }
        String canonical = "order=" + orderId + ";date=" + date + ";qty=" + total;
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of(purchase ? "trade.order.receive" : "trade.order.ship",
                        idempotencyKey),
                purchase ? "order.receive" : "order.ship", canonical);
        var result = idempotency.execute(request, () -> transactions.inTransaction(() -> {
            if (!"APPROVED".equals(order.status()) && !"PARTIAL".equals(order.status())) {
                throw new BusinessException("只有已审核/部分履约订单可以收发货。");
            }
            for (int i = 0; i < orderLineIds.size(); i++) {
                TradeOrderRepository.OrderLine current = orders.findLine(orderLineIds.get(i))
                        .orElseThrow(() -> new BusinessException("订单行不存在。"));
                long requested = lines.get(i).quantity().toScaled();
                if (requested > current.remainingScaled()) {
                    throw new BusinessException("履约数量超过订单未履约数量。");
                }
            }
            TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                    purchase ? TradeDocumentType.PURCHASE : TradeDocumentType.SALE,
                    purchase ? TradeDocumentSubtype.PURCHASE_RECEIPT : TradeDocumentSubtype.SALE,
                    date, order.partyId(), order.warehouseId(), null,
                    "订单履约 " + order.orderNo(), docLines);
            long docId = documentService.createDraft(operatorId, command,
                    idempotencyKey + ".document");
            documents.linkOrder(docId, orderId);
            List<TradeDocumentLine> created = documents.lines(docId);
            if (created.size() != orderLineIds.size()) {
                throw new BusinessException("履约单据行数与请求不一致。");
            }
            for (int i = 0; i < created.size(); i++) {
                documents.linkOrderLine(created.get(i).id(), orderLineIds.get(i));
            }
            documentService.submit(docId, operatorId, idempotencyKey + ".submit");
            documentService.approve(docId, operatorId, idempotencyKey + ".approve");
            documentService.post(docId, operatorId, idempotencyKey + ".post");
            return "document:" + docId;
        }));
        return Long.parseLong(result.resultReference().substring("document:".length()));
    }
}

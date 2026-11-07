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
import com.billing.trade.repository.TradeMasterDataRepository;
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
    private final TradeMasterDataRepository master;
    private final TradeDocumentRepository documents;
    private final TradeDocumentService documentService;
    private final IdempotencyService idempotency;
    private final TxManager transactions;

    public TradeOrderFulfillmentService(TradeOrderRepository orders,
                                        TradeMasterDataRepository master,
                                        TradeDocumentRepository documents,
                                        TradeDocumentService documentService,
                                        IdempotencyService idempotency, TxManager transactions) {
        this.orders = Objects.requireNonNull(orders);
        this.master = Objects.requireNonNull(master);
        this.documents = Objects.requireNonNull(documents);
        this.documentService = Objects.requireNonNull(documentService);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public record FulfillLine(long orderLineId, Quantity quantity) {
    }

    public long receive(long orderId, long operatorId, LocalDate date,
                        List<FulfillLine> lines, String idempotencyKey) {
        return fulfill(orderId, operatorId, date, lines, null, idempotencyKey, true);
    }

    public long receive(long orderId, long operatorId, LocalDate date,
                        List<FulfillLine> lines, String remark, String idempotencyKey) {
        return fulfill(orderId, operatorId, date, lines, remark, idempotencyKey, true);
    }

    public long ship(long orderId, long operatorId, LocalDate date,
                     List<FulfillLine> lines, String idempotencyKey) {
        return fulfill(orderId, operatorId, date, lines, null, idempotencyKey, false);
    }

    public long ship(long orderId, long operatorId, LocalDate date,
                     List<FulfillLine> lines, String remark, String idempotencyKey) {
        return fulfill(orderId, operatorId, date, lines, remark, idempotencyKey, false);
    }

    private long fulfill(long orderId, long operatorId, LocalDate date,
                         List<FulfillLine> lines, String remark, String idempotencyKey,
                         boolean purchase) {
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("履约至少需要一行。");
        }
        java.util.Set<Long> seenLines = new java.util.HashSet<>();
        StringBuilder canonical = new StringBuilder("order=").append(orderId)
                .append(";date=").append(date).append(";lines=");
        for (FulfillLine requested : lines) {
            if (requested.quantity() == null || !requested.quantity().isPositive()) {
                throw new BusinessException("履约数量必须大于 0。");
            }
            if (!seenLines.add(requested.orderLineId())) {
                throw new BusinessException("同一订单行不能在一次履约中重复出现。");
            }
            canonical.append(requested.orderLineId()).append(':')
                    .append(requested.quantity().toScaled()).append(';');
        }
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of(purchase ? "trade.order.receive" : "trade.order.ship",
                        idempotencyKey),
                purchase ? "order.receive" : "order.ship", canonical.toString());
        var result = idempotency.execute(request, () -> transactions.inTransaction(() -> {
            TradeOrderRepository.Order order = orders.find(orderId)
                    .orElseThrow(() -> new BusinessException("订单不存在。"));
            String expected = purchase ? "PURCHASE" : "SALES";
            if (!expected.equals(order.orderType())) {
                throw new BusinessException("订单类型与履约动作不匹配。");
            }
            if (!"APPROVED".equals(order.status()) && !"PARTIAL".equals(order.status())) {
                throw new BusinessException("只有已审核/部分履约订单可以收发货。");
            }
            master.findWarehouseById(order.warehouseId())
                    .filter(w -> "ACTIVE".equals(w.status()))
                    .orElseThrow(() -> new BusinessException("订单仓库不存在或已停用。"));
            List<TradeDocumentCommands.Line> docLines = new ArrayList<>();
            List<Long> orderLineIds = new ArrayList<>();
            for (FulfillLine requested : lines) {
                TradeOrderRepository.OrderLine line = orders.findLine(requested.orderLineId())
                        .orElseThrow(() -> new BusinessException("订单行不存在。"));
                if (line.orderId() != orderId) {
                    throw new BusinessException("订单行不属于该订单。");
                }
                if (requested.quantity().toScaled() > line.remainingScaled()) {
                    throw new BusinessException("履约数量超过订单未履约数量。");
                }
                var sku = master.findSkuById(line.skuId())
                        .filter(s -> "ACTIVE".equals(s.status()))
                        .orElseThrow(() -> new BusinessException("SKU 不存在或已停用，不能收发货。"));
                master.findGoodsById(sku.goodsId())
                        .filter(g -> "ACTIVE".equals(g.status()))
                        .orElseThrow(() -> new BusinessException("商品不存在或已停用，不能收发货。"));
                docLines.add(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                        line.conversionNumerator(), line.conversionDenominator(),
                        requested.quantity(), UnitPrice.ofScaled(line.unitPriceScaled()),
                        line.taxRateBp(), line.description(), null));
                orderLineIds.add(line.id());
            }
            String documentRemark = remark == null || remark.isBlank()
                    ? "订单履约 " + order.orderNo()
                    : remark.strip() + " · 订单履约 " + order.orderNo();
            TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                    purchase ? TradeDocumentType.PURCHASE : TradeDocumentType.SALE,
                    purchase ? TradeDocumentSubtype.PURCHASE_RECEIPT : TradeDocumentSubtype.SALE,
                    date, order.partyId(), order.warehouseId(), null,
                    documentRemark, docLines);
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

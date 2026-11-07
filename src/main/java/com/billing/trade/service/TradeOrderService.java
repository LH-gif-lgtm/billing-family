package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyResult;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 采购/销售订单服务。订单审核/关闭只改变订单状态，不触碰库存；库存只由后续收发货单过账产生。
 */
public final class TradeOrderService {

    private final TradeOrderRepository orders;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;

    public TradeOrderService(TradeOrderRepository orders, TradeAuthorizationService authorization,
                             TradeAuditService audit, TradeDocumentNumberService numbers,
                             IdempotencyService idempotency) {
        this.orders = Objects.requireNonNull(orders);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
    }

    public record Create(boolean purchase, long partyId, long warehouseId, LocalDate orderDate,
                         List<TradeDocumentCommands.Line> lines) {
    }

    public long create(long operatorId, Create command, String idempotencyKey) {
        Objects.requireNonNull(command);
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new BusinessException("订单至少需要一行。");
        }
        TradeDocumentType type = command.purchase()
                ? TradeDocumentType.PURCHASE : TradeDocumentType.SALE;
        authorization.require(operatorId, type.module(), TradeOperation.CREATE);
        TradeAmount total = TradeAmount.ZERO;
        for (TradeDocumentCommands.Line line : command.lines()) {
            if (line.quantity() == null || !line.quantity().isPositive()
                    || line.unitPrice() == null) {
                throw new BusinessException("订单行数量/单价不合法。");
            }
            total = total.add(line.unitPrice().multiply(line.quantity(),
                    java.math.RoundingMode.HALF_UP));
        }
        TradeAmount finalTotal = total;
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.order.create", idempotencyKey), "order.create",
                "type=" + type + ";party=" + command.partyId() + ";warehouse="
                        + command.warehouseId() + ";date=" + command.orderDate()
                        + ";lines=" + command.lines().size() + ";total=" + finalTotal.toMinor());
        IdempotencyResult result = idempotency.execute(request, () -> {
            String actor = "operator:" + operatorId;
            String prefix = command.purchase() ? "PO" : "SO";
            String no = numbers.next(command.purchase() ? "ORDER_PURCHASE" : "ORDER_SALES",
                    prefix, command.orderDate());
            long id = orders.insertOrder(no, command.purchase() ? "PURCHASE" : "SALES",
                    command.partyId(), command.warehouseId(), command.orderDate(),
                    finalTotal.toMinor(), operatorId);
            int lineNo = 1;
            for (TradeDocumentCommands.Line line : command.lines()) {
                TradeAmount amount = line.unitPrice().multiply(line.quantity(),
                        java.math.RoundingMode.HALF_UP);
                orders.insertLine(id, lineNo++, line.skuId(), line.unitId(),
                        line.conversionNumerator(), line.conversionDenominator(),
                        line.quantity().toScaled(), line.unitPrice().toScaled(),
                        amount.toMinor(), line.taxRateBp(), line.description());
            }
            BusinessEventId eventId = audit.beginEvent(actor, "order.create", "trade.order",
                    command.purchase() ? "PURCHASE_ORDER" : "SALES_ORDER", Long.toString(id),
                    null, null, Map.of("orderNo", no));
            audit.recordAuditForEvent(eventId, actor, "order.create", "trade.order",
                    command.purchase() ? "PURCHASE_ORDER" : "SALES_ORDER", Long.toString(id),
                    null, null, "SUCCESS", null, Map.of("orderNo", no,
                            "amountMinor", finalTotal.toMinor()));
            return "order:" + id;
        });
        return Long.parseLong(result.resultReference().substring("order:".length()));
    }

    public void submit(long orderId, long operatorId) {
        TradeOrderRepository.Order order = require(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        orders.submit(orderId, operatorId);
    }

    public void approve(long orderId, long operatorId, String note) {
        TradeOrderRepository.Order order = require(orderId);
        authorization.require(operatorId, module(order), TradeOperation.AUDIT);
        orders.approve(orderId, operatorId, note);
    }

    public void approve(long orderId, long operatorId) {
        TradeOrderRepository.Order order = require(orderId);
        authorization.require(operatorId, module(order), TradeOperation.AUDIT);
        orders.approve(orderId);
    }

    public void cancel(long orderId, long operatorId) {
        TradeOrderRepository.Order order = require(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        orders.cancel(orderId);
    }

    public void close(long orderId, long operatorId) {
        TradeOrderRepository.Order order = require(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        orders.close(orderId);
    }

    public TradeOrderRepository.Order require(long orderId) {
        return orders.find(orderId)
                .orElseThrow(() -> new BusinessException("订单不存在：" + orderId));
    }

    public List<TradeOrderRepository.OrderLine> lines(long orderId) {
        return orders.lines(orderId);
    }

    private com.billing.trade.security.TradeModule module(TradeOrderRepository.Order order) {
        return "PURCHASE".equals(order.orderType())
                ? com.billing.trade.security.TradeModule.PURCHASE
                : com.billing.trade.security.TradeModule.SALES;
    }
}

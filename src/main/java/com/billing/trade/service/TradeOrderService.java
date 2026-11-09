package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyResult;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditEvent;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 采购/销售订单服务。订单审核/关闭只改变订单状态，不触碰库存；库存只由后续收发货单过账产生。
 */
public final class TradeOrderService {

    private final TradeOrderRepository orders;
    private final TradeMasterDataRepository master;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TxManager transactions;
    private final TradeReadAccess reads;
    private final TradeInventoryAccessService inventoryAccess;

    public TradeOrderService(TradeOrderRepository orders, TradeMasterDataRepository master,
                             TradeAuthorizationService authorization, TradeAuditService audit,
                             TradeDocumentNumberService numbers, IdempotencyService idempotency,
                             TxManager transactions, TradeReadAccess reads,
                             TradeInventoryAccessService inventoryAccess) {
        this.orders = Objects.requireNonNull(orders);
        this.master = Objects.requireNonNull(master);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
        this.reads = Objects.requireNonNull(reads);
        this.inventoryAccess = inventoryAccess;
    }

    public record Create(boolean purchase, long partyId, long warehouseId, LocalDate orderDate,
                         List<TradeDocumentCommands.Line> lines) {
    }

    public long create(long operatorId, Create command, String idempotencyKey) {
        Objects.requireNonNull(command);
        validate(command);
        TradeDocumentType type = command.purchase()
                ? TradeDocumentType.PURCHASE : TradeDocumentType.SALE;
        authorization.require(operatorId, type.module(), TradeOperation.CREATE);
        TradeAmount total = total(command.lines());
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.order.create", idempotencyKey), "order.create",
                canonical(command, total));
        IdempotencyResult result = idempotency.execute(request, () -> {
            String actor = "operator:" + operatorId;
            String prefix = command.purchase() ? "PO" : "SO";
            String no = numbers.next(command.purchase() ? "ORDER_PURCHASE" : "ORDER_SALES",
                    prefix, command.orderDate());
            long id = orders.insertOrder(no, command.purchase() ? "PURCHASE" : "SALES",
                    command.partyId(), command.warehouseId(), command.orderDate(),
                    total.toMinor(), operatorId);
            insertLines(id, command.lines());
            BusinessEventId eventId = audit.beginEvent(actor, "order.create", "trade.order",
                    objectType(command.purchase()), Long.toString(id),
                    null, null, Map.of("orderNo", no));
            audit.recordAuditForEvent(eventId, actor, "order.create", "trade.order",
                    objectType(command.purchase()), Long.toString(id),
                    null, null, "SUCCESS", null, Map.of("orderNo", no,
                            "amountMinor", total.toMinor()));
            return "order:" + id;
        });
        return Long.parseLong(result.resultReference().substring("order:".length()));
    }

    /** 编辑未提交、未履约草稿；整单明细在同一事务中替换。 */
    public void updateDraft(long orderId, long operatorId, Create command,
                            String idempotencyKey) {
        Objects.requireNonNull(command);
        TradeOrderRepository.Order order = requireStored(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        if (!"DRAFT".equals(order.status())) {
            throw new BusinessException("只有草稿订单可以编辑。");
        }
        if (order.submittedBy() != null) {
            throw new BusinessException("已提交审核的订单不能直接编辑；请先退回。");
        }
        if (command.purchase() != "PURCHASE".equals(order.orderType())) {
            throw new BusinessException("订单类型与编辑请求不一致。");
        }
        if (orders.fulfillmentCount(orderId) > 0) {
            throw new BusinessException("已有履约记录的订单不能修改明细。");
        }
        validate(command);
        TradeAmount total = total(command.lines());
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.order.update", idempotencyKey), "order.update",
                "order=" + orderId + ";" + canonical(command, total));
        idempotency.execute(request, () -> transactions.inTransaction(() -> {
            orders.updateDraftHeader(orderId, command.partyId(), command.warehouseId(),
                    command.orderDate(), total.toMinor());
            orders.deleteDraftLines(orderId);
            insertLines(orderId, command.lines());
            String actor = "operator:" + operatorId;
            audit.recordSuccess(actor, "order.update", "trade.order",
                    objectType("PURCHASE".equals(order.orderType())), Long.toString(orderId),
                    null, null, Map.of("orderNo", order.orderNo(),
                            "beforeAmountMinor", order.totalAmountMinor(),
                            "afterAmountMinor", total.toMinor(),
                            "lineCount", Integer.toString(command.lines().size())));
            return "order:" + orderId;
        }));
    }

    public void submit(long orderId, long operatorId) {
        TradeOrderRepository.Order order = requireStored(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        transactions.inTransaction(() -> {
            orders.submit(orderId, operatorId);
            String actor = "operator:" + operatorId;
            audit.recordSuccess(actor, "order.submit", "trade.order",
                    objectType(order), Long.toString(orderId), null, null,
                    Map.of("orderNo", order.orderNo(), "submittedBy", Long.toString(operatorId)));
            return null;
        });
    }

    public void approve(long orderId, long operatorId, String note) {
        TradeOrderRepository.Order order = requireStored(orderId);
        authorization.require(operatorId, module(order), TradeOperation.AUDIT);
        String normalizedNote = note == null ? null : note.strip();
        if (normalizedNote != null && normalizedNote.length() > 500) {
            throw new BusinessException("审核意见不能超过 500 个字符。");
        }
        transactions.inTransaction(() -> {
            orders.approve(orderId, operatorId, normalizedNote);
            String actor = "operator:" + operatorId;
            audit.recordSuccess(actor, "order.approve", "trade.order",
                    objectType(order), Long.toString(orderId), null, null,
                    Map.of("orderNo", order.orderNo(), "approvedBy", Long.toString(operatorId),
                            "note", normalizedNote == null ? "" : normalizedNote));
            return null;
        });
    }

    /** 兼容旧调用；仍然执行“审核人不能是制单人/提交人”的职责分离。 */
    public void approve(long orderId, long operatorId) {
        approve(orderId, operatorId, "同意");
    }

    /** 审核退回：订单回到未提交草稿；退回人、时间、原因进入审计历史。 */
    public void returnForRevision(long orderId, long operatorId, String reason) {
        TradeOrderRepository.Order order = requireStored(orderId);
        authorization.require(operatorId, module(order), TradeOperation.AUDIT);
        String normalized = reason == null ? "" : reason.strip();
        if (normalized.isEmpty()) {
            throw new BusinessException("退回修改必须填写原因。");
        }
        if (normalized.length() > 500) {
            throw new BusinessException("退回原因不能超过 500 个字符。");
        }
        transactions.inTransaction(() -> {
            orders.returnToDraft(orderId, operatorId, normalized);
            String actor = "operator:" + operatorId;
            audit.recordSuccess(actor, "order.return", "trade.order",
                    objectType(order), Long.toString(orderId), null, null,
                    Map.of("orderNo", order.orderNo(), "returnedBy", Long.toString(operatorId),
                            "reason", normalized));
            return null;
        });
    }

    public void cancel(long orderId, long operatorId) {
        TradeOrderRepository.Order order = requireStored(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        transactions.inTransaction(() -> {
            orders.cancel(orderId);
            audit.recordSuccess("operator:" + operatorId, "order.cancel", "trade.order",
                    objectType(order), Long.toString(orderId), null, null,
                    Map.of("orderNo", order.orderNo()));
            return null;
        });
    }

    public void close(long orderId, long operatorId) {
        TradeOrderRepository.Order order = requireStored(orderId);
        authorization.require(operatorId, module(order), TradeOperation.EDIT);
        transactions.inTransaction(() -> {
            orders.close(orderId);
            audit.recordSuccess("operator:" + operatorId, "order.close", "trade.order",
                    objectType(order), Long.toString(orderId), null, null,
                    Map.of("orderNo", order.orderNo()));
            return null;
        });
    }

    public TradeOrderRepository.Order require(long orderId) {
        return readDetails(orderId, java.util.function.Function.identity());
    }

    private TradeOrderRepository.Order requireStored(long orderId) {
        return orders.find(orderId)
                .orElseThrow(() -> new BusinessException("订单不存在：" + orderId));
    }

    public List<TradeOrderRepository.OrderLine> lines(long orderId) {
        return readDetails(orderId, order -> orders.lines(order.id()));
    }

    public List<TradeAuditEvent> history(long orderId) {
        return readDetails(orderId, order -> audit.history(objectType(order), Long.toString(order.id())));
    }

    public List<TradeOrderRepository.Fulfillment> fulfillments(long orderId) {
        return readDetails(orderId, order -> orders.fulfillments(order.id()));
    }

    public List<TradeOrderRepository.Order> search(String type, String no, Long party, String status,
                                                  LocalDate from, LocalDate to, Long creator,
                                                  Long approver, int offset, int limit) {
        long operator = reads.operatorId();
        return reads.read(operator, readModule(type), () -> hasWarehouseRead(operator)
                ? orders.searchVisible(operator, type, no, party, status, from, to,
                        creator, approver, offset, limit) : List.of());
    }

    public long countSearch(String type, String no, Long party, String status,
                            LocalDate from, LocalDate to, Long creator, Long approver) {
        long operator = reads.operatorId();
        return reads.read(operator, readModule(type), () -> hasWarehouseRead(operator)
                ? orders.countVisible(operator, type, no, party, status, from, to, creator, approver) : 0L);
    }

    public List<TradeOrderRepository.Order> pendingApproval(String type) {
        long operator = reads.operatorId();
        return reads.read(operator, readModule(type), () -> hasWarehouseRead(operator)
                ? orders.pendingVisible(operator, type) : List.of());
    }

    private <T> T readDetails(long orderId, java.util.function.Function<TradeOrderRepository.Order, T> query) {
        long operator = reads.operatorId();
        TradeModule module = readModule(visibleOrder(operator, orderId).orderType());
        return reads.read(operator, module, () -> {
            var order = visibleOrder(operator, orderId);
            if (readModule(order.orderType()) != module) {
                throw new com.billing.trade.security.TradeAccessDeniedException("订单授权已改变。");
            }
            return query.apply(order);
        });
    }

    private TradeOrderRepository.Order visibleOrder(long operator, long orderId) {
        if (hasWarehouseRead(operator)) {
            return orders.findVisible(operator, orderId).orElseThrow(
                    () -> new com.billing.trade.security.TradeAccessDeniedException("订单不可见。"));
        }
        throw new com.billing.trade.security.TradeAccessDeniedException("订单不可见。");
    }

    private boolean hasWarehouseRead(long operator) {
        return inventoryAccess != null
                && inventoryAccess.can(operator, com.billing.trade.security.InventoryAction.DETAIL);
    }

    private static TradeModule readModule(String type) {
        return switch (type) {
            case "PURCHASE" -> TradeModule.PURCHASE;
            case "SALES" -> TradeModule.SALES;
            default -> throw new com.billing.trade.security.TradeAccessDeniedException("未知订单类型。");
        };
    }

    private void insertLines(long orderId, List<TradeDocumentCommands.Line> lines) {
        int lineNo = 1;
        for (TradeDocumentCommands.Line line : lines) {
            TradeAmount amount = line.unitPrice().multiply(line.quantity(),
                    java.math.RoundingMode.HALF_UP);
            orders.insertLine(orderId, lineNo++, line.skuId(), line.unitId(),
                    line.conversionNumerator(), line.conversionDenominator(),
                    line.quantity().toScaled(), line.unitPrice().toScaled(),
                    amount.toMinor(), line.taxRateBp(), line.description());
        }
    }

    private void validate(Create command) {
        if (command.partyId() <= 0 || command.warehouseId() <= 0 || command.orderDate() == null) {
            throw new BusinessException("订单供应商、仓库和日期不能为空。");
        }
        var party = master.findPartyById(command.partyId())
                .filter(p -> "ACTIVE".equals(p.status()))
                .orElseThrow(() -> new BusinessException("往来单位不存在或已停用。"));
        String requiredRole = command.purchase() ? "SUPPLIER" : "CUSTOMER";
        if (!master.partyRoles(party.id()).contains(requiredRole)) {
            throw new BusinessException("往来单位没有"
                    + (command.purchase() ? "供应商" : "客户") + "角色。");
        }
        master.findWarehouseById(command.warehouseId())
                .filter(w -> "ACTIVE".equals(w.status()))
                .orElseThrow(() -> new BusinessException("仓库不存在或已停用。"));
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new BusinessException("订单至少需要一行。");
        }
        Set<Long> seen = new HashSet<>();
        for (TradeDocumentCommands.Line line : command.lines()) {
            if (line.quantity() == null || !line.quantity().isPositive()
                    || line.unitPrice() == null) {
                throw new BusinessException("订单行数量/单价不合法。");
            }
            if (!seen.add(line.skuId())) {
                throw new BusinessException("同一 SKU 不能在一张订单中重复出现。");
            }
            Sku sku = master.findSkuById(line.skuId())
                    .filter(s -> "ACTIVE".equals(s.status()))
                    .orElseThrow(() -> new BusinessException("SKU 不存在或已停用。"));
            Goods goods = master.findGoodsById(sku.goodsId())
                    .filter(g -> "ACTIVE".equals(g.status()))
                    .orElseThrow(() -> new BusinessException("商品不存在或已停用。"));
            Unit unit = master.findUnitById(line.unitId())
                    .filter(u -> "ACTIVE".equals(u.status()))
                    .orElseThrow(() -> new BusinessException("计量单位不存在或已停用。"));
            if (goods.baseUnitId() != unit.id() && line.conversionNumerator() <= 0) {
                throw new BusinessException("订单行单位换算不合法。");
            }
        }
    }

    private static TradeAmount total(List<TradeDocumentCommands.Line> lines) {
        TradeAmount total = TradeAmount.ZERO;
        for (TradeDocumentCommands.Line line : lines) {
            total = total.add(line.unitPrice().multiply(line.quantity(),
                    java.math.RoundingMode.HALF_UP));
        }
        return total;
    }

    private static String canonical(Create command, TradeAmount total) {
        return "type=" + (command.purchase() ? "PURCHASE" : "SALES")
                + ";party=" + command.partyId() + ";warehouse=" + command.warehouseId()
                + ";date=" + command.orderDate() + ";lines=" + canonicalLines(command.lines())
                + ";total=" + total.toMinor();
    }

    private static String canonicalLines(List<TradeDocumentCommands.Line> lines) {
        StringBuilder builder = new StringBuilder();
        for (TradeDocumentCommands.Line line : lines) {
            builder.append(line.skuId()).append(':').append(line.unitId()).append(':')
                    .append(line.quantity().toScaled()).append(':')
                    .append(line.unitPrice().toScaled()).append(';');
        }
        return builder.toString();
    }

    private TradeModule module(TradeOrderRepository.Order order) {
        return "PURCHASE".equals(order.orderType()) ? TradeModule.PURCHASE : TradeModule.SALES;
    }

    private static String objectType(TradeOrderRepository.Order order) {
        return objectType("PURCHASE".equals(order.orderType()));
    }

    private static String objectType(boolean purchase) {
        return purchase ? "PURCHASE_ORDER" : "SALES_ORDER";
    }
}

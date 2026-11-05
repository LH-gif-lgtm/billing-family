package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/** 成本调整服务：只改金额，不改变库存数量；期间、权限、幂等与审计受控。 */
public final class TradeCostAdjustmentService {

    private final TradeCostService costs;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradePeriodRepository periods;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;

    public TradeCostAdjustmentService(TradeCostService costs,
                                      TradeAuthorizationService authorization,
                                      TradeAuditService audit, TradePeriodRepository periods,
                                      IdempotencyService idempotency,
                                      TradeAccountingOperationEventService operationEvents) {
        this.costs = Objects.requireNonNull(costs);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.periods = Objects.requireNonNull(periods);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public long adjust(long operatorId, long skuId, long warehouseId, TradeAmount amount,
                       LocalDate date, String reason, String idempotencyKey) {        if (amount == null || amount.toMinor() == 0) {
            throw new BusinessException("成本调整金额不能为 0。");
        }
        if (date == null) {
            throw new BusinessException("成本调整日期不能为空。");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("成本调整必须填写原因。");
        }
        authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.cost.adjust", idempotencyKey), "cost.adjust",
                "sku=" + skuId + ";warehouse=" + warehouseId + ";amount=" + amount.toMinor()
                        + ";date=" + date + ";reason=" + reason);
        var result = idempotency.execute(request, () -> {
            if (!periods.isOpen(date)) {
                throw new BusinessException("成本调整日期所在业务期间未开放。");
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "cost.adjust", "trade.cost",
                    "COST_ADJUSTMENT", skuId + ":" + warehouseId, null, null,
                    Map.of("amountMinor", amount.toMinor(), "reason", reason));
            long id = costs.adjust(skuId, warehouseId, amount.toMinor(), reason, date,
                    operatorId, eventId);
            operationEvents.record(eventId, "COST_ADJUSTMENT", id, "COST_ADJUSTMENT",
                    null, warehouseId, Math.abs(amount.toMinor()), "NEUTRAL", null,
                    Map.of("skuId", skuId, "warehouseId", warehouseId,
                            "signedAmountMinor", amount.toMinor(), "reason", reason));
            audit.recordAuditForEvent(eventId, actor, "cost.adjust", "trade.cost",
                    "COST_ADJUSTMENT", Long.toString(id), null, null, "SUCCESS", null,
                    Map.of("amountMinor", amount.toMinor(), "reason", reason));
            return "costAdjustment:" + id;
        });
        return Long.parseLong(result.resultReference().substring("costAdjustment:".length()));
    }

    /**
     * 已结账期间的成本差异更正：不改原期间，不重算历史层；在当前 OPEN 期间生成
     * 受控差额调整，原因中保留来源期间，供审计/对账追溯。
     */
    public long adjustCorrection(long operatorId, long skuId, long warehouseId,
                                 TradeAmount amount, String closedPeriod,
                                 LocalDate correctionDate, String reason,
                                 String idempotencyKey) {
        if (closedPeriod == null || closedPeriod.isBlank()) {
            throw new BusinessException("更正必须指定原结账期间。");
        }
        var source = periods.find(closedPeriod)
                .orElseThrow(() -> new BusinessException("原期间不存在：" + closedPeriod));
        if (!"CLOSED".equals(source.status())) {
            throw new BusinessException("原期间未结账，应直接在原期间调整。");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("更正必须填写原因。");
        }
        return adjust(operatorId, skuId, warehouseId, amount, correctionDate,
                reason + "（原期间 " + closedPeriod + "）", idempotencyKey);
    }
}

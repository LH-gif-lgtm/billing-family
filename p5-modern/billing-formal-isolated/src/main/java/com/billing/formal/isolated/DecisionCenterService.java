package com.billing.formal.isolated;

import com.billing.app.TradeServices;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import com.billingmodern.inventory.DecisionEngines;
import com.billingmodern.inventory.DecisionFacts;
import com.billingmodern.inventory.DecisionTrace;
import com.billingmodern.inventory.ParameterGovernance;
import com.billingmodern.inventory.ReplenishmentEngine;
import com.billingmodern.inventory.TransferEngine;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * V4.7 智能库存决策中心服务（隔离开发/验收）：正式数据事实 + 决策引擎 + 追溯链。
 *
 * <p>边界：
 * <ul>
 *   <li>只生成建议，不自动提交采购单；"采纳" = 经正式 {@link TradeOrderService#create}
 *       生成<b>采购草稿</b>（权限/幂等键由正式服务执行，需调用方确认）；</li>
 *   <li>重新计算产生新决策 ID 并把旧决策标记过期（append-only，不覆盖历史）；</li>
 *   <li>参数包为 {@code PROVISIONAL-1}（临时），APPROVED 状态只能由用户显式批准产生（Q9 未决）；</li>
 *   <li>成本数据遵循 COST 权限（不可见时金额如实为 null，不虚构）。</li>
 * </ul>
 */
public final class DecisionCenterService {
    private final TradeServices trade;
    private final long operatorId;
    private final DecisionTrace.Store traces = new DecisionTrace.Store();
    private volatile ParameterGovernance.Pack pack;
    private volatile DecisionCenterService.Snapshot latest;

    /** 一次计算的快照（不可变）。 */
    public record Snapshot(LocalDate dataCutoff, ParameterGovernance.Pack pack, long computeMillis,
                           List<DecisionEngines.Advice> advice, List<TransferEngine.Plan> transfers,
                           long reliableCount, long problemCount, int generation) {}

    public DecisionCenterService(TradeServices trade, long operatorId) {
        if (trade == null) throw new IllegalArgumentException("TradeServices 不能为空。");
        if (operatorId <= 0) throw new IllegalArgumentException("operatorId 无效。");
        this.trade = trade;
        this.operatorId = operatorId;
        this.pack = ParameterGovernance.provisional(LocalDate.now());
    }

    public synchronized Snapshot compute() {
        long start = System.nanoTime();
        var built = new FormalDecisionInputs(trade, operatorId).build();
        var advice = new ArrayList<DecisionEngines.Advice>(built.inputs().size());
        for (var input : built.inputs()) {
            var facts = built.facts().getOrDefault(TransferEngine.key(input), DecisionFacts.Facts.minimal());
            advice.add(DecisionEngines.advise(input, facts,
                    built.classifications().getOrDefault(input.sku(), "未分级"), pack,
                    built.dataCutoff()));
        }
        var transfers = DecisionEngines.planTransfers(built.inputs(), built.facts(), pack,
                built.dataCutoff());
        long reliable = advice.stream().filter(item -> item.quality().reliable()).count();
        // 追溯：仅为真实补货建议（数量>0）登记决策；旧决策在代次推进时已标记过期。
        for (var item : advice) {
            if (ReplenishmentEngine.STATUS_SUGGESTED.equals(item.replenishment().status())) {
                traces.append("补货", item.sku(), item.warehouse(), built.dataCutoff(), pack.version(),
                        "建议采购 " + item.replenishment().quantity() + " 件（" + item.replenishment().riskLevel()
                                + "），预计到货 " + item.replenishment().eta(),
                        item.replenishment().reason(), item.replenishment().riskLevel(),
                        item.inputDigest());
            }
        }
        long millis = (System.nanoTime() - start) / 1_000_000;
        var snapshot = new Snapshot(built.dataCutoff(), pack, millis, List.copyOf(advice),
                List.copyOf(transfers), reliable, advice.size() - reliable, traceGeneration());
        latest = snapshot;
        return snapshot;
    }

    /** 重新计算：数据/参数可能变化 → 旧决策全部标记过期，新决策使用新代次。 */
    public synchronized Snapshot recompute() {
        traces.advanceGeneration();
        return compute();
    }

    /** 切换参数包（版本化）；已批准包不可在本层修改（治理规则）。 */
    public synchronized void usePack(ParameterGovernance.Pack next) {
        if (next == null) throw new IllegalArgumentException("参数包不能为空。");
        this.pack = next;
    }

    public synchronized ParameterGovernance.Pack pack() {
        return pack;
    }

    public synchronized Snapshot latest() {
        return latest;
    }

    public synchronized List<DecisionTrace.Trace> traces() {
        return traces.all();
    }

    /**
     * 采纳补货建议：经正式订单服务生成<b>采购草稿</b>（不自动审核/过账）。
     * 这是"建议 → 采购草稿"的受控通道：正式服务的权限、幂等键、仓库约束照常执行；
     * 草稿后续仍需人工按正式流程审核/执行，智能层不会提交正式采购单。
     * 临时参数的建议也允许进入草稿（草稿描述中携带参数版本，供人工复核）。
     */
    public synchronized long adoptPurchaseDraft(String decisionId, Snapshot snapshot) {
        var trace = traces.find(decisionId);
        if (trace.action() != null) {
            throw new IllegalArgumentException("该决策已处理（" + trace.action() + "），不得重复采纳。");
        }
        if (trace.stale()) {
            throw new IllegalArgumentException("该决策已过期，请重新计算后再采纳。");
        }
        var suggestion = snapshot.advice().stream()
                .filter(item -> item.sku().equals(trace.sku()) && item.warehouse().equals(trace.warehouse()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("建议不存在：" + decisionId));
        var replenishment = suggestion.replenishment();
        if (!ReplenishmentEngine.STATUS_SUGGESTED.equals(replenishment.status())
                || replenishment.quantity() <= 0) {
            throw new IllegalArgumentException("该建议没有可采纳的采购数量。");
        }
        var built = new FormalDecisionInputs(trade, operatorId).build();
        long skuId = built.skuIds().getOrDefault(trace.sku(), 0L);
        long warehouseId = built.warehouseIds().getOrDefault(trace.warehouse(), 0L);
        long supplierId = built.partyIds().getOrDefault(replenishment.supplier(), 0L);
        long unitId = built.unitIds().getOrDefault(trace.sku(), 0L);
        if (skuId <= 0 || warehouseId <= 0 || supplierId <= 0 || unitId <= 0) {
            throw new IllegalArgumentException("无法解析 商品/仓库/供应商/单位（建议可能与当前主数据不一致）。");
        }
        BigDecimal unitPrice = suggestion.replenishment().unitCost() == null
                ? BigDecimal.ZERO : suggestion.replenishment().unitCost();
        long draft = trade.orderService().create(operatorId, new TradeOrderService.Create(true,
                supplierId, warehouseId, LocalDate.now(),
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of(String.valueOf(replenishment.quantity())),
                        UnitPrice.ofScaled(unitPrice.movePointRight(4).longValueExact()),
                        0, "智能补货建议 " + decisionId + "（参数 " + snapshot.pack().version() + "）", null))),
                UUID.randomUUID().toString());
        traces.act(decisionId, DecisionTrace.ACTION_ADOPT, java.time.LocalDateTime.now());
        return draft;
    }

    /** 忽略/延后处理：仅登记操作，不产生业务写入。 */
    public synchronized void act(String decisionId, String action) {
        traces.act(decisionId, action, java.time.LocalDateTime.now());
    }

    private synchronized int traceGeneration() {
        return (int) traces.all().size();
    }
}

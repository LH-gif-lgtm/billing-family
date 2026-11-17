package com.billing.formal.isolated;

import com.billing.app.TradeServices;
import com.billing.trade.repository.TradeInventoryLedgerRepository;
import com.billing.trade.security.TradeModule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * V4.8 统一首页驾驶舱数据（隔离候选）：只读汇总，全部来自正式 Service。
 *
 * <p>权限语义：每个模块独立 try/catch —— 无权限时展示 "—"（不可用），
 * 绝不显示旧数字或用演示数据填充；COST 缺失时库存金额不可用。
 * 智能库存摘要来自决策中心最近一次快照（未计算则明确提示，不触发隐藏计算）。
 */
public record HomeSummary(String accountLabel, String userLabel, String roleLabel,
                          String purchasePending, String salesPending,
                          String skuRows, String inventoryValue,
                          String receivableOpen, String payableOpen,
                          String fundBalance, String replenishmentCount, String anomalyCount,
                          String decisionNote, String dataCutoff) {

    private static final String UNAVAILABLE = "—";

    public static HomeSummary build(TradeServices trade, long operatorId, String accountLabel,
                                    String userLabel, String roleLabel,
                                    DecisionCenterService decisionCenter) {
        String purchase = UNAVAILABLE;
        String sales = UNAVAILABLE;
        try {
            purchase = String.valueOf(pendingOrders(trade, operatorId, "PURCHASE"));
            sales = String.valueOf(pendingOrders(trade, operatorId, "SALES"));
        } catch (RuntimeException denied) {
            // 保持 —（无权限不虚构）
        }
        String skuRows = UNAVAILABLE;
        String inventoryValue = UNAVAILABLE;
        try {
            // 分页上限 100（服务校验 20/50/100）；总量由 total 给出，金额最多扫描 1000 行。
            var page = trade.inventoryLedgerService().overview(operatorId,
                    TradeInventoryLedgerRepository.Filter.empty(), 0, 100);
            skuRows = String.valueOf(page.total());
            if (trade.inventoryAccessService().can(operatorId,
                    com.billing.trade.security.InventoryAction.COST)) {
                long minor = 0;
                int offset = 0;
                while (offset < Math.min(page.total(), 1000)) {
                    var chunk = trade.inventoryLedgerService().overview(operatorId,
                            TradeInventoryLedgerRepository.Filter.empty(), offset, 100);
                    minor += chunk.rows().stream().mapToLong(row -> row.costAmountMinor()).sum();
                    offset += 100;
                    if (chunk.rows().isEmpty()) break;
                }
                inventoryValue = BigDecimal.valueOf(minor, 2).toPlainString();
            }
        } catch (RuntimeException denied) {
            // 保持 —
        }
        String receivable = UNAVAILABLE;
        String payable = UNAVAILABLE;
        try {
            receivable = BigDecimal.valueOf(trade.settlements().sumOpenReceivableBalance(), 2)
                    .toPlainString();
            payable = BigDecimal.valueOf(trade.payables().sumOpenPayableBalance(), 2).toPlainString();
        } catch (RuntimeException denied) {
            // 保持 —
        }
        String fund = UNAVAILABLE;
        try {
            long total = 0;
            for (var account : trade.masterData().fundAccounts()) {
                total += trade.fundLedger().netForAccount(account.id());
            }
            fund = BigDecimal.valueOf(total, 2).toPlainString();
        } catch (RuntimeException denied) {
            // 保持 —
        }
        String replenishment = "未计算";
        String anomaly = "未计算";
        String decisionNote = "进入智能库存中心计算建议（建议≠采购单）";
        String cutoff = UNAVAILABLE;
        if (decisionCenter != null) {
            var snapshot = decisionCenter.latest();
            if (snapshot != null) {
                long suggested = snapshot.advice().stream()
                        .filter(item -> "SUGGESTED".equals(item.replenishment().status())).count();
                long anomalies = snapshot.advice().stream()
                        .mapToLong(item -> item.anomalies().size()).sum();
                replenishment = String.valueOf(suggested);
                anomaly = String.valueOf(anomalies);
                decisionNote = "参数 " + snapshot.pack().version() + "（临时）· 算法 "
                        + com.billingmodern.inventory.DecisionEngines.ALGORITHM_VERSION;
                cutoff = snapshot.dataCutoff().toString();
            }
        }
        return new HomeSummary(accountLabel, userLabel, roleLabel, purchase, sales, skuRows,
                inventoryValue, receivable, payable, fund, replenishment, anomaly, decisionNote,
                cutoff);
    }

    private static long pendingOrders(TradeServices trade, long operatorId, String type) {
        return trade.orders().searchVisible(operatorId, type, null, null, null, null, null,
                        null, null, 0, 100_000).stream()
                .filter(order -> !"CANCELLED".equals(order.status())
                        && !"CLOSED".equals(order.status()))
                .count();
    }

    static String money(long minor) {
        return BigDecimal.valueOf(minor, 2).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}

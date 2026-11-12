package com.billing.integration.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R12-03 财务指标隔离计算契约（纯 JDK，仅合成输入）。
 * 事实依据（只读审计）：
 *  - 正式成本来自 biz_cost_entry / biz_cost_pool / biz_cost_layer，按 SKU 配置 MOVING_AVERAGE 或 FIFO；
 *    CostMath 使用 minor/scaled 整数运算；销售成本不得由销售金额推算。
 *  - 应收来自往来单据（原始/未结金额），核销直接减少未结；无正式账龄服务实现。
 * 状态：FACT_VERIFIED / FORMULA_TESTED / POLICY_PENDING / FORMAL_APPROVED。
 * 本类所有输出为 FORMULA_TESTED，不代表正式会计政策已批准。
 */
public final class FinanceMetrics {
    public enum Status { FACT_VERIFIED, FORMULA_TESTED, POLICY_PENDING, FORMAL_APPROVED }

    public enum CostType { SALE, RETURN, REVERSAL }

    public record CostEntry(String documentId, String sku, int quantity, BigDecimal unitCost,
                            CostType type, LocalDate postingDate) {
        public CostEntry {
            if (quantity <= 0) throw new IllegalArgumentException("成本数量必须大于零。");
            if (unitCost == null || unitCost.signum() < 0) throw new IllegalArgumentException("单位成本不能为负。");
        }
        BigDecimal amount() {
            return unitCost.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
        }
    }

    public record CostResult(BigDecimal salesCost, int soldQuantity, int returnedQuantity,
                             Status status, String note) {}

    public record ProfitResult(BigDecimal salesAmount, BigDecimal salesCost, BigDecimal grossProfit,
                               Status status, String note) {}

    public record TurnoverResult(BigDecimal cogs, BigDecimal averageInventory, BigDecimal turnover,
                                 BigDecimal daysInPeriod, boolean defined, Status status, String note) {}

    public record Receivable(long id, String party, LocalDate invoiceDate, BigDecimal original,
                             BigDecimal remaining) {
        public Receivable {
            if (original == null || original.signum() < 0 || remaining == null || remaining.signum() < 0) {
                throw new IllegalArgumentException("应收金额不能为负。");
            }
            if (remaining.compareTo(original) > 0) throw new IllegalArgumentException("未结金额不能大于原始金额。");
        }
    }

    public record AgingBucket(String label, BigDecimal amount, int count) {}

    public record AgingResult(LocalDate cutoff, BigDecimal totalRemaining, int openItems,
                              List<AgingBucket> buckets, Status status, String note) {
        public AgingResult { buckets = List.copyOf(buckets); }
    }

    private FinanceMetrics() {}

    /** 销售成本 = Σ 出库成本台账 − Σ 退货成本恢复 ± 冲正；绝不使用销售金额。 */
    public static CostResult salesCost(List<CostEntry> entries, LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) throw new IllegalArgumentException("统计期间无效。");
        BigDecimal total = BigDecimal.ZERO;
        int sold = 0, returned = 0;
        for (var entry : entries) {
            if (entry.postingDate() == null) throw new IllegalArgumentException("成本分录缺少过账日期。");
            if (entry.postingDate().isBefore(from) || entry.postingDate().isAfter(to)) continue;
            switch (entry.type()) {
                case SALE -> { total = total.add(entry.amount()); sold += entry.quantity(); }
                case RETURN -> { total = total.subtract(entry.amount()); returned += entry.quantity(); }
                case REVERSAL -> { total = total.subtract(entry.amount()); returned += entry.quantity(); }
            }
        }
        return new CostResult(total.setScale(2, RoundingMode.HALF_UP), sold, returned, Status.FORMULA_TESTED,
                "成本来自成本台账；退货与冲正按负向恢复处理。期间以过账日期为准，跨期政策待确认。");
    }

    /** 毛利 = 销售额 − 销售成本；销售额是订单金额，不是收款金额。 */
    public static ProfitResult grossProfit(BigDecimal salesAmount, BigDecimal salesCost) {
        if (salesAmount == null || salesAmount.signum() < 0) throw new IllegalArgumentException("销售额不能为负。");
        if (salesCost == null) throw new IllegalArgumentException("缺少销售成本。");
        BigDecimal profit = salesAmount.subtract(salesCost).setScale(2, RoundingMode.HALF_UP);
        return new ProfitResult(salesAmount.setScale(2, RoundingMode.HALF_UP),
                salesCost.setScale(2, RoundingMode.HALF_UP), profit, Status.FORMULA_TESTED,
                "毛利只由销售额与成本台账计算；收款额不参与。退货冲减与期间归属待政策确认。");
    }

    /** 库存周转 = 销售成本 / 平均库存；期间与平均库存口径必须显式传入。 */
    public static TurnoverResult inventoryTurnover(BigDecimal cogs, BigDecimal openingInventory,
                                                   BigDecimal closingInventory, int daysInPeriod) {
        if (cogs == null || cogs.signum() < 0) throw new IllegalArgumentException("销售成本不能为负。");
        if (openingInventory == null || closingInventory == null
                || openingInventory.signum() < 0 || closingInventory.signum() < 0) {
            throw new IllegalArgumentException("库存金额不能为负。");
        }
        if (daysInPeriod <= 0) throw new IllegalArgumentException("统计期间天数必须大于零。");
        BigDecimal average = openingInventory.add(closingInventory)
                .divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        boolean defined = average.signum() > 0;
        BigDecimal turnover = defined ? cogs.divide(average, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        BigDecimal days = defined && turnover.signum() > 0
                ? BigDecimal.valueOf(daysInPeriod).divide(turnover, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        return new TurnoverResult(cogs.setScale(2, RoundingMode.HALF_UP), average, turnover, days, defined,
                Status.FORMULA_TESTED,
                "平均库存 =（期初+期末）/2；期间与平均法为显式参数。正式平均库存口径待政策确认。");
    }

    /** 应收账龄：截止日不早于开票日；未结大于零才参与；分桶边界左开右闭。 */
    public static AgingResult arAging(List<Receivable> items, LocalDate cutoff) {
        if (cutoff == null) throw new IllegalArgumentException("账龄截止日不能为空。");
        var buckets = new LinkedHashMap<String, BigDecimal[]>() {{
            put("0-30 天", new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            put("31-60 天", new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            put("61-90 天", new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            put("90 天以上", new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        }};
        BigDecimal total = BigDecimal.ZERO;
        int open = 0;
        for (var item : items) {
            if (item.remaining().signum() <= 0) continue;
            if (item.invoiceDate() == null || item.invoiceDate().isAfter(cutoff)) {
                throw new IllegalArgumentException("开票日期无效或晚于截止日。");
            }
            long days = ChronoUnit.DAYS.between(item.invoiceDate(), cutoff);
            String label = days <= 30 ? "0-30 天" : days <= 60 ? "31-60 天" : days <= 90 ? "61-90 天" : "90 天以上";
            var bucket = buckets.get(label);
            bucket[0] = bucket[0].add(item.remaining());
            bucket[1] = bucket[1].add(BigDecimal.ONE);
            total = total.add(item.remaining());
            open++;
        }
        var result = new ArrayList<AgingBucket>();
        for (Map.Entry<String, BigDecimal[]> entry : buckets.entrySet()) {
            result.add(new AgingBucket(entry.getKey(), entry.getValue()[0].setScale(2, RoundingMode.HALF_UP),
                    entry.getValue()[1].intValue()));
        }
        return new AgingResult(cutoff, total.setScale(2, RoundingMode.HALF_UP), open, result,
                Status.FORMULA_TESTED,
                "账龄 = 截止日 − 开票日；未结金额已反映核销与冲正。起算日与节假日口径待政策确认。");
    }
}

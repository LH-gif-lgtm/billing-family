package com.billing.integration.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 已选择的 D-08～D-11 财务政策的隔离实现契约。
 *
 * <p>决策：D-08=A、D-09=A、D-10=A、D-11=B（开票账龄与到期逾期双口径）。
 *
 * <p><b>范围边界</b>：本类只用于隔离实现与回归，不接入正式报表、正式 Service/
 * Repository 或真实账本。所有结果状态为 {@link Status#APPROVED_ISOLATED}，
 * 不是 {@code FORMAL_APPROVED}；正式会计适用性仍需另行验证。不得据此重算历史
 * 成本、解锁已结期间或自动生成坏账/核销凭证。
 */
public final class ApprovedFinancePolicy {

    public enum Status {
        /** 政策已由用户选择，但仅完成隔离实现；正式会计适用性未验证。 */
        APPROVED_ISOLATED,
        /** 保留给正式会计验证后的状态；当前实现不会返回该值。 */
        FORMAL_ACCOUNTING_PENDING
    }

    public static final String DECISION =
            "D-08=A; D-09=A; D-10=A; D-11=B (invoice aging + due-date overdue dual basis)";

    public static final String NOTE =
            "Approved for isolated implementation only; formal accounting applicability is pending. "
                    + "No production report wiring, no historical cost recalculation, no period unlock, "
                    + "no automatic bad-debt write-off.";

    private ApprovedFinancePolicy() {
    }

    public record PolicyMeta(String decision, Status status, String note) {
        public PolicyMeta {
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(note, "note");
        }
    }

    public static PolicyMeta metadata() {
        return new PolicyMeta(DECISION, Status.APPROVED_ISOLATED, NOTE);
    }

    // ------------------------------------------------------------------
    // D-08=A: cost by posting period; returns/reversals reverse negatively
    // in their own posting period; no retrospective recalculation.
    // ------------------------------------------------------------------

    public record CostResult(BigDecimal salesCost, int soldQuantity, int returnedQuantity,
                             Status status, String note) {
        public CostResult {
            Objects.requireNonNull(salesCost, "salesCost");
            Objects.requireNonNull(status, "status");
        }
    }

    public static CostResult salesCostByPostingPeriod(List<FinanceMetrics.CostEntry> entries,
                                                      LocalDate from, LocalDate to) {
        FinanceMetrics.CostResult base = FinanceMetrics.salesCost(entries, from, to);
        return new CostResult(base.salesCost(), base.soldQuantity(), base.returnedQuantity(),
                Status.APPROVED_ISOLATED,
                "D-08=A: cost follows postingDate; returns/reversals reverse in their posting period; "
                        + "closed periods are not recalculated. " + NOTE);
    }

    /** 现有成本契约只允许 MOVING_AVERAGE / FIFO；不重写成本算法。 */
    public enum CostBasis { MOVING_AVERAGE, FIFO }

    /** 退货类型必须区分，不能把待检/报损退货混同为正常可售退货。 */
    public enum ReturnKind { NORMAL_RESALABLE, INSPECTION, SCRAP }

    /**
     * 可追踪的成本移动。销售必须有出库记录与成本凭证；退货/冲正必须关联原销售
     * 单与原出库记录，并使用原出库成本（不是当前成本）。
     */
    public record CostMovement(String documentId, String lineId, String sku, int quantity,
                               BigDecimal unitCost, BigDecimal originalUnitCost,
                               BigDecimal currentUnitCost, FinanceMetrics.CostType type,
                               ReturnKind returnKind, CostBasis basis, LocalDate postingDate,
                               String outboundRecordId, String costVoucherId,
                               String sourceSaleDocumentId, String sourceOutboundRecordId,
                               boolean periodClosed, boolean majorCorrection) {
        public CostMovement {
            requireText(documentId, "documentId");
            requireText(lineId, "lineId");
            requireText(sku, "sku");
            if (quantity <= 0) throw new IllegalArgumentException("成本数量必须大于零。");
            requireNonNegative(unitCost, "unitCost");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(basis, "basis");
            Objects.requireNonNull(postingDate, "postingDate");
            if (type == FinanceMetrics.CostType.SALE) {
                if (returnKind != null) throw new IllegalArgumentException("销售成本不能带退货类型。");
                requireText(outboundRecordId, "outboundRecordId");
                requireText(costVoucherId, "costVoucherId");
                if (originalUnitCost != null || currentUnitCost != null) {
                    throw new IllegalArgumentException("销售成本不应带原/当前成本对照。");
                }
            } else {
                if (returnKind == null && type == FinanceMetrics.CostType.RETURN) {
                    throw new IllegalArgumentException("退货必须标明正常可售/待检/报损。");
                }
                requireText(sourceSaleDocumentId, "sourceSaleDocumentId");
                requireText(sourceOutboundRecordId, "sourceOutboundRecordId");
                requireText(outboundRecordId, "outboundRecordId");
                if (originalUnitCost == null) {
                    throw new IllegalArgumentException("退货/冲正必须提供原出库成本。");
                }
                if (unitCost.compareTo(originalUnitCost) != 0) {
                    throw new IllegalArgumentException("退货/冲正必须恢复原出库成本，不能使用当前成本。");
                }
            }
        }
    }

    public record DetailedCostResult(BigDecimal salesCost, int soldQuantity, int returnedQuantity,
                                     Map<String, BigDecimal> returnCostByKind,
                                     Status status, String note) {
        public DetailedCostResult {
            Objects.requireNonNull(salesCost, "salesCost");
            returnCostByKind = Map.copyOf(returnCostByKind);
            Objects.requireNonNull(status, "status");
        }
    }

    /** 普通退货不得改写已结期间；重大差错更正走独立流程，本方法拒绝。 */
    public static final class ClosedPeriodException extends RuntimeException {
        public ClosedPeriodException(String message) { super(message); }
    }

    public static final class DuplicateCostMovementException extends RuntimeException {
        public DuplicateCostMovementException(String message) { super(message); }
    }

    /**
     * D-08=A 的详细实现：先完整校验（重复、关联、已结期间、重大更正），再计算；
     * 任一校验失败即抛异常，不返回部分结果。
     */
    public static DetailedCostResult salesCostDetailed(List<CostMovement> movements,
                                                       LocalDate from, LocalDate to) {
        Objects.requireNonNull(movements, "movements");
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("统计期间无效。");
        }
        Map<String, CostMovement> seen = new LinkedHashMap<>();
        for (CostMovement movement : movements) {
            String key = movement.documentId() + ":" + movement.lineId();
            if (seen.putIfAbsent(key, movement) != null) {
                throw new DuplicateCostMovementException("重复成本行：" + key);
            }
            if (movement.majorCorrection()) {
                throw new UnsupportedOperationException("重大差错更正必须走独立审批流程，不能由普通成本方法处理。");
            }
            if (movement.periodClosed() && movement.type() != FinanceMetrics.CostType.SALE) {
                throw new ClosedPeriodException("已结期间不能由普通退货/冲正改写：" + key);
            }
        }
        BigDecimal total = BigDecimal.ZERO;
        int sold = 0;
        int returned = 0;
        Map<String, BigDecimal> returnByKind = new LinkedHashMap<>();
        for (CostMovement movement : movements) {
            if (movement.postingDate().isBefore(from) || movement.postingDate().isAfter(to)) continue;
            BigDecimal amount = movement.unitCost().multiply(BigDecimal.valueOf(movement.quantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            switch (movement.type()) {
                case SALE -> {
                    total = total.add(amount);
                    sold += movement.quantity();
                }
                case RETURN -> {
                    total = total.subtract(amount);
                    returned += movement.quantity();
                    String label = switch (movement.returnKind()) {
                        case NORMAL_RESALABLE -> "正常可售";
                        case INSPECTION -> "待检";
                        case SCRAP -> "报损";
                    };
                    returnByKind.merge(label, amount, BigDecimal::add);
                }
                case REVERSAL -> {
                    total = total.subtract(amount);
                    returned += movement.quantity();
                }
            }
        }
        return new DetailedCostResult(total.setScale(2, RoundingMode.HALF_UP), sold, returned,
                returnByKind, Status.APPROVED_ISOLATED,
                "D-08=A detailed: traceable outbound/cost-voucher links, original outbound cost for "
                        + "returns, return-kind split, closed-period and major-correction guards. " + NOTE);
    }

    // ------------------------------------------------------------------
    // D-09=A: gross profit = net sales - cost ledger cost; net sales =
    // gross sales - discounts - returns; tax excluded; freight separate.
    // ------------------------------------------------------------------

    public record SalesComponents(BigDecimal grossSales, BigDecimal discounts, BigDecimal returns,
                                  BigDecimal tax, BigDecimal freight) {
        public SalesComponents {
            requireNonNegative(grossSales, "grossSales");
            requireNonNegative(discounts, "discounts");
            requireNonNegative(returns, "returns");
            requireNonNegative(tax, "tax");
            requireNonNegative(freight, "freight");
            if (discounts.add(returns).compareTo(grossSales) > 0) {
                throw new IllegalArgumentException("折扣与退货合计不能大于销售总额。");
            }
        }
    }

    public record ProfitResult(BigDecimal grossSales, BigDecimal discounts, BigDecimal returns,
                               BigDecimal netSales, BigDecimal salesCost, BigDecimal grossProfit,
                               BigDecimal freightExpense, BigDecimal taxExcluded,
                               BigDecimal purchaseFreightInCost, BigDecimal operatingContribution,
                               Status status, String note) {
        public ProfitResult {
            Objects.requireNonNull(netSales, "netSales");
            Objects.requireNonNull(grossProfit, "grossProfit");
            Objects.requireNonNull(operatingContribution, "operatingContribution");
            Objects.requireNonNull(status, "status");
        }
    }

    /** 无 COST 权限时不得读取或推断成本/毛利。 */
    public static final class CostAccessDeniedException extends RuntimeException {
        public CostAccessDeniedException(String message) { super(message); }
    }

    public static ProfitResult grossProfit(List<SalesComponents> components, BigDecimal salesCost) {
        return grossProfit(components, salesCost, BigDecimal.ZERO, true);
    }

    /**
     * D-09=A。purchaseFreightInCost 仅用于披露，假定已包含在成本台账的销售成本中，
     * 不得再次从毛利扣减；销售配送费 freight 单列为销售费用。
     */
    public static ProfitResult grossProfit(List<SalesComponents> components, BigDecimal salesCost,
                                           BigDecimal purchaseFreightInCost,
                                           boolean hasCostPermission) {
        if (!hasCostPermission) {
            throw new CostAccessDeniedException("无 COST 权限，禁止读取或推断成本与毛利。");
        }
        Objects.requireNonNull(components, "components");
        if (components.isEmpty()) throw new IllegalArgumentException("销售构成不能为空。");
        requireNonNegative(salesCost, "salesCost");
        requireNonNegative(purchaseFreightInCost, "purchaseFreightInCost");
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal discounts = BigDecimal.ZERO;
        BigDecimal returns = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        BigDecimal freight = BigDecimal.ZERO;
        for (SalesComponents item : components) {
            gross = gross.add(item.grossSales());
            discounts = discounts.add(item.discounts());
            returns = returns.add(item.returns());
            tax = tax.add(item.tax());
            freight = freight.add(item.freight());
        }
        BigDecimal netSales = gross.subtract(discounts).subtract(returns)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal profit = netSales.subtract(salesCost).setScale(2, RoundingMode.HALF_UP);
        BigDecimal operating = profit.subtract(freight).setScale(2, RoundingMode.HALF_UP);
        return new ProfitResult(gross.setScale(2, RoundingMode.HALF_UP),
                discounts.setScale(2, RoundingMode.HALF_UP),
                returns.setScale(2, RoundingMode.HALF_UP), netSales,
                salesCost.setScale(2, RoundingMode.HALF_UP), profit,
                freight.setScale(2, RoundingMode.HALF_UP), tax.setScale(2, RoundingMode.HALF_UP),
                purchaseFreightInCost.setScale(2, RoundingMode.HALF_UP), operating,
                Status.APPROVED_ISOLATED,
                "D-09=A: net sales excludes tax and deducts discounts/returns; sales delivery freight "
                        + "is a separate expense; purchase freight is disclosed but assumed already in "
                        + "salesCost and is not deducted twice; operatingContribution is not net profit. " + NOTE);
    }

    // ------------------------------------------------------------------
    // D-10=A: average inventory = (opening + closing) / 2; period is explicit.
    // ------------------------------------------------------------------

    public record TurnoverResult(BigDecimal cogs, BigDecimal averageInventory, BigDecimal turnover,
                                 BigDecimal daysInPeriod, boolean defined,
                                 Status status, String note) {
        public TurnoverResult {
            Objects.requireNonNull(status, "status");
        }
    }

    public static TurnoverResult inventoryTurnover(BigDecimal cogs, BigDecimal openingInventory,
                                                   BigDecimal closingInventory,
                                                   LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
            throw new IllegalArgumentException("统计期间无效。");
        }
        int days = Math.toIntExact(ChronoUnit.DAYS.between(periodStart, periodEnd) + 1);
        return inventoryTurnover(cogs, openingInventory, closingInventory, days);
    }

    public static TurnoverResult inventoryTurnover(BigDecimal cogs, BigDecimal openingInventory,
                                                   BigDecimal closingInventory, int daysInPeriod) {
        FinanceMetrics.TurnoverResult base = FinanceMetrics.inventoryTurnover(
                cogs, openingInventory, closingInventory, daysInPeriod);
        String note = base.defined()
                ? "D-10=A: average inventory = (opening + closing) / 2; period is explicit and must be "
                        + "shown with the result. " + NOTE
                : "D-10=A: average inventory is zero or insufficient; turnover is undefined, not zero. " + NOTE;
        return new TurnoverResult(base.cogs(), base.averageInventory(), base.turnover(),
                base.daysInPeriod(), base.defined(), Status.APPROVED_ISOLATED, note);
    }

    public enum PeriodType { MONTH, QUARTER, YEAR, CUSTOM }

    /** 本期默认只实现期初/期末平均；日加权保留为未来扩展，不改变默认口径。 */
    public enum AverageMethod { OPENING_CLOSING, DAILY_WEIGHTED }

    public record InventoryValuation(BigDecimal opening, BigDecimal closing,
                                     BigDecimal transferInTransit, CostBasis basis,
                                     boolean reliable) {
        public InventoryValuation {
            requireNonNegative(opening, "opening");
            requireNonNegative(closing, "closing");
            requireNonNegative(transferInTransit, "transferInTransit");
            Objects.requireNonNull(basis, "basis");
        }
    }

    public record TurnoverPolicyResult(BigDecimal cogs, BigDecimal averageInventory,
                                       BigDecimal turnover, BigDecimal daysInPeriod,
                                       boolean defined, String reason, PeriodType periodType,
                                       CostBasis basis, Status status, String note) {
        public TurnoverPolicyResult {
            Objects.requireNonNull(cogs, "cogs");
            Objects.requireNonNull(periodType, "periodType");
            Objects.requireNonNull(basis, "basis");
            Objects.requireNonNull(status, "status");
        }
    }

    /**
     * D-10=A 的详细实现。调拨在途库存只作为披露字段，不进入期初/期末平均，
     * 避免跨仓汇总重复计算；库存成本与销售成本必须使用同一成本口径。
     */
    public static TurnoverPolicyResult inventoryTurnoverPolicy(BigDecimal cogs,
                                                               InventoryValuation valuation,
                                                               PeriodType periodType,
                                                               LocalDate periodStart,
                                                               LocalDate periodEnd,
                                                               CostBasis cogsBasis,
                                                               AverageMethod method) {
        Objects.requireNonNull(valuation, "valuation");
        Objects.requireNonNull(periodType, "periodType");
        Objects.requireNonNull(cogsBasis, "cogsBasis");
        Objects.requireNonNull(method, "method");
        if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
            throw new IllegalArgumentException("统计期间无效。");
        }
        if (method == AverageMethod.DAILY_WEIGHTED) {
            throw new UnsupportedOperationException("日加权平均库存为未来扩展；本期默认口径仍是期初/期末平均。");
        }
        if (cogsBasis != valuation.basis()) {
            throw new IllegalArgumentException("销售成本与库存成本必须使用一致的成本口径。");
        }
        requireNonNegative(cogs, "cogs");
        int days = Math.toIntExact(ChronoUnit.DAYS.between(periodStart, periodEnd) + 1);
        BigDecimal average = valuation.opening().add(valuation.closing())
                .divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        if (!valuation.reliable()) {
            return new TurnoverPolicyResult(cogs.setScale(2, RoundingMode.HALF_UP), average,
                    null, null, false, "DATA_INSUFFICIENT", periodType, cogsBasis,
                    Status.APPROVED_ISOLATED,
                    "D-10=A: opening/closing valuation is not reliable; turnover is not computed. " + NOTE);
        }
        if (average.signum() == 0) {
            return new TurnoverPolicyResult(cogs.setScale(2, RoundingMode.HALF_UP), average,
                    null, null, false, "AVERAGE_INVENTORY_ZERO", periodType, cogsBasis,
                    Status.APPROVED_ISOLATED,
                    "D-10=A: average inventory is zero; turnover is undefined, not zero. " + NOTE);
        }
        BigDecimal turnover = cogs.divide(average, 4, RoundingMode.HALF_UP);
        BigDecimal daysResult = BigDecimal.valueOf(days).divide(turnover, 2, RoundingMode.HALF_UP);
        return new TurnoverPolicyResult(cogs.setScale(2, RoundingMode.HALF_UP), average,
                turnover, daysResult, true, "OK", periodType, cogsBasis,
                Status.APPROVED_ISOLATED,
                "D-10=A: average = (opening + closing)/2; transferInTransit="
                        + valuation.transferInTransit().setScale(2, RoundingMode.HALF_UP)
                        + " is excluded from the average; period=" + periodType
                        + " (" + days + " natural days). " + NOTE);
    }

    // ------------------------------------------------------------------
    // D-11=B: dual basis. Invoice aging starts at invoiceDate. Overdue
    // aging starts at dueDate. Missing due dates are shown separately and
    // are never inferred. No automatic bad-debt write-off.
    // ------------------------------------------------------------------

    public record Receivable(long id, String party, LocalDate invoiceDate, LocalDate dueDate,
                             BigDecimal original, BigDecimal remaining) {
        public Receivable {
            Objects.requireNonNull(invoiceDate, "invoiceDate");
            requireNonNegative(original, "original");
            requireNonNegative(remaining, "remaining");
            if (remaining.compareTo(original) > 0) {
                throw new IllegalArgumentException("未结金额不能大于原始金额。");
            }
        }
    }

    public record AgingBucket(String label, BigDecimal amount, int count) {
        public AgingBucket {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(amount, "amount");
        }
    }

    public record AgingResult(LocalDate cutoff, BigDecimal totalRemaining, int openItems,
                              List<AgingBucket> buckets, int missingDueDate,
                              Status status, String note) {
        public AgingResult {
            buckets = List.copyOf(buckets);
            Objects.requireNonNull(status, "status");
        }
    }

    public record DualAgingResult(LocalDate cutoff, AgingResult invoiceAging,
                                  AgingResult overdueAging, Status status, String note) {
        public DualAgingResult {
            Objects.requireNonNull(invoiceAging, "invoiceAging");
            Objects.requireNonNull(overdueAging, "overdueAging");
            Objects.requireNonNull(status, "status");
        }
    }

    public static DualAgingResult receivableAgingDual(List<Receivable> items, LocalDate cutoff) {
        Objects.requireNonNull(items, "items");
        if (cutoff == null) throw new IllegalArgumentException("账龄截止日不能为空。");

        Map<String, BigDecimal[]> invoice = invoiceBuckets();
        Map<String, BigDecimal[]> overdue = overdueBuckets();
        BigDecimal total = BigDecimal.ZERO;
        int open = 0;
        int missingDueDate = 0;

        for (Receivable item : items) {
            if (item.remaining().signum() <= 0) continue;
            if (item.invoiceDate().isAfter(cutoff)) {
                throw new IllegalArgumentException("开票日期晚于截止日。");
            }
            long invoiceDays = ChronoUnit.DAYS.between(item.invoiceDate(), cutoff);
            add(invoice, invoiceLabel(invoiceDays), item.remaining());
            total = total.add(item.remaining());
            open++;

            if (item.dueDate() == null) {
                missingDueDate++;
                add(overdue, "无到期日", item.remaining());
            } else if (!item.dueDate().isBefore(cutoff)) {
                add(overdue, "未到期", item.remaining());
            } else {
                long overdueDays = ChronoUnit.DAYS.between(item.dueDate(), cutoff);
                add(overdue, overdueLabel(overdueDays), item.remaining());
            }
        }

        AgingResult invoiceAging = new AgingResult(cutoff, total.setScale(2, RoundingMode.HALF_UP),
                open, toBuckets(invoice), missingDueDate, Status.APPROVED_ISOLATED,
                "D-11=B invoice basis: age = cutoff - invoiceDate; natural days; no holiday adjustment. "
                        + "No automatic bad-debt write-off. " + NOTE);
        AgingResult overdueAging = new AgingResult(cutoff, total.setScale(2, RoundingMode.HALF_UP),
                open, toBuckets(overdue), missingDueDate, Status.APPROVED_ISOLATED,
                "D-11=B overdue basis: overdue = cutoff - dueDate; dueDate today or later is not overdue; "
                        + "missing dueDate is reported separately and never inferred. " + NOTE);
        return new DualAgingResult(cutoff, invoiceAging, overdueAging, Status.APPROVED_ISOLATED,
                "D-11=B dual basis: invoice aging and due-date overdue are reported together; "
                        + "the cutoff date must be displayed. " + NOTE);
    }

    public enum MovementType { PARTIAL_PAYMENT, ALLOCATION, CREDIT_NOTE, REFUND }

    public record Movement(String movementId, MovementType type, BigDecimal amount) {
        public Movement {
            requireText(movementId, "movementId");
            Objects.requireNonNull(type, "type");
            requireNonNegative(amount, "amount");
        }
    }

    /**
     * 应收余额活动：部分收款/多次核销/贷项冲抵减少未结，退款增加未结
     * （退客户信用）。同一 activity 内 movementId 重复视为重复回调。
     * 负余额（客户信用）不属于账龄契约，必须由应收信用台账另行处理。
     */
    public record ReceivableActivity(long id, String party, LocalDate invoiceDate,
                                     LocalDate dueDate, BigDecimal original,
                                     List<Movement> movements) {
        public ReceivableActivity {
            Objects.requireNonNull(invoiceDate, "invoiceDate");
            requireNonNegative(original, "original");
            if (original.signum() == 0) throw new IllegalArgumentException("原始应收必须大于零。");
            movements = List.copyOf(movements);
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (Movement movement : movements) {
                if (!ids.add(movement.movementId())) {
                    throw new IllegalArgumentException("重复应收回调：" + movement.movementId());
                }
            }
        }

        public BigDecimal remaining() {
            BigDecimal payments = BigDecimal.ZERO;
            BigDecimal credits = BigDecimal.ZERO;
            BigDecimal refunds = BigDecimal.ZERO;
            for (Movement movement : movements) {
                switch (movement.type()) {
                    case PARTIAL_PAYMENT, ALLOCATION -> payments = payments.add(movement.amount());
                    case CREDIT_NOTE -> credits = credits.add(movement.amount());
                    case REFUND -> refunds = refunds.add(movement.amount());
                }
            }
            BigDecimal result = original.subtract(payments).subtract(credits).add(refunds)
                    .setScale(2, RoundingMode.HALF_UP);
            if (result.signum() < 0) {
                throw new IllegalArgumentException("未结余额为负（客户信用），不在账龄契约范围：" + id);
            }
            if (result.compareTo(original) > 0) {
                throw new IllegalArgumentException("退款导致未结超过原始应收，不在账龄契约范围：" + id);
            }
            return result;
        }
    }

    public static DualAgingResult receivableAgingDualFromActivity(List<ReceivableActivity> activities,
                                                                  LocalDate cutoff) {
        Objects.requireNonNull(activities, "activities");
        java.util.Set<Long> ids = new java.util.HashSet<>();
        List<Receivable> receivables = new ArrayList<>();
        for (ReceivableActivity activity : activities) {
            if (!ids.add(activity.id())) {
                throw new IllegalArgumentException("重复应收活动回调：" + activity.id());
            }
            receivables.add(new Receivable(activity.id(), activity.party(), activity.invoiceDate(),
                    activity.dueDate(), activity.original(), activity.remaining()));
        }
        return receivableAgingDual(receivables, cutoff);
    }

    /** 隔离报表预览：两套口径分节显示，截止日必须出现；不做自动坏账。 */
    public static String renderDualAgingPreview(DualAgingResult result) {
        Objects.requireNonNull(result, "result");
        StringBuilder text = new StringBuilder();
        text.append("应收账龄（开票口径） 截至 ").append(result.cutoff()).append('\n');
        appendBuckets(text, result.invoiceAging());
        text.append("应收逾期（到期口径） 截至 ").append(result.cutoff()).append('\n');
        appendBuckets(text, result.overdueAging());
        text.append("说明：两套口径均按截至日未结余额；无到期日单列；不自动核销或坏账。\n");
        return text.toString();
    }

    private static void appendBuckets(StringBuilder text, AgingResult aging) {
        for (AgingBucket bucket : aging.buckets()) {
            text.append("  ").append(bucket.label()).append(": ")
                    .append(bucket.amount().toPlainString())
                    .append(" (").append(bucket.count()).append(" 笔)").append('\n');
        }
    }

    /** 双口径报表 CSV（UTF-8 BOM）；两节分列口径/桶/金额/笔数，不自动坏账。 */
    public static String renderDualAgingCsv(DualAgingResult result) {
        Objects.requireNonNull(result, "result");
        StringBuilder csv = new StringBuilder("\uFEFF口径,桶,金额,笔数\n");
        appendCsv(csv, "开票账龄", result.invoiceAging());
        appendCsv(csv, "到期逾期", result.overdueAging());
        return csv.toString();
    }

    private static void appendCsv(StringBuilder csv, String basis, AgingResult aging) {
        for (AgingBucket bucket : aging.buckets()) {
            csv.append(csvCell(basis)).append(',')
                    .append(csvCell(bucket.label())).append(',')
                    .append(bucket.amount().toPlainString()).append(',')
                    .append(bucket.count()).append('\n');
        }
    }

    private static String csvCell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    private static Map<String, BigDecimal[]> invoiceBuckets() {
        Map<String, BigDecimal[]> map = new LinkedHashMap<>();
        for (String label : List.of("0-30 天", "31-60 天", "61-90 天", "90 天以上")) {
            map.put(label, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        }
        return map;
    }

    private static Map<String, BigDecimal[]> overdueBuckets() {
        Map<String, BigDecimal[]> map = new LinkedHashMap<>();
        for (String label : List.of("未到期", "逾期 1-30 天", "逾期 31-60 天",
                "逾期 61-90 天", "逾期 90 天以上", "无到期日")) {
            map.put(label, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        }
        return map;
    }

    private static String invoiceLabel(long days) {
        if (days <= 30) return "0-30 天";
        if (days <= 60) return "31-60 天";
        if (days <= 90) return "61-90 天";
        return "90 天以上";
    }

    private static String overdueLabel(long days) {
        if (days <= 30) return "逾期 1-30 天";
        if (days <= 60) return "逾期 31-60 天";
        if (days <= 90) return "逾期 61-90 天";
        return "逾期 90 天以上";
    }

    private static void add(Map<String, BigDecimal[]> buckets, String label, BigDecimal amount) {
        BigDecimal[] cell = buckets.get(label);
        if (cell == null) throw new IllegalStateException("未定义的账龄桶：" + label);
        cell[0] = cell[0].add(amount);
        cell[1] = cell[1].add(BigDecimal.ONE);
    }

    private static List<AgingBucket> toBuckets(Map<String, BigDecimal[]> map) {
        List<AgingBucket> result = new ArrayList<>();
        for (Map.Entry<String, BigDecimal[]> entry : map.entrySet()) {
            result.add(new AgingBucket(entry.getKey(),
                    entry.getValue()[0].setScale(2, RoundingMode.HALF_UP),
                    entry.getValue()[1].intValue()));
        }
        return result;
    }

    private static void requireNonNegative(BigDecimal value, String name) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException(name + " 不能为空或负数。");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " 不能为空。");
        }
    }
}

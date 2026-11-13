package com.billing.integration.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 期初建账的隔离计划与校验契约（纯 JDK，不写数据库）。
 *
 * <p>用途：在取消真实 MDB 迁移的讨论中，证明空白商贸账套可以安全地表达
 * 现金、应收、应付与期初库存，并完成资产=负债+权益的平衡校验。
 *
 * <p><b>边界</b>：本类只生成 DRAFT 计划与预览，不写入库存、总账、往来或
 * 正式 Service/Repository；正式启用仍需受权入口、审计与真实会计验证。
 */
public final class OpeningBalancePlan {

    public enum Status { DRAFT_VALID, DRAFT_UNBALANCED }

    public record CashLine(String account, BigDecimal amount, String source) {
        public CashLine {
            requireText(account, "account");
            requireNonNegative(amount, "amount");
            requireText(source, "source");
        }
    }

    public record ReceivableLine(String party, BigDecimal amount, LocalDate invoiceDate,
                                 LocalDate dueDate, String source) {
        public ReceivableLine {
            requireText(party, "party");
            requireNonNegative(amount, "amount");
            Objects.requireNonNull(invoiceDate, "invoiceDate");
            requireText(source, "source");
        }
    }

    public record PayableLine(String party, BigDecimal amount, String source) {
        public PayableLine {
            requireText(party, "party");
            requireNonNegative(amount, "amount");
            requireText(source, "source");
        }
    }

    public record InventoryLine(String sku, String warehouse, BigDecimal quantity,
                                BigDecimal unitCost, String source) {
        public InventoryLine {
            requireText(sku, "sku");
            requireText(warehouse, "warehouse");
            requireNonNegative(quantity, "quantity");
            requireNonNegative(unitCost, "unitCost");
            if (quantity.signum() == 0) throw new IllegalArgumentException("期初库存数量必须大于零。");
            requireText(source, "source");
        }

        public BigDecimal value() {
            return quantity.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
        }
    }

    public record Plan(LocalDate openingDate, BigDecimal cashTotal, BigDecimal receivableTotal,
                       BigDecimal payableTotal, BigDecimal inventoryTotal, BigDecimal assets,
                       BigDecimal liabilities, BigDecimal computedEquity, BigDecimal declaredEquity,
                       BigDecimal difference, boolean balanced, Status status, String note,
                       List<CashLine> cash, List<ReceivableLine> receivables,
                       List<PayableLine> payables, List<InventoryLine> inventory) {
        public Plan {
            cash = List.copyOf(cash);
            receivables = List.copyOf(receivables);
            payables = List.copyOf(payables);
            inventory = List.copyOf(inventory);
            Objects.requireNonNull(status, "status");
        }
    }

    private OpeningBalancePlan() {
    }

    /**
     * 校验并生成计划。重复键、负数、空来源、开票日晚于期初日都会拒绝；
     * 权益差额不抛异常，而是返回 DRAFT_UNBALANCED，便于用户修正。
     */
    public static Plan validate(LocalDate openingDate,
                                List<CashLine> cash,
                                List<ReceivableLine> receivables,
                                List<PayableLine> payables,
                                List<InventoryLine> inventory,
                                BigDecimal declaredEquity) {
        Objects.requireNonNull(openingDate, "openingDate");
        requireNonNegative(declaredEquity, "declaredEquity");
        Objects.requireNonNull(cash, "cash");
        Objects.requireNonNull(receivables, "receivables");
        Objects.requireNonNull(payables, "payables");
        Objects.requireNonNull(inventory, "inventory");

        requireUnique(cash, CashLine::account, "现金账户");
        requireUnique(receivables,
                line -> line.party() + "|" + line.invoiceDate() + "|" + line.amount() + "|" + line.source(),
                "应收 party+invoiceDate+amount+source");
        requireUnique(payables,
                line -> line.party() + "|" + line.amount() + "|" + line.source(),
                "应付 party+amount+source");
        requireUnique(inventory, line -> line.sku() + "|" + line.warehouse(), "库存 sku+warehouse");

        BigDecimal cashTotal = sum(cash, CashLine::amount);
        BigDecimal receivableTotal = sum(receivables, ReceivableLine::amount);
        BigDecimal payableTotal = sum(payables, PayableLine::amount);
        BigDecimal inventoryTotal = BigDecimal.ZERO;
        for (InventoryLine line : inventory) {
            inventoryTotal = inventoryTotal.add(line.value());
        }
        for (ReceivableLine line : receivables) {
            if (line.invoiceDate().isAfter(openingDate)) {
                throw new IllegalArgumentException("期初应收开票日不能晚于期初日：" + line.party());
            }
        }

        BigDecimal assets = cashTotal.add(receivableTotal).add(inventoryTotal)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal liabilities = payableTotal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal computedEquity = assets.subtract(liabilities).setScale(2, RoundingMode.HALF_UP);
        BigDecimal difference = computedEquity.subtract(declaredEquity).setScale(2, RoundingMode.HALF_UP);
        boolean balanced = difference.signum() == 0;
        Status status = balanced ? Status.DRAFT_VALID : Status.DRAFT_UNBALANCED;
        String note = balanced
                ? "期初计划平衡；仅隔离预览，未写数据库，正式启用仍需受权入口与审计。"
                : "期初计划不平衡：资产−负债−申报权益=" + difference.toPlainString()
                        + "；请修正后再受权写入。";
        return new Plan(openingDate, cashTotal, receivableTotal, payableTotal, inventoryTotal,
                assets, liabilities, computedEquity, declaredEquity.setScale(2, RoundingMode.HALF_UP),
                difference, balanced, status, note, cash, receivables, payables, inventory);
    }

    /** 期初预览：只显示计划与平衡差额，不执行写入。 */
    public static String renderPreview(Plan plan) {
        Objects.requireNonNull(plan, "plan");
        StringBuilder text = new StringBuilder();
        text.append("期初建账计划（草稿，不写数据库） 期初日=").append(plan.openingDate()).append('\n');
        text.append("现金=").append(plan.cashTotal().toPlainString()).append('\n');
        text.append("应收=").append(plan.receivableTotal().toPlainString()).append('\n');
        text.append("库存=").append(plan.inventoryTotal().toPlainString()).append('\n');
        text.append("资产合计=").append(plan.assets().toPlainString()).append('\n');
        text.append("负债合计=").append(plan.liabilities().toPlainString()).append('\n');
        text.append("计算权益=").append(plan.computedEquity().toPlainString()).append('\n');
        text.append("申报权益=").append(plan.declaredEquity().toPlainString()).append('\n');
        text.append("差额=").append(plan.difference().toPlainString()).append('\n');
        text.append("状态=").append(plan.status()).append('\n');
        text.append("说明=").append(plan.note()).append('\n');
        for (InventoryLine line : plan.inventory()) {
            text.append("库存行：").append(line.sku()).append('@').append(line.warehouse())
                    .append(" 数量=").append(line.quantity().toPlainString())
                    .append(" 单位成本=").append(line.unitCost().toPlainString())
                    .append(" 金额=").append(line.value().toPlainString()).append('\n');
        }
        return text.toString();
    }

    private static <T> void requireUnique(List<T> items, java.util.function.Function<T, String> key,
                                          String label) {
        Set<String> seen = new HashSet<>();
        for (T item : items) {
            String value = key.apply(item);
            if (!seen.add(value)) throw new IllegalArgumentException("重复" + label + "：" + value);
        }
    }

    private static <T> BigDecimal sum(List<T> items, java.util.function.Function<T, BigDecimal> value) {
        BigDecimal total = BigDecimal.ZERO;
        for (T item : items) total = total.add(value.apply(item));
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private static void requireNonNegative(BigDecimal value, String name) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException(name + " 不能为空或负数。");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " 不能为空。");
    }
}

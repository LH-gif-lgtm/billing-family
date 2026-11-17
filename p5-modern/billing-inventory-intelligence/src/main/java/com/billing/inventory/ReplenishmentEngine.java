package com.billingmodern.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * V4.7 智能补货引擎：只生成建议，不提交采购单。
 *
 * <p>硬性规则（全部有独立测试）：
 * <ul>
 *   <li>可用 = 在库 − 锁定（锁定库存绝不当可用）；库存位置 = 可用 + 在途（在途只算一次）；</li>
 *   <li>停用商品不自动补货；建议数量永不为负；</li>
 *   <li>遵守 MOQ 与包装倍数；</li>
 *   <li>数据不足（质量不可靠/安全库存不可计算）→ 拒绝输出数量，只给状态与原因；</li>
 *   <li>预算上限（{@code budget.capital} &gt; 0 时）按包装倍数向下截断并说明；</li>
 *   <li>建议只含 时间/供应商/原因/风险等级/计算依据/参数版本/数据截止时间。</li>
 * </ul>
 */
public final class ReplenishmentEngine {
    private ReplenishmentEngine() {}

    public static final String VERSION = "V47-1";

    public static final String STATUS_SUGGESTED = "SUGGESTED";
    public static final String STATUS_NO_NEED = "NO_NEED";
    public static final String STATUS_INSUFFICIENT_DATA = "INSUFFICIENT_DATA";
    public static final String STATUS_DISABLED_GOODS = "DISABLED_GOODS";
    public static final String STATUS_FAILED = "FAILED";

    public record Result(String sku, String warehouse, String status, int onHand, int reserved,
                         int available, int incoming, int position, int rop, int target, int quantity,
                         LocalDate suggestOrderDate, LocalDate eta, String supplier,
                         BigDecimal unitCost, BigDecimal capital, String reason, String riskLevel,
                         List<String> basis, String parameterVersion, LocalDate dataCutoff,
                         String note) {
        public Result {
            basis = List.copyOf(basis);
        }
    }

    public static Result compute(InventoryIntelligence.Input input,
                                 DecisionFacts.Facts facts, String classification,
                                 ParameterGovernance.Pack pack, LocalDate today) {
        var basis = new ArrayList<String>();
        try {
            var quality = DecisionFacts.assess(input, facts);
            basis.addAll(quality.problems());
            int reserved = facts.reserved();
            int available = Math.max(0, input.onHand() - reserved);
            int position = available + input.incoming();
            basis.add("可用 = 在库 " + input.onHand() + " − 锁定 " + reserved + " = " + available + " 件。");
            basis.add("库存位置 = 可用 " + available + " + 在途 " + input.incoming() + " = " + position + " 件（在途仅计一次）。");

            if (!facts.goodsActive()) {
                basis.add("商品已停用：不自动补货。");
                return new Result(input.sku(), input.warehouse(), STATUS_DISABLED_GOODS, input.onHand(),
                        reserved, available, input.incoming(), position, 0, 0, 0, null, null,
                        input.supplier(), input.unitCost(), null, "商品停用，不自动补货。", "无",
                        basis, pack.version(), today, null);
            }
            if (!quality.reliable()) {
                basis.add("数据质量不足：拒绝生成可信补货数量。");
                return new Result(input.sku(), input.warehouse(), STATUS_INSUFFICIENT_DATA, input.onHand(),
                        reserved, available, input.incoming(), position, 0, 0, 0, null, null,
                        input.supplier(), input.unitCost(), null, "数据不足，不生成自动建议。", "无",
                        basis, pack.version(), today, null);
            }

            var safety = SafetyEngine.compute(input, facts, classification, pack, today);
            if (!SafetyEngine.STATUS_COMPUTED.equals(safety.status())) {
                basis.add("安全库存不可计算（" + safety.status() + "）：拒绝生成可信数量。");
                return new Result(input.sku(), input.warehouse(), STATUS_INSUFFICIENT_DATA, input.onHand(),
                        reserved, available, input.incoming(), position, 0, 0, 0, null, null,
                        input.supplier(), input.unitCost(), null, safety.note(), "无",
                        basis, pack.version(), today, null);
            }
            int moq = (int) Math.round(pack.get("moq.default"));
            int packSize = (int) Math.round(pack.get("pack.default"));
            int reviewDays = (int) Math.round(pack.get("review.days"));
            int rop = InventoryIntelligence.reorderPoint(safety.mean(), safety.leadDays(),
                    safety.suggested());
            int target = (int) Math.ceil(safety.mean() * (safety.leadDays() + reviewDays))
                    + safety.suggested();
            basis.add("安全库存 " + safety.suggested() + " 件（" + safety.model() + "，版本 " + safety.parameterVersion() + "）。");
            basis.add("补货点 ROP = ceil(日均 " + String.format(java.util.Locale.ROOT, "%.2f", safety.mean())
                    + " × 提前期 " + safety.leadDays() + ") + 安全库存 = " + rop + " 件。");
            basis.add("目标库存 = ceil(日均 × (提前期 " + safety.leadDays() + " + 复核期 " + reviewDays + ")) + 安全库存 = " + target + " 件。");

            int quantity = 0;
            String status;
            String reason;
            if (position >= rop) {
                status = STATUS_NO_NEED;
                reason = "库存位置 " + position + " ≥ 补货点 " + rop + "，暂不补货。";
            } else {
                quantity = InventoryIntelligence.purchaseQuantity(target, position, moq, packSize);
                status = quantity > 0 ? STATUS_SUGGESTED : STATUS_NO_NEED;
                reason = quantity > 0
                        ? "库存位置 " + position + " < 补货点 " + rop + "；建议采购 " + quantity + " 件补至目标 " + target + "。"
                        : "补至目标的缺口为 0（目标 ≤ 库存位置）。";
            }
            BigDecimal capital = null;
            if (quantity > 0) {
                if (input.unitCost() == null) {
                    basis.add("成本缺失：预计金额不可用（不虚构）。");
                } else {
                    capital = input.unitCost().multiply(BigDecimal.valueOf(quantity))
                            .setScale(2, RoundingMode.HALF_UP);
                    basis.add("预计金额 = 单价 " + input.unitCost().toPlainString() + " × " + quantity + " = " + capital + " 元。");
                }
            }
            String note = null;
            if (quantity > 0) {
                double budget = pack.getOrNull("budget.capital") == null ? 0 : pack.get("budget.capital");
                if (budget > 0 && capital != null && capital.doubleValue() > budget) {
                    BigDecimal budgetPerUnit = BigDecimal.valueOf(budget)
                            .divide(input.unitCost(), 0, RoundingMode.DOWN);
                    int multiple = Math.max(1, packSize);
                    int truncated = (int) (budgetPerUnit.longValue() / multiple) * multiple;
                    if (truncated < quantity) {
                        note = "受预算限制（" + BigDecimal.valueOf(budget).setScale(2, RoundingMode.HALF_UP)
                                + " 元），建议数量由 " + quantity + " 截断为 " + truncated + "。";
                        quantity = truncated;
                        capital = input.unitCost().multiply(BigDecimal.valueOf(quantity))
                                .setScale(2, RoundingMode.HALF_UP);
                        basis.add(note);
                        if (quantity == 0) status = STATUS_NO_NEED;
                    }
                }
                int capacity = pack.getOrNull("capacity.default") == null ? 0 : (int) pack.get("capacity.default");
                int capacityLeft = capacity - input.onHand() - input.incoming();
                if (capacity > 0 && quantity > capacityLeft) {
                    int truncated = Math.max(0, capacityLeft) / Math.max(1, packSize) * Math.max(1, packSize);
                    note = "受仓库容量限制，建议数量由 " + quantity + " 截断为 " + truncated + "。";
                    quantity = truncated;
                    capital = quantity == 0 || input.unitCost() == null ? null
                            : input.unitCost().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
                    basis.add(note);
                    if (quantity == 0) status = STATUS_NO_NEED;
                }
            }
            LocalDate orderDate = quantity > 0 ? today : null;
            LocalDate eta = quantity > 0 ? today.plusDays(Math.max(0, safety.leadDays())) : null;
            if (quantity > 0) {
                basis.add("建议下单日 " + orderDate + "；预计到货 = 下单 + 提前期 " + safety.leadDays()
                        + " 天 = " + eta + "（提前期来源：" + safety.leadSource() + "）。");
                basis.add("遵守 MOQ " + moq + " 与包装倍数 " + packSize + "。");
            }
            String riskLevel = quantity == 0 ? "无"
                    : position < safety.suggested() ? "紧急" : position < rop ? "高" : "普通";
            return new Result(input.sku(), input.warehouse(), status, input.onHand(), reserved,
                    available, input.incoming(), position, rop, target, quantity, orderDate, eta,
                    input.supplier(), input.unitCost(), capital, reason, riskLevel, basis,
                    pack.version(), today, note);
        } catch (RuntimeException error) {
            basis.add("计算失败：" + error.getMessage());
            return new Result(input.sku(), input.warehouse(), STATUS_FAILED, input.onHand(), 0, 0,
                    input.incoming(), 0, 0, 0, 0, null, null, input.supplier(), input.unitCost(),
                    null, error.getMessage(), "无", basis, pack.version(), today, null);
        }
    }
}

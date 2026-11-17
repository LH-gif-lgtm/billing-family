package com.billingmodern.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Locale;

/**
 * V4.7 库存健康引擎：周转天数、呆滞天数、长期无销售、过量库存、资金占用。
 *
 * <p>口径约束：成本取自正式成本池结果（上游传入 unitCost），沿用已批 D-08 口径；
 * 周转语义与既有风险规则一致（年化需求 / 在库），不另行改造成本或周转口径。
 */
public final class HealthEngine {
    private HealthEngine() {}

    public static final String VERSION = "V47-1";

    public static final String STATUS_COMPUTED = "COMPUTED";
    public static final String STATUS_NOT_ENOUGH_DATA = "NOT_ENOUGH_DATA";

    public record Health(String sku, String warehouse, String status, int onHand, BigDecimal unitCost,
                         BigDecimal capitalValue, Integer daysSinceLastSale, int deadDays, boolean dead,
                         boolean overstock, double annualTurnover, double turnoverDays,
                         String classification, String note) {}

    public static Health compute(InventoryIntelligence.Input input,
                                 DecisionFacts.Facts facts, String classification,
                                 ParameterGovernance.Pack pack, LocalDate today) {
        try {
            int deadThreshold = (int) Math.round(pack.get("health.dead.days"));
            int overstockMin = (int) Math.round(pack.get("health.overstock.min"));
            BigDecimal capitalValue = input.unitCost() == null ? null
                    : input.unitCost().multiply(BigDecimal.valueOf(input.onHand()))
                    .setScale(2, RoundingMode.HALF_UP);
            double annual = InventoryIntelligence.sum(input.history());
            double turnover = input.onHand() == 0 ? 0 : annual / Math.max(1, input.onHand());
            double turnoverDays = turnover <= 0 ? 0 : 365 / turnover;
            var safety = InventoryIntelligence.safety(input.history(),
                    SafetyEngine.serviceLevel(pack, classification), input.leadDays(), input.leadSigma());
            int target = (int) Math.ceil(safety.mean() * (input.leadDays() + 7)) + safety.suggested();
            boolean overstock = input.onHand() > target * 2 && input.onHand() > overstockMin;
            Integer since = facts.daysSinceLastSale();
            if (since == null) {
                // 无销售记录：如实标注数据不足，不虚构呆滞天数。
                return new Health(input.sku(), input.warehouse(), STATUS_NOT_ENOUGH_DATA, input.onHand(),
                        input.unitCost(), capitalValue, null, 0, false, overstock, turnover, turnoverDays,
                        classification, "无销售出库记录（新商品或数据不足）；呆滞天数不可判定。");
            }
            boolean dead = since >= deadThreshold && input.onHand() > 0;
            String note = dead ? "呆滞：距最后销售 " + since + " 天 ≥ 阈值 " + deadThreshold
                    + " 天（参数 " + pack.version() + "）。"
                    : "距最后销售 " + since + " 天。";
            if (overstock) note += " 过量库存：超过目标库存 " + target + " 件的两倍。";
            return new Health(input.sku(), input.warehouse(), STATUS_COMPUTED, input.onHand(),
                    input.unitCost(), capitalValue, since, since, dead, overstock, turnover,
                    turnoverDays, classification, note);
        } catch (RuntimeException error) {
            return new Health(input.sku(), input.warehouse(), STATUS_NOT_ENOUGH_DATA, input.onHand(),
                    input.unitCost(), null, facts.daysSinceLastSale(), 0, false, false, 0, 0,
                    classification, "计算失败：" + error.getMessage());
        }
    }
}

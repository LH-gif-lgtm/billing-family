package com.billingmodern.inventory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * V4.7 动态安全库存引擎：在共享基础公式（Z·σd·√L / Z·√(Lσd²+d̄²σL²)）之上
 * 补充 商品分类策略、参数版本、来源记录与逐步解释，并区分
 * 计算成功 / 数据不足 / 参数不足 / 计算失败。
 *
 * <p>固定回退（样本不足 → 20 件）保持既有行为，但状态如实标记为
 * {@code INSUFFICIENT_DATA}，绝不伪装成历史数据训练的结果。
 */
public final class SafetyEngine {
    private SafetyEngine() {}

    public static final String VERSION = "V47-1";

    public static final String STATUS_COMPUTED = "COMPUTED";
    public static final String STATUS_INSUFFICIENT_DATA = "INSUFFICIENT_DATA";
    public static final String STATUS_FAILED = "FAILED";

    public record Result(String sku, String warehouse, String status, String model, double z,
                         double mean, double sigma, int leadDays, double leadSigma, int suggested,
                         String classification, String leadSource, String parameterVersion,
                         List<String> steps, String note) {
        public Result {
            steps = List.copyOf(steps);
        }
    }

    /**
     * @param classification 商品重要程度分级（A/B/C/未分级）；分级服务水平来自参数包
     *                       {@code safety.level} 或 {@code safety.level.<分级>}（缺省回退全局）。
     * @param pack           参数包（版本/来源/生效期由治理层管理）
     * @param on             判定参数过期使用的日期
     */
    public static Result compute(InventoryIntelligence.Input input,
                                 DecisionFacts.Facts facts, String classification,
                                 ParameterGovernance.Pack pack, LocalDate on) {
        var steps = new ArrayList<String>();
        try {
            var quality = DecisionFacts.assess(input, facts);
            steps.addAll(quality.problems());
            if (!quality.reliable()) {
                return new Result(input.sku(), input.warehouse(), STATUS_INSUFFICIENT_DATA,
                        "不可计算", 0, 0, 0, 0, 0, 0,
                        classification == null ? "未分级" : classification, "无",
                        pack.version(), steps, "数据质量不足，拒绝输出可信安全库存：" + quality.problems());
            }
            if (pack.expiredOn(on)) {
                steps.add("参数包已失效（失效日 " + pack.effectiveTo() + "），结果标记过期。");
            }
            double level = serviceLevel(pack, classification);
            // 提前期来源：供应商统计 > 参数包（版本化）> 输入值；来源必须可解释。
            int leadDays = (int) Math.max(0, Math.round(pack.get("lead.days")));
            double leadSigma = pack.get("lead.sigma");
            String leadSource = "参数（" + pack.version() + " 的 lead.days）";
            if (facts.supplierLeadMean() != null) {
                leadDays = (int) Math.max(1, Math.round(facts.supplierLeadMean()));
                leadSigma = facts.supplierLeadSigma() == null ? 0 : facts.supplierLeadSigma();
                leadSource = "供应商交货统计（均值 " + facts.supplierLeadMean() + " 天）";
            } else {
                steps.add("供应商交货统计缺失：提前期使用参数值（参数不足，非历史训练）。");
            }
            var base = InventoryIntelligence.safety(input.history(), level, leadDays, leadSigma);
            steps.add("需求样本 " + input.history().length + " 天，非零 " + InventoryIntelligence.nonZero(input.history()) + " 天。");
            steps.add(String.format("日均需求 %.2f，波动 σ %.2f。", base.mean(), base.sigma()));
            steps.add(String.format("服务水平 %.2f → Z %.3f（%s）。", level, base.z(), classification));
            steps.add("提前期 " + leadDays + " 天（来源：" + leadSource + "），波动 σ " + leadSigma + "。");
            if (!base.sufficient()) {
                steps.add("样本不足：回退固定安全库存 20 件（不得视为历史训练结果）。");
                return new Result(input.sku(), input.warehouse(), STATUS_INSUFFICIENT_DATA,
                        base.model(), base.z(), base.mean(), base.sigma(), leadDays, leadSigma,
                        base.suggested(), classification, leadSource, pack.version(), steps,
                        "数据不足回退固定值 20；补齐历史后重新计算。");
            }
            steps.add(String.format("方差 = %s → 建议安全库存 = ceil(Z·√方差) = %d 件。",
                    leadSigma <= 0.0001 ? "L·σd²" : "L·σd² + d̄²·σL²", base.suggested()));
            if (pack.expiredOn(on)) {
                return new Result(input.sku(), input.warehouse(), STATUS_FAILED, base.model(),
                        base.z(), base.mean(), base.sigma(), leadDays, leadSigma, base.suggested(),
                        classification, leadSource, pack.version(), steps,
                        "参数包已失效，结果过期：请切换参数版本后重算。");
            }
            return new Result(input.sku(), input.warehouse(), STATUS_COMPUTED, base.model(),
                    base.z(), base.mean(), base.sigma(), leadDays, leadSigma, base.suggested(),
                    classification, leadSource, pack.version(), steps, base.note());
        } catch (RuntimeException error) {
            steps.add("计算失败：" + error.getMessage());
            return new Result(input.sku(), input.warehouse(), STATUS_FAILED, "异常", 0, 0, 0, 0, 0,
                    0, classification == null ? "未分级" : classification, "无", pack.version(),
                    steps, error.getMessage());
        }
    }

    /** 分级服务水平：优先 service.level.<分级>，回退全局 service.level；缺参数失败关闭。 */
    public static double serviceLevel(ParameterGovernance.Pack pack, String classification) {
        var perClass = classification == null || classification.isBlank() || "未分级".equals(classification)
                ? null : pack.getOrNull("service.level." + classification.toUpperCase());
        return perClass != null ? perClass : pack.get("service.level");
    }
}

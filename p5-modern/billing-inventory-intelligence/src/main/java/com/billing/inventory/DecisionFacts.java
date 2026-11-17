package com.billingmodern.inventory;

import java.util.ArrayList;
import java.util.List;

/**
 * V4.7 智能库存数据基础：决策事实（正式模型补充字段）与数据质量判定。
 *
 * <p>事实由正式业务适配器构建（正式库存/流水/采购订单价基线/停用状态），
 * 本模块只定义结构与判定规则，不生成业务结果。正式模型没有的维度
 * （如供应商交货统计）必须以 {@code null} 如实传入，不得用默认值掩盖。
 *
 * <p>质量判定：数据不可靠时，补货/预测引擎拒绝输出"可信建议"，
 * 只给出状态与原因；绝不用默认值悄悄掩盖缺失。
 */
public final class DecisionFacts {
    private DecisionFacts() {}

    /**
     * 单个 SKU@仓库 的补充事实。
     *
     * @param reserved            锁定/预留数量（正式模型无预留字段时传 0）
     * @param goodsActive         商品是否启用（停用商品不自动补货）
     * @param daysSinceLastSale   距最后销售出库的天数；无销售记录传 null
     * @param lastPurchaseUnitCost 最近采购订单单价（价格基线）；无记录传 null
     * @param supplierLeadMean    供应商平均交货天数；无统计传 null（提前期回退参数）
     * @param supplierLeadSigma   供应商交货波动；无统计传 null
     * @param coveredDays         需求序列中有记录（覆盖）的天数
     * @param expectedDays        需求序列的目标天数（如 90）
     * @param ledgerConsistent    库存与流水/成本池一致性核查结果
     */
    public record Facts(int reserved, boolean goodsActive, Integer daysSinceLastSale,
                        java.math.BigDecimal lastPurchaseUnitCost, Double supplierLeadMean,
                        Double supplierLeadSigma, int coveredDays, int expectedDays,
                        boolean ledgerConsistent) {
        public Facts {
            if (reserved < 0) throw new IllegalArgumentException("锁定数量不能为负。");
            if (coveredDays < 0 || expectedDays < 0) throw new IllegalArgumentException("覆盖天数不能为负。");
        }

        public static Facts minimal() {
            return new Facts(0, true, null, null, null, null, 0, 0, true);
        }

        public double coverageRatio() {
            return expectedDays <= 0 ? 1.0 : coveredDays / (double) expectedDays;
        }
    }

    /** 数据质量判定结果：problems 非空即存在问题；reliable=false 时拒绝输出可信建议。 */
    public record Quality(String sku, String warehouse, boolean reliable, List<String> problems) {
        public Quality {
            problems = List.copyOf(problems);
        }
        public boolean hasProblem(String keyword) {
            return problems.stream().anyMatch(p -> p.contains(keyword));
        }
    }

    /** 覆盖率阈值：有记录天数 / 目标天数 < 0.8 视为时间序列不完整。 */
    public static final double COVERAGE_THRESHOLD = 0.8;

    public static Quality assess(InventoryIntelligence.Input input, Facts facts) {
        var problems = new ArrayList<String>();
        if (input.sku() == null || input.sku().isBlank()
                || input.warehouse() == null || input.warehouse().isBlank()) {
            problems.add("缺少商品或仓库标识");
        }
        if (input.onHand() < 0) problems.add("负库存（数据录入错误）");
        if (facts.reserved() > Math.max(0, input.onHand())) problems.add("锁定库存超过在库数量");
        if (facts.expectedDays() > 0 && facts.coverageRatio() < COVERAGE_THRESHOLD) {
            problems.add(String.format("时间序列覆盖不足：%.0f%%（%d/%d 天有记录）",
                    facts.coverageRatio() * 100, facts.coveredDays(), facts.expectedDays()));
        }
        if (!facts.ledgerConsistent()) problems.add("库存与流水/成本池不一致");
        if (input.onHand() > 0 && input.unitCost() == null) problems.add("成本缺失（成本相关输出不可用）");
        if (abnormalSingleDay(input.history())) {
            problems.add("疑似异常销量（单日远超其余天均值）");
        }
        // 可靠性只被硬数据错误阻断；间歇性需求（低覆盖）是正常业务形态，
        // 由引擎的充分性/冷启动逻辑处理，不在此判为不可靠。
        boolean reliable = problems.stream().noneMatch(p ->
                p.contains("缺少商品") || p.contains("负库存") || p.contains("锁定库存超过")
                        || p.contains("不一致"));
        return new Quality(input.sku(), input.warehouse(), reliable, problems);
    }

    /** 单日销量 > 其余天均值的 10 倍且 > 5 件 → 疑似异常（由异常引擎进一步分类）。 */
    private static boolean abnormalSingleDay(int[] history) {
        int max = 0, maxIndex = -1;
        long sum = 0;
        for (int i = 0; i < history.length; i++) {
            sum += history[i];
            if (history[i] > max) { max = history[i]; maxIndex = i; }
        }
        if (max <= 5 || history.length < 14) return false;
        double rest = (sum - max) / (double) Math.max(1, history.length - 1);
        return rest <= 0 ? false : max > rest * 10;
    }

    static int maxIndex(int[] history) {
        int max = 0, index = -1;
        for (int i = 0; i < history.length; i++) {
            if (history[i] > max) { max = history[i]; index = i; }
        }
        return index;
    }
}

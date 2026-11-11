package com.billing.integration.contract;

import static com.billing.integration.contract.Contracts.*;

import java.util.ArrayList;
import java.util.List;

/** 25 个报表定义（17 个 R9 + 8 个 R10）与 13 项指标口径登记。 */
public final class ReportCatalog {
    private ReportCatalog() {}

    private static FieldMeta f(String key, String label, String type, boolean cost) {
        return new FieldMeta(key, label, type, List.of("包含", "等于", "不等于", "大于", "小于"), cost);
    }

    private static ReportDefinition def(String id, String title, boolean cost, boolean wh,
                                         ReportAvailability availability, List<FieldMeta> fields,
                                         String... groupable) {
        var sortable = new ArrayList<String>();
        fields.forEach(field -> sortable.add(field.key()));
        return new ReportDefinition(id, title, "synthetic.integration", cost, wh, true, fields,
                List.of(groupable), sortable, "金额列求和，其余列不求和", availability);
    }

    public static List<ReportDefinition> definitions() {
        List<FieldMeta> order = List.of(f("number", "单号", "TEXT", false), f("party", "往来单位", "TEXT", false),
                f("warehouse", "仓库", "TEXT", false), f("status", "状态", "TEXT", false),
                f("amount", "金额", "MONEY", false));
        List<FieldMeta> stock = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("onHand", "可用", "INT", false), f("physical", "实物", "INT", false),
                f("unitCost", "单位成本", "MONEY", true), f("costValue", "库存成本", "MONEY", true));
        List<FieldMeta> funds = List.of(f("id", "流水号", "TEXT", false), f("reference", "关联单据", "TEXT", false),
                f("amount", "金额", "MONEY", true), f("description", "说明", "TEXT", false));
        List<FieldMeta> party = List.of(f("party", "往来单位", "TEXT", false), f("remaining", "未结金额", "MONEY", true),
                f("date", "开票日期", "DATE", false));
        List<FieldMeta> decision = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("model", "模型", "TEXT", false), f("safety", "安全库存", "INT", false),
                f("quantity", "建议数量", "INT", false), f("capital", "预计金额", "MONEY", true));
        return List.of(
                def("sales-orders", "销售订单", false, true, ReportAvailability.AVAILABLE, order, "warehouse", "status"),
                def("purchase-orders", "采购订单", false, true, ReportAvailability.AVAILABLE, order, "warehouse", "status"),
                def("inventory-balance", "库存余额", true, true, ReportAvailability.AVAILABLE, stock, "warehouse", "sku"),
                def("inventory-flow", "收发存汇总", true, true, ReportAvailability.DEFINITION_ONLY, stock, "warehouse"),
                def("inventory-ledger", "库存流水", false, true, ReportAvailability.DEFINITION_ONLY,
                        List.of(f("type", "类型", "TEXT", false), f("sku", "商品编号", "TEXT", false),
                                f("quantity", "数量", "INT", false)), "warehouse", "type"),
                def("inventory-valuation", "库存估值", true, true, ReportAvailability.DEFINITION_ONLY, stock, "warehouse"),
                def("inventory-turnover", "库存周转", true, true, ReportAvailability.DEFINITION_ONLY, stock, "sku"),
                def("inventory-anomaly", "库存异常", false, true, ReportAvailability.DEFINITION_ONLY, stock, "warehouse"),
                def("funds-accounts", "资金账户", true, false, ReportAvailability.DEFINITION_ONLY,
                        List.of(f("account", "账户", "TEXT", false), f("balance", "余额", "MONEY", true)), "account"),
                def("funds-flows", "资金流水", true, false, ReportAvailability.AVAILABLE, funds, "account", "description"),
                def("funds-settlements", "收付款", true, false, ReportAvailability.DEFINITION_ONLY, funds, "description"),
                def("funds-writeoff", "核销明细", true, false, ReportAvailability.DEFINITION_ONLY, party, "party"),
                def("funds-unallocated", "未分配金额", true, false, ReportAvailability.DEFINITION_ONLY, party, "party"),
                def("party-ar", "客户应收", true, false, ReportAvailability.AVAILABLE, party, "party"),
                def("party-ap", "供应商应付", true, false, ReportAvailability.DEFINITION_ONLY, party, "party"),
                def("party-aging", "账龄分析", true, false, ReportAvailability.DEFINITION_ONLY, party, "party"),
                def("party-summary", "往来单位汇总", true, false, ReportAvailability.DEFINITION_ONLY, party, "party"),
                def("safety-stock", "安全库存分析", false, true, ReportAvailability.AVAILABLE, decision, "warehouse", "model"),
                def("replenishment", "补货建议", true, true, ReportAvailability.AVAILABLE, decision, "warehouse", "sku"),
                def("forecast", "需求预测", false, true, ReportAvailability.DEFINITION_ONLY,
                        List.of(f("sku", "商品编号", "TEXT", false), f("model", "模型", "TEXT", false),
                                f("total", "预测总量", "INT", false), f("wape", "WAPE", "DECIMAL", false)), "model"),
                def("forecast-error", "预测误差", false, true, ReportAvailability.DEFINITION_ONLY,
                        List.of(f("model", "模型", "TEXT", false), f("mae", "MAE", "DECIMAL", false),
                                f("bias", "Bias", "DECIMAL", false)), "model"),
                def("transfer", "多仓调拨建议", true, true, ReportAvailability.DEFINITION_ONLY,
                        List.of(f("sku", "商品编号", "TEXT", false), f("source", "来源仓", "TEXT", false),
                                f("target", "目标仓", "TEXT", false), f("quantity", "数量", "INT", false)), "source"),
                def("inventory-risk", "库存风险汇总", false, true, ReportAvailability.DEFINITION_ONLY,
                        List.of(f("sku", "商品编号", "TEXT", false), f("type", "风险类型", "TEXT", false),
                                f("severity", "等级", "TEXT", false)), "type", "severity"),
                def("inventory-capital", "库存资金占用", true, true, ReportAvailability.DEFINITION_ONLY, stock, "warehouse"),
                def("abc", "ABC 分类", true, true, ReportAvailability.AVAILABLE,
                        List.of(f("sku", "商品编号", "TEXT", false), f("value", "库存金额", "MONEY", true),
                                f("share", "占比", "DECIMAL", false), f("grade", "ABC", "TEXT", false)), "grade"));
    }

    /** 13 项指标口径；未获会计政策确认的标记 NEEDS_POLICY_DECISION。 */
    public static List<MetricDefinition> metrics() {
        return List.of(
                new MetricDefinition("sales-amount", "销售额", "Σ 销售订单金额（已审核/执行/完成）", "Order", "DEFINED", ""),
                new MetricDefinition("purchase-amount", "采购额", "Σ 采购订单金额（已审核/执行/完成）", "Order", "DEFINED", ""),
                new MetricDefinition("sales-cost", "销售成本", "按 MOVING_AVERAGE 或 FIFO 结转", "CostLedger",
                        "NEEDS_POLICY_DECISION", "结转账期与退货冲减政策未确认"),
                new MetricDefinition("gross-profit", "毛利", "销售额 − 销售成本", "Order + CostLedger",
                        "NEEDS_POLICY_DECISION", "依赖销售成本口径"),
                new MetricDefinition("inventory-cost", "库存成本", "Σ 实物数量 × 单位成本", "Stock", "DEFINED", ""),
                new MetricDefinition("ar-balance", "应收余额", "Σ 应收未结金额", "OpenItem", "DEFINED", ""),
                new MetricDefinition("ap-balance", "应付余额", "Σ 应付未结金额", "OpenItem", "DEFINED", ""),
                new MetricDefinition("settled-amount", "已核销金额", "Σ（原始金额 − 未结金额）", "OpenItem", "DEFINED", ""),
                new MetricDefinition("open-amount", "未核销金额", "Σ 未结金额", "OpenItem", "DEFINED", ""),
                new MetricDefinition("fund-balance", "资金账户余额", "期初余额 + Σ 流水", "FundAccount", "DEFINED", ""),
                new MetricDefinition("inventory-turnover", "库存周转率", "年销售成本 / 平均库存成本", "CostLedger + Stock",
                        "NEEDS_POLICY_DECISION", "平均库存与期间口径未确认"),
                new MetricDefinition("ar-aging", "应收账龄", "按开票日期距今分桶", "OpenItem", "NEEDS_POLICY_DECISION",
                        "账期起算与节假日口径未确认"),
                new MetricDefinition("replenishment-capital", "补货资金需求", "Σ 建议数量 × 单位成本", "Decision",
                        "DEFINED", ""));
    }
}

package com.billing.integration.contract;

import static com.billing.integration.contract.Contracts.*;

import java.util.ArrayList;
import java.util.List;

/** 25 个报表定义（R9 17 + R10 8）与 13 项指标口径登记；R12-01 全部可执行。 */
public final class ReportCatalog {
    private ReportCatalog() {}

    private static FieldMeta f(String key, String label, String type, boolean cost) {
        return new FieldMeta(key, label, type, List.of("包含", "等于", "不等于", "大于", "小于"), cost);
    }

    private static ReportDefinition def(String id, String title, boolean cost, boolean wh,
                                         List<FieldMeta> fields, String... groupable) {
        var sortable = new ArrayList<String>();
        fields.forEach(field -> sortable.add(field.key()));
        return new ReportDefinition(id, title, "synthetic.integration", cost, wh, true, fields,
                List.of(groupable), sortable, "金额列求和，其余列不求和", ReportAvailability.AVAILABLE);
    }

    public static List<ReportDefinition> definitions() {
        List<FieldMeta> order = List.of(f("number", "单号", "TEXT", false), f("party", "往来单位", "TEXT", false),
                f("warehouse", "仓库", "TEXT", false), f("status", "状态", "TEXT", false),
                f("amount", "金额", "MONEY", false));
        List<FieldMeta> balance = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("onHand", "可用", "INT", false), f("physical", "实物", "INT", false),
                f("unitCost", "单位成本", "MONEY", true), f("costValue", "库存成本", "MONEY", true));
        List<FieldMeta> flow = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("inQty", "入库数量", "INT", false), f("outQty", "出库数量", "INT", false),
                f("closing", "期末结存", "INT", false));
        List<FieldMeta> ledger = List.of(f("type", "类型", "TEXT", false), f("sku", "商品编号", "TEXT", false),
                f("warehouse", "仓库", "TEXT", false), f("quantity", "数量", "INT", false),
                f("reference", "单据", "TEXT", false));
        List<FieldMeta> turnover = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("outQty", "出库数量", "INT", false), f("closing", "期末结存", "INT", false),
                f("turnover", "周转率", "DECIMAL", false), f("days", "周转天数", "DECIMAL", false));
        List<FieldMeta> anomaly = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("available", "可用", "INT", false), f("kind", "异常类型", "TEXT", false),
                f("detail", "说明", "TEXT", false));
        List<FieldMeta> accounts = List.of(f("account", "账户", "TEXT", false), f("inflow", "收入合计", "MONEY", true),
                f("outflow", "支出合计", "MONEY", true), f("balance", "当前余额", "MONEY", true));
        List<FieldMeta> funds = List.of(f("id", "流水号", "TEXT", false), f("reference", "关联单据", "TEXT", false),
                f("amount", "金额", "MONEY", true), f("description", "说明", "TEXT", false));
        List<FieldMeta> settlement = List.of(f("id", "流水号", "TEXT", false), f("kind", "类型", "TEXT", false),
                f("amount", "金额", "MONEY", true), f("description", "说明", "TEXT", false));
        List<FieldMeta> writeoff = List.of(f("id", "单据", "TEXT", false), f("party", "往来单位", "TEXT", false),
                f("kind", "类型", "TEXT", false), f("original", "原始金额", "MONEY", true),
                f("settled", "已核销", "MONEY", true), f("remaining", "未结金额", "MONEY", true),
                f("progress", "核销进度", "DECIMAL", false));
        List<FieldMeta> unallocated = List.of(f("id", "单据", "TEXT", false), f("party", "往来单位", "TEXT", false),
                f("type", "类型", "TEXT", false), f("amount", "金额", "MONEY", true),
                f("unused", "未使用", "MONEY", true));
        List<FieldMeta> party = List.of(f("id", "单据", "TEXT", false), f("party", "往来单位", "TEXT", false),
                f("remaining", "未结金额", "MONEY", true), f("date", "开票日期", "DATE", false));
        List<FieldMeta> aging = List.of(f("id", "单据", "TEXT", false), f("party", "往来单位", "TEXT", false),
                f("remaining", "未结金额", "MONEY", true), f("ageDays", "账龄天数", "INT", false),
                f("bucket", "账龄区间", "TEXT", false));
        List<FieldMeta> summary = List.of(f("party", "往来单位", "TEXT", false), f("arOpen", "应收未结", "MONEY", true),
                f("apOpen", "应付未结", "MONEY", true), f("count", "单据数", "INT", false));
        List<FieldMeta> safety = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("model", "模型", "TEXT", false), f("safety", "安全库存", "INT", false),
                f("onHand", "现有", "INT", false), f("gap", "差距", "INT", false));
        List<FieldMeta> replenish = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("position", "库存位置", "INT", false), f("rop", "补货点", "INT", false),
                f("quantity", "建议数量", "INT", false), f("capital", "预计金额", "MONEY", true),
                f("priority", "优先级", "TEXT", false));
        List<FieldMeta> forecast = List.of(f("sku", "商品编号", "TEXT", false), f("warehouse", "仓库", "TEXT", false),
                f("model", "模型", "TEXT", false), f("total", "预测总量", "INT", false),
                f("wape", "WAPE", "DECIMAL", false));
        List<FieldMeta> error = List.of(f("model", "模型", "TEXT", false), f("mae", "MAE", "DECIMAL", false),
                f("bias", "Bias", "DECIMAL", false));
        List<FieldMeta> transfer = List.of(f("sku", "商品编号", "TEXT", false), f("source", "来源仓", "TEXT", false),
                f("target", "目标仓", "TEXT", false), f("quantity", "数量", "INT", false),
                f("priority", "优先级", "TEXT", false));
        List<FieldMeta> risk = List.of(f("id", "风险 ID", "TEXT", false), f("sku", "商品编号", "TEXT", false),
                f("type", "风险类型", "TEXT", false), f("severity", "等级", "TEXT", false),
                f("evidence", "证据", "TEXT", false));
        List<FieldMeta> capital = List.of(f("sku", "商品编号", "TEXT", false), f("category", "商品分类", "TEXT", false),
                f("warehouse", "仓库", "TEXT", false), f("physical", "实物数量", "INT", false),
                f("value", "库存金额", "MONEY", true));
        List<FieldMeta> abc = List.of(f("sku", "商品编号", "TEXT", false), f("value", "库存金额", "MONEY", true),
                f("share", "占比", "DECIMAL", false), f("grade", "ABC", "TEXT", false));
        return List.of(
                def("sales-orders", "销售订单", false, true, order, "warehouse", "status"),
                def("purchase-orders", "采购订单", false, true, order, "warehouse", "status"),
                def("inventory-balance", "库存余额", true, true, balance, "warehouse", "sku"),
                def("inventory-flow", "收发存汇总", false, true, flow, "warehouse"),
                def("inventory-ledger", "库存流水", false, true, ledger, "warehouse", "type"),
                def("inventory-valuation", "库存估值", true, true, balance, "warehouse"),
                def("inventory-turnover", "库存周转", false, true, turnover, "sku"),
                def("inventory-anomaly", "库存异常", false, true, anomaly, "warehouse"),
                def("funds-accounts", "资金账户", true, false, accounts, "account"),
                def("funds-flows", "资金流水", true, false, funds, "description"),
                def("funds-settlements", "收付款", true, false, settlement, "description"),
                def("funds-writeoff", "核销明细", true, false, writeoff, "party"),
                def("funds-unallocated", "未分配金额", true, false, unallocated, "party"),
                def("party-ar", "客户应收", true, false, party, "party"),
                def("party-ap", "供应商应付", true, false, party, "party"),
                def("party-aging", "账龄分析", true, false, aging, "party"),
                def("party-summary", "往来单位汇总", true, false, summary, "party"),
                def("safety-stock", "安全库存分析", false, true, safety, "warehouse", "model"),
                def("replenishment", "补货建议", true, true, replenish, "warehouse", "sku"),
                def("forecast", "需求预测", false, true, forecast, "model"),
                def("forecast-error", "预测误差", false, true, error, "model"),
                def("transfer", "多仓调拨建议", false, true, transfer, "source"),
                def("inventory-risk", "库存风险汇总", false, true, risk, "type", "severity"),
                def("inventory-capital", "库存资金占用", true, true, capital, "warehouse"),
                def("abc", "ABC 分类", true, true, abc, "grade"));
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

package com.billing.integration.contract;

import static com.billing.integration.contract.Contracts.*;

import java.util.ArrayList;
import java.util.List;

/** 25 个报表定义（R9 17 + R10 8）与 13 项指标口径登记；R12-01 全部可执行。 */
public final class ReportCatalog {
    private ReportCatalog() {}

    private static final List<String> FILTER_OPS =
            List.of("包含", "等于", "不等于", "大于", "大于等于", "小于", "小于等于");

    private static FieldMeta text(String key, String label) {
        return new FieldMeta(key, label, "TEXT", FILTER_OPS, false, Aggregation.NONE);
    }

    private static FieldMeta money(String key, String label, boolean cost) {
        return new FieldMeta(key, label, "MONEY", FILTER_OPS, cost, Aggregation.SUM);
    }

    private static FieldMeta quantity(String key, String label) {
        return new FieldMeta(key, label, "INT", FILTER_OPS, false, Aggregation.SUM);
    }

    /** 显式不可加总：单价、比率、账龄、占比、金额均值等，只能逐行查看。 */
    private static FieldMeta none(String key, String label, String type) {
        return new FieldMeta(key, label, type, FILTER_OPS, false, Aggregation.NONE);
    }

    private static ReportDefinition def(String id, String title, boolean cost, boolean wh,
                                         List<FieldMeta> fields, String... groupable) {
        var sortable = new ArrayList<String>();
        fields.forEach(field -> sortable.add(field.key()));
        return new ReportDefinition(id, title, "synthetic.integration", cost, wh, true, fields,
                List.of(groupable), sortable,
                "字段语义显式声明聚合：SUM 参与小计/合计，NONE 不参与；禁止按列位置推断",
                ReportAvailability.AVAILABLE);
    }

    public static List<ReportDefinition> definitions() {
        List<FieldMeta> order = List.of(text("number", "单号"), text("party", "往来单位"),
                text("warehouse", "仓库"), text("status", "状态"), money("amount", "金额", false));
        List<FieldMeta> balance = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                quantity("onHand", "可用"), quantity("physical", "实物"),
                none("unitCost", "单位成本", "MONEY"), money("costValue", "库存成本", true));
        List<FieldMeta> flow = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                quantity("inQty", "入库数量"), quantity("outQty", "出库数量"),
                quantity("closing", "期末结存"));
        List<FieldMeta> ledger = List.of(text("type", "类型"), text("sku", "商品编号"),
                text("warehouse", "仓库"), quantity("quantity", "数量"), text("reference", "单据"));
        List<FieldMeta> turnover = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                quantity("outQty", "出库数量"), quantity("closing", "期末结存"),
                none("turnover", "周转率", "DECIMAL"), none("days", "周转天数", "DECIMAL"));
        List<FieldMeta> anomaly = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                none("available", "可用", "INT"), text("kind", "异常类型"), text("detail", "说明"));
        List<FieldMeta> accounts = List.of(text("account", "账户"), money("inflow", "收入合计", true),
                money("outflow", "支出合计", true), money("balance", "当前余额", true));
        List<FieldMeta> funds = List.of(text("id", "流水号"), text("reference", "关联单据"),
                money("amount", "金额", true), text("description", "说明"));
        List<FieldMeta> settlement = List.of(text("id", "流水号"), text("kind", "类型"),
                money("amount", "金额", true), text("description", "说明"));
        List<FieldMeta> writeoff = List.of(text("id", "单据"), text("party", "往来单位"),
                text("kind", "类型"), money("original", "原始金额", true),
                money("settled", "已核销", true), money("remaining", "未结金额", true),
                none("progress", "核销进度", "DECIMAL"));
        List<FieldMeta> unallocated = List.of(text("id", "单据"), text("party", "往来单位"),
                text("type", "类型"), money("amount", "金额", true), money("unused", "未使用", true));
        List<FieldMeta> party = List.of(text("id", "单据"), text("party", "往来单位"),
                money("remaining", "未结金额", true), none("date", "开票日期", "DATE"));
        List<FieldMeta> aging = List.of(text("id", "单据"), text("party", "往来单位"),
                money("remaining", "未结金额", true), none("ageDays", "账龄天数", "INT"),
                text("bucket", "账龄区间"));
        List<FieldMeta> summary = List.of(text("party", "往来单位"), money("arOpen", "应收未结", true),
                money("apOpen", "应付未结", true), quantity("count", "单据数"));
        List<FieldMeta> safety = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                text("model", "模型"), quantity("safety", "安全库存"),
                quantity("onHand", "现有"), quantity("gap", "差距"));
        List<FieldMeta> replenish = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                quantity("position", "库存位置"), quantity("rop", "补货点"),
                quantity("quantity", "建议数量"), money("capital", "预计金额", true),
                text("priority", "优先级"));
        List<FieldMeta> forecast = List.of(text("sku", "商品编号"), text("warehouse", "仓库"),
                text("model", "模型"), quantity("total", "预测总量"),
                none("wape", "WAPE", "DECIMAL"));
        List<FieldMeta> error = List.of(text("model", "模型"), none("mae", "MAE", "DECIMAL"),
                none("bias", "Bias", "DECIMAL"));
        List<FieldMeta> transfer = List.of(text("sku", "商品编号"), text("source", "来源仓"),
                text("target", "目标仓"), quantity("quantity", "数量"), text("priority", "优先级"));
        List<FieldMeta> risk = List.of(text("id", "风险 ID"), text("sku", "商品编号"),
                text("type", "风险类型"), text("severity", "等级"), text("evidence", "证据"));
        List<FieldMeta> capital = List.of(text("sku", "商品编号"), text("category", "商品分类"),
                text("warehouse", "仓库"), quantity("physical", "实物数量"),
                money("value", "库存金额", true));
        List<FieldMeta> abc = List.of(text("sku", "商品编号"), money("value", "库存金额", true),
                none("share", "占比", "DECIMAL"), text("grade", "ABC"));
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

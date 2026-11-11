package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.SyntheticDataProvider.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;

/**
 * 专业报表数据集目录：库存、资金、往来与订单。
 * 全部行由当前可见的合成数据实时计算，不保存、不联网、不接触正式账本。
 */
final class ReportDatasets {
    private ReportDatasets() {}

    enum Type { TEXT, INT, MONEY, DECIMAL, DATE }

    record Field(String key, String label, Type type, double width, boolean requiresCost) {
        Field(String key, String label, Type type, double width) { this(key, label, type, width, false); }
    }

    record Dataset(String id, String title, String description, Center center, boolean requiresCost,
                   List<Field> fields,
                   Function<SyntheticBusinessRepository, List<LinkedHashMap<String, Object>>> loader) {
        Dataset { fields = List.copyOf(fields); }
    }

    static final List<Dataset> ALL = List.of(
            dataset("sales-orders", "销售订单", "当前可见销售订单的数量、履约与金额。", Center.SALES, false,
                    List.of(field("id", "单号", Type.TEXT, 130), field("party", "客户", Type.TEXT, 160),
                            field("warehouse", "仓库", Type.TEXT, 120), field("status", "状态", Type.TEXT, 90),
                            field("planned", "数量", Type.INT, 70), field("done", "已履约", Type.INT, 70),
                            field("amount", "金额", Type.MONEY, 110)),
                    repo -> repo.orders(Center.SALES).stream().map(o -> {
                        var row = row();
                        row.put("id", o.id()); row.put("party", o.party()); row.put("warehouse", o.warehouse().title);
                        row.put("status", o.status().title); row.put("planned", o.planned());
                        row.put("done", o.completed()); row.put("amount", o.total());
                        return row;
                    }).toList()),
            dataset("purchase-orders", "采购订单", "当前可见采购订单的数量、履约与金额。", Center.PURCHASE, false,
                    List.of(field("id", "单号", Type.TEXT, 130), field("party", "供应商", Type.TEXT, 160),
                            field("warehouse", "仓库", Type.TEXT, 120), field("status", "状态", Type.TEXT, 90),
                            field("planned", "数量", Type.INT, 70), field("done", "已履约", Type.INT, 70),
                            field("amount", "金额", Type.MONEY, 110)),
                    repo -> repo.orders(Center.PURCHASE).stream().map(o -> {
                        var row = row();
                        row.put("id", o.id()); row.put("party", o.party()); row.put("warehouse", o.warehouse().title);
                        row.put("status", o.status().title); row.put("planned", o.planned());
                        row.put("done", o.completed()); row.put("amount", o.total());
                        return row;
                    }).toList()),
            dataset("inventory-balance", "库存余额", "按商品和仓库的可用、待检、破损与不可售数量。", Center.INVENTORY, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 120), field("name", "商品名称", Type.TEXT, 140),
                            field("warehouse", "仓库", Type.TEXT, 120), field("available", "可用", Type.INT, 60),
                            field("inspection", "待检", Type.INT, 60), field("damaged", "破损", Type.INT, 60),
                            field("unsaleable", "不可售", Type.INT, 70), field("physical", "实物合计", Type.INT, 80),
                            costField("unitCost", "单位成本", Type.MONEY, 95),
                            costField("costValue", "库存成本", Type.MONEY, 105)),
                    repo -> repo.stock().stream().map(s -> {
                        var row = row();
                        row.put("sku", s.sku()); row.put("name", s.name()); row.put("warehouse", s.warehouse().title);
                        row.put("available", s.available()); row.put("inspection", s.inspection());
                        row.put("damaged", s.damaged()); row.put("unsaleable", s.unsaleable());
                        row.put("physical", s.physical());
                        row.put("unitCost", s.unitCost());
                        row.put("costValue", s.unitCost() == null ? null
                                : s.unitCost().multiply(BigDecimal.valueOf(s.physical())));
                        return row;
                    }).toList()),
            dataset("inventory-flow", "收发存汇总", "按商品和仓库汇总库存流水的入库、出库与期末结存。", Center.INVENTORY, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 120), field("name", "商品名称", Type.TEXT, 140),
                            field("warehouse", "仓库", Type.TEXT, 120), field("inQty", "入库数量", Type.INT, 80),
                            field("outQty", "出库数量", Type.INT, 80), field("net", "净变动", Type.INT, 80),
                            field("closing", "期末结存", Type.INT, 85)),
                    ReportDatasets::flowRows),
            dataset("inventory-ledger", "库存流水", "当前可见仓库的每一次库存变动。", Center.INVENTORY, false,
                    List.of(field("type", "类型", Type.TEXT, 100), field("sku", "商品编号", Type.TEXT, 120),
                            field("warehouse", "仓库", Type.TEXT, 120), field("quantity", "数量", Type.INT, 70),
                            field("reference", "单据", Type.TEXT, 130), field("peer", "对方仓", Type.TEXT, 120)),
                    repo -> repo.ledger().stream().map(view -> {
                        var row = row();
                        row.put("type", view.type()); row.put("sku", view.sku()); row.put("warehouse", view.warehouse());
                        row.put("quantity", view.quantity()); row.put("reference", view.reference());
                        row.put("peer", view.peer());
                        return row;
                    }).toList()),
            dataset("inventory-valuation", "库存估值", "按当前单位成本计算库存金额；需要成本权限。", Center.INVENTORY, true,
                    List.of(field("sku", "商品编号", Type.TEXT, 120), field("name", "商品名称", Type.TEXT, 140),
                            field("warehouse", "仓库", Type.TEXT, 120), field("physical", "实物数量", Type.INT, 80),
                            field("unitCost", "单位成本", Type.MONEY, 95), field("costValue", "成本金额", Type.MONEY, 110)),
                    repo -> repo.stock().stream().map(s -> {
                        var row = row();
                        row.put("sku", s.sku()); row.put("name", s.name()); row.put("warehouse", s.warehouse().title);
                        row.put("physical", s.physical()); row.put("unitCost", s.unitCost());
                        row.put("costValue", s.unitCost() == null ? BigDecimal.ZERO
                                : s.unitCost().multiply(BigDecimal.valueOf(s.physical())));
                        return row;
                    }).toList()),
            dataset("inventory-turnover", "库存周转", "出库数量与期末结存推算的周转率与周转天数。", Center.INVENTORY, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 120), field("name", "商品名称", Type.TEXT, 140),
                            field("warehouse", "仓库", Type.TEXT, 120), field("outQty", "出库数量", Type.INT, 80),
                            field("closing", "期末结存", Type.INT, 80), field("turnover", "周转率", Type.DECIMAL, 80),
                            field("days", "周转天数", Type.DECIMAL, 85)),
                    ReportDatasets::turnoverRows),
            dataset("inventory-anomaly", "库存异常", "低库存、质量隔离与待检库存清单。", Center.INVENTORY, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 120), field("name", "商品名称", Type.TEXT, 140),
                            field("warehouse", "仓库", Type.TEXT, 120), field("available", "可用", Type.INT, 60),
                            field("kind", "异常类型", Type.TEXT, 90), field("detail", "说明", Type.TEXT, 160)),
                    repo -> {
                        var rows = new ArrayList<LinkedHashMap<String, Object>>();
                        for (var s : repo.stock()) {
                            if (s.available() < 16) {
                                var row = row();
                                row.put("sku", s.sku()); row.put("name", s.name());
                                row.put("warehouse", s.warehouse().title); row.put("available", s.available());
                                row.put("kind", "低库存"); row.put("detail", "可用数量低于 16 件补货阈值");
                                rows.add(row);
                            }
                            if (s.damaged() + s.unsaleable() > 0) {
                                var row = row();
                                row.put("sku", s.sku()); row.put("name", s.name());
                                row.put("warehouse", s.warehouse().title); row.put("available", s.available());
                                row.put("kind", "质量隔离");
                                row.put("detail", "破损 " + s.damaged() + " 件，不可售 " + s.unsaleable() + " 件");
                                rows.add(row);
                            }
                            if (s.inspection() > 0) {
                                var row = row();
                                row.put("sku", s.sku()); row.put("name", s.name());
                                row.put("warehouse", s.warehouse().title); row.put("available", s.available());
                                row.put("kind", "待检"); row.put("detail", "待检 " + s.inspection() + " 件");
                                rows.add(row);
                            }
                        }
                        return rows;
                    }),
            dataset("funds-accounts", "资金账户", "演示经营账户的期初、收支与当前余额。", Center.FUNDS, false,
                    List.of(field("account", "账户", Type.TEXT, 150), field("opening", "期初余额", Type.MONEY, 110),
                            field("inflow", "收入合计", Type.MONEY, 110), field("outflow", "支出合计", Type.MONEY, 110),
                            field("balance", "当前余额", Type.MONEY, 110)),
                    repo -> {
                        var flows = repo.funds();
                        BigDecimal inflow = flows.stream().map(FundFlow::amount).filter(a -> a.signum() > 0)
                                .reduce(BigDecimal.ZERO, BigDecimal::add);
                        BigDecimal outflow = flows.stream().map(FundFlow::amount).filter(a -> a.signum() < 0)
                                .reduce(BigDecimal.ZERO, BigDecimal::add).abs();
                        BigDecimal balance = repo.accountBalance();
                        var row = row();
                        row.put("account", "DEMO · 经营账户"); row.put("opening", balance.subtract(inflow).add(outflow));
                        row.put("inflow", inflow); row.put("outflow", outflow); row.put("balance", balance);
                        return List.of(row);
                    }),
            dataset("funds-flows", "资金流水", "当前可见的资金收付流水。", Center.FUNDS, false,
                    List.of(field("id", "流水号", Type.TEXT, 120), field("account", "账户", Type.TEXT, 140),
                            field("item", "关联单据", Type.TEXT, 120), field("amount", "金额", Type.MONEY, 110),
                            field("description", "说明", Type.TEXT, 160)),
                    repo -> repo.funds().stream().map(f -> {
                        var row = row();
                        row.put("id", f.id()); row.put("account", f.account()); row.put("item", f.item());
                        row.put("amount", f.amount()); row.put("description", f.description());
                        return row;
                    }).toList()),
            dataset("funds-settlements", "收付款", "按方向拆分的收款与付款流水。", Center.FUNDS, false,
                    List.of(field("id", "流水号", Type.TEXT, 120), field("kind", "类型", Type.TEXT, 80),
                            field("account", "账户", Type.TEXT, 140), field("amount", "金额", Type.MONEY, 110),
                            field("description", "说明", Type.TEXT, 160)),
                    repo -> repo.funds().stream().map(f -> {
                        var row = row();
                        row.put("id", f.id()); row.put("kind", f.amount().signum() >= 0 ? "收款" : "付款");
                        row.put("account", f.account()); row.put("amount", f.amount().abs());
                        row.put("description", f.description());
                        return row;
                    }).toList()),
            dataset("funds-writeoff", "核销明细", "往来单据的原始金额、已核销与未结金额。", Center.FUNDS, false,
                    List.of(field("id", "单据", Type.TEXT, 120), field("party", "往来单位", Type.TEXT, 140),
                            field("kind", "类型", Type.TEXT, 80), field("original", "原始金额", Type.MONEY, 110),
                            field("settled", "已核销", Type.MONEY, 110), field("remaining", "未结金额", Type.MONEY, 110),
                            field("progress", "核销进度", Type.DECIMAL, 90)),
                    repo -> repo.openItems().stream().map(i -> {
                        var row = row();
                        BigDecimal settled = i.original().subtract(i.remaining());
                        row.put("id", i.id()); row.put("party", i.party());
                        row.put("kind", i.receivable() ? "应收" : "应付"); row.put("original", i.original());
                        row.put("settled", settled); row.put("remaining", i.remaining());
                        row.put("progress", i.original().signum() == 0 ? BigDecimal.ZERO
                                : settled.multiply(BigDecimal.valueOf(100)).divide(i.original(), 2, RoundingMode.HALF_UP));
                        return row;
                    }).toList()),
            dataset("funds-unallocated", "未分配金额", "预收预付款中尚未使用的金额。", Center.FUNDS, false,
                    List.of(field("id", "单据", Type.TEXT, 120), field("party", "往来单位", Type.TEXT, 140),
                            field("type", "类型", Type.TEXT, 80), field("amount", "金额", Type.MONEY, 110),
                            field("unused", "未使用", Type.MONEY, 110)),
                    repo -> repo.prepayments().stream().map(p -> {
                        var row = row();
                        row.put("id", p.id()); row.put("party", p.party()); row.put("type", p.type());
                        row.put("amount", p.amount()); row.put("unused", p.unused());
                        return row;
                    }).toList()),
            dataset("party-ar", "客户应收", "客户应收单据的开票日期与未收金额。", Center.FUNDS, false,
                    List.of(field("id", "单据", Type.TEXT, 120), field("party", "客户", Type.TEXT, 140),
                            field("date", "开票日期", Type.DATE, 110), field("original", "原始金额", Type.MONEY, 110),
                            field("remaining", "未收金额", Type.MONEY, 110)),
                    repo -> repo.openItems().stream().filter(OpenItem::receivable).map(i -> {
                        var row = row();
                        row.put("id", i.id()); row.put("party", i.party()); row.put("date", i.date());
                        row.put("original", i.original()); row.put("remaining", i.remaining());
                        return row;
                    }).toList()),
            dataset("party-ap", "供应商应付", "供应商应付单据的开票日期与未付金额。", Center.FUNDS, false,
                    List.of(field("id", "单据", Type.TEXT, 120), field("party", "供应商", Type.TEXT, 140),
                            field("date", "开票日期", Type.DATE, 110), field("original", "原始金额", Type.MONEY, 110),
                            field("remaining", "未付金额", Type.MONEY, 110)),
                    repo -> repo.openItems().stream().filter(i -> !i.receivable()).map(i -> {
                        var row = row();
                        row.put("id", i.id()); row.put("party", i.party()); row.put("date", i.date());
                        row.put("original", i.original()); row.put("remaining", i.remaining());
                        return row;
                    }).toList()),
            dataset("party-aging", "账龄分析", "按合成开票日期计算账龄天数与区间。", Center.FUNDS, false,
                    List.of(field("id", "单据", Type.TEXT, 120), field("party", "往来单位", Type.TEXT, 140),
                            field("kind", "类型", Type.TEXT, 80), field("remaining", "未结金额", Type.MONEY, 110),
                            field("ageDays", "账龄天数", Type.INT, 85), field("bucket", "账龄区间", Type.TEXT, 90)),
                    repo -> repo.openItems().stream().map(i -> {
                        var row = row();
                        int age = Math.max(0, i.ageDays());
                        row.put("id", i.id()); row.put("party", i.party());
                        row.put("kind", i.receivable() ? "应收" : "应付"); row.put("remaining", i.remaining());
                        row.put("ageDays", age); row.put("bucket", bucket(age));
                        return row;
                    }).toList()),
            dataset("party-summary", "往来单位汇总", "按往来单位汇总应收、应付未结与单据数。", Center.FUNDS, false,
                    List.of(field("party", "往来单位", Type.TEXT, 160), field("arOpen", "应收未结", Type.MONEY, 120),
                            field("apOpen", "应付未结", Type.MONEY, 120), field("count", "单据数", Type.INT, 80)),
                    ReportDatasets::partyRows),
            dataset("safety-stock", "安全库存分析", "三模型安全库存、当前库存与差距。", Center.DECISIONS, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("warehouse", "仓库", Type.TEXT, 110),
                            field("model", "模型", Type.TEXT, 175), field("service", "服务水平", Type.DECIMAL, 80),
                            field("mean", "日均需求", Type.DECIMAL, 80), field("sigma", "需求标准差", Type.DECIMAL, 90),
                            field("lead", "提前期", Type.INT, 70), field("safety", "安全库存", Type.INT, 80),
                            field("onHand", "现有", Type.INT, 70), field("gap", "差距", Type.INT, 70)),
                    repo -> rows(repo, "safety-stock")),
            dataset("replenishment", "补货建议", "库存位置、补货点与建议采购量。", Center.DECISIONS, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("warehouse", "仓库", Type.TEXT, 110),
                            field("position", "库存位置", Type.INT, 80), field("rop", "补货点", Type.INT, 75),
                            field("safety", "安全库存", Type.INT, 80), field("quantity", "建议数量", Type.INT, 85),
                            field("capital", "预计金额", Type.MONEY, 100), field("priority", "优先级", Type.TEXT, 90),
                            field("supplier", "供应商", Type.TEXT, 135), field("lead", "提前期", Type.INT, 70)),
                    repo -> rows(repo, "replenishment")),
            dataset("forecast", "需求预测", "自动选择的预测模型、未来 30 天总量与回测误差。", Center.DECISIONS, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("warehouse", "仓库", Type.TEXT, 110),
                            field("model", "模型", Type.TEXT, 120), field("horizon", "预测期", Type.INT, 70),
                            field("daily", "日均预测", Type.DECIMAL, 85), field("total", "预测总量", Type.INT, 80),
                            field("mae", "MAE", Type.DECIMAL, 75), field("wape", "WAPE", Type.DECIMAL, 75),
                            field("bias", "Bias", Type.DECIMAL, 75), field("sufficiency", "数据可信度", Type.TEXT, 160)),
                    repo -> rows(repo, "forecast")),
            dataset("forecast-error", "预测误差", "各模型滚动回测的 MAE/WAPE/Bias 对比。", Center.DECISIONS, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("warehouse", "仓库", Type.TEXT, 110),
                            field("model", "模型", Type.TEXT, 120), field("mae", "MAE", Type.DECIMAL, 75),
                            field("wape", "WAPE", Type.DECIMAL, 75), field("bias", "Bias", Type.DECIMAL, 75),
                            field("points", "验证点", Type.INT, 70)),
                    repo -> rows(repo, "forecast-error")),
            dataset("transfer", "多仓调拨建议", "来源盈余、目标缺口与调拨成本。", Center.DECISIONS, false,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("source", "来源仓", Type.TEXT, 115),
                            field("target", "目标仓", Type.TEXT, 115), field("quantity", "建议数量", Type.INT, 85),
                            field("surplus", "来源盈余", Type.INT, 80), field("shortage", "目标缺口", Type.INT, 80),
                            field("cost", "调拨成本", Type.MONEY, 95), field("priority", "优先级", Type.TEXT, 90)),
                    repo -> rows(repo, "transfer")),
            dataset("inventory-risk", "库存风险汇总", "12 类风险规则的证据与建议。", Center.DECISIONS, false,
                    List.of(field("id", "风险 ID", Type.TEXT, 190), field("sku", "商品编号", Type.TEXT, 115),
                            field("warehouse", "仓库", Type.TEXT, 110), field("type", "风险类型", Type.TEXT, 110),
                            field("severity", "等级", Type.TEXT, 70), field("evidence", "证据", Type.TEXT, 260),
                            field("action", "建议", Type.TEXT, 200)),
                    repo -> rows(repo, "inventory-risk")),
            dataset("inventory-capital", "库存资金占用", "按 SKU/仓库的库存金额与年化需求。", Center.DECISIONS, true,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("category", "商品分类", Type.TEXT, 100),
                            field("warehouse", "仓库", Type.TEXT, 110), field("physical", "实物数量", Type.INT, 80),
                            field("value", "库存金额", Type.MONEY, 110), field("turnover", "年化需求", Type.INT, 85)),
                    repo -> rows(repo, "inventory-capital")),
            dataset("abc", "ABC 分类", "按库存金额累计占比的 ABC 分级。", Center.DECISIONS, true,
                    List.of(field("sku", "商品编号", Type.TEXT, 115), field("category", "商品分类", Type.TEXT, 100),
                            field("value", "库存金额", Type.MONEY, 110), field("share", "占比", Type.DECIMAL, 75),
                            field("cumulative", "累计占比", Type.DECIMAL, 85), field("grade", "ABC", Type.TEXT, 60)),
                    repo -> rows(repo, "abc"))
    );

    static Dataset byId(String id) {
        return ALL.stream().filter(d -> d.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("请选择有效的数据集。"));
    }

    /** 当前身份可访问的数据集；成本类数据集对无 COST 权限身份整体隐藏。 */
    static List<Dataset> visible(SyntheticBusinessRepository repo) {
        return ALL.stream().filter(d -> repo.readable(d.center()))
                .filter(d -> !d.requiresCost() || repo.costsVisible()).toList();
    }

    static List<Field> visibleFields(Dataset dataset, SyntheticBusinessRepository repo) {
        return dataset.fields().stream().filter(f -> !f.requiresCost() || repo.costsVisible()).toList();
    }

    private static Field field(String key, String label, Type type, double width) {
        return new Field(key, label, type, width, false);
    }

    private static Field costField(String key, String label, Type type, double width) {
        return new Field(key, label, type, width, true);
    }

    private static Dataset dataset(String id, String title, String description, Center center,
                                   boolean requiresCost, List<Field> fields,
                                   Function<SyntheticBusinessRepository, List<LinkedHashMap<String, Object>>> loader) {
        return new Dataset(id, title, description, center, requiresCost, fields, loader);
    }

    private static LinkedHashMap<String, Object> row() { return new LinkedHashMap<>(); }

    private static List<LinkedHashMap<String, Object>> rows(SyntheticBusinessRepository repo, String dataset) {
        return new DecisionEngine(repo).datasetRows(dataset, DecisionEngine.DEFAULT_SERVICE).stream()
                .map(DecisionEngine.DatasetRow::values).toList();
    }

    private static String bucket(int age) {
        if (age <= 30) return "0-30 天";
        if (age <= 60) return "31-60 天";
        if (age <= 90) return "61-90 天";
        return "90 天以上";
    }

    private static List<LinkedHashMap<String, Object>> flowRows(SyntheticBusinessRepository repo) {
        var stock = repo.stock();
        var moves = repo.ledger();
        var rows = new ArrayList<LinkedHashMap<String, Object>>();
        for (var s : stock) {
            int in = moves.stream().filter(m -> m.sku().equals(s.sku()) && m.warehouse().equals(s.warehouse().title))
                    .mapToInt(m -> Math.max(0, m.quantity())).sum();
            int out = moves.stream().filter(m -> m.sku().equals(s.sku()) && m.warehouse().equals(s.warehouse().title))
                    .mapToInt(m -> Math.max(0, -m.quantity())).sum();
            var row = row();
            row.put("sku", s.sku()); row.put("name", s.name()); row.put("warehouse", s.warehouse().title);
            row.put("inQty", in); row.put("outQty", out); row.put("net", in - out);
            row.put("closing", s.physical());
            rows.add(row);
        }
        return rows;
    }

    private static List<LinkedHashMap<String, Object>> turnoverRows(SyntheticBusinessRepository repo) {
        var stock = repo.stock();
        var moves = repo.ledger();
        var rows = new ArrayList<LinkedHashMap<String, Object>>();
        for (var s : stock) {
            int out = moves.stream().filter(m -> m.sku().equals(s.sku()) && m.warehouse().equals(s.warehouse().title))
                    .mapToInt(m -> Math.max(0, -m.quantity())).sum();
            int closing = s.physical();
            BigDecimal turnover = closing == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(out).divide(BigDecimal.valueOf(closing), 2, RoundingMode.HALF_UP);
            BigDecimal days = out == 0 || closing == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(365L * closing).divide(BigDecimal.valueOf(out), 2, RoundingMode.HALF_UP);
            var row = row();
            row.put("sku", s.sku()); row.put("name", s.name()); row.put("warehouse", s.warehouse().title);
            row.put("outQty", out); row.put("closing", closing); row.put("turnover", turnover); row.put("days", days);
            rows.add(row);
        }
        return rows;
    }

    private static List<LinkedHashMap<String, Object>> partyRows(SyntheticBusinessRepository repo) {
        var groups = new LinkedHashMap<String, BigDecimal[]>();
        var counts = new LinkedHashMap<String, Integer>();
        for (var item : repo.openItems()) {
            var values = groups.computeIfAbsent(item.party(), unused -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            if (item.remaining().signum() > 0) {
                int index = item.receivable() ? 0 : 1;
                values[index] = values[index].add(item.remaining());
            }
            counts.merge(item.party(), 1, Integer::sum);
        }
        var rows = new ArrayList<LinkedHashMap<String, Object>>();
        var order = new ArrayList<>(groups.keySet());
        order.sort(Comparator.naturalOrder());
        for (var party : order) {
            var row = row();
            row.put("party", party); row.put("arOpen", groups.get(party)[0]);
            row.put("apOpen", groups.get(party)[1]); row.put("count", counts.getOrDefault(party, 0));
            rows.add(row);
        }
        return rows;
    }
}

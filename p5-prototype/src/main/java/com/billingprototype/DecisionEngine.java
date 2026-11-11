package com.billingprototype;

import static com.billingprototype.Model.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * P5-R10 智能库存决策服务：风险诊断、安全库存、补货计划、多仓调拨与资金分析。
 * 全部基于 DecisionData 的确定性合成输入；不接触正式业务、不生成正式单据。
 */
final class DecisionEngine {
    static final double DEFAULT_SERVICE = 0.95;
    static final BigDecimal DEFAULT_BUDGET = new BigDecimal("100000");
    static final int WAREHOUSE_CAPACITY = 2000;
    static final int REVIEW_PERIOD = 7;
    static final BigDecimal TRANSFER_UNIT_COST = new BigDecimal("1.50");

    private final SyntheticBusinessRepository repo;
    private final DecisionData.Input input;

    DecisionEngine(SyntheticBusinessRepository repo) {
        this.repo = repo;
        this.input = DecisionData.build(repo);
    }

    DecisionData.Input input() { return input; }

    record SafetyRow(DecisionData.Profile profile, DecisionMath.SafetyStockResult result) {
        int gap() { return result.suggested() - profile.onHand(); }
        int reorderPoint() { return DecisionMath.reorderPoint(result.meanDaily(), profile.leadDays(), result.suggested()); }
    }

    List<SafetyRow> safetyStock(double serviceLevel) {
        var rows = new ArrayList<SafetyRow>();
        for (var profile : input.profiles()) {
            rows.add(new SafetyRow(profile, DecisionMath.safetyStock(input.series(profile), serviceLevel,
                    profile.leadDays(), profile.leadSigma(), null)));
        }
        return rows;
    }

    record Risk(String id, String sku, Warehouse warehouse, String type, String severity, String evidence,
                String threshold, String action, String related, boolean requiresCost) {}

    List<Risk> risks(double serviceLevel) {
        var rows = new ArrayList<Risk>();
        var safety = new LinkedHashMap<String, SafetyRow>();
        for (var row : safetyStock(serviceLevel)) safety.put(DecisionData.Input.key(row.profile()), row);
        for (var row : safety.values()) {
            var p = row.profile();
            var s = row.result();
            int[] series = input.series(p);
            double mean = s.meanDaily();
            String key = DecisionData.Input.key(p);
            if (p.onHand() < s.suggested()) {
                double gap = (s.suggested() - p.onHand()) / (double) Math.max(1, s.suggested());
                rows.add(risk("LOW-SAFETY", p, gap >= 0.5 ? "紧急" : gap >= 0.25 ? "重要" : "一般",
                        "当前 " + p.onHand() + " 件，低于建议安全库存 " + s.suggested() + " 件",
                        "安全库存模型 " + s.model(), "安排补货或由盈余仓调拨。", "补货建议", false));
            }
            int leadDemand = (int) Math.ceil(mean * p.leadDays());
            if (p.inventoryPosition() < leadDemand) {
                rows.add(risk("STOCKOUT", p, p.inventoryPosition() * 2 < leadDemand ? "紧急" : "重要",
                        "库存位置 " + p.inventoryPosition() + " 件，低于提前期需求 " + leadDemand + " 件",
                        "提前期 " + p.leadDays() + " 天 × 日均 " + String.format("%.1f", mean),
                        "立即补货或调拨，并复核供应商交期。", "需求预测", false));
            }
            int overTarget = (int) Math.ceil(mean * (p.leadDays() + REVIEW_PERIOD)) + s.suggested();
            if (p.onHand() > overTarget * 2 && p.onHand() > 40) {
                rows.add(risk("OVERSTOCK", p, p.onHand() > overTarget * 3 ? "重要" : "一般",
                        "当前 " + p.onHand() + " 件，超过目标库存 " + overTarget + " 件的两倍",
                        "目标库存 = 日均 ×（提前期+复核期）+ 安全库存", "促销、调拨或暂停补货。", "多仓优化", false));
            }
            if (DecisionMath.sum(java.util.Arrays.copyOfRange(series, 305, 365)) == 0 && p.onHand() > 0) {
                rows.add(risk("SLOW-MOVING", p, p.onHand() >= 30 ? "重要" : "一般",
                        "近 60 天需求为 0，仍有库存 " + p.onHand() + " 件", "连续 60 天零需求",
                        "评估清仓、调拨或组合销售。", "库存资金", false));
            }
            double annualOut = DecisionMath.sum(series);
            double turnover = p.physical() == 0 ? 0 : annualOut / Math.max(1, p.physical());
            if (turnover < 1.0 && p.physical() > 20) {
                rows.add(risk("TURNOVER", p, turnover < 0.4 ? "重要" : "一般",
                        "年化周转 " + String.format("%.2f", turnover) + " 次", "周转率 < 1 次/年",
                        "检查滞销原因并优化采购节奏。", "库存资金", false));
            }
            if (p.inspection() >= 10 || (mean > 0 && p.inspection() > mean * 10)) {
                rows.add(risk("INSPECTION", p, "一般", "待检 " + p.inspection() + " 件",
                        "待检 >= 10 件或超过 10 天需求", "优先质检后转为可用。", "库存流水", false));
            }
            double unsaleableShare = p.physical() == 0 ? 0
                    : (p.damaged() + p.unsaleable()) / (double) p.physical();
            if (unsaleableShare > 0.10) {
                rows.add(risk("UNSALEABLE", p, unsaleableShare > 0.25 ? "重要" : "一般",
                        "不可售占比 " + DecisionData.percent(unsaleableShare), "不可售占比 > 10%",
                        "质量处置并复盘供应商。", "退货与质量", false));
            }
            if (p.incoming() > Math.max(1, mean * p.leadDays()) * 3) {
                rows.add(risk("IN-TRANSIT", p, "一般", "在途/未交付 " + p.incoming() + " 件",
                        "未交付采购 > 3 倍提前期需求", "核对交期，避免重复采购。", "采购订单", false));
            }
            if (repo.costsVisible()) {
                var baseline = baselineCost(p);
                if (baseline != null && baseline.signum() > 0 && p.unitCost() != null) {
                    BigDecimal change = p.unitCost().subtract(baseline)
                            .divide(baseline, 4, RoundingMode.HALF_UP);
                    if (change.compareTo(new BigDecimal("0.15")) > 0) {
                        rows.add(risk("PRICE-UP", p, change.compareTo(new BigDecimal("0.40")) > 0 ? "重要" : "一般",
                                "现价 " + p.unitCost() + "，基线 " + baseline + "，上涨 "
                                        + DecisionData.percent(change.doubleValue()),
                                "采购价较基线上涨 > 15%", "复核采购价与替代供应商。", "采购订单", true));
                    }
                }
            }
            int recent = DecisionMath.sum(java.util.Arrays.copyOfRange(series, 335, 365));
            int previous = DecisionMath.sum(java.util.Arrays.copyOfRange(series, 305, 335));
            if (previous > 0) {
                double growth = (recent - previous) / (double) previous;
                if (Math.abs(growth) > 0.5) {
                    rows.add(risk("DEMAND-SHIFT", p, Math.abs(growth) > 1.0 ? "重要" : "一般",
                            "近 30 天需求 " + recent + " 件，前 30 天 " + previous + " 件（"
                                    + DecisionData.percent(growth) + "）",
                            "需求环比变化 > 50%", growth > 0 ? "提前备货并复核安全库存。" : "控制采购节奏。",
                            "需求预测", false));
                }
            }
        }
        addConcentration(rows);
        addBalance(rows, safety);
        rows.sort(Comparator.comparing((Risk r) -> severityRank(r.severity()))
                .thenComparing(Risk::type).thenComparing(Risk::sku));
        return rows;
    }

    private BigDecimal baselineCost(DecisionData.Profile p) {
        if (p.unitCost() == null) return null;
        if (repo.scenario() == DemoScenario.PRICE_SURGE && DecisionData.knownSku(p.sku())) {
            return p.unitCost().divide(new BigDecimal("1.60"), 2, RoundingMode.HALF_UP);
        }
        return p.unitCost();
    }

    private void addConcentration(List<Risk> rows) {
        if (!repo.costsVisible()) return;
        var valueBySku = new LinkedHashMap<String, BigDecimal>();
        BigDecimal total = BigDecimal.ZERO;
        for (var p : input.profiles()) {
            if (p.unitCost() == null) continue;
            BigDecimal value = p.unitCost().multiply(BigDecimal.valueOf(p.physical()));
            valueBySku.merge(p.sku(), value, BigDecimal::add);
            total = total.add(value);
        }
        if (total.signum() <= 0) return;
        for (var entry : valueBySku.entrySet()) {
            double share = entry.getValue().divide(total, 4, RoundingMode.HALF_UP).doubleValue();
            if (share > 0.40) {
                var first = input.profiles().stream().filter(p -> p.sku().equals(entry.getKey())).findFirst().orElseThrow();
                rows.add(risk("CONCENTRATION", first, "一般",
                        "SKU " + entry.getKey() + " 占总库存金额 " + DecisionData.percent(share),
                        "单一 SKU 金额占比 > 40%", "分散库存结构，评估替代与周转。", "库存资金", true));
            }
        }
    }

    private void addBalance(List<Risk> rows, LinkedHashMap<String, SafetyRow> safety) {
        var bySku = new LinkedHashMap<String, List<SafetyRow>>();
        for (var row : safety.values()) bySku.computeIfAbsent(row.profile().sku(), unused -> new ArrayList<>()).add(row);
        for (var entry : bySku.entrySet()) {
            if (entry.getValue().size() < 2) continue;
            var a = entry.getValue().get(0);
            var b = entry.getValue().get(1);
            int max = Math.max(a.profile().onHand(), b.profile().onHand());
            int min = Math.min(a.profile().onHand(), b.profile().onHand());
            if (max >= Math.max(30, min * 4) && min < a.result().suggested()) {
                rows.add(risk("IMBALANCE", a.profile(), "重要",
                        a.profile().warehouse().title + " 与 " + b.profile().warehouse().title
                                + " 库存比超过 4 倍（" + max + " / " + min + "）",
                        "同 SKU 跨仓差异 > 4 倍且低仓低于安全库存", "生成调拨建议。", "多仓优化", false));
            }
        }
    }

    private static Risk risk(String type, DecisionData.Profile p, String severity, String evidence,
                             String threshold, String action, String related, boolean requiresCost) {
        return new Risk("RISK-" + type + "-" + p.sku() + "-" + p.warehouse().name(), p.sku(), p.warehouse(),
                type, severity, evidence, threshold, action, related, requiresCost);
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case "紧急" -> 0;
            case "重要" -> 1;
            case "一般" -> 2;
            default -> 3;
        };
    }

    record Replenishment(DecisionData.Profile profile, int safety, int reorderPoint, int target, int position,
                         int quantity, BigDecimal unitCost, BigDecimal capital, String supplier,
                         int leadDays, String priority, String note) {}

    record ReplenishmentPlan(List<Replenishment> rows, BigDecimal budget, BigDecimal totalCapital,
                             boolean withinBudget, int overflowCount) {}

    ReplenishmentPlan replenishment(double serviceLevel) {
        var rows = new ArrayList<Replenishment>();
        BigDecimal budget = DEFAULT_BUDGET;
        BigDecimal total = BigDecimal.ZERO;
        int overflow = 0;
        for (var safety : safetyStock(serviceLevel)) {
            var p = safety.profile();
            var s = safety.result();
            double mean = s.meanDaily();
            int lead = p.leadDays();
            int rop = DecisionMath.reorderPoint(mean, lead, s.suggested());
            int target = (int) Math.ceil(mean * (lead + REVIEW_PERIOD)) + s.suggested();
            int ip = p.inventoryPosition();
            int capacityLeft = Math.max(0, WAREHOUSE_CAPACITY - p.physical() - p.incoming());
            int qty = ip < rop ? DecisionMath.purchaseQuantity(target, ip, p.moq(), p.pack()) : 0;
            String note = "";
            if (qty > capacityLeft) { qty = capacityLeft; note = "受仓库容量限制，建议数量被截断。"; }
            BigDecimal capital = qty == 0 || p.unitCost() == null ? null
                    : p.unitCost().multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
            if (capital != null) {
                total = total.add(capital);
                if (total.compareTo(budget) > 0) { overflow++; }
            }
            String priority = qty == 0 ? "暂不补货" : ip < s.suggested() ? "紧急补货"
                    : ip < rop ? "高优先级" : "普通补货";
            rows.add(new Replenishment(p, s.suggested(), rop, target, ip, qty, p.unitCost(), capital,
                    p.supplier(), lead, priority, note));
        }
        rows.sort(Comparator.comparing((Replenishment r) -> switch (r.priority()) {
            case "紧急补货" -> 0;
            case "高优先级" -> 1;
            case "普通补货" -> 2;
            default -> 3;
        }).thenComparing(r -> r.profile().sku()));
        return new ReplenishmentPlan(rows, budget, total, total.compareTo(budget) <= 0, overflow);
    }

    record Transfer(String sku, Warehouse source, Warehouse target, int quantity, int sourceSurplus,
                    int targetShortage, int leadDays, BigDecimal transferCost, BigDecimal purchaseCost,
                    String priority, String reason) {}

    List<Transfer> transfers(double serviceLevel, int maxTransferDays) {
        var safety = new LinkedHashMap<String, SafetyRow>();
        for (var row : safetyStock(serviceLevel)) safety.put(DecisionData.Input.key(row.profile()), row);
        var suggestions = new ArrayList<Transfer>();
        var bySku = new LinkedHashMap<String, List<SafetyRow>>();
        for (var row : safety.values()) bySku.computeIfAbsent(row.profile().sku(), unused -> new ArrayList<>()).add(row);
        for (var entry : bySku.entrySet()) {
            for (var source : entry.getValue()) {
                int surplus = surplus(source);
                if (surplus <= 0) continue;
                for (var target : entry.getValue()) {
                    if (source == target) continue;
                    int shortage = shortage(target);
                    if (shortage <= 0) continue;
                    int qty = Math.min(surplus, shortage);
                    qty = qty / source.profile().pack() * source.profile().pack();
                    if (qty <= 0) continue;
                    if (qty > source.profile().onHand() - source.result().suggested()) continue;
                    int days = Math.max(1, maxTransferDays);
                    BigDecimal transferCost = TRANSFER_UNIT_COST.multiply(BigDecimal.valueOf(qty))
                            .setScale(2, RoundingMode.HALF_UP);
                    BigDecimal purchaseCost = target.profile().unitCost() == null ? null
                            : target.profile().unitCost().multiply(BigDecimal.valueOf(qty))
                            .setScale(2, RoundingMode.HALF_UP);
                    String priority = shortage >= target.result().suggested() ? "高优先级" : "普通";
                    suggestions.add(new Transfer(source.profile().sku(), source.profile().warehouse(),
                            target.profile().warehouse(), qty, surplus, shortage, days,
                            transferCost, purchaseCost, priority,
                            "来源仓可调出 " + surplus + " 件，目标仓缺口 " + shortage
                                    + " 件；调拨后来源仓保留安全库存。"));
                    break;
                }
            }
        }
        suggestions.sort(Comparator.comparing(Transfer::priority).thenComparing(Transfer::sku));
        return suggestions;
    }

    private int surplus(SafetyRow row) {
        var p = row.profile();
        double mean = row.result().meanDaily();
        int target = (int) Math.ceil(mean * (p.leadDays() + REVIEW_PERIOD)) + row.result().suggested();
        int surplus = p.onHand() - Math.max(target, row.result().suggested());
        return Math.max(0, surplus);
    }

    private int shortage(SafetyRow row) {
        return Math.max(0, row.reorderPoint() - row.profile().inventoryPosition());
    }

    record AbcRow(String sku, String category, BigDecimal value, double share, double cumulative, String grade) {}

    record CapitalAnalysis(BigDecimal totalValue, BigDecimal deadValue, BigDecimal unsaleableValue,
                           BigDecimal incomingValue, double annualTurnover, double turnoverDays,
                           BigDecimal top1Share, BigDecimal top5Share, BigDecimal capitalNeeded,
                           BigDecimal transferCost, BigDecimal purchaseAlternative,
                           List<AbcRow> abc, boolean costsAvailable) {}

    CapitalAnalysis capital(double serviceLevel) {
        if (!repo.costsVisible()) throw new SecurityException("当前演示身份无 COST 权限，不能查看资金分析。");
        BigDecimal total = BigDecimal.ZERO, dead = BigDecimal.ZERO, unsaleable = BigDecimal.ZERO;
        BigDecimal incomingValue = BigDecimal.ZERO;
        var bySku = new LinkedHashMap<String, BigDecimal>();
        int annualUnits = 0;
        BigDecimal annualValue = BigDecimal.ZERO;
        for (var p : input.profiles()) {
            if (p.unitCost() == null) continue;
            BigDecimal value = p.unitCost().multiply(BigDecimal.valueOf(p.physical()));
            total = total.add(value);
            bySku.merge(p.sku(), value, BigDecimal::add);
            unsaleable = unsaleable.add(p.unitCost().multiply(BigDecimal.valueOf(p.damaged() + p.unsaleable())));
            incomingValue = incomingValue.add(p.unitCost().multiply(BigDecimal.valueOf(p.incoming())));
            int[] series = input.series(p);
            int annual = DecisionMath.sum(series);
            annualUnits += annual;
            annualValue = annualValue.add(p.unitCost().multiply(BigDecimal.valueOf(annual)));
            if (DecisionMath.sum(java.util.Arrays.copyOfRange(series, 305, 365)) == 0) {
                dead = dead.add(value);
            }
        }
        double turnover = total.signum() == 0 ? 0 : annualValue.doubleValue() / total.doubleValue();
        double days = turnover <= 0 ? 0 : 365 / turnover;
        var sorted = bySku.entrySet().stream()
                .sorted((a, b) -> b.getValue().compareTo(a.getValue())).toList();
        var abc = new ArrayList<AbcRow>();
        double cumulative = 0;
        for (var entry : sorted) {
            double share = total.signum() == 0 ? 0 : entry.getValue().doubleValue() / total.doubleValue();
            cumulative += share;
            String grade = cumulative <= 0.70 ? "A" : cumulative <= 0.90 ? "B" : "C";
            abc.add(new AbcRow(entry.getKey(), DecisionData.category(entry.getKey()), entry.getValue(),
                    share, cumulative, grade));
        }
        BigDecimal top1 = sorted.isEmpty() || total.signum() == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(sorted.get(0).getValue().doubleValue() / total.doubleValue());
        BigDecimal top5 = BigDecimal.ZERO;
        for (int i = 0; i < Math.min(5, sorted.size()); i++) {
            top5 = top5.add(sorted.get(i).getValue());
        }
        top5 = total.signum() == 0 ? BigDecimal.ZERO
                : top5.divide(total, 4, RoundingMode.HALF_UP);
        var plan = replenishment(serviceLevel);
        var transfers = transfers(serviceLevel, 2);
        BigDecimal transferCost = transfers.stream().map(Transfer::transferCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal purchaseAlternative = transfers.stream().map(Transfer::purchaseCost)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CapitalAnalysis(total, dead, unsaleable, incomingValue, turnover, days,
                top1, top5, plan.totalCapital(), transferCost, purchaseAlternative, abc, true);
    }

    // ---------- 决策报表数据集的行 ----------

    record DatasetRow(String dataset, LinkedHashMap<String, Object> values) {}

    List<DatasetRow> datasetRows(String dataset, double serviceLevel) {
        var rows = new ArrayList<DatasetRow>();
        switch (dataset) {
            case "safety-stock" -> {
                for (var row : safetyStock(serviceLevel)) {
                    var p = row.profile();
                    var s = row.result();
                    var values = row();
                    values.put("sku", p.sku()); values.put("warehouse", p.warehouse().title);
                    values.put("model", s.model()); values.put("service", dec(serviceLevel * 100));
                    values.put("mean", dec(s.meanDaily())); values.put("sigma", dec(s.sigmaDaily()));
                    values.put("lead", p.leadDays()); values.put("safety", s.suggested());
                    values.put("onHand", p.onHand()); values.put("gap", row.gap());
                    rows.add(new DatasetRow(dataset, values));
                }
            }
            case "replenishment" -> {
                for (var row : replenishment(serviceLevel).rows()) {
                    var p = row.profile();
                    var values = row();
                    values.put("sku", p.sku()); values.put("warehouse", p.warehouse().title);
                    values.put("position", row.position()); values.put("rop", row.reorderPoint());
                    values.put("safety", row.safety()); values.put("quantity", row.quantity());
                    values.put("capital", row.capital()); values.put("priority", row.priority());
                    values.put("supplier", row.supplier()); values.put("lead", row.leadDays());
                    rows.add(new DatasetRow(dataset, values));
                }
            }
            case "forecast" -> {
                for (var p : input.profiles()) {
                    var result = DecisionForecast.forecast(p.sku(), p.warehouse().title,
                            input.series(p), 30, "自动选择");
                    var values = row();
                    values.put("sku", p.sku()); values.put("warehouse", p.warehouse().title);
                    values.put("model", result.model()); values.put("horizon", 30);
                    values.put("daily", dec(result.dailyAverage())); values.put("total", result.total());
                    values.put("mae", dec(result.backtest().mae()));
                    values.put("wape", Double.isNaN(result.backtest().wape()) ? null : dec(result.backtest().wape() * 100));
                    values.put("bias", dec(result.backtest().bias()));
                    values.put("sufficiency", result.sufficiency());
                    rows.add(new DatasetRow(dataset, values));
                }
            }
            case "forecast-error" -> {
                for (var p : input.profiles()) {
                    int[] series = input.series(p);
                    for (var model : DecisionForecast.candidates(series)) {
                        var backtest = DecisionForecast.backtest(model, series);
                        if (!backtest.valid()) continue;
                        var values = row();
                        values.put("sku", p.sku()); values.put("warehouse", p.warehouse().title);
                        values.put("model", model); values.put("mae", dec(backtest.mae()));
                        values.put("wape", Double.isNaN(backtest.wape()) ? null : dec(backtest.wape() * 100));
                        values.put("bias", dec(backtest.bias())); values.put("points", backtest.points());
                        rows.add(new DatasetRow(dataset, values));
                    }
                }
            }
            case "transfer" -> {
                for (var transfer : transfers(serviceLevel, 2)) {
                    var values = row();
                    values.put("sku", transfer.sku()); values.put("source", transfer.source().title);
                    values.put("target", transfer.target().title); values.put("quantity", transfer.quantity());
                    values.put("surplus", transfer.sourceSurplus()); values.put("shortage", transfer.targetShortage());
                    values.put("cost", transfer.transferCost()); values.put("priority", transfer.priority());
                    rows.add(new DatasetRow(dataset, values));
                }
            }
            case "inventory-risk" -> {
                for (var risk : risks(serviceLevel)) {
                    var values = row();
                    values.put("id", risk.id()); values.put("sku", risk.sku());
                    values.put("warehouse", risk.warehouse().title); values.put("type", risk.type());
                    values.put("severity", risk.severity()); values.put("evidence", risk.evidence());
                    values.put("action", risk.action());
                    rows.add(new DatasetRow(dataset, values));
                }
            }
            case "inventory-capital" -> {
                var capital = capital(serviceLevel);
                for (var p : input.profiles()) {
                    if (p.unitCost() == null) continue;
                    var values = row();
                    values.put("sku", p.sku()); values.put("category", p.category());
                    values.put("warehouse", p.warehouse().title);
                    values.put("physical", p.physical());
                    values.put("value", p.unitCost().multiply(BigDecimal.valueOf(p.physical())));
                    values.put("turnover", DecisionMath.sum(input.series(p)));
                    rows.add(new DatasetRow(dataset, values));
                }
                var abc = row();
                abc.put("sku", "合计"); abc.put("category", "全部");
                abc.put("warehouse", "全部仓库"); abc.put("physical", 0);
                abc.put("value", capital.totalValue()); abc.put("turnover", 0);
                rows.add(new DatasetRow(dataset, abc));
            }
            case "abc" -> {
                for (var row : capital(serviceLevel).abc()) {
                    var values = row();
                    values.put("sku", row.sku()); values.put("category", row.category());
                    values.put("value", row.value()); values.put("share", dec(row.share() * 100));
                    values.put("cumulative", dec(row.cumulative() * 100)); values.put("grade", row.grade());
                    rows.add(new DatasetRow(dataset, values));
                }
            }
            default -> throw new IllegalArgumentException("未知决策数据集：" + dataset);
        }
        return rows;
    }

    private static LinkedHashMap<String, Object> row() { return new LinkedHashMap<>(); }

    private static BigDecimal dec(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}

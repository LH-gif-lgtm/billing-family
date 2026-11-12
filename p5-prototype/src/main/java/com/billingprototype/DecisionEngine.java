package com.billingprototype;

import static com.billingprototype.Model.*;

import com.billingmodern.inventory.InventoryIntelligence;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R12-02b：原型决策服务保留原有 UI/测试 API，但所有算法（安全库存、风险、
 * 补货、调拨、资金）委托共享 InventoryIntelligence；本类只做演示数据映射与
 * 预算聚合，不再包含独立业务公式。
 */
final class DecisionEngine {
    static final double DEFAULT_SERVICE = 0.95;
    static final BigDecimal DEFAULT_BUDGET = new BigDecimal("100000");
    static final int WAREHOUSE_CAPACITY = 2000;
    static final int REVIEW_PERIOD = 7;
    static final BigDecimal TRANSFER_UNIT_COST = new BigDecimal("1.50");

    private final SyntheticBusinessRepository repo;
    private final DecisionData.Input input;
    private final Map<String, InventoryIntelligence.Input> shared = new LinkedHashMap<>();

    DecisionEngine(SyntheticBusinessRepository repo) {
        this.repo = repo;
        this.input = DecisionData.build(repo);
        for (var profile : input.profiles()) {
            double priceChange = repo.scenario() == DemoScenario.PRICE_SURGE
                    && DecisionData.knownSku(profile.sku()) ? 0.60 : 0;
            shared.put(DecisionData.Input.key(profile), new InventoryIntelligence.Input(
                    profile.sku(), profile.warehouse().title, input.series(profile), profile.onHand(),
                    profile.incoming(), profile.leadDays(), profile.leadSigma(), profile.moq(),
                    profile.pack(), profile.unitCost(), profile.supplier(), profile.inspection(),
                    profile.damaged(), profile.unsaleable(), priceChange));
        }
    }

    DecisionData.Input input() { return input; }

    private InventoryIntelligence.Input shared(DecisionData.Profile profile) {
        return shared.get(DecisionData.Input.key(profile));
    }

    private List<InventoryIntelligence.Input> sharedInputs() {
        return input.profiles().stream().map(this::shared).toList();
    }

    record SafetyRow(DecisionData.Profile profile, DecisionMath.SafetyStockResult result) {
        int gap() { return result.suggested() - profile.onHand(); }
        int reorderPoint() {
            return DecisionMath.reorderPoint(result.meanDaily(), profile.leadDays(), result.suggested());
        }
    }

    List<SafetyRow> safetyStock(double serviceLevel) {
        var rows = new ArrayList<SafetyRow>();
        for (var profile : input.profiles()) {
            var result = InventoryIntelligence.safety(shared(profile), serviceLevel);
            rows.add(new SafetyRow(profile, new DecisionMath.SafetyStockResult(result.model(),
                    serviceLevel, result.z(), result.mean(), result.sigma(), profile.leadDays(),
                    profile.leadSigma(), result.suggested(), input.series(profile).length,
                    InventoryIntelligence.nonZero(input.series(profile)), result.sufficient(), result.note())));
        }
        return rows;
    }

    record Risk(String id, String sku, Warehouse warehouse, String type, String severity, String evidence,
                String threshold, String action, String related, boolean requiresCost) {}

    List<Risk> risks(double serviceLevel) {
        var rows = new ArrayList<Risk>();
        for (var risk : InventoryIntelligence.risks(sharedInputs(), serviceLevel, repo.costsVisible())) {
            var profile = input.profiles().stream().filter(p -> p.sku().equals(risk.sku())
                    && p.warehouse().title.equals(risk.warehouse())).findFirst().orElseThrow();
            rows.add(new Risk(risk.id(), risk.sku(), profile.warehouse(), risk.type(), risk.severity(),
                    risk.evidence(), risk.threshold(), risk.action(), related(risk.type()),
                    risk.type().equals("CONCENTRATION") || risk.type().equals("CAPITAL")
                            || risk.type().equals("PRICE-UP")));
        }
        rows.sort(Comparator.comparing((Risk r) -> severityRank(r.severity()))
                .thenComparing(Risk::type).thenComparing(Risk::sku));
        return rows;
    }

    private static String related(String type) {
        return switch (type) {
            case "LOW-SAFETY", "STOCKOUT" -> "补货建议";
            case "OVERSTOCK", "IMBALANCE" -> "多仓优化";
            case "SLOW-MOVING", "TURNOVER", "CONCENTRATION", "CAPITAL" -> "库存资金";
            case "IN-TRANSIT", "PRICE-UP" -> "采购订单";
            case "INSPECTION" -> "库存流水";
            case "UNSALEABLE" -> "退货与质量";
            case "DEMAND-SHIFT" -> "需求预测";
            default -> type;
        };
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
        BigDecimal total = BigDecimal.ZERO;
        int overflow = 0;
        for (var profile : input.profiles()) {
            var item = InventoryIntelligence.replenish(shared(profile), serviceLevel, WAREHOUSE_CAPACITY);
            BigDecimal capital = repo.costsVisible() ? item.capital() : null;
            if (capital != null) {
                total = total.add(capital);
                if (total.compareTo(DEFAULT_BUDGET) > 0) overflow++;
            }
            rows.add(new Replenishment(profile, item.safety(), item.reorderPoint(), item.target(),
                    item.position(), item.quantity(), profile.unitCost(), capital, item.supplier(),
                    item.leadDays(), item.priority(), item.note()));
        }
        rows.sort(Comparator.comparing((Replenishment r) -> switch (r.priority()) {
            case "紧急补货" -> 0;
            case "高优先级" -> 1;
            case "普通补货" -> 2;
            default -> 3;
        }).thenComparing(r -> r.profile().sku()));
        return new ReplenishmentPlan(rows, DEFAULT_BUDGET, total, total.compareTo(DEFAULT_BUDGET) <= 0, overflow);
    }

    record Transfer(String sku, Warehouse source, Warehouse target, int quantity, int sourceSurplus,
                    int targetShortage, int leadDays, BigDecimal transferCost, BigDecimal purchaseCost,
                    String priority, String reason) {}

    List<Transfer> transfers(double serviceLevel, int maxTransferDays) {
        var rows = new ArrayList<Transfer>();
        for (var item : InventoryIntelligence.transfers(sharedInputs(), serviceLevel, TRANSFER_UNIT_COST)) {
            rows.add(new Transfer(item.sku(), warehouse(item.source()), warehouse(item.target()),
                    item.quantity(), item.sourceSurplus(), item.targetShortage(), Math.max(1, maxTransferDays),
                    item.transferCost(), item.purchaseCost(), item.priority(),
                    "来源仓可调出 " + item.sourceSurplus() + " 件，目标仓缺口 " + item.targetShortage()
                            + " 件；调拨后来源仓保留安全库存。"));
        }
        return rows;
    }

    private static Warehouse warehouse(String title) {
        for (var candidate : Warehouse.values()) if (candidate.title.equals(title)) return candidate;
        throw new IllegalArgumentException("未知仓库：" + title);
    }

    record AbcRow(String sku, String category, BigDecimal value, double share, double cumulative, String grade) {}

    record CapitalAnalysis(BigDecimal totalValue, BigDecimal deadValue, BigDecimal unsaleableValue,
                           BigDecimal incomingValue, double annualTurnover, double turnoverDays,
                           BigDecimal top1Share, BigDecimal top5Share, BigDecimal capitalNeeded,
                           BigDecimal transferCost, BigDecimal purchaseAlternative,
                           List<AbcRow> abc, boolean costsAvailable) {}

    CapitalAnalysis capital(double serviceLevel) {
        if (!repo.costsVisible()) throw new SecurityException("当前演示身份无 COST 权限，不能查看资金分析。");
        var sharedCapital = InventoryIntelligence.capital(sharedInputs(), serviceLevel, TRANSFER_UNIT_COST);
        var abc = sharedCapital.abc().stream().map(row -> new AbcRow(row.sku(),
                DecisionData.category(row.sku()), row.value(), row.share(), row.cumulative(), row.grade())).toList();
        return new CapitalAnalysis(sharedCapital.totalValue(), sharedCapital.deadValue(),
                sharedCapital.unsaleableValue(), sharedCapital.incomingValue(),
                sharedCapital.annualTurnover(), sharedCapital.turnoverDays(),
                sharedCapital.top1Share(), sharedCapital.top5Share(),
                replenishment(serviceLevel).totalCapital(), sharedCapital.transferCost(),
                sharedCapital.purchaseAlternative(), abc, true);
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
                    values.put("wape", Double.isNaN(result.backtest().wape()) ? null
                            : dec(result.backtest().wape() * 100));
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

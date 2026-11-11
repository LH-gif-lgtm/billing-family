package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.OperationsPages.*;
import static com.billingprototype.Ui.*;

import com.billingprototype.DecisionEngine.CapitalAnalysis;
import com.billingprototype.Ui.Record;
import com.billingprototype.DecisionEngine.Replenishment;
import com.billingprototype.DecisionEngine.Transfer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.paint.Color;

/** P5-R10 智能库存决策中心：六个页面共享同一决策引擎与权限模型。 */
final class DecisionPages {
    private final Workbench app;
    private final SyntheticBusinessRepository repo;

    private double serviceLevel = 0.95;
    private int forecastHorizon = 30;
    private String forecastModel = "自动选择";
    private String forecastSelection = "";
    private final Set<String> handledRisks = new LinkedHashSet<>();
    private final List<Transfer> simulatedTransfers = new ArrayList<>();
    private final Map<String, Integer> simulatedQuantities = new LinkedHashMap<>();
    private boolean planned;

    DecisionPages(Workbench app) {
        this.app = app;
        this.repo = app.repo;
    }

    List<Node> page() {
        var tabs = app.tabs("总览", "总览", "风险", "安全库存", "补货", "预测", "多仓", "资金");
        var panel = switch (app.tab()) {
            case "风险" -> riskPage();
            case "安全库存" -> safetyPage();
            case "补货" -> replenishmentPage();
            case "预测" -> forecastPage();
            case "多仓" -> transferPage();
            case "资金" -> capitalPage();
            default -> overviewPage();
        };
        return List.of(tabs, panel);
    }

    private DecisionEngine engine() { return new DecisionEngine(repo); }

    // ---------- 总览 ----------

    private Node overviewPage() {
        var engine = engine();
        var risks = engine.risks(serviceLevel);
        long urgent = risks.stream().filter(r -> r.severity().equals("紧急")).count();
        long important = risks.stream().filter(r -> r.severity().equals("重要")).count();
        var plan = engine.replenishment(serviceLevel);
        String capitalText = repo.costsVisible()
                ? money(engine.capital(serviceLevel).totalValue()) : "—";
        var summary = stats(stat("库存风险", risks.size() + " 项", "当前身份可见范围"),
                stat("紧急", urgent + " 项", "需优先处理"),
                stat("重要", important + " 项", "按阈值监控"),
                stat("建议补货金额", repo.costsVisible() ? money(plan.totalCapital()) : "—", "演示预算 10 万"),
                stat("库存资金占用", capitalText, "实物 × 单位成本"));
        var severity = flow(badge("紧急 " + urgent, "negative"), badge("重要 " + important, "warning"),
                badge("一般 " + risks.stream().filter(r -> r.severity().equals("一般")).count(), "neutral"),
                badge("提示 " + risks.stream().filter(r -> r.severity().equals("提示")).count(), "neutral"),
                wrap("等级由固定阈值判定，不使用随机颜色。", "muted", "small"));
        var top = risks.stream().filter(r -> !handledRisks.contains(r.id())).limit(6).toList();
        var riskTable = table(List.of(col("等级", 70), col("类型", 120), col("商品", 120),
                col("仓库", 110), col("证据", 320)), app.scale());
        riskTable.getItems().setAll(top.stream().map(r -> new Record(
                () -> riskDrawer(r), r.severity(), riskTypeLabel(r.type()), r.sku(),
                r.warehouse().title, r.evidence())).toList());
        var actions = flow(button("打开风险中心", "dec-open-risk", "primary", () -> app.route(Center.DECISIONS, "风险")),
                button("安全库存", "dec-open-safety", "secondary", () -> app.route(Center.DECISIONS, "安全库存")),
                button("补货建议", "dec-open-replenishment", "secondary", () -> app.route(Center.DECISIONS, "补货")),
                button("需求预测", "dec-open-forecast", "secondary", () -> app.route(Center.DECISIONS, "预测")),
                button("多仓优化", "dec-open-transfer", "secondary", () -> app.route(Center.DECISIONS, "多仓")),
                button("资金分析", "dec-open-capital", "secondary", () -> app.route(Center.DECISIONS, "资金")));
        return box(12, "panel",
                row(12, text("智能库存决策总览", "section-title"), stretch(),
                        badge("演示环境 · 合成数据", "neutral")),
                wrap("风险、安全库存、补货、预测、调拨与资金共享同一套确定性需求历史；所有建议都由当前可见数据计算。", "muted"),
                summary, severity, actions,
                text("优先风险", "field-caption"), riskTable,
                wrap("未连接正式业务；不会创建正式采购、调拨或凭证。", "muted", "small"));
    }

    private static javafx.scene.control.Button disabled(javafx.scene.control.Button button, boolean disabled) {
        button.setDisable(disabled);
        return button;
    }

    private static String riskTypeLabel(String type) {
        return switch (type) {
            case "LOW-SAFETY" -> "低于安全库存";
            case "STOCKOUT" -> "预计缺货";
            case "OVERSTOCK" -> "库存超储";
            case "SLOW-MOVING" -> "长期滞销";
            case "TURNOVER" -> "周转异常";
            case "CONCENTRATION" -> "金额集中";
            case "IMBALANCE" -> "多仓失衡";
            case "IN-TRANSIT" -> "在途异常";
            case "INSPECTION" -> "待检积压";
            case "UNSALEABLE" -> "不可售偏高";
            case "PRICE-UP" -> "采购价上涨";
            case "DEMAND-SHIFT" -> "需求异常变化";
            default -> type;
        };
    }

    // ---------- 风险 ----------

    private Node riskPage() {
        var engine = engine();
        var risks = engine.risks(serviceLevel);
        var severity = select("dec-risk-severity", List.of("全部等级", "紧急", "重要", "一般", "提示"));
        var search = field("dec-risk-search", "搜索商品、仓库或证据");
        var host = box(8, null);
        Runnable render = () -> {
            String filter = severity.getValue();
            String term = search.getText().strip().toLowerCase(Locale.ROOT);
            var rows = risks.stream()
                    .filter(r -> filter.equals("全部等级") || r.severity().equals(filter))
                    .filter(r -> term.isEmpty() || (r.sku() + r.warehouse().title + r.evidence() + r.type())
                            .toLowerCase(Locale.ROOT).contains(term))
                    .filter(r -> !handledRisks.contains(r.id())).toList();
            var table = table(List.of(col("等级", 70), col("类型", 125), col("商品", 120),
                    col("仓库", 110), col("证据", 300), col("建议", 200)), app.scale());
            table.getItems().setAll(rows.stream().map(r -> new Record(() -> riskDrawer(r),
                    r.severity(), riskTypeLabel(r.type()), r.sku(), r.warehouse().title,
                    r.evidence(), r.action())).toList());
            host.getChildren().setAll(rows.isEmpty()
                    ? java.util.List.<Node>of(wrap("当前筛选下没有未处理风险。", "muted"))
                    : java.util.List.<Node>of(table));
        };
        severity.valueProperty().addListener((o, a, b) -> render.run());
        search.textProperty().addListener((o, a, b) -> render.run());
        render.run();
        var summary = stats(stat("未处理风险", (risks.size() - handledRisks.size()) + " 项", "当前身份可见范围"),
                stat("紧急", risks.stream().filter(r -> r.severity().equals("紧急")
                        && !handledRisks.contains(r.id())).count() + " 项", "低于安全库存/缺货"),
                stat("证据完整率", "100%", "每条风险含触发值、阈值与建议"));
        return box(12, "panel",
                row(12, text("库存风险诊断", "section-title"), stretch(),
                        badge("12 类规则", "neutral")),
                wrap("每条风险由固定规则计算：触发值、阈值、证据、建议动作与关联单据全部可见。", "muted"),
                summary, flow(fieldLabel("等级", severity), fieldLabel("搜索", search)), host);
    }

    private void riskDrawer(DecisionEngine.Risk risk) {
        app.show(riskTypeLabel(risk.type()) + " · " + risk.severity(),
                "风险 ID " + risk.id() + " · 演示环境",
                propertyList("商品", risk.sku(), "仓库", risk.warehouse().title,
                        "风险类型", riskTypeLabel(risk.type()), "严重程度", risk.severity(),
                        "触发数据", risk.evidence(), "判定阈值", risk.threshold(),
                        "建议动作", risk.action(), "关联单据", risk.related()),
                flow(disabled(button("标记已处理", "dec-risk-handle", "primary", () -> {
                    handledRisks.add(risk.id());
                    app.closeDrawer();
                    app.refresh();
                    app.message("已在当前会话标记处理（不写业务数据）。", false);
                }), !repo.writable(Center.DECISIONS)), button("去补货建议", "dec-risk-to-replenishment", "secondary",
                        () -> app.route(Center.DECISIONS, "补货")),
                        button("去多仓优化", "dec-risk-to-transfer", "secondary",
                                () -> app.route(Center.DECISIONS, "多仓"))),
                wrap("处理状态只保存在当前演示会话，退出即清空。", "muted", "small"));
    }

    // ---------- 安全库存 ----------

    private Node safetyPage() {
        var engine = engine();
        var rows = engine.safetyStock(serviceLevel);
        int gaps = (int) rows.stream().filter(r -> r.gap() > 0).count();
        int insufficient = (int) rows.stream().filter(r -> !r.result().sufficient()).count();
        int average = (int) Math.round(rows.stream().mapToInt(r -> r.result().suggested()).average().orElse(0));
        var service = select("dec-service", List.of("90%", "95%", "97.5%", "99%"));
        service.setValue(serviceLabel(serviceLevel));
        service.valueProperty().addListener((o, a, b) -> {
            serviceLevel = parseService(b);
            app.refresh();
        });
        var table = table(List.of(col("商品", 115), col("仓库", 110), col("模型", 175),
                num("日均", 65), num("标准差", 75), num("提前期", 70),
                num("安全库存", 85), num("现有", 70), num("差距", 70)), app.scale());
        table.getItems().setAll(rows.stream().map(row -> new Record(() -> safetyDrawer(row),
                row.profile().sku(), row.profile().warehouse().title, row.result().model(),
                format(row.result().meanDaily()), format(row.result().sigmaDaily()),
                row.profile().leadDays() + " 天", String.valueOf(row.result().suggested()),
                String.valueOf(row.profile().onHand()),
                (row.gap() > 0 ? "+" : "") + row.gap())).toList());
        var summary = stats(stat("平均安全库存", average + " 件", "当前服务水平"),
                stat("低于安全库存", gaps + " 个", "商品 × 仓库"),
                stat("数据不足回退", insufficient + " 个", "固定值 20 件"),
                stat("服务水平", serviceLabel(serviceLevel), "Z = " + String.format(Locale.ROOT, "%.4f",
                        DecisionMath.z(serviceLevel))));
        return box(12, "panel",
                row(12, text("动态安全库存", "section-title"), stretch(),
                        badge("三模型", "neutral")),
                wrap("模型 B：Z·σd·√L；模型 C：Z·√(L·σd²+d̄²·σL²)；样本不足回退固定值。调整服务水平会立即重算。",
                        "muted"),
                summary, flow(fieldLabel("服务水平", service)), table,
                wrap("假设：需求与提前期独立、正态近似；原型不模拟缺货截断损失。", "muted", "small"));
    }

    private void safetyDrawer(DecisionEngine.SafetyRow row) {
        var result = row.result();
        app.show("安全库存 · " + row.profile().sku(), row.profile().warehouse().title + " · 演示模型解释",
                propertyList("模型", result.model(), "服务水平", serviceLabel(result.serviceLevel()),
                        "Z 值", String.format(Locale.ROOT, "%.4f", result.z()),
                        "日均需求", format(result.meanDaily()) + " 件",
                        "需求标准差", format(result.sigmaDaily()),
                        "提前期", row.profile().leadDays() + " 天（σ=" + format(row.profile().leadSigma()) + "）",
                        "样本", result.sampleDays() + " 天 / 非零 " + result.nonZeroDays() + " 天",
                        "建议安全库存", result.suggested() + " 件",
                        "现有库存", row.profile().onHand() + " 件",
                        "说明", result.note(),
                        "补货点", row.reorderPoint() + " 件"),
                flow(button("查看补货建议", "dec-safety-to-replenishment", "primary",
                        () -> app.route(Center.DECISIONS, "补货")),
                        button("查看需求预测", "dec-safety-to-forecast", "secondary",
                                () -> app.route(Center.DECISIONS, "预测"))),
                wrap("安全库存不是固定 20 件；模型与样本条件见上方说明。", "muted", "small"));
    }

    private static String serviceLabel(double level) {
        return level == 0.90 ? "90%" : level == 0.95 ? "95%" : level == 0.975 ? "97.5%" : "99%";
    }

    private static double parseService(String label) {
        return switch (label) {
            case "90%" -> 0.90;
            case "97.5%" -> 0.975;
            case "99%" -> 0.99;
            default -> 0.95;
        };
    }

    // ---------- 补货 ----------

    private Node replenishmentPage() {
        var engine = engine();
        var plan = engine.replenishment(serviceLevel);
        long urgent = plan.rows().stream().filter(r -> r.priority().equals("紧急补货")).count();
        long high = plan.rows().stream().filter(r -> r.priority().equals("高优先级")).count();
        var table = table(List.of(col("优先级", 90), col("商品", 110), col("仓库", 105),
                num("库存位置", 80), num("补货点", 75), num("建议数量", 85),
                num("预计金额", 100), col("供应商", 135), num("提前期", 70)), app.scale());
        table.getItems().setAll(plan.rows().stream().map(row -> new Record(
                () -> replenishmentDrawer(row), row.priority(), row.profile().sku(),
                row.profile().warehouse().title, String.valueOf(row.position()),
                String.valueOf(row.reorderPoint()), String.valueOf(row.quantity()),
                row.capital() == null ? "—" : money(row.capital()), row.supplier(),
                row.leadDays() + " 天")).toList());
        var summary = stats(stat("紧急补货", urgent + " 项", "低于安全库存"),
                stat("高优先级", high + " 项", "低于补货点"),
                stat("建议金额", repo.costsVisible() ? money(plan.totalCapital()) : "—", "演示预算 10 万"),
                stat("预算状态", plan.withinBudget() ? "预算内" : "超预算",
                        plan.withinBudget() ? "约束满足" : "已标出超预算项"));
        var planButton = button("生成演示采购计划", "dec-plan-generate", "primary", () -> {
            planned = true;
            app.show("演示采购计划", "仅原型内记录 · 不创建正式采购订单",
                    propertyList("补货建议", plan.rows().stream().filter(r -> r.quantity() > 0).count() + " 项",
                            "建议数量", plan.rows().stream().mapToInt(Replenishment::quantity).sum() + " 件",
                            "预计金额", repo.costsVisible() ? money(plan.totalCapital()) : "无 COST 权限",
                            "预算", money(plan.budget()), "状态", plan.withinBudget() ? "预算内" : "超预算"),
                    flow(button("打开采购中心", "dec-plan-to-purchase", "primary",
                                    () -> app.route(Center.PURCHASE, "工作台")),
                            wrap("不会创建或提交任何正式采购订单。", "muted", "small")));
            app.message("已生成演示采购计划（仅当前会话）。", false);
        });
        planButton.setDisable(!repo.writable(Center.DECISIONS));
        var actions = flow(planButton, button("查看安全库存", "dec-replenishment-to-safety", "secondary",
                () -> app.route(Center.DECISIONS, "安全库存")),
                planned ? badge("已生成演示采购计划", "positive") : badge("未生成计划", "neutral"));
        return box(12, "panel",
                row(12, text("智能补货建议", "section-title"), stretch(), badge("库存位置 = 在手 + 未交付 − 欠交", "neutral")),
                wrap("补货点 = 日均 × 提前期 + 安全库存；建议量满足最小起订量、包装倍数、仓库容量与预算约束。", "muted"),
                summary, table,
                wrap("IP = OnHand + OnOrder − Backorders；在途（调拨）不重复计入；不可售与待检不计入手在。",
                        "muted", "small"), actions);
    }

    private void replenishmentDrawer(Replenishment row) {
        app.show("补货建议 · " + row.profile().sku(), row.profile().warehouse().title + " · 演示计算",
                propertyList("当前库存", row.profile().onHand() + " 件",
                        "未交付采购", row.profile().incoming() + " 件",
                        "库存位置", row.position() + " 件",
                        "安全库存", row.safety() + " 件", "补货点", row.reorderPoint() + " 件",
                        "目标库存", row.target() + " 件", "建议数量", row.quantity() + " 件",
                        "供应商", row.supplier(), "提前期", row.leadDays() + " 天",
                        "单位成本", row.unitCost() == null ? "无 COST 权限" : money(row.unitCost()),
                        "预计金额", row.capital() == null ? "无 COST 权限" : money(row.capital()),
                        "约束说明", row.note().isEmpty() ? "满足包装倍数、MOQ 与容量约束。" : row.note()),
                flow(button("生成演示采购计划", "dec-drawer-plan", "primary", () -> {
                    planned = true;
                    app.closeDrawer();
                    app.message("已加入演示采购计划（不创建正式订单）。", false);
                }), button("查看需求预测", "dec-drawer-forecast", "secondary",
                        () -> app.route(Center.DECISIONS, "预测"))),
                wrap("原型建议，不自动执行采购。", "muted", "small"));
    }

    // ---------- 预测 ----------

    private Node forecastPage() {
        var engine = engine();
        var input = engine.input();
        if (input.profiles().isEmpty()) return wrap("当前身份没有可见库存。", "muted");
        var options = input.profiles().stream()
                .map(p -> p.sku() + " · " + p.warehouse().title).toList();
        var selection = select("dec-forecast-target", options);
        if (!options.contains(forecastSelection)) forecastSelection = options.getFirst();
        selection.setValue(forecastSelection);
        var horizon = select("dec-horizon", List.of("未来 7 天", "未来 30 天", "未来 90 天"));
        horizon.setValue(forecastHorizon == 7 ? "未来 7 天" : forecastHorizon == 90 ? "未来 90 天" : "未来 30 天");
        var model = select("dec-model", List.of("自动选择", DecisionForecast.MA, DecisionForecast.WMA,
                DecisionForecast.SES));
        if (DecisionForecast.candidates(input.series(input.profiles().getFirst())).contains(DecisionForecast.SEASONAL)) {
            model.getItems().add(DecisionForecast.SEASONAL);
        }
        model.setValue(forecastModel);
        var host = box(8, null);
        Runnable render = () -> {
            var profile = input.profiles().stream()
                    .filter(p -> (p.sku() + " · " + p.warehouse().title).equals(selection.getValue()))
                    .findFirst().orElse(input.profiles().getFirst());
            int[] series = input.series(profile);
            var result = DecisionForecast.forecast(profile.sku(), profile.warehouse().title,
                    series, forecastHorizon, model.getValue());
            var chart = new ForecastChart(series, result.daily(), app.dark(), app.scale());
            var backtestTable = table(List.of(col("模型", 130), num("MAE", 90), num("WAPE", 90),
                    num("Bias", 90), num("验证点", 80), col("备注", 220)), app.scale());
            backtestTable.getItems().setAll(DecisionForecast.candidates(series).stream().map(candidate -> {
                var bt = DecisionForecast.backtest(candidate, series);
                return new Record((Runnable) null, bt.valid()
                        ? candidate : candidate + "（不可用）",
                        String.format(Locale.ROOT, "%.2f", bt.mae()),
                        Double.isNaN(bt.wape()) ? "—" : String.format(Locale.ROOT, "%.1f%%", bt.wape() * 100),
                        String.format(Locale.ROOT, "%+.2f", bt.bias()), String.valueOf(bt.points()),
                        bt.valid() ? bt.note() : "样本不足，不参与模型选择");
            }).toList());
            var summary = stats(stat("预测模型", result.model(), "按回测 WAPE 选择"),
                    stat("未来 " + forecastHorizon + " 天", result.total() + " 件",
                            "日均 " + format(result.dailyAverage()) + " 件"),
                    stat("回测误差", Double.isNaN(result.backtest().wape()) ? "MAE "
                            + String.format(Locale.ROOT, "%.2f", result.backtest().mae())
                            : "WAPE " + String.format(Locale.ROOT, "%.1f%%", result.backtest().wape() * 100),
                            "时间顺序一步回测"),
                    stat("数据可信度", result.sufficiency(), "季节性：" + (result.seasonal() ? "可用" : "不适用")));
            host.getChildren().setAll(summary, chart, backtestTable,
                    wrap("预测区间 " + result.intervalLow() + " ~ " + result.intervalHigh()
                            + " 件由回测误差推导，不是固定 95% 置信区间。", "muted", "small"));
        };
        selection.valueProperty().addListener((o, a, b) -> { forecastSelection = b; app.refresh(); });
        horizon.valueProperty().addListener((o, a, b) -> {
            forecastHorizon = b.contains("7") ? 7 : b.contains("90") ? 90 : 30;
            app.refresh();
        });
        model.valueProperty().addListener((o, a, b) -> { forecastModel = b; app.refresh(); });
        render.run();
        return box(12, "panel",
                row(12, text("销售需求预测", "section-title"), stretch(),
                        badge("MA / WMA / SES / 季节", "neutral")),
                wrap("回测按时间顺序：只用 t 之前的数据预测 t，不训练未来数据。", "muted"),
                flow(fieldLabel("商品 · 仓库", selection), fieldLabel("预测期", horizon),
                        fieldLabel("模型", model)), host);
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static final class ForecastChart extends Canvas {
        ForecastChart(int[] history, int[] forecast, boolean dark, double scale) {
            super(660 * scale, 230 * scale);
            GraphicsContext g = getGraphicsContext2D();
            double width = getWidth(), height = getHeight();
            g.setFill(Color.web(dark ? "#171a24" : "#ffffff"));
            g.fillRect(0, 0, width, height);
            g.setStroke(Color.web(dark ? "#2c3242" : "#e6e9f2"));
            for (int i = 1; i < 4; i++) {
                double y = height * i / 4;
                g.strokeLine(0, y, width, y);
            }
            int tail = Math.min(60, history.length);
            int max = 1;
            for (int i = history.length - tail; i < history.length; i++) max = Math.max(max, history[i]);
            for (int value : forecast) max = Math.max(max, value);
            double stepX = width / Math.max(1, tail + forecast.length - 1);
            g.setStroke(Color.web("#5b6cff"));
            g.setLineWidth(2);
            double previousX = 0, previousY = 0;
            for (int i = 0; i < tail; i++) {
                double x = i * stepX;
                double y = height - 12 - (height - 24) * history[history.length - tail + i] / (double) max;
                if (i > 0) g.strokeLine(previousX, previousY, x, y);
                previousX = x; previousY = y;
            }
            g.setStroke(Color.web("#12b886"));
            g.setLineDashes(5, 4);
            for (int i = 0; i < forecast.length; i++) {
                double x = (tail + i) * stepX;
                double y = height - 12 - (height - 24) * forecast[i] / (double) max;
                if (i > 0) g.strokeLine(previousX, previousY, x, y);
                else g.strokeLine(previousX, previousY, x, y);
                previousX = x; previousY = y;
            }
            g.setLineDashes(0);
            g.setFill(Color.web(dark ? "#aab2c8" : "#6b7280"));
            g.fillText("历史 60 天", 8, 16 * scale);
            g.setFill(Color.web("#12b886"));
            g.fillText("预测 " + forecast.length + " 天", 100 * scale, 16 * scale);
        }
    }

    // ---------- 多仓 ----------

    private Node transferPage() {
        var engine = engine();
        var suggestions = new ArrayList<>(engine.transfers(serviceLevel, 2));
        suggestions.addAll(simulatedTransfers);
        int quantity = suggestions.stream().mapToInt(Transfer::quantity).sum();
        var table = table(List.of(col("优先级", 90), col("商品", 110), col("来源仓", 115),
                col("目标仓", 115), num("建议数量", 85), num("来源盈余", 80),
                num("目标缺口", 80), num("调拨成本", 95), col("理由", 250)), app.scale());
        table.getItems().setAll(suggestions.stream().map(transfer -> new Record(
                () -> transferDrawer(transfer, engine), transfer.priority(), transfer.sku(),
                transfer.source().title, transfer.target().title,
                String.valueOf(transfer.quantity()), String.valueOf(transfer.sourceSurplus()),
                String.valueOf(transfer.targetShortage()), money(transfer.transferCost()),
                transfer.reason())).toList());
        var summary = stats(stat("调拨建议", suggestions.size() + " 项", "满足库存守恒"),
                stat("可调拨数量", quantity + " 件", "不超过来源仓盈余"),
                stat("运输成本", money(suggestions.stream().map(Transfer::transferCost)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)), "演示单位成本 1.50 元"),
                stat("拦截约束", "6 条", "不变量实时校验"));
        return box(12, "panel",
                row(12, text("多仓库存优化", "section-title"), stretch(), badge("启发式 · 不自动执行", "neutral")),
                wrap("来源仓可调出 = 现有 − 目标库存；目标仓缺口 = 补货点 − 库存位置；建议量取两者较小值。", "muted"),
                summary,
                wrap("不变量：数量非负、不超来源盈余、不重复分配、不可售不计、来源不低于安全库存、总量守恒、在途不重复、不越权。",
                        "muted", "small"), table);
    }

    private void transferDrawer(Transfer transfer, DecisionEngine engine) {
        var source = engine.input().profiles().stream()
                .filter(p -> p.sku().equals(transfer.sku()) && p.warehouse() == transfer.source())
                .findFirst().orElse(null);
        int sourceAfter = source == null ? 0 : source.onHand() - transfer.quantity();
        app.show("调拨建议 · " + transfer.sku(),
                transfer.source().title + " → " + transfer.target().title + " · 演示方案",
                propertyList("建议数量", transfer.quantity() + " 件",
                        "来源仓盈余", transfer.sourceSurplus() + " 件",
                        "目标仓缺口", transfer.targetShortage() + " 件",
                        "来源仓调后库存", sourceAfter + " 件",
                        "预计到达", transfer.leadDays() + " 天（演示）",
                        "调拨成本", money(transfer.transferCost()),
                        "采购替代成本", transfer.purchaseCost() == null ? "无 COST 权限" : money(transfer.purchaseCost()),
                        "理由", transfer.reason()),
                flow(disabled(button("记录模拟调拨", "dec-transfer-sim", "primary", () -> {
                    simulatedTransfers.add(transfer);
                    simulatedQuantities.merge(transfer.sku(), transfer.quantity(), Integer::sum);
                    app.closeDrawer();
                    app.message("已记录模拟调拨；库存风险将在下次刷新时体现。", false);
                    app.refresh();
                }), !repo.writable(Center.DECISIONS)), wrap("只记录演示模拟，不写库存、不生成调拨单。", "muted", "small")));
    }

    // ---------- 资金 ----------

    private Node capitalPage() {
        if (!repo.costsVisible()) {
            return box(12, "panel", text("资金分析", "section-title"),
                    wrap("当前演示身份无 COST 权限，库存金额、周转金额、ABC 与采购成本均不可见。", "muted"),
                    badge("权限拒绝 · 不是隐藏列", "warning"));
        }
        var engine = engine();
        CapitalAnalysis capital;
        try {
            capital = engine.capital(serviceLevel);
        } catch (SecurityException error) {
            return box(12, "panel", text("资金分析", "section-title"), wrap(error.getMessage(), "muted"));
        }
        var summary = stats(stat("库存资金占用", money(capital.totalValue()), "实物 × 单位成本"),
                stat("呆滞库存", money(capital.deadValue()), "近 60 天零需求"),
                stat("不可售金额", money(capital.unsaleableValue()), "破损 + 不可售"),
                stat("周转率", String.format(Locale.ROOT, "%.2f 次/年", capital.annualTurnover()),
                        "周转天数 " + String.format(Locale.ROOT, "%.0f", capital.turnoverDays())),
                stat("建议补货资金", money(capital.capitalNeeded()), "演示预算 10 万"));
        var abcTable = table(List.of(col("SKU", 120), col("分类", 100), num("库存金额", 120),
                num("占比", 80), num("累计", 80), col("ABC", 70)), app.scale());
        abcTable.getItems().setAll(capital.abc().stream().map(row -> new Record((Runnable) null,
                row.sku(), row.category(), money(row.value()),
                String.format(Locale.ROOT, "%.1f%%", row.share() * 100),
                String.format(Locale.ROOT, "%.1f%%", row.cumulative() * 100), row.grade())).toList());
        var compare = propertyList("调拨方案成本", money(capital.transferCost()),
                "采购替代成本", money(capital.purchaseAlternative()),
                "前 1 SKU 集中度", String.format(Locale.ROOT, "%.1f%%", capital.top1Share().doubleValue() * 100),
                "前 5 SKU 集中度", String.format(Locale.ROOT, "%.1f%%", capital.top5Share().doubleValue() * 100),
                "在途库存金额", money(capital.incomingValue()));
        return box(12, "panel",
                row(12, text("库存资金与经营效率", "section-title"), stretch(),
                        badge("COST 权限可见", "positive")),
                wrap("库存金额、采购金额与销售成本分开核算；资金占用不等于可支配现金。", "muted"),
                summary, compare, text("ABC 分类", "field-caption"), abcTable,
                wrap("ABC 阈值：累计金额 ≤70% 为 A，≤90% 为 B，其余 C。", "muted", "small"));
    }
}

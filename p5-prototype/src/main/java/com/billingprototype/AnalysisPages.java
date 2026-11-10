package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.OperationsPages.*;
import static com.billingprototype.SyntheticDataProvider.*;
import static com.billingprototype.Ui.*;

import com.billingprototype.Ui.Record;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

final class AnalysisPages {
    private final Workbench app;
    private final SyntheticBusinessRepository repo;
    private ReportPlan selectedPlan;

    AnalysisPages(Workbench app) { this.app = app; repo = app.repo; }

    List<Node> home() {
        var purchases = repo.orders(Center.PURCHASE);
        var sales = repo.orders(Center.SALES);
        var stock = repo.stock();
        var today = total(sales.stream().filter(o -> o.status() == Status.PARTIAL || o.status() == Status.DONE).toList());
        var top = stats(stat("今日销售额", money(today), "DEMO · 演示订单"),
                stat("本月销售额", money(total(sales)), "当前仓范围 · 11 月"),
                stat("本月采购额", money(total(purchases)), "当前仓范围 · 11 月"),
                stat("应收余额", repo.readable(Center.FUNDS) ? money(balance(repo.openItems(), true)) : "—", "未结应收"),
                stat("应付余额", repo.readable(Center.FUNDS) ? money(balance(repo.openItems(), false)) : "—", "未结应付"));
        var period = select("trend-period", List.of("近 7 日", "近 30 日"));
        var trend = new Trend(app.dark(), repo.costsVisible(), app.scale());
        period.valueProperty().addListener((o, a, b) -> trend.period(b.equals("近 30 日")));
        var chart = box(12, "panel", row(12, box(4, null, text("经营趋势", "section-title"),
                        text("销售、采购与毛利 · 合成样例曲线", "muted", "small")), stretch(), period),
                trend, row(12, text("● 销售额", "legend-indigo"), text("● 采购额", "legend-teal"),
                        text(repo.costsVisible() ? "○ 毛利" : "毛利受限", "muted"), stretch(),
                        button("查看趋势说明", "trend-detail", "text-action", this::trendDetails)));
        chart.setPrefWidth(640);
        chart.setMinWidth(0);
        HBox.setHgrow(chart, Priority.ALWAYS);
        long approval = purchases.stream().filter(o -> o.status() == Status.REVIEW).count();
        long inbound = purchases.stream().filter(AnalysisPages::awaiting).count();
        long outbound = sales.stream().filter(AnalysisPages::awaiting).count();
        var todo = box(8, "panel", row(8, text("业务待办", "section-title"), stretch(), badge("当前仓范围", "neutral")),
                task("待审核采购", "确认采购后才能入库", approval, Center.PURCHASE, "审核"),
                task("待处理收货", "含已部分收货订单", inbound, Center.PURCHASE, "入库"),
                task("待处理出库", "跟进销售分批履约", outbound, Center.SALES, "出库"),
                task("库存异常", "检查低于演示阈值的商品", stock.stream().filter(s -> s.available() < 16).count(), Center.INVENTORY, "异常"));
        todo.setPrefWidth(330);
        todo.setMinWidth(245);
        var split = row(16, chart, todo);
        split.setAlignment(Pos.TOP_LEFT);
        var stockValue = repo.costsVisible() ? money(stock.stream().map(s -> s.unitCost().multiply(BigDecimal.valueOf(s.physical())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)) : "—";
        var account = repo.readable(Center.FUNDS) ? money(repo.accountBalance()) : "—";
        var health = stats(stat("资金账户余额", account, "DEMO · 经营账户"), stat("库存资产", stockValue, "演示实物库存 × 样例单位成本"),
                stat("质量隔离库存", stock.stream().mapToInt(s -> s.inspection() + s.damaged() + s.unsaleable()).sum() + " 件", "待检、破损及不可售"));
        var recent = box(8, "panel", text("近期业务动态", "section-title"));
        repo.ledger().stream().limit(4).forEach(row -> recent.getChildren().add(
                app.notificationLink(row.type() + " · " + name(row.sku()) + " · " + row.reference(), Center.INVENTORY, "库存流水")));
        var rankings = box(8, "panel", text("经营排行", "section-title"));
        var goods = new LinkedHashMap<String, BigDecimal>();
        sales.forEach(o -> o.lines().forEach(line -> goods.merge(name(line.sku()), line.amount(), BigDecimal::add)));
        rankings.getChildren().addAll(rankLink("商品销售", goods, Center.SALES, "订单"),
                rankLink("客户贡献", partyTotals(sales), Center.SALES, "排行"),
                rankLink("供应商采购", partyTotals(purchases), Center.PURCHASE, "供应商"));
        for (VBox b : List.of(recent, rankings)) {
            b.setMinWidth(0); b.setPrefWidth(0); b.setMaxWidth(Double.MAX_VALUE); HBox.setHgrow(b, Priority.ALWAYS);
        }
        return List.of(top, split, health, row(16, recent, rankings));
    }

    private static LinkedHashMap<String, BigDecimal> partyTotals(List<Order> orders) {
        var groups = new LinkedHashMap<String, BigDecimal>();
        orders.forEach(o -> groups.merge(o.party(), o.total(), BigDecimal::add));
        return groups;
    }

    private Node rankLink(String heading, LinkedHashMap<String, BigDecimal> values, Center target, String tab) {
        return button(heading + "排行  →", null, "notification-link", () -> {
            var lines = box(7, null);
            values.entrySet().stream().sorted(java.util.Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                    .limit(5).forEach(entry -> lines.getChildren().add(propertyList(entry.getKey(), money(entry.getValue()))));
            if (lines.getChildren().isEmpty()) lines.getChildren().add(wrap("当前身份无可见订单。", "muted"));
            app.show(heading + "排行", "按当前可见演示订单金额统计", lines,
                    app.notificationLink("查看关联业务", target, tab));
        });
    }

    private Node task(String title, String description, long count, Center target, String tab) {
        var content = row(8, box(3, null, text(title, "task-title"), wrap(description, "muted", "small")),
                stretch(), text(Long.toString(count), "task-count"), icon("arrow"));
        var button = button(title, null, "task-button", () -> app.route(target, tab));
        button.setAccessibleText(title);
        button.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        button.setGraphic(content);
        content.prefWidthProperty().bind(button.widthProperty().subtract(22));
        button.setMaxWidth(Double.MAX_VALUE);
        return button;
    }

    private void trendDetails() {
        app.show("经营走势说明", "合成样例 · 非会计结果",
                propertyList("销售 / 采购", "固定的演示样例序列", "毛利", repo.costsVisible() ? "仅供交互预览" : "当前身份不显示",
                        "最近指标", "按当前仓范围的内存订单汇总"),
                app.notificationLink("打开销售订单", Center.SALES, "订单"));
    }

    List<Node> finance() {
        String selected = app.tab().isBlank() ? "会计凭证" : app.tab();
        var tabs = app.tabs("会计凭证", "会计凭证", "科目余额", "试算平衡", "利润表", "现金流", "资产负债", "财务趋势", "经营利润");
        var banner = box(6, "callout", text("演示口径 · 不用于正式会计或税务", "section-title"),
                wrap("示例科目与金额仅用于检查版式、筛选及下钻，不代替账簿、试算或法定报表。", "muted"));
        if (selected.equals("财务趋势") || selected.equals("经营利润")) {
            var chart = new Trend(app.dark(), repo.costsVisible(), app.scale());
            return List.of(banner, tabs, box(12, "panel", text(selected + " · 样例", "section-title"), chart,
                    button("查看趋势说明", "finance-trend-detail", "secondary", this::trendDetails)));
        }
        var rows = switch (selected) {
            case "会计凭证" -> List.of(financeRow("DEMO-VC-025", "模拟销售履约", "应收账款", "12,400.00", "借方"),
                    financeRow("DEMO-VC-024", "模拟采购入库", "库存商品", "9,800.00", "借方"),
                    financeRow("DEMO-VC-023", "模拟客户收款", "银行存款", "4,000.00", "借方"),
                    financeRow("DEMO-VC-022", "模拟供应商付款", "应付账款", "9,000.00", "借方"));
            case "科目余额", "试算平衡" -> List.of(financeRow("DEMO-AC-1002", "演示期末样例", "银行存款", "381,500.00", "借方"),
                    financeRow("DEMO-AC-1122", "演示期末样例", "应收账款", "26,800.00", "借方"),
                    financeRow("DEMO-AC-2202", "演示期末样例", "应付账款", "16,060.00", "贷方"));
            case "现金流" -> List.of(financeRow("DEMO-CF-001", "经营流入样例", "客户收款", "4,000.00", "流入"),
                    financeRow("DEMO-CF-002", "经营流出样例", "供应商付款", "9,000.00", "流出"));
            case "资产负债" -> List.of(financeRow("DEMO-BS-001", "流动资产样例", "资金及应收", "408,300.00", "资产"),
                    financeRow("DEMO-BS-002", "流动负债样例", "应付账款", "16,060.00", "负债"));
            default -> List.of(financeRow("DEMO-PL-001", "经营收入样例", "主营收入", "88,400.00", "收入"),
                    financeRow("DEMO-PL-002", "经营支出样例", "主营成本", repo.costsVisible() ? "51,200.00" : "—", "成本"));
        };
        return List.of(banner, tabs, records(List.of(col("演示编号", 150), col("摘要", 240), col("科目/项目", 160),
                num("样例金额（元）", 155), col("方向/类型", 130)), rows, List.of(), null, null, app.scale()));
    }

    private Record financeRow(String id, String note, String account, String amount, String type) {
        return new Record(() -> app.show(id, "演示财务样例 · 非正式结果",
                propertyList("摘要", note, "科目 / 项目", account, "金额（元）", amount, "类型", type),
                wrap("没有调用正式凭证、会计报表或税务接口。", "muted")), id, note, account, amount, type);
    }

    List<Node> reports() {
        var tabs = app.tabs("目录", "目录", "设计器", "历史");
        var panel = switch (app.tab()) {
            case "设计器" -> designer();
            case "历史" -> records(List.of(col("方案编号", 180), col("字段", 270), col("分组 / 排序", 255)),
                    repo.reports().stream().map(saved -> new Record(() -> app.show(saved.id(), "演示方案 · 当前会话",
                            propertyList("字段", String.join("、", saved.plan().fields()), "匹配文字", saved.plan().term(),
                                    "状态条件", saved.plan().status(), "分组", saved.plan().group(), "排序", saved.plan().sort()),
                            button("恢复到设计器", "report-restore", "primary", () -> {
                                selectedPlan = saved.plan();
                                app.route(Center.REPORTS, "设计器");
                            })), saved.id(), String.join("、", saved.plan().fields()),
                            saved.plan().group() + " / " + saved.plan().sort()))
                    .toList(), List.of(), null, null, app.scale());
            default -> box(14, "panel", row(12, text("合成数据报表目录", "section-title"), stretch(),
                            button("打开设计器", "report-designer", "primary", () -> app.route(Center.REPORTS, "设计器"))),
                    reportLink("销售订单透视", "在当前可见销售订单上组合筛选、分组与金额汇总。"),
                    reportLink("库存数量样例", "查看合成库存位置和数量；完整库存报表待独立定义。"),
                    reportLink("资金流水样例", "查看合成资金流水；不输出正式文件。"));
        };
        return List.of(tabs, panel);
    }

    private Node reportLink(String title, String description) {
        return button(title + "  →", null, "notification-link", () -> {
            var action = switch (title) {
                case "库存数量样例" -> app.notificationLink("查看库存查询", Center.INVENTORY, "库存查询");
                case "资金流水样例" -> app.notificationLink("查看资金流水", Center.FUNDS, "资金流水");
                default -> app.notificationLink("打开设计器", Center.REPORTS, "设计器");
            };
            app.show(title, "演示目录", wrap(description, "muted"), action);
        });
    }

    private VBox designer() {
        var fields = List.of(new CheckBox("单号"), new CheckBox("客户"), new CheckBox("仓库"),
                new CheckBox("状态"), new CheckBox("金额"));
        fields.forEach(c -> c.setSelected(true));
        var term = field("report-condition", "输入客户或单号片段");
        var status = select("report-status", List.of("全部状态", "待审核", "部分执行", "已完成"));
        var sorting = select("report-sort", List.of("金额从高到低", "金额从低到高", "单号升序"));
        var grouping = select("report-group", List.of("不分组", "按仓库", "按客户"));
        var sum = new CheckBox("显示金额汇总");
        sum.setSelected(true);
        sum.setId("report-total");
        if (selectedPlan != null) {
            var restored = selectedPlan;
            selectedPlan = null;
            fields.forEach(check -> check.setSelected(restored.fields().contains(check.getText())));
            term.setText(restored.term());
            status.setValue(restored.status());
            sorting.setValue(restored.sort());
            grouping.setValue(restored.group());
            sum.setSelected(restored.subtotal());
        }
        var feedback = wrap("", "form-error");
        var conditions = row(12, fieldLabel("包含文字", term), fieldLabel("状态", status));
        var layout = box(16, "panel",
                text("销售订单透视 · 演示设计器", "section-title"),
                wrap("配置字段、条件、排序与分组，再在合成数据中预览。", "muted"),
                text("选择字段", "field-caption"), flow(fields.toArray(Node[]::new)),
                conditions, flow(fieldLabel("排序方式", sorting), fieldLabel("分组方式", grouping), sum), feedback);
        java.util.function.Consumer<String> preview = mode -> {
            var active = fields.stream().filter(CheckBox::isSelected).map(CheckBox::getText).toList();
            if (active.isEmpty()) { feedback.setText("请至少选择一个字段。"); return; }
            feedback.setText("");
            var matching = repo.orders(Center.SALES).stream().filter(o -> (o.id() + o.party()).toLowerCase(Locale.ROOT)
                    .contains(term.getText().strip().toLowerCase(Locale.ROOT)))
                    .filter(o -> status.getValue().equals("全部状态") || o.status().title.equals(status.getValue()))
                    .sorted(switch (sorting.getValue()) {
                        case "金额从高到低" -> Comparator.comparing(Order::total).reversed();
                        case "金额从低到高" -> Comparator.comparing(Order::total);
                        default -> Comparator.comparing(Order::id);
                    }).toList();
            var body = box(9, null);
            var columns = active.stream().map(field -> field.equals("金额") ? num("金额（元）", 135)
                    : col(field, field.equals("客户") ? 175 : 135)).toList();
            var actions = flow(badge(matching.size() + " 条演示记录", "neutral"));
            if (repo.writable(Center.REPORTS)) actions.getChildren().add(button("保存演示方案", "report-save", "primary", () ->
                    app.safe(() -> {
                        repo.saveReport(new ReportPlan(active, term.getText().strip(), status.getValue(),
                                sorting.getValue(), grouping.getValue(), sum.isSelected()));
                        app.route(Center.REPORTS, "历史");
                        app.message("已保存演示方案；退出后清空。", false);
                    })));
            var groups = new LinkedHashMap<String, List<Order>>();
            for (var order : matching) {
                String key = switch (grouping.getValue()) {
                    case "按仓库" -> order.warehouse().title;
                    case "按客户" -> order.party();
                    default -> "全部匹配记录";
                };
                groups.computeIfAbsent(key, unused -> new ArrayList<>()).add(order);
            }
            if (matching.isEmpty()) body.getChildren().add(wrap("没有匹配记录，请调整条件后重新预览。", "muted"));
            else groups.forEach((key, orders) -> {
                body.getChildren().add(wrap(key + " · " + orders.size() + " 条", "section-title"));
                var previewTable = Ui.table(columns, app.scale());
                previewTable.setId(null);
                previewTable.setFixedCellSize(41 * app.scale());
                previewTable.setPrefHeight((Math.min(orders.size(), 8) + 1) * 42 * app.scale());
                previewTable.setMinHeight(90);
                previewTable.getItems().setAll(orders.stream().map(o -> new Record(active.stream().map(col -> switch (col) {
                        case "单号" -> o.id(); case "客户" -> o.party(); case "仓库" -> o.warehouse().title;
                        case "状态" -> o.status().title; default -> money(o.total());
                    }).toList(), null)).toList());
                body.getChildren().add(previewTable);
                if (sum.isSelected()) body.getChildren().add(text("小计 " + money(total(orders)), "value"));
            });
            app.showReport(mode, "仅预览 · 不打印，不生成或保存任何业务文件", actions, body);
        };
        layout.getChildren().add(flow(button("预览报表", "report-preview", "primary", () -> preview.accept("报表预览")),
                button("打印预览", "report-print", "secondary", () -> preview.accept("打印预览")),
                button("导出预览", "report-export", "secondary", () -> preview.accept("导出预览"))));
        return layout;
    }

    private static boolean awaiting(Order o) { return o.status() == Status.APPROVED || o.status() == Status.PARTIAL; }
    private static BigDecimal total(List<Order> rows) {
        return rows.stream().map(Order::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** A resizable trend visual, native to JavaFX. Data are fixed mock series, not a financial model. */
    private static final class Trend extends Region {
        private final Canvas canvas = new Canvas();
        private final boolean dark, margin;
        private final double scale;
        private boolean monthly;
        Trend(boolean dark, boolean margin, double scale) {
            this.dark = dark;
            this.margin = margin;
            this.scale = scale;
            setMinSize(180, 220);
            setPrefSize(600, 232);
            setAccessibleText("经营样例图：展示销售额、采购额" + (margin ? "和毛利" : ""));
            getChildren().add(canvas);
        }
        void period(boolean monthly) { this.monthly = monthly; draw(); }
        @Override protected void layoutChildren() {
            canvas.setWidth(getWidth()); canvas.setHeight(getHeight()); draw();
        }
        private void draw() {
            double w = canvas.getWidth(), h = canvas.getHeight();
            if (w < 1 || h < 1) return;
            var c = canvas.getGraphicsContext2D();
            c.clearRect(0, 0, w, h);
            c.setFont(Font.font("Microsoft YaHei UI", 12 * scale));
            c.setLineWidth(1);
            double left = 49 * scale, bottom = h - 28 * scale, usable = w - left - 25 * scale;
            c.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
            c.setFill(Color.web(dark ? "#B5C1D9" : "#52617A"));
            c.setStroke(Color.web(dark ? "#34445E" : "#E2E8F2"));
            for (int i = 0; i <= 4; i++) {
                double y = 14 + (bottom - 14) * i / 4;
                c.strokeLine(left, y, left + usable, y);
                c.fillText((4-i) * (monthly ? 10 : 5) + " 万", 1, y + 4);
            }
            c.setTextAlign(javafx.scene.text.TextAlignment.CENTER);
            for (int i = 0; i < 7; i++) c.fillText(monthly ? "" + Math.min(30, 1 + i * 5) + "日" : "11/" + (4+i),
                    left + usable * i / 6, bottom + 20 * scale);
            series(monthly ? new int[]{22,45,40,65,50,77,92} : new int[]{36,55,46,72,60,83,91}, "#6468EE", true, left, bottom, usable);
            series(monthly ? new int[]{20,29,34,49,37,58,64} : new int[]{24,42,38,52,45,58,65}, "#19A997", false, left, bottom, usable);
            if (margin) series(new int[]{14,20,17,27,22,30,37}, dark ? "#B5C1D9" : "#71819D", false, left, bottom, usable);
        }
        private void series(int[] data, String hex, boolean fill, double x, double bottom, double width) {
            var g = canvas.getGraphicsContext2D();
            var color = Color.web(hex);
            double[] xs = new double[data.length], ys = new double[data.length];
            for (int i = 0; i < data.length; i++) { xs[i] = x + width * i / (data.length-1); ys[i] = bottom - data[i] * (bottom-14)/100; }
            if (fill) {
                g.setFill(new Color(color.getRed(), color.getGreen(), color.getBlue(), .12));
                g.beginPath(); g.moveTo(xs[0], bottom);
                for (int i = 0; i < xs.length; i++) g.lineTo(xs[i], ys[i]);
                g.lineTo(xs[xs.length-1], bottom); g.closePath(); g.fill();
            }
            g.setStroke(color); g.setLineWidth(2.6); g.strokePolyline(xs, ys, xs.length);
            g.setFill(color);
            for (int i = 0; i < xs.length; i++) g.fillOval(xs[i]-3, ys[i]-3, 6, 6);
        }
    }
}

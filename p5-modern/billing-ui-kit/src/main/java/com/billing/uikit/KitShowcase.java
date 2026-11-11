package com.billing.uikit;

import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** UI Kit 独立展示：只演示组件、主题与状态，不连接任何业务或数据库。 */
public final class KitShowcase extends BorderPane {
    private final VBox page = Kit.box(14, "kit-page");
    private final StackPane bodyHost = new StackPane();
    private final Drawer drawer = new Drawer(bodyHost);
    private final StackPane centerHost = new StackPane();
    private final List<Node> navItems = new ArrayList<>();
    private boolean dark;
    private double scale = 1.0;

    public KitShowcase() {
        getStyleClass().add("kit-root");
        setLeft(sidebar());
        setTop(header());
        centerHost.getChildren().add(bodyHost);
        bodyHost.getChildren().add(Kit.scroll(page));
        setCenter(centerHost);
        Theme.apply(this, false, scale);
        show("布局");
    }

    private Node sidebar() {
        var brand = Kit.row(10, Kit.text("◆", "brand-mark"), Kit.box(1, null,
                Kit.text("Billing UI Kit", "brand-title"), Kit.text("设计系统 v1", "brand-sub")));
        brand.getStyleClass().add("brand");
        var links = Kit.box(6, "kit-nav");
        for (String name : List.of("布局", "数据", "交互", "业务", "状态")) {
            var button = Kit.button(name, "nav-" + name, "nav-item", () -> show(name));
            button.setMaxWidth(Double.MAX_VALUE);
            links.getChildren().add(button);
            navItems.add(button);
        }
        var aside = Kit.box(10, "kit-sidebar", brand, links,
                Kit.wrap("仅组件演示 · 不连接正式数据库", "muted", "small"));
        aside.setPrefWidth(210);
        aside.setMinWidth(190);
        return aside;
    }

    private Node header() {
        var theme = Kit.button("深色", "theme-toggle", "secondary", null);
        theme.setOnAction(event -> {
            dark = !dark;
            theme.setText(dark ? "浅色" : "深色");
            Theme.apply(this, dark, scale);
        });
        var scaleSelect = Kit.select("scale-select", List.of(100, 125, 150));
        scaleSelect.setValue(100);
        scaleSelect.valueProperty().addListener((o, a, b) -> {
            scale = (b == null ? 100 : b) / 100.0;
            Theme.apply(this, dark, scale);
        });
        var header = Kit.row(10, Kit.box(2, null, Kit.wrap("组件与状态总览", "page-title"),
                        Kit.wrap("布局 / 数据 / 交互 / 业务 / 状态", "muted", "small")),
                Kit.stretch(), Kit.fieldLabel("字号", scaleSelect), theme);
        header.getStyleClass().add("kit-header");
        return header;
    }

    private void show(String section) {
        page.getChildren().setAll(title(section));
        for (var item : navItems) {
            item.getStyleClass().remove("nav-selected");
            if (((javafx.scene.control.Button) item).getText().equals(section)) {
                item.getStyleClass().add("nav-selected");
            }
        }
        switch (section) {
            case "布局" -> layoutPage();
            case "数据" -> dataPage();
            case "交互" -> interactionPage();
            case "业务" -> businessPage();
            default -> statesPage();
        }
    }

    private Node title(String section) {
        return Kit.box(3, null, Kit.wrap(section + "组件", "page-title"),
                Kit.wrap("统一布局、数据、交互与状态原语；浅色/深色与字号缩放即时生效。", "muted"));
    }

    private void layoutPage() {
        var grid = Kit.row(12,
                Kit.box(8, "panel", Kit.text("内容面板", "section-title"),
                        Kit.wrap("标准面板：标题、说明、操作与内容。", "muted"),
                        Kit.flow(Kit.button("主要操作", "demo-primary", "primary", () -> {}),
                                Kit.button("次要操作", "demo-secondary", "secondary", () -> {}),
                                Kit.button("文本操作", "demo-text", "text-action", () -> {}))),
                Kit.box(8, "panel", Kit.text("统计指标", "section-title"),
                        Kit.stats(Kit.stat("今日销售额", "¥12,400.00", "演示数据"),
                                Kit.stat("库存风险", "8 项", "3 项紧急"))));
        page.getChildren().add(grid);
    }

    private void dataPage() {
        var rows = new ArrayList<Kit.Record>();
        for (int i = 0; i < 23; i++) {
            rows.add(new Kit.Record((Runnable) null, i % 3 == 0 ? "待审核" : "已完成",
                    String.valueOf(i + 1), "演示单据 " + (i + 1),
                    i % 2 == 0 ? "A 仓" : "B 仓",
                    Kit.money(java.math.BigDecimal.valueOf(1200 + i * 37))));
        }
        var pager = new Kit.Pager(List.of(new Kit.Column("状态", 90, "status"), new Kit.Column("序号", 70, "num"),
                new Kit.Column("单据", 180), new Kit.Column("仓库", 110), new Kit.Column("金额", 120, "num")), rows, 10);
        pager.setId("demo-pager");
        page.getChildren().add(Kit.box(8, "panel", Kit.text("数据表格与分页", "section-title"),
                Kit.flow(Kit.field("demo-search", "搜索单号或仓库"), Kit.button("查询", "demo-search-run", "secondary", () -> {})),
                pager));
    }

    private void interactionPage() {
        var drawerHostDemo = new StackPane(Kit.box(8, "panel", Kit.text("详情抽屉", "section-title"),
                Kit.wrap("点击打开右侧抽屉；关闭后状态保留。", "muted"),
                Kit.button("打开示例详情", "demo-drawer-open", "primary", () ->
                        drawer.show("示例单据", "演示 · 不连接业务",
                                Kit.propertyList("单号", "DEMO-0001", "仓库", "A · 星港主仓",
                                        "金额", "¥1,240.00", "状态", "待审核"),
                                Kit.timeline(List.of("草稿", "待审核", "待执行", "完成"), 1),
                                Kit.progress("收货进度", 0.45)))));
        var form = Kit.box(8, "panel", Kit.text("表单验证", "section-title"),
                Kit.fieldLabel("方案名称", Kit.field("demo-field", "输入名称")),
                Kit.fieldLabel("仓库", Kit.select("demo-select", List.of("A · 星港主仓", "B · 云桥分仓"))),
                Kit.row(8, Kit.button("保存", "demo-save", "primary", () -> {}),
                        Kit.text("必填校验示例", "muted", "small")));
        page.getChildren().add(Kit.row(12, drawerHostDemo, form));
    }

    private void businessPage() {
        page.getChildren().add(Kit.row(12,
                Kit.box(8, "panel", Kit.text("单据状态时间线", "section-title"),
                        Kit.timeline(List.of("采购订单", "审核通过", "部分收货", "应付形成", "付款完成"), 2)),
                Kit.box(8, "panel", Kit.text("进度与标签", "section-title"),
                        Kit.progress("出库进度", 0.66),
                        Kit.flow(Kit.badge("紧急", "negative"), Kit.badge("重要", "warning"),
                                Kit.badge("一般", "neutral"), Kit.badge("正常", "positive"))),
                Kit.box(8, "panel", Kit.text("数据权限提示", "section-title"),
                        Kit.badge("单仓授权 · 不泄露另一仓", "warning"),
                        Kit.wrap("无 COST 权限时金额字段不会进入 DTO。", "muted", "small"))));
    }

    private void statesPage() {
        var host = Kit.box(10, null);
        Runnable empty = () -> host.getChildren().setAll(States.empty("当前条件下没有记录。", null));
        Runnable loading = () -> host.getChildren().setAll(States.loading("正在加载演示数据…"));
        Runnable error = () -> host.getChildren().setAll(States.error("演示错误：请重试。", null));
        Runnable denied = () -> host.getChildren().setAll(States.denied("当前身份无 EXPORT 权限。",
                "权限在适配器层拒绝，不仅仅隐藏按钮。"));
        page.getChildren().add(Kit.box(10, "panel", Kit.text("页面状态", "section-title"),
                Kit.flow(Kit.button("空状态", "state-empty", "secondary", empty),
                        Kit.button("加载状态", "state-loading", "secondary", loading),
                        Kit.button("错误状态", "state-error", "secondary", error),
                        Kit.button("无权限", "state-denied", "secondary", denied)),
                host));
        empty.run();
    }

    public Drawer drawer() { return drawer; }
    public StackPane bodyHost() { return bodyHost; }
}

package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.SyntheticDataProvider.*;
import static com.billingprototype.Ui.*;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;

final class Workbench {
    static final String DEMO = "P5-1 演示环境 · 合成数据 · 不连接真实账本";
    final SyntheticBusinessRepository repo;
    private final SyntheticSessionProvider session;
    private final StackPane root = new StackPane();
    private final BorderPane shell = new BorderPane();
    private final VBox page = box(18, "page");
    private final VBox drawerBody = box(14, "drawer-body");
    private final VBox drawer = box(0, "drawer");
    private final StackPane overlay = new StackPane();
    private final Label crumb = text("", "breadcrumb");
    private final Label feedback = wrap("", "feedback");
    private final TextField search = field("global-search", "搜索演示单号、商品…");
    private final MenuButton user = new MenuButton();
    private final MenuButton font = new MenuButton("100%");
    private final MenuButton scenario = new MenuButton();
    private final SyntheticScenarioProvider scenarios;
    private final Button theme;
    private final EnumMap<Center, Button> nav = new EnumMap<>(Center.class);
    private final OperationsPages operations;
    private final AnalysisPages analysis;
    private final DecisionPages decisions;
    private final ScrollPane pageScroll = scroll(page);
    private final PauseTransition timer = new PauseTransition(Duration.millis(220));
    private Center center = Center.HOME;
    private String tab = "";
    private boolean dark;
    private double scale = 1;

    Workbench(SyntheticBusinessRepository repo, SyntheticSessionProvider session) {
        this(repo, session, new SyntheticScenarioProvider());
    }

    Workbench(SyntheticBusinessRepository repo, SyntheticSessionProvider session,
              SyntheticScenarioProvider scenarios) {
        this.repo = repo;
        this.session = session;
        this.scenarios = scenarios;
        operations = new OperationsPages(this);
        analysis = new AnalysisPages(this);
        decisions = new DecisionPages(this);
        theme = button("深色", "theme-toggle", "secondary", () -> theme(!dark));
        buildScenarioMenu();
        shell.setLeft(sidebar());
        shell.setTop(header());
        pageScroll.getStyleClass().add("workspace-scroll");
        shell.setCenter(pageScroll);
        feedback.setId("operation-feedback");
        feedback.setVisible(false);
        feedback.managedProperty().bind(feedback.visibleProperty());
        shell.setBottom(feedback);
        root.getStyleClass().add("workbench");
        root.getChildren().add(shell);
        overlay.setVisible(false);
        overlay.setManaged(false);
        var backdrop = new Region();
        backdrop.getStyleClass().add("backdrop");
        backdrop.setOnMouseClicked(e -> closeDrawer());
        drawer.setId("detail-drawer");
        drawer.setMaxWidth(510);
        drawer.prefWidthProperty().bind(root.widthProperty().multiply(.46));
        drawer.setMinWidth(360);
        StackPane.setAlignment(drawer, Pos.CENTER_RIGHT);
        overlay.getChildren().addAll(backdrop, drawer);
        root.getChildren().add(overlay);
        route(Center.HOME, "");
    }

    void attach(Stage stage, int width, int height) {
        var scene = new Scene(root, width, height);
        scene.getStylesheets().add(Workbench.class.getResource("/prototype.css").toExternalForm());
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN), search::requestFocus);
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && overlay.isVisible()) {
                closeDrawer();
                event.consume();
            }
        });
        stage.setTitle("Billing · 商贸工作台（合成数据原型）");
        stage.setMinWidth(1280);
        stage.setMinHeight(720);
        stage.setScene(scene);
        stage.show();
    }

    private Node sidebar() {
        var mark = new StackPane(icon("brand"));
        mark.getStyleClass().add("brand-mark");
        var brand = row(11, mark, box(1, null, text("Billing", "brand-title"), text("商贸工作台", "brand-sub")));
        brand.getStyleClass().add("brand");
        var links = box(5, "sidebar-links", text("经营", "nav-group"));
        for (Center item : List.of(Center.HOME, Center.INTELLIGENCE, Center.DECISIONS, Center.PURCHASE, Center.SALES,
                Center.INVENTORY, Center.RETURNS, Center.FUNDS, Center.FINANCE, Center.REPORTS)) {
            if (item == Center.INTELLIGENCE) links.getChildren().add(text("智能分析", "nav-group"));
            if (item == Center.PURCHASE) links.getChildren().add(text("业务执行", "nav-group"));
            if (item == Center.FUNDS) links.getChildren().add(text("财务与报告", "nav-group"));
            var link = button(item.title, "nav-" + item.name().toLowerCase(Locale.ROOT), "nav-item", () -> route(item, ""));
            link.setGraphic(icon(item.name()));
            link.setMaxWidth(Double.MAX_VALUE);
            nav.put(item, link);
            links.getChildren().add(link);
        }
        var navigation = scroll(links);
        navigation.getStyleClass().add("nav-scroll");
        VBox.setVgrow(navigation, Priority.ALWAYS);
        var environment = box(6, "side-note", row(8, badge("DEMO", "environment"), text("独立原型", "side-strong")),
                wrap("只在当前会话有效", "side-copy"));
        var aside = box(10, "sidebar", brand, navigation, environment);
        aside.setPrefWidth(236);
        aside.setMinWidth(222);
        return aside;
    }

    private Node header() {
        search.setPrefWidth(226);
        search.setOnAction(e -> globalSearch());
        var searchAction = button("搜索", "global-search-go", "icon-button", this::globalSearch);
        searchAction.setGraphic(icon("search"));
        searchAction.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        searchAction.setAccessibleText("搜索演示单据");
        var notice = button("通知", "notification", "icon-button", this::notifications);
        notice.setGraphic(icon("bell"));
        notice.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        notice.setAccessibleText("演示通知");
        user.setId("role-menu");
        for (Role role : Role.values()) {
            var item = new MenuItem(role.title);
            item.setId("role-" + role.name());
            item.setOnAction(e -> switchRole(role));
            user.getItems().add(item);
        }
        var lock = new MenuItem("结束演示会话");
        lock.setOnAction(e -> switchRole(null));
        var fail = new MenuItem("预览加载失败状态");
        fail.setId("demo-error");
        fail.setOnAction(e -> {
            if (!repo.readable(center)) return;
            timer.stop();
            closeDrawer();
            page.getChildren().setAll(heading(), state("暂时无法显示演示数据",
                    "这是模拟错误。当前数据没有改变。", "重试", this::refresh));
        });
        user.getItems().addAll(new SeparatorMenuItem(), fail, lock);
        updateRole();
        font.setId("font-menu");
        for (int percent : List.of(100, 125, 150)) {
            var item = new MenuItem(percent + "%");
            item.setOnAction(e -> fontScale(percent));
            font.getItems().add(item);
        }
        var group = row(4, search, searchAction);
        var top = row(8, crumb, stretch(), group, notice, scenario, theme, font, user);
        top.getStyleClass().add("topbar");
        var band = row(8, text("●", "demo-dot"), text(DEMO, "demo-message"), stretch(), text("本地内存 · 不留存", "demo-meta"));
        band.getStyleClass().add("demo-band");
        return box(0, null, top, band);
    }

    void route(Center target, String subpage) {
        center = target;
        tab = subpage == null ? "" : subpage;
        closeDrawer();
        timer.stop();
        feedback.setVisible(false);
        render();
        pageScroll.setVvalue(0);
    }

    void refresh() { render(); }
    double scale() { return scale; }
    boolean dark() { return dark; }
    String tab() { return tab; }

    void theme(boolean enabled) {
        dark = enabled;
        root.getStyleClass().remove("dark");
        if (dark) root.getStyleClass().add("dark");
        theme.setText(dark ? "浅色" : "深色");
        // Close any transient panel before rebuilding its themed graphics.
        closeDrawer();
        refresh();
    }

    void fontScale(int percent) {
        scale = percent / 100.0;
        font.setText(percent + "%");
        root.setStyle("-fx-font-size:" + (14 * scale) + "px;");
        closeDrawer();
        refresh();
    }

    void switchRole(Role role) {
        session.switchTo(role);
        updateRole();
        search.clear();
        route(center, "");
        message(role == null ? "已结束演示会话。" : "已切换为：" + role.title, false);
    }

    private void updateRole() {
        user.setText(session.current() == null ? "选择演示身份" : session.current().title);
    }

    private void buildScenarioMenu() {
        scenario.setId("scenario-menu");
        scenario.getStyleClass().add("secondary");
        for (DemoScenario item : DemoScenario.values()) {
            var option = new MenuItem(item.title);
            option.setId("scenario-" + item.name());
            option.setOnAction(e -> safe(() -> switchScenario(item)));
            scenario.getItems().add(option);
        }
        updateScenario();
    }

    private void switchScenario(DemoScenario next) {
        closeDrawer();
        repo.switchScenario(next);
        updateScenario();
        route(Center.HOME, "");
        message("已加载场景：" + next.title + "。" + next.description, false);
    }

    private void updateScenario() {
        var current = repo.scenario();
        scenario.setText("场景：" + current.title);
        scenario.setAccessibleText("当前演示场景：" + current.title + "。" + current.description);
    }

    private void render() {
        crumb.setText("工作台  /  " + center.title);
        nav.forEach((key, node) -> {
            node.getStyleClass().remove("active");
            if (key == center) node.getStyleClass().add("active");
        });
        page.getChildren().setAll(heading());
        if (!repo.readable(center)) {
            page.getChildren().add(state("当前身份无法查看此中心", "可切换演示身份，或返回经营驾驶舱。", "返回驾驶舱",
                    () -> route(Center.HOME, "")));
            return;
        }
        try {
            page.getChildren().addAll(switch (center) {
                case HOME -> analysis.home();
                case INTELLIGENCE -> analysis.intelligence();
                case DECISIONS -> decisions.page();
                case INVENTORY -> operations.inventory();
                case PURCHASE, SALES -> operations.orders(center);
                case FUNDS -> operations.funds();
                case RETURNS -> operations.returns();
                case FINANCE -> analysis.finance();
                case REPORTS -> analysis.reports();
            });
        } catch (RuntimeException error) {
            page.getChildren().add(state("无法读取演示页面", "请重试当前演示视图。未连接外部服务。", "重试", this::refresh));
        }
    }

    private Node heading() {
        var title = wrap(center.heading, "page-title");
        title.setId("page-title");
        var caption = wrap(center.summary, "muted", "page-description");
        var text = box(4, null, text(center == Center.HOME ? "经营 / OVERVIEW" : "工作区 / WORKSPACE", "eyebrow"),
                title, caption);
        HBox.setHgrow(text, Priority.ALWAYS);
        var refresh = button("刷新演示", "refresh", "secondary", () -> {
            timer.stop();
            page.getChildren().setAll(heading(), state("正在加载演示数据", "正在重建当前可见范围。", null, null));
            timer.setOnFinished(e -> render());
            timer.playFromStart();
        });
        return row(12, text, stretch(), refresh);
    }

    Node tabs(String defaultTab, String... names) {
        var bar = flow();
        bar.getStyleClass().add("tabs");
        String active = tab.isBlank() ? defaultTab : tab;
        for (String name : names) {
            var item = button(name, "tab-" + name, "tab-button", () -> route(center, name));
            if (active.equals(name)) item.getStyleClass().add("active");
            bar.getChildren().add(item);
        }
        return bar;
    }

    private static Node state(String title, String description, String action, Runnable task) {
        var status = box(10, "empty-state", wrap(title, "section-title"), wrap(description, "muted"));
        status.setAlignment(Pos.CENTER);
        if (task != null) status.getChildren().add(button(action, null, "secondary", task));
        return status;
    }

    void show(String title, String subhead, Node... body) {
        show(false, title, subhead, body);
    }

    void showReport(String title, String subhead, Node... body) {
        show(true, title, subhead, body);
    }

    private void show(boolean wide, String title, String subhead, Node... body) {
        drawer.setMaxWidth(wide ? 790 : 510);
        drawer.prefWidthProperty().unbind();
        drawer.prefWidthProperty().bind(root.widthProperty().multiply(wide ? .64 : .46));
        drawerBody.getChildren().setAll(body);
        var close = button("关闭", "close-drawer", "secondary", this::closeDrawer);
        var heading = box(4, null, wrap(title, "drawer-title"), wrap(subhead, "muted", "small"));
        heading.setMinWidth(0);
        HBox.setHgrow(heading, Priority.ALWAYS);
        var top = row(12, heading, close);
        top.getStyleClass().add("drawer-head");
        var scroll = scroll(drawerBody);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        drawer.getChildren().setAll(top, scroll);
        overlay.setManaged(true);
        overlay.setVisible(true);
        close.requestFocus();
    }

    void form(String title, String description, String action, Runnable onSave, Node... fields) {
        var warning = wrap("", "form-error");
        warning.setId("form-error");
        warning.visibleProperty().bind(warning.textProperty().isNotEmpty());
        warning.managedProperty().bind(warning.visibleProperty());
        var form = box(14, null, fields);
        form.addEventFilter(javafx.scene.input.KeyEvent.KEY_TYPED, e -> warning.setText(""));
        var confirm = button(action, "form-save", "primary", () -> {
            try { onSave.run(); }
            catch (IllegalArgumentException | IllegalStateException | SecurityException ex) { warning.setText(ex.getMessage()); }
        });
        var footer = flow(confirm, button("取消", "form-cancel", "secondary", this::closeDrawer));
        show(title, description, form, warning, footer);
        form.lookupAll(".text-input").stream().filter(TextInputControl.class::isInstance)
                .map(TextInputControl.class::cast).forEach(input -> input.textProperty()
                        .addListener((o, before, after) -> warning.setText("")));
    }

    void safe(Runnable operation) {
        try { operation.run(); }
        catch (IllegalArgumentException | IllegalStateException | SecurityException ex) { message(ex.getMessage(), true); }
    }

    void closeDrawer() {
        overlay.setVisible(false);
        overlay.setManaged(false);
        drawerBody.getChildren().clear();
    }

    void message(String text, boolean bad) {
        feedback.setText(text);
        feedback.getStyleClass().remove("negative");
        if (bad) feedback.getStyleClass().add("negative");
        feedback.setVisible(true);
    }

    private void notifications() {
        if (!repo.readable(Center.HOME)) {
            message("请选择演示身份后再查看通知。", true);
            return;
        }
        show("通知中心", "仅显示当前身份可见的合成待办。",
                notificationLink("采购待审核", Center.PURCHASE, "审核"),
                notificationLink("销售待出库", Center.SALES, "出库"),
                notificationLink("查看库存异常", Center.INVENTORY, "异常"));
    }

    Node notificationLink(String label, Center section, String subpage) {
        var link = button(label + "  →", null, "notification-link", () -> route(section, subpage));
        link.setMaxWidth(Double.MAX_VALUE);
        return link;
    }

    private void globalSearch() {
        if (!repo.readable(Center.HOME)) {
            message("请选择演示身份后再搜索。", true);
            return;
        }
        var term = search.getText().strip().toLowerCase(Locale.ROOT);
        var hits = box(8, null);
        if (term.isBlank()) hits.getChildren().add(wrap("输入单号、往来单位或商品名称，再按 Enter。", "muted"));
        else {
            for (Center kind : List.of(Center.PURCHASE, Center.SALES)) {
                if (!repo.readable(kind)) continue;
                repo.orders(kind).stream().filter(o -> contains(term, o.id(), o.party())).limit(5).forEach(o ->
                        hits.getChildren().add(button("订单 · " + o.id() + " · " + o.party(), null, "notification-link",
                                () -> { route(kind, "订单"); operations.orderDetail(kind, o.id()); })));
            }
            if (repo.readable(Center.INVENTORY)) {
                repo.stock().stream().filter(s -> contains(term, s.sku(), s.name())).limit(4).forEach(s ->
                        hits.getChildren().add(button("库存 · " + s.name() + " · " + s.warehouse().title,
                                null, "notification-link", () -> { route(Center.INVENTORY, "库存查询"); operations.stockDetail(s); })));
                repo.transfers().stream().filter(t -> contains(term, t.id(), name(t.sku()))).limit(3).forEach(t ->
                        hits.getChildren().add(button("调拨 · " + t.id(), null, "notification-link",
                                () -> operations.transferDetail(t))));
            }
            if (repo.readable(Center.RETURNS)) repo.returns().stream()
                    .filter(r -> contains(term, r.id(), r.party(), name(r.sku()))).limit(4).forEach(r ->
                            hits.getChildren().add(button("退货 · " + r.id() + " · " + r.kind(), null, "notification-link",
                                    () -> { route(Center.RETURNS, "全部退货"); operations.returnDetail(r.id()); })));
            if (repo.readable(Center.FUNDS)) {
                repo.openItems().stream().filter(i -> contains(term, i.id(), i.party())).limit(4).forEach(i ->
                        hits.getChildren().add(button(i.receivable() ? "应收 · " + i.id() : "应付 · " + i.id(),
                                null, "notification-link", () -> operations.openItem(i.id()))));
                repo.funds().stream().filter(f -> contains(term, f.id(), f.item(), f.description())).limit(3).forEach(f ->
                        hits.getChildren().add(button("资金流水 · " + f.id(), null, "notification-link",
                                () -> show(f.id(), "演示资金流水", propertyList("账户", f.account(),
                                        "关联单据", f.item(), "资金变化", money(f.amount()), "用途", f.description())))));
            }
            for (Center kind : List.of(Center.PURCHASE, Center.SALES)) {
                if (!repo.readable(kind)) continue;
                repo.contacts(kind).stream().filter(c -> contains(term, c.name(), c.note())).limit(3).forEach(c ->
                        hits.getChildren().add(button(kind.title + "往来 · " + c.name(), null, "notification-link",
                                () -> { route(kind, kind == Center.PURCHASE ? "供应商" : "客户");
                                    operations.contactDetail(kind, c); })));
            }
            if (hits.getChildren().isEmpty()) hits.getChildren().add(wrap("没有匹配的可见演示记录。试试 DEMO 或商品名称。", "muted"));
        }
        show("全局搜索", "仅在当前演示身份的可见范围内搜索。", hits);
    }

    private static boolean contains(String term, String... values) {
        return String.join(" ", values).toLowerCase(Locale.ROOT).contains(term);
    }
}

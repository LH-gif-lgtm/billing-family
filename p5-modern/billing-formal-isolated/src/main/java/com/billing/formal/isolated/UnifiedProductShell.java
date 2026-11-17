package com.billing.formal.isolated;

import com.billing.app.AppServices;
import com.billing.app.TradeServices;
import com.billing.security.AccessContext;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.ui.PageController;
import java.io.IOException;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * V4.8 统一产品壳（隔离集成候选 ISOLATED_INTEGRATION_CANDIDATE）：
 * 一个 Stage / 一套身份会话 / 一套正式业务服务 / 一个导航；页面全部为正式 FXML 或
 * dev 验收组件，数据来自隔离 SQLite，绝不连接真实账本。
 *
 * <p>导航：首页（家庭驾驶舱 + 商贸/库存/往来/智能库存摘要）→ 商贸经营（正式工作台 FXML）
 * → 财务分析（正式报表 FXML）→ 25 数据集 → 智能库存中心 → 数据安全（正式备份恢复 FXML）
 * → 家庭中心（正式 FXML）。契约：页面切换调用正式 {@link PageController#onShow()}；
 * 失败显示统一错误横幅（不暴露堆栈/SQL）；顶部栏展示当前身份/角色与 COST/EXPORT 状态。
 */
public final class UnifiedProductShell extends BorderPane {
    public static final String NAV_HOME = "shell-nav-home";
    public static final String NAV_TRADE = "shell-nav-trade";
    public static final String NAV_REPORTS = "shell-nav-reports";
    public static final String NAV_DATASETS = "shell-nav-datasets";
    public static final String NAV_DECISION = "shell-nav-decision";
    public static final String NAV_SECURITY = "shell-nav-security";
    public static final String NAV_FAMILY = "shell-nav-family";
    public static final String CONTENT_ID = "shell-content";
    public static final String STATUS_ID = "shell-status";

    private final AppServices family;
    private final TradeServices trade;
    private final long operatorId;
    private final String accountLabel;
    private final DatasetBrowser datasetBrowser;
    private final DecisionCenterService decisionCenter;
    private final DecisionCenterView decisionView;
    private final BorderPane content = new BorderPane();
    private final Label statusLabel = new Label("就绪。数据来自隔离账套；不连接真实家庭账本。");
    private final Label userLabel = new Label();
    private final Label roleLabel = new Label();
    private final Map<String, ToggleButton> navButtons = new LinkedHashMap<>();
    private final Map<String, Parent> pageCache = new LinkedHashMap<>();
    private final ToggleGroup navGroup = new ToggleGroup();
    private String current = "home";
    private boolean dark;

    public UnifiedProductShell(AppServices family, TradeServices trade, long operatorId,
                               String accountLabel, DatasetBrowser datasetBrowser,
                               DecisionCenterService decisionCenter) {
        if (family == null || trade == null) throw new IllegalArgumentException("服务不能为空。");
        this.family = family;
        this.trade = trade;
        this.operatorId = operatorId;
        this.accountLabel = accountLabel;
        this.datasetBrowser = datasetBrowser;
        this.decisionCenter = decisionCenter;
        this.decisionView = new DecisionCenterView(decisionCenter, can(TradeModule.INVENTORY,
                TradeOperation.EXPORT));
        setId("unified-product-shell");
        getStyleClass().add("kit-root");
        setTop(topBar());
        setLeft(sidebar());
        content.setId(CONTENT_ID);
        setCenter(content);
        statusLabel.setId(STATUS_ID);
        statusLabel.getStyleClass().add("muted");
        var bottom = new HBox(statusLabel);
        bottom.setPadding(new Insets(6, 12, 6, 12));
        setBottom(bottom);
        for (var style : new String[]{"theme-light.css", "base.css"}) {
            URL url = getClass().getResource("/css/" + style);
            if (url != null) getStylesheets().add(url.toExternalForm());
        }
        navigate("home");
    }

    private Node topBar() {
        var title = new Label("Billing 统一工作台 · 隔离集成候选");
        title.getStyleClass().add("page-title");
        var account = new Label(accountLabel);
        account.setId("shell-account");
        account.getStyleClass().add("badge");
        roleLabel.setId("shell-role");
        userLabel.setId("shell-user");
        refreshIdentity();
        var cost = badge("COST", can(TradeModule.INVENTORY, TradeOperation.BROWSE)
                && costVisible(), "shell-cost-badge");
        var export = badge("EXPORT", can(TradeModule.INVENTORY, TradeOperation.EXPORT),
                "shell-export-badge");
        var theme = new Button("深色");
        theme.setId("shell-theme");
        theme.getStyleClass().add("secondary");
        theme.setOnAction(event -> {
            dark = !dark;
            theme.setText(dark ? "浅色" : "深色");
            applyTheme();
        });
        var exit = new Button("退出");
        exit.setId("shell-exit");
        exit.getStyleClass().add("secondary");
        exit.setOnAction(event -> javafx.application.Platform.exit());
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var bar = new HBox(10, title, account, spacer, userLabel, roleLabel, cost, export, theme, exit);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("kit-header");
        bar.setPadding(new Insets(10, 12, 10, 12));
        return bar;
    }

    private Label badge(String text, boolean positive, String id) {
        var label = new Label(text + (positive ? " ✓" : " —"));
        label.setId(id);
        label.getStyleClass().add("badge");
        return label;
    }

    private Node sidebar() {
        var nav = new VBox(4);
        nav.getStyleClass().add("kit-nav");
        nav.setPrefWidth(190);
        nav.setPadding(new Insets(8));
        nav.getChildren().addAll(
                navItem(NAV_HOME, "首页", "home"),
                navItem(NAV_TRADE, "商贸经营", "trade"),
                navItem(NAV_REPORTS, "财务分析", "reports"),
                navItem(NAV_DATASETS, "数据集（25）", "datasets"),
                navItem(NAV_DECISION, "智能库存中心", "decision"),
                navItem(NAV_SECURITY, "数据安全", "security"),
                navItem(NAV_FAMILY, "家庭中心", "family"));
        var aside = new VBox(nav, new Label("隔离 SQLite · 无真实账本访问"));
        aside.getStyleClass().add("kit-sidebar");
        aside.setMinWidth(190);
        return aside;
    }

    private ToggleButton navItem(String id, String text, String key) {
        var button = new ToggleButton(text);
        button.setId(id);
        button.getStyleClass().add("nav-item");
        button.setMaxWidth(Double.MAX_VALUE);
        button.setToggleGroup(navGroup);
        button.setOnAction(event -> navigate(key));
        navButtons.put(key, button);
        return button;
    }

    /** 受控导航：懒加载 + 正式页面 onShow 刷新 + 统一错误横幅。 */
    public void navigate(String key) {
        try {
            Node page = switch (key) {
                case "home" -> homePage();
                case "trade" -> formalPage("trade", "/fxml/trade_workbench.fxml");
                case "reports" -> formalPage("reports", "/fxml/reports.fxml");
                case "datasets" -> datasetsPage();
                case "decision" -> decisionPage();
                case "security" -> formalPage("security", "/fxml/security.fxml");
                case "family" -> formalPage("family", "/fxml/family_center.fxml");
                default -> homePage();
            };
            content.setCenter(page);
            current = key;
            var button = navButtons.get(key);
            if (button != null) button.setSelected(true);
            statusLabel.setText("已进入：" + buttonText(key) + " · 数据来自隔离账套。");
        } catch (RuntimeException error) {
            statusLabel.setText("页面加载失败：" + rootMessage(error) + "（详见受控日志）");
        }
    }

    public String currentPage() {
        return current;
    }

    /** 测试诊断：当前内容区根节点类名（null = 空）。 */
    public String centerClassName() {
        var center = content.getCenter();
        return center == null ? "null" : center.getClass().getName();
    }

    private String buttonText(String key) {
        var button = navButtons.get(key);
        return button == null ? key : button.getText();
    }

    private volatile HomeSummary lastSummary;

    private Node homePage() {
        var summary = HomeSummary.build(trade, operatorId, accountLabel,
                userLabel.getText(), roleText(), decisionCenter);
        lastSummary = summary;
        var stats = new HBox(12,
                stat("采购待办", summary.purchasePending() + " 单", "未取消/未关闭"),
                stat("销售待办", summary.salesPending() + " 单", "未取消/未关闭"),
                stat("库存行", summary.skuRows(), "SKU × 仓库"),
                stat("库存金额", summary.inventoryValue(), "COST 权限"),
                stat("应收未结", summary.receivableOpen(), "正式子账"),
                stat("应付未结", summary.payableOpen(), "正式子账"),
                stat("账户净额", summary.fundBalance(), "资金流水合计"));
        var decision = new HBox(12,
                stat("补货建议", summary.replenishmentCount(), summary.decisionNote()),
                stat("库存异常", summary.anomalyCount(), "数据截止 " + summary.dataCutoff()));
        var cockpit = new VBox(10,
                section("商贸与资金总览"), stats,
                section("智能库存"), decision,
                section("家庭财务"),
                formalPage("dashboard", "/fxml/dashboard.fxml"));
        var scroll = new javafx.scene.control.ScrollPane(cockpit);
        scroll.setFitToWidth(true);
        return scroll;
    }

    private Label section(String text) {
        var label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    private Node stat(String title, String value, String hint) {
        var box = new VBox(2, new Label(title), styled(value, "value"), styled(hint, "muted"));
        box.getStyleClass().add("stat");
        box.setPadding(new Insets(6, 10, 6, 10));
        return box;
    }

    private Label styled(String text, String styleClass) {
        var label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private Node datasetsPage() {
        datasetBrowser.refresh();
        return datasetBrowser;
    }

    private Node decisionPage() {
        return decisionView;
    }

    /** 正式 FXML 页面：懒加载缓存 + 切换时调用 onShow 刷新数据。 */
    private Parent formalPage(String key, String resource) {
        Parent cached = pageCache.get(key);
        if (cached != null) {
            notifyShow(cached);
            return cached;
        }
        URL url = getClass().getResource(resource);
        if (url == null) throw new IllegalStateException("缺少界面文件：" + resource);
        try {
            var loader = new FXMLLoader(url);
            Parent root = loader.load();
            root.getProperties().put("billing.controller", loader.getController());
            pageCache.put(key, root);
            notifyShow(root);
            return root;
        } catch (IOException error) {
            throw new IllegalStateException("页面加载失败：" + rootMessage(error), error);
        }
    }

    private void notifyShow(Parent page) {
        var controller = page.getProperties().get("billing.controller");
        if (controller instanceof PageController pageController) pageController.onShow();
    }

    private void refreshIdentity() {
        try {
            AccessContext context = family.securitySession().requireCurrent();
            String name = family.members().findAll().stream()
                    .filter(member -> member.id() == context.memberId())
                    .map(member -> member.name()).findFirst()
                    .orElse("成员 #" + context.memberId());
            userLabel.setText("用户：" + name);
            roleLabel.setText("角色：" + context.role().name());
        } catch (RuntimeException noSession) {
            userLabel.setText("用户：未识别");
            roleLabel.setText("角色：—");
        }
    }

    private String roleText() {
        return roleLabel.getText();
    }

    private boolean can(TradeModule module, TradeOperation operation) {
        try {
            trade.authorization().require(operatorId, module, operation);
            return true;
        } catch (RuntimeException denied) {
            return false;
        }
    }

    private boolean costVisible() {
        try {
            return trade.inventoryAccessService() != null
                    && trade.inventoryAccessService().can(operatorId,
                    com.billing.trade.security.InventoryAction.COST);
        } catch (RuntimeException denied) {
            return false;
        }
    }

    private void applyTheme() {
        // 正式 CSS 已就绪；深色切换通过内联样式模拟（隔离候选的最小实现）。
        setStyle(dark ? "-fx-base: #263238; -fx-background: #1f2a30;" : "");
    }

    private static String rootMessage(Throwable error) {
        var message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    // 测试/验收辅助
    public DatasetBrowser datasetBrowser() {
        return datasetBrowser;
    }

    public DecisionCenterView decisionCenterView() {
        return decisionView;
    }

    public String statusText() {
        return statusLabel.getText();
    }

    public String userText() {
        return userLabel.getText();
    }

    /** 最近一次首页摘要（每次进入首页重建）。 */
    public HomeSummary homeSummary() {
        return lastSummary;
    }
}

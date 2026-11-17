package com.billing.ui.shell;

import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.infra.Messages;
import com.billing.infra.OsIntegration;
import com.billing.infra.Toasts;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.control.AppIcon;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 主窗口控制器（P-01）。
 *
 * <p>职责严格限定为"显示 + 收集输入 + 调用服务"（docs/DESIGN.md §49）：不出现任何 SQL、
 * 不出现业务判断。页面通过 {@link PageLoader} 按需加载并缓存；尚未实现的一级菜单显示
 * "该模块将在阶段 N 实现"——用户与开发者看到的进度完全一致。
 *
 * <h2>V2 的变化（只动"怎么显示"，不动任何业务）</h2>
 * <ul>
 *   <li>侧边栏按 {@link NavItem.NavGroup} 分成「日常 / 分析 / 系统」三组，每项配矢量图标
 *       （{@link AppIcon}）；分组解决的是"12 项平铺，找东西要逐行读"的问题；</li>
 *   <li>「记一笔」从菜单项里提出来，做成侧边栏顶部的实心主操作按钮
 *       （记账软件里最高频的动作不该和其他十一个菜单长一样）；</li>
 *   <li>品牌从顶栏移到侧边栏，顶栏留给"我现在在哪"（{@code pageTitleLabel}）与本月心跳；</li>
 *   <li>顶栏增加主题快捷开关（原来只能进设置页切换）；</li>
 *   <li>顶栏的本月收支改成 KPI 三个数字，并与统计口径保持一致。</li>
 * </ul>
 *
 * <p><b>以上全部不影响任何数据读写</b>：本类只调用既有的 dashboard / recurring / settings 服务，
 * 没有新增查询、没有改变任何写入路径。
 */
public class ShellController {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(ShellController.class);

    @FXML private VBox navBox;
    @FXML private VBox contentArea;
    @FXML private VBox toastLayer;
    @FXML private Label pageTitleLabel;
    @FXML private Label brandLabel;
    @FXML private Label taglineLabel;
    @FXML private StackPane brandMark;
    @FXML private Label monthIncomeLabel;
    @FXML private Label monthExpenseLabel;
    @FXML private Label monthBalanceLabel;
    @FXML private Button btnTheme;
    @FXML private Button btnNewTxn;
    @FXML private Label identityNameLabel;
    @FXML private Label identityRoleLabel;
    @FXML private Label householdNameLabel;
    @FXML private StackPane identityMark;
    @FXML private StackPane identityChevron;
    @FXML private Label dbStatusLabel;
    @FXML private Label pendingStatusLabel;
    @FXML private Label backupStatusLabel;
    @FXML private Label dataLocationLabel;
    @FXML private Label versionLabel;

    private final ToggleGroup navGroup = new ToggleGroup();
    private final Map<NavItem, ToggleButton> navButtons = new EnumMap<>(NavItem.class);

    /** 当前实际显示的页面（与导航高亮分开记：用户取消切换时要把高亮退回去）。 */
    private NavItem currentItem;
    private final PageLoader pageLoader = new PageLoader();
    private Toasts toasts;
    private boolean windowFocusHookInstalled;

    @FXML
    private void initialize() {
        toasts = new Toasts(toastLayer);
        ToastCenter.install(toasts::info);
        PageNavigator.install(this::select, this::openTxnEditor);
        PageNavigator.installTxnDrilldown(this::openTxnDrilldown);

        brandLabel.setText(Messages.App.BRAND);
        taglineLabel.setText(Messages.App.TAGLINE);
        btnNewTxn.setText(Messages.Action.NEW_TXN);
        btnNewTxn.setGraphic(AppIcon.of("plus", 16, 2.2));
        identityMark.getChildren().setAll(AppIcon.of("member", 18, 1.8));
        identityChevron.getChildren().setAll(AppIcon.of("arrow-right", 14, 1.8));
        PageNavigator.installNewTxn(this::newTxnShortcut);
        PageNavigator.installIdentityActions(this::switchMember, this::logout);

        buildNavigation();
        initIdentityControls();
        initThemeButton();
        initMonthSummary();
        initStatusBar();
        select(navButtons.containsKey(NavItem.DASHBOARD) ? NavItem.DASHBOARD : NavItem.ACCOUNT);
        installWindowFocusRevalidation();
    }

    /**
     * 窗口重新获得焦点时通知当前页面检查外部数据库变化。
     *
     * <p>只通知页面，不直接刷新；页面在 ERROR 状态会忽略，避免“错误弹窗关闭→
     * 重新获得焦点→再次查询失败→再次弹窗”的循环。
     */
    private void installWindowFocusRevalidation() {
        contentArea.sceneProperty().addListener((observable, oldScene, scene) -> {
            if (scene == null) {
                return;
            }
            scene.windowProperty().addListener((windowObservable, oldWindow, window) -> {
                if (window == null || windowFocusHookInstalled) {
                    return;
                }
                windowFocusHookInstalled = true;
                window.focusedProperty().addListener((focusObservable, wasFocused, focused) -> {
                    if (focused && currentItem != null) {
                        pageLoader.notifyWindowFocused(currentItem);
                    }
                });
            });
        });
    }

    private void initIdentityControls() {
        var session = AppContext.current().services().securitySession();
        session.onClearSensitiveState(() -> {
            if (currentItem != null) {
                pageLoader.notifyHidden(currentItem);
            }
            pageLoader.clear();
            contentArea.getChildren().clear();
            currentItem = null;
        });
        refreshIdentity();
    }

    private void refreshIdentity() {
        var services = AppContext.current().services();
        var current = services.securitySession().currentOrNull();
        if (current == null) {
            identityNameLabel.setText(SmokeMode.enabled() ? "界面验证" : "未登录");
            identityRoleLabel.setText(SmokeMode.enabled() ? "安全演示模式" : "请选择家庭成员");
            householdNameLabel.setText("我的家 · 未登录");
            return;
        }
        String name = services.members().findById(current.memberId())
                .map(com.billing.domain.Member::name).orElse("成员 " + current.memberId());
        identityNameLabel.setText(name);
        identityRoleLabel.setText(switch (current.role()) {
            case ADMIN -> "家庭管理员";
            case MEMBER -> "普通成员";
            case GUEST -> "访客 · 只读";
        });
        householdNameLabel.setText(switch (current.role()) {
            case ADMIN -> "我的家 · 本地管理员";
            case MEMBER -> "我的家 · 普通成员";
            case GUEST -> "我的家 · 访客";
        });
    }

    private void switchMember() {
        var services = AppContext.current().services();
        var selected = com.billing.ui.security.MemberLoginDialog.show(window());
        if (selected.isEmpty()) return;
        try {
            // R-P2-6 D1：切换并精确吊销发起者会话（两级失败阶梯见 SecuritySession）
            services.securitySession().switchAndRevoke(
                    services.authenticationService()::logout, selected.get());
        } catch (RuntimeException failure) {
            // R-P2-6 F-2：失败阶梯的 UI 终态处理（三种终态与 SecuritySession 保持一致）
            if (services.securitySession().currentOrNull() == null) {
                // 吊销失败 + 回滚失败 → fail-closed：走既有强制重新登录流程
                org.slf4j.LoggerFactory.getLogger(ShellController.class)
                        .warn("成员切换失败且回滚不可用，进入强制重新登录：{}", failure.toString(), failure);
                logout();
            } else {
                // F1 切换失败 / F2 吊销失败但回滚成功：仍以原成员身份继续，UI 与状态一致
                refreshIdentity();
                if (failure instanceof com.billing.db.DbException) {
                    toasts.info("数据库操作进行中，请稍后再试切换成员");
                } else {
                    toasts.info("切换未完成，仍以原成员身份继续");
                }
                org.slf4j.LoggerFactory.getLogger(ShellController.class)
                        .warn("成员切换未完成（已保持原身份）：{}", failure.toString(), failure);
            }
            return;
        }
        refreshIdentity();
        select(NavItem.DASHBOARD);
        toasts.info("已切换成员，旧成员的页面状态与敏感缓存已清除");
    }

    private void logout() {
        var services = AppContext.current().services();
        services.securitySession().logout();
        var login = com.billing.ui.security.MemberLoginDialog.show(window());
        if (login.isEmpty()) {
            javafx.application.Platform.exit();
            return;
        }
        services.securitySession().switchTo(login.get());
        refreshIdentity();
        select(NavItem.DASHBOARD);
    }

    @FXML
    private void onOpenProfile() {
        select(NavItem.PROFILE);
    }

    /** 供窗口/导航使用：当前场景所属窗口（用于对话框的 owner）。 */
    public Window window() {
        return contentArea.getScene() == null ? null : contentArea.getScene().getWindow();
    }

    /** 显示 Toast 的入口，供后续阶段的页面复用。 */
    public Toasts toasts() {
        return toasts;
    }

    /** 启动提示：数据目录回退（G-39）与环境风险必须在窗口出现后立即告知用户。 */
    public void showStartupNotices() {
        StartupNotices.showIfNeeded(window(), AppContext.current().paths());
    }

    /**
     * 按分组构建侧边栏导航（V2）。
     *
     * <p>分组标题只是"视觉路标"，不可点击、也不参与选中状态——{@link #navButtons} 里只有真实模块，
     * 因此 {@link #restoreSelection()} 这类逻辑完全不受分组影响。
     *
     * <p>未实现的模块仍然禁用并挂上"将在阶段 N 实现"的提示：进度对用户与开发者是同一份事实。
     */
    private void buildNavigation() {
        NavItem.NavGroup previous = null;
        for (NavItem item : groupedOrder()) {
            if (item.group() != previous) {
                navBox.getChildren().add(groupHeader(item.group()));
                previous = item.group();
            }
            ToggleButton button = navButton(item);
            navButtons.put(item, button);
            navBox.getChildren().add(button);
        }
    }

    /**
     * 侧边栏的显示顺序：按枚举里的分组归类，组内保持枚举声明顺序。
     *
     * <p>不直接按 {@code values()} 原序排列，是因为「记一笔」在枚举里排第二、却已经被提到顶部主按钮；
     * 让它在菜单里再出现一次会让用户以为是两个不同的功能。
     */
    private List<NavItem> groupedOrder() {
        List<NavItem> ordered = new ArrayList<>();
        for (NavItem.NavGroup group : NavItem.NavGroup.values()) {
            for (NavItem item : NavItem.values()) {
                if (item.group() == group && item != NavItem.NEW_TXN
                        && item.visibleInNavigation()) {
                    ordered.add(item);
                }
            }
        }
        return ordered;
    }

    private Label groupHeader(NavItem.NavGroup group) {
        Label header = new Label(group.label());
        // 复用 .nav-section（分组标题样式在 V1 就定义了，只是当时没有分组可标）
        header.getStyleClass().add("nav-section");
        header.setMaxWidth(Double.MAX_VALUE);
        return header;
    }

    private ToggleButton navButton(NavItem item) {
        ToggleButton button = new ToggleButton(item.label());
        button.getStyleClass().add("nav-item");
        button.setToggleGroup(navGroup);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setContentDisplay(ContentDisplay.LEFT);
        button.setGraphicTextGap(10);
        // 图标名写错时 AppIcon 会当场抛异常——宁可启动即失败，也不要一个看不见的空图标
        button.setGraphic(AppIcon.of(item.icon(), 16));
        Tooltip tooltip = new Tooltip(item.description());
        if (!item.availableInCurrentStage()) {
            button.setDisable(true);
            tooltip.setText(String.format(Messages.Placeholder.NOT_IMPLEMENTED_TEMPLATE,
                    item.plannedStage()));
        } else {
            // 必须走 select() 而不是 showPage()：
            // showPage 只换内容，不检查"当前页面能不能离开"（G-42）、不更新 currentItem、
            // 也不刷新顶栏与状态栏。走 showPage 的后果是——
            // 在「记一笔」填了一半点侧边栏会被直接切走（内容丢失且没有任何提示），
            // 而且切页后顶栏的本月收支/待确认数量停在旧值。
            button.setOnAction(e -> select(item));
        }
        button.setTooltip(tooltip);
        return button;
    }

    /**
     * 切换到某个一级模块。
     *
     * <p>切换之前先问当前页面"能不能走"（G-42）：带表单的页面（「记一笔」）会在这里拦住
     * "填了一半就切页"的情况。用户选择留下时，<b>连导航高亮都要退回去</b>——
     * 否则会出现"高亮已跳到新菜单、内容还停在旧页面"的分裂状态。
     */
    private void select(NavItem item) {
        if (item != currentItem && !mayLeaveCurrentPage(item)) {
            restoreSelection();
            return;
        }
        if (currentItem != null && currentItem != item) {
            pageLoader.notifyHidden(currentItem);
        }
        currentItem = item;
        ToggleButton button = navButtons.get(item);
        if (button != null) {
            button.setSelected(true);
        }
        showPage(item);
        // 切换页面时顺带刷新待确认数量与本月收支：用户刚记完账或刚确认完草稿，
        // 切回来时这两处数字应当立刻跟着变
        refreshPendingStatus();
        refreshMonthSummary();
    }

    /** 当前页面是否允许离开（默认允许）。 */
    private boolean mayLeaveCurrentPage(NavItem target) {
        if (currentItem == null) {
            return true;
        }
        return pageLoader.controllerOf(currentItem)
                .filter(PageController.class::isInstance)
                .map(PageController.class::cast)
                .map(PageController::canLeave)
                .orElse(true);
    }

    /** 把导航高亮恢复到"当前实际显示的页面"（用户取消了切换时）。 */
    private void restoreSelection() {
        if (currentItem == null) {
            return;
        }
        ToggleButton button = navButtons.get(currentItem);
        if (button != null) {
            button.setSelected(true);
        }
    }

    // ==================================================================
    // 顶栏：我现在在哪 + 本月心跳 + 主题
    // ==================================================================

    /**
     * 顶栏的主题快捷开关。
     *
     * <p>按钮上显示的是<b>点击后会变成什么</b>（"深色"表示点了就变深色），而不是当前主题——
     * 按钮的功能是"动作"，写当前值会让人以为点了没反应。
     *
     * <p>写入走的还是设置页那一套：{@code app_setting} 里同一个键、同一个类型标注，
     * 因此从顶栏切和从设置页切，重启后的结果完全一致。
     */
    private void initThemeButton() {
        btnTheme.setGraphic(AppIcon.of("settings", 16));
        btnTheme.setContentDisplay(ContentDisplay.LEFT);
        btnTheme.setGraphicTextGap(8);
        updateThemeButton();
    }

    private void updateThemeButton() {
        String themeId = ThemeManager.currentTheme();
        String next = ThemeManager.THEME_DARK.equals(themeId)
                ? ThemeManager.THEME_LIGHT : ThemeManager.THEME_DARK;
        btnTheme.setText(ThemeManager.THEME_DARK.equals(next)
                ? Messages.Shell.THEME_TO_DARK : Messages.Shell.THEME_TO_LIGHT);
        btnTheme.setTooltip(new Tooltip(String.format(Messages.Shell.THEME_TOOLTIP_TEMPLATE,
                ThemeManager.labelOf(themeId), ThemeManager.labelOf(next))));
    }

    @FXML
    private void onToggleTheme() {
        try {
            // 切换逻辑集中在 ThemeManager：顶栏与命令面板走同一条路径，不会出现"从这边切不落库"
            String next = ThemeManager.toggleFromSettings();
            updateThemeButton();
            toasts.info(String.format(Messages.Shell.THEME_SWITCHED_TEMPLATE,
                    ThemeManager.labelOf(next)));
        } catch (RuntimeException e) {
            // 换主题失败不该打断使用：弹一句说明，界面留在原主题
            log.debug("切换主题失败：{}", e.toString());
            toasts.warn("切换主题失败，界面保持原样");
        }
    }

    /** 供测试与截图工具：让顶栏主题按钮的文案与当前设置对齐。 */
    public void refreshThemeButton() {
        updateThemeButton();
    }

    /**
     * 顶栏的「本月心跳」：本月收入 / 支出 / 结余。
     *
     * <p>三个数字都来自统计口径（{@code DashboardService.currentMonthTotals}），
     * 因此与总览页、报表页、预算页完全一致——顶栏是最容易被看到的地方，
     * 它上面的数字与别处不一致是最伤信任的一种不一致。
     *
     * <p>数据库尚未就绪时显示占位符而不是 0：0 会被理解成"本月真的没有收支"（G-44）。
     */
    private void initMonthSummary() {
        AppContext context = AppContext.current();
        if (!context.hasDatabase()) {
            showPlaceholderMonthSummary("数据库尚未就绪");
            return;
        }
        try {
            refreshMonthSummary();
        } catch (RuntimeException e) {
            log.debug("读取本月收支失败：{}", e.toString());
            showPlaceholderMonthSummary("暂时无法读取");
        }
    }

    /** 每次切换页面时刷新：用户刚记完一笔，切回来顶栏数字应当立刻变。 */
    private void refreshMonthSummary() {
        AppContext context = AppContext.current();
        if (!context.hasDatabase()) {
            return;
        }
        try {
            var actor = context.services().securitySession().currentOrNull();
            if (actor == null) {
                showPlaceholderMonthSummary("尚未登录");
                return;
            }
            com.billing.domain.PeriodTotals totals = context.services().familyFinanceService()
                    .totals(actor, com.billing.domain.DateRange.ofMonth(java.time.LocalDate.now()));
            monthIncomeLabel.setText("本月收入 " + totals.income().format());
            monthExpenseLabel.setText("本月支出 " + totals.expense().format());
            monthBalanceLabel.setText("本月" + totals.netText());
        } catch (RuntimeException e) {
            showPlaceholderMonthSummary("暂时无法读取");
            log.debug("刷新本月收支失败：{}", e.toString());
        }
    }

    private void showPlaceholderMonthSummary(String reason) {
        String dash = "—";
        monthIncomeLabel.setText("本月收入 " + dash);
        monthExpenseLabel.setText("本月支出 " + dash);
        monthBalanceLabel.setText("本月结余 " + dash);
        for (Label label : new Label[] {monthIncomeLabel, monthExpenseLabel, monthBalanceLabel}) {
            label.setTooltip(new Tooltip(reason));
        }
    }

    // ==================================================================
    // 侧边栏底部与状态栏
    // ==================================================================

    private void initStatusBar() {
        AppContext context = AppContext.current();
        AppPaths paths = context.paths();

        dbStatusLabel.setText(context.hasDatabase()
                ? String.format(Messages.Status.DB_READY_TEMPLATE, context.database().schemaVersion())
                : Messages.Status.DB_NOT_READY);
        backupStatusLabel.setText(Messages.Status.BACKUP_NONE);
        initPendingStatus(context);

        dataLocationLabel.setText(Messages.Status.DATA_LOCATION_PREFIX + paths.dataDir());
        dataLocationLabel.setTooltip(new Tooltip("点击可在文件管理器中打开"));
        dataLocationLabel.getStyleClass().add("clickable");
        dataLocationLabel.setOnMouseClicked(e -> openDirectoryOrWarn(paths.dataDir()));

        versionLabel.setText(AppVersion.describe());
    }

    /**
     * 状态栏的「待确认账单 N 笔」（DESIGN §6.6）。
     *
     * <p>固定账单到期只生成草稿、绝不自动入账，所以<b>必须有人告诉用户"有草稿等着你确认"</b>——
     * 否则这笔账会一直躺在待确认页里，用户却以为已经记上了。点击直接跳到固定账单页。
     */
    private void initPendingStatus(AppContext context) {
        if (!context.hasDatabase()) {
            pendingStatusLabel.setVisible(false);
            pendingStatusLabel.setManaged(false);
            return;
        }
        refreshPendingStatus();
        pendingStatusLabel.getStyleClass().add("clickable");
        pendingStatusLabel.setTooltip(new Tooltip("点击打开「固定账单」处理这些待确认账单"));
        pendingStatusLabel.setOnMouseClicked(e -> PageNavigator.open(NavItem.RECURRING));
    }

    /** 每次切换页面时刷新：确认完一批之后数字应当立刻变小。 */
    private void refreshPendingStatus() {
        AppContext context = AppContext.current();
        if (!context.hasDatabase()) {
            return;
        }
        try {
            var actor = context.services().securitySession().currentOrNull();
            if (actor == null) {
                pendingStatusLabel.setText(Messages.Status.PENDING_NONE);
                return;
            }
            long pending = context.services().familyFinanceService().pendingRecurringCount(actor);
            pendingStatusLabel.setText(pending == 0
                    ? Messages.Status.PENDING_NONE
                    : String.format(Messages.Status.PENDING_COUNT_TEMPLATE, pending));
            // 有草稿等着确认时给一点视觉提示：这是需要用户动手的事，不该和"无"长得一样
            pendingStatusLabel.getStyleClass().remove("pending-active");
            if (pending > 0) {
                pendingStatusLabel.getStyleClass().add("pending-active");
            }
        } catch (RuntimeException e) {
            // 状态栏永远不该成为启动或导航的失败点
            pendingStatusLabel.setText(Messages.Status.PENDING_NONE);
            log.debug("读取待确认账单数量失败：{}", e.toString());
        }
    }

    // ==================================================================
    // 页面加载
    // ==================================================================

    /** 显示一个页面；未实现的模块显示占位说明，页面加载失败走统一错误出口。 */
    private void showPage(NavItem item) {
        pageTitleLabel.setText(item.label());
        try {
            Parent page = pageLoader.load(item);
            if (page != null) {
                VBox.setVgrow(page, Priority.ALWAYS);
                contentArea.getChildren().setAll(page);
                // 轻度淡入（160ms）：比硬切舒服，又不至于让人等。测试环境下自动关闭——
                // 动画会让"渲染完成"这个时刻变得不确定。
                com.billing.ui.control.Animations.fadeInIfEnabled(page);
                pageLoader.notifyShown(item);
                return;
            }
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
        contentArea.getChildren().setAll(
                pageTitle(item.label()),
                pageSubtitle(String.format(Messages.Placeholder.NOT_IMPLEMENTED_TEMPLATE, item.plannedStage())),
                pageBody(item.description()));
    }

    private Label pageTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("page-title");
        return label;
    }

    private Label pageSubtitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("page-subtitle");
        return label;
    }

    private Label pageBody(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("page-body");
        label.setWrapText(true);
        label.setMaxWidth(620);
        return label;
    }

    @FXML
    private void onNewTxn() {
        select(NavItem.NEW_TXN);
    }

    /**
     * 快捷键入口：跳到「记一笔」并开始一笔新账（G-47：{@code Ctrl+N}）。
     *
     * <p>从菜单切到「记一笔」时，如果表单里还有没保存的内容，会先问一句（G-42）——
     * 快捷键不该绕过这道保护。
     */
    /** 仅供冒烟验收：按枚举名打开页面（不改变正常运行路径）。 */
    public void selectForSmoke(String navName) {
        select(NavItem.valueOf(navName));
    }

    public void newTxnShortcut() {
        select(NavItem.NEW_TXN);
        pageLoader.controllerOf(NavItem.NEW_TXN)
                .filter(com.billing.ui.txn.TxnEditController.class::isInstance)
                .map(com.billing.ui.txn.TxnEditController.class::cast)
                .ifPresent(com.billing.ui.txn.TxnEditController::startNewTxn);
    }

    /** 打开「记一笔」页并载入指定账单用于修改（由账单列表页触发）。 */
    private void openTxnEditor(long txnId) {
        select(NavItem.NEW_TXN);
        pageLoader.controllerOf(NavItem.NEW_TXN)
                .filter(com.billing.ui.txn.TxnEditController.class::isInstance)
                .map(com.billing.ui.txn.TxnEditController.class::cast)
                .ifPresent(controller -> controller.editExisting(txnId));
    }

    private void openTxnDrilldown(PageNavigator.TxnDrilldown context) {
        select(NavItem.TXN);
        // 当前表单若拒绝离开，不能把筛选写入后台缓存的账单页。
        if (currentItem != NavItem.TXN) {
            return;
        }
        pageLoader.controllerOf(NavItem.TXN)
                .filter(com.billing.ui.txn.TxnListController.class::isInstance)
                .map(com.billing.ui.txn.TxnListController.class::cast)
                .ifPresent(controller -> controller.applyDrilldown(context));
    }

    private void openDirectoryOrWarn(java.nio.file.Path dir) {
        if (!OsIntegration.openDirectory(dir)) {
            toasts.warn("无法自动打开目录，路径为：" + dir);
        }
    }
}

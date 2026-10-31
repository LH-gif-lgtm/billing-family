package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.shell.NavItem;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 布局几何断言（V2 Phase B）。
 *
 * <h2>为什么要有这个测试</h2>
 * "卡片等宽吗""有没有重叠""是不是排成两列"——这些用肉眼能看出来，但看图的人会累、
 * 会漏、会在改了一行 CSS 之后忘掉重新看。而它们全都可以<b>用坐标精确表达</b>：
 * 等宽就是四个宽度在 1px 内相等，两列就是 x 坐标只有两个取值。
 *
 * <p>于是把"好看"里可验证的那部分变成断言：改坏了立刻红，不需要有人再审一遍截图。
 * 视觉上真正主观的部分（配色是否舒服、信息层级是否合理）仍然由人来判断。
 *
 * <p>本测试真实加载外壳并完成布局，因此它验证的是<b>界面算出来的几何</b>，
 * 而不是"FXML 里写了什么"。
 */
class LayoutGeometryTest {

    private static final int WIDTH = 1280;
    private static final int HEIGHT = 800;

    /** 等宽判定容差：布局引擎会做像素取整，要求"分毫不差"会得到假失败。 */
    private static final double TOLERANCE = 1.0;

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> { });
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @BeforeEach
    void installContext() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过布局检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        seed(services);
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("总览页：四个主数字卡等宽、同高、同一行、互不重叠")
    void metricCardsAreEqualAndAligned() throws Exception {
        Pane metricPane = (Pane) lookup(loadShellWithPulses(), "#metricPane");
        List<Node> cards = new ArrayList<>(metricPane.getChildrenUnmodifiable());
        assertEquals(4, cards.size(), "主数字卡应当是 4 张（收入/支出/结余/总资产）");

        double firstTop = bounds(cards.get(0)).getMinY();
        double firstHeight = bounds(cards.get(0)).getHeight();
        for (Node card : cards) {
            Bounds box = bounds(card);
            assertEquals(firstTop, box.getMinY(), TOLERANCE,
                    "四张卡必须在同一行上（纵向错开会让整块区域显得歪）");
            assertEquals(firstHeight, box.getHeight(), TOLERANCE,
                    "四张卡必须同高（内容行数不同导致的参差不齐最显眼）");
        }
        assertEqualWidths(cards, "主数字卡");

        // 相邻卡片不能挨上：间距为 0 时卡片会糊成一片
        List<Node> sorted = cards.stream()
                .sorted(java.util.Comparator.comparingDouble(node -> bounds(node).getMinX()))
                .toList();
        for (int i = 1; i < sorted.size(); i++) {
            double gap = bounds(sorted.get(i)).getMinX() - bounds(sorted.get(i - 1)).getMaxX();
            assertTrue(gap > 4, "卡片之间要有可见间距，实际 " + gap + "px");
        }
        // 整行要铺满：右边留一大块空白会让四张卡看起来"没排好"
        double used = bounds(sorted.get(sorted.size() - 1)).getMaxX()
                - bounds(sorted.get(0)).getMinX();
        assertEquals(metricPane.getWidth(), used, 2.0, "四张卡应当铺满整行");
    }

    @Test
    @DisplayName("150% 大字号：首页月份、四项金额与图表标题不得显示省略号")
    void dashboardCriticalTextIsCompleteAtLargeFont() throws Exception {
        Parent shell = loadShellAtSize(1280, 800, 1.5);

        assertRenderedTextComplete((Label) lookup(shell, "#monthLabel"), "月份");

        Pane metrics = (Pane) lookup(shell, "#metricPane");
        assertEquals(4, metrics.getChildren().size(), "大字号下四项财务指标不能丢失");
        for (Node card : metrics.getChildren()) {
            Label value = (Label) card.lookup(".metric-value");
            assertNotNull(value, "每张财务卡都应有金额");
            assertRenderedTextComplete(value, "财务金额 " + value.getText());
            Bounds valueBounds = bounds(value);
            Bounds cardBounds = bounds(card);
            assertTrue(valueBounds.getMinX() >= cardBounds.getMinX() - TOLERANCE
                            && valueBounds.getMaxX() <= cardBounds.getMaxX() + TOLERANCE,
                    "金额必须完整留在卡片内：" + value.getText());
        }

        int chartTitles = 0;
        for (Node card : shell.lookupAll(".insight-card")) {
            Node title = card.lookup(".card-title");
            if (title instanceof Label label) {
                chartTitles++;
                assertRenderedTextComplete(label, "图表标题 " + label.getText());
            }
            Node chartTitle = card.lookup(".chart-title");
            if (chartTitle instanceof Label label && label.isVisible()
                    && label.getText() != null && !label.getText().isBlank()) {
                chartTitles++;
                assertTrue(label.isWrapText(), "图表内部标题必须允许换行：" + label.getText());
                assertRenderedTextComplete(label, "图表内部标题 " + label.getText());
            }
        }
        assertTrue(chartTitles >= 4, "应检查到四张图表标题，实际 " + chartTitles);
    }

    @Test
    @DisplayName("总览页：区块顺序是「需要处理 → 主数字 → 图表 → 最近账单」")
    void dashboardSectionsAreOrdered() throws Exception {
        Parent shell = loadShellWithPulses();

        double attentionY = bounds(lookup(shell, "#attentionPane")).getMinY();
        double metricY = bounds(lookup(shell, "#metricPane")).getMinY();
        double chartY = bounds(lookup(shell, "#monthlyChart")).getMinY();
        double recentY = bounds(lookup(shell, "#recentTable")).getMinY();

        assertTrue(attentionY < metricY,
                "「需要处理」要在主数字之上（有事要动手，先看到）");
        assertTrue(metricY < chartY, "主数字要在图表之上（先看结论，再看趋势）");
        assertTrue(chartY < recentY, "最近账单要排在图表之后（明细在最后）");
    }

    @Test
    @DisplayName("总览页：两张主图形成 55/45 主次布局，原有次级图表仍保持两列")
    void chartCardsFollowDashboardHierarchy() throws Exception {
        Parent shell = loadShellWithPulses();
        GridPane primary = (GridPane) lookup(shell, "#primaryInsights");
        List<Node> mainCards = new ArrayList<>(primary.getChildren());
        assertEquals(2, mainCards.size(), "首屏只保留趋势和分类两张主图");
        assertTrue(bounds(mainCards.get(0)).getWidth() > bounds(mainCards.get(1)).getWidth(),
                "趋势图应比分类图更宽，形成 55/45 的主次层级");
        assertEquals(bounds(mainCards.get(0)).getMinY(), bounds(mainCards.get(1)).getMinY(), TOLERANCE,
                "两张主图必须顶部对齐");

        GridPane secondary = (GridPane) lookup(shell, "#secondaryInsights");
        List<Node> secondaryCards = new ArrayList<>(secondary.getChildren());
        assertEquals(2, secondaryCards.size(), "近 30 天与账户分布两项能力必须保留");
        assertEqualWidths(secondaryCards, "次级图表卡");
    }

    @Test
    @DisplayName("总览页：图表有真实高度（图表在布局收缩时最容易变成 0 高度的一条线）")
    void chartsHaveRealHeight() throws Exception {
        Parent shell = loadShellWithPulses();
        for (String id : List.of("#monthlyChart", "#categoryChart", "#dailyChart", "#balanceChart")) {
            Node chart = lookup(shell, id);
            assertTrue(bounds(chart).getHeight() >= 200,
                    id + " 的高度应不低于 200px，实际 " + bounds(chart).getHeight());
            assertTrue(bounds(chart).getWidth() >= 300,
                    id + " 的宽度应不低于 300px，实际 " + bounds(chart).getWidth());
        }
    }

    @Test
    @DisplayName("外壳：侧边栏、内容区、状态栏三者不重叠，且内容区拿到大部分宽度")
    void shellRegionsDoNotOverlap() throws Exception {
        Parent shell = loadShellWithPulses();
        Bounds sidebar = bounds(lookup(shell, ".sidebar"));
        Bounds content = bounds(lookup(shell, ".content"));
        Bounds statusbar = bounds(lookup(shell, ".statusbar"));

        assertTrue(sidebar.getMaxX() <= content.getMinX() + TOLERANCE,
                "侧边栏与内容区不能重叠：侧边栏右边界 " + sidebar.getMaxX()
                        + "，内容区左边界 " + content.getMinX());
        assertTrue(content.getMaxY() <= statusbar.getMinY() + TOLERANCE,
                "内容区不能压到状态栏上");
        assertTrue(content.getWidth() > sidebar.getWidth() * 3,
                "内容区应当明显宽于侧边栏（侧边栏宽 " + sidebar.getWidth()
                        + "，内容区宽 " + content.getWidth() + "）");
    }

    @Test
    @DisplayName("状态栏：四个信息各自完整显示，没有被挤出窗口或截断")
    void statusBarItemsFit() throws Exception {
        Parent shell = loadShellWithPulses();
        Node statusbar = lookup(shell, ".statusbar");

        for (String id : List.of("#pendingStatusLabel", "#backupStatusLabel",
                "#dataLocationLabel", "#versionLabel")) {
            Node item = lookup(shell, id);
            assertTrue(item.isVisible(), id + " 应当可见");
            Bounds box = bounds(item);
            assertTrue(box.getWidth() > 0, id + " 宽度为 0，文字被完全挤掉了");
            assertTrue(box.getMinX() >= bounds(statusbar).getMinX() - TOLERANCE
                            && box.getMaxX() <= bounds(statusbar).getMaxX() + TOLERANCE,
                    id + " 超出了状态栏范围（会被窗口边缘裁掉）");
        }
        // 数据目录是最长的一项：它必须在状态栏里真的放得下
        Node location = lookup(shell, "#dataLocationLabel");
        assertTrue(bounds(location).getWidth() > 120,
                "数据位置标签只剩 " + bounds(location).getWidth() + "px，路径会被截断得看不懂");
    }

    @Test
    @DisplayName("窗口变大时四张主数字卡跟着变宽（固定宽度会让大窗口里右侧空一大片）")
    void metricCardsGrowWithWindow() throws Exception {
        Parent narrow = loadShellWithPulses();
        double narrowWidth = bounds(lookup(narrow, "#metricPane")).getWidth();

        Parent wide = loadShellWithPulses(WIDTH + 400);
        double wideWidth = bounds(lookup(wide, "#metricPane")).getWidth();

        assertTrue(wideWidth > narrowWidth + 300,
                "窗口宽了 400px，主数字区应当跟着变宽：窄 " + narrowWidth + " → 宽 " + wideWidth);
    }

    @Test
    @DisplayName("页签页：同一屏上只有一个 Primary 按钮（运行期实测，而不是数 FXML 文本）")
    void tabbedPagesShowExactlyOnePrimaryButton() throws Exception {
        // 设计系统规定"同一屏最多一个主色实心按钮"（DesignSystemTest 静态检查 FXML 文本）。
        // 这条测试是它的运行期对照：TabPane 只会把**当前选中页签**的内容挂进场景图，
        // 因此这里数到的就是用户此刻真实看得见的按钮数量。
        assertPrimaryButtonCount("/fxml/recurring.fxml", 0);
        assertPrimaryButtonCount("/fxml/recurring.fxml", 1);
        assertPrimaryButtonCount("/fxml/import.fxml", 0);
        assertPrimaryButtonCount("/fxml/import.fxml", 2);
    }

    /** 是否真的会被用户看到：自身与所有祖先都 visible（JavaFX 的 isVisible 只看自己）。 */
    private static boolean effectivelyVisible(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
        }
        return true;
    }

    /** 加载页面、切到第 {@code tabIndex} 个页签，然后数一数看得见的 Primary 按钮。 */
    private void assertPrimaryButtonCount(String fxml, int tabIndex) throws Exception {
        AtomicReference<Integer> count = new AtomicReference<>(-1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(LayoutGeometryTest.class.getResource(fxml));
                Parent root = loader.load();
                Scene scene = new Scene(root, WIDTH, HEIGHT);
                scene.getStylesheets().addAll(
                        LayoutGeometryTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        LayoutGeometryTest.class.getResource("/css/base.css").toExternalForm());
                Object controller = loader.getController();
                if (controller instanceof PageController pageController) {
                    pageController.onShow();
                }
                afterPulses(5, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        javafx.scene.control.TabPane tabs =
                                (javafx.scene.control.TabPane) root.lookup(".tab-pane");
                        if (tabs != null) {
                            tabs.getSelectionModel().select(tabIndex);
                            root.applyCss();
                            root.layout();
                        }
                        // TabPane 只把选中页签的内容挂进场景图，因此这一次查找的结果
                        // 就等于"用户此刻在这一屏上真实看得见的 Primary 按钮"。
                        // 但必须排除**隐藏的**按钮：表格占位符里的空状态动作按钮也带
                        // primary-button 类（只是 visible=false），不排除就会多数出一个。
                        count.set((int) root.lookupAll(".primary-button").stream()
                                .filter(LayoutGeometryTest::effectivelyVisible)
                                .count());
                    } catch (Throwable t) {
                        failure.set(t);
                    } finally {
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                failure.set(t);
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "页面加载超时：" + fxml);
        if (failure.get() != null) {
            throw new AssertionError("页面检查失败：" + fxml, failure.get());
        }
        assertEquals(1, count.get(),
                String.format("%s 的第 %d 个页签下应当只有 1 个 Primary 按钮（实际 %d）——"
                        + "同一屏出现多个主色实心按钮，用户就得猜哪个是主操作",
                        fxml, tabIndex, count.get()));
    }

    @Test
    @DisplayName("最窄窗口 + 最大字号：顶栏页面名、家庭入口与主题按钮不会重叠或溢出")
    void topbarFitsAtMinimumWindowSize() throws Exception {
        // 最坏组合：窗口拖到最小（980×620，与 BillingApplication 的 minWidth 一致）+ 字号 130%
        Parent shell = loadShellAtSize(980, 620, 1.3);

        Bounds topbar = bounds(lookup(shell, ".topbar"));
        List<Node> items = List.of(lookup(shell, "#pageTitleLabel"), lookup(shell, ".local-identity"),
                lookup(shell, "#btnTheme"));
        for (Node item : items) {
            Bounds box = bounds(item);
            assertTrue(box.getWidth() > 0, "顶栏元素宽度为 0（文字被挤没了）：" + item);
            assertTrue(box.getMinX() >= topbar.getMinX() - TOLERANCE
                            && box.getMaxX() <= topbar.getMaxX() + TOLERANCE,
                    "顶栏元素超出顶栏范围会被窗口边缘裁掉：" + box);
        }

        // 元素之间不能重叠：最窄窗口下仍要保留清晰的页面、家庭和主题入口。
        List<Node> sorted = new ArrayList<>(items);
        sorted.sort(java.util.Comparator.comparingDouble(node -> bounds(node).getMinX()));
        for (int i = 1; i < sorted.size(); i++) {
            double gap = bounds(sorted.get(i)).getMinX() - bounds(sorted.get(i - 1)).getMaxX();
            assertTrue(gap >= -TOLERANCE,
                    "顶栏两个元素重叠了（间隙 " + gap + "px）——最窄窗口下最先出问题的地方");
        }
    }

    @Test
    @DisplayName("所有页面：工具条里的控件不会被挤出容器（窗口拖到最窄时也不）")
    void toolbarsDoNotOverflowAtMinimumWidth() throws Exception {
        List<String> offenders = new ArrayList<>();
        for (NavItem item : NavItem.values()) {
            if (item.fxmlPath() == null) {
                continue;
            }
            // 980×620 是 BillingApplication 里设置的最小窗口尺寸：窗口不能再小了，
            // 因此"最窄窗口下工具条不溢出"就是必须守住的底线
            int clipped = countClippedToolbarChildren(item.fxmlPath(), 980, 620);
            if (clipped > 0) {
                offenders.add(item.label() + " 有 " + clipped + " 个控件被挤出工具条");
            }
        }
        assertTrue(offenders.isEmpty(),
                "最窄窗口（980×620）下这些页面的工具条装不下全部控件，"
                        + "会出现按钮被裁一半或点不到：\n  " + String.join("\n  ", offenders));
    }

    /** 数一数某个页面上有多少个工具条控件超出了它所在容器的右边界。 */
    private int countClippedToolbarChildren(String fxml, int width, int height) throws Exception {
        AtomicReference<Integer> clipped = new AtomicReference<>(0);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(LayoutGeometryTest.class.getResource(fxml));
                Parent root = loader.load();
                if (loader.getController() instanceof PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, width, height);
                scene.getStylesheets().addAll(
                        LayoutGeometryTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        LayoutGeometryTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(5, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        int count = 0;
                        for (String selector : List.of(".toolbar", ".page-header", ".kpi-group",
                                ".topbar", ".statusbar")) {
                            for (Node bar : root.lookupAll(selector)) {
                                if (!(bar instanceof Pane pane) || !effectivelyVisible(pane)) {
                                    continue;
                                }
                                double limit = bounds(pane).getMaxX();
                                for (Node child : pane.getChildrenUnmodifiable()) {
                                    if (!effectivelyVisible(child)
                                            || child.getStyleClass().contains("spacer")) {
                                        continue;
                                    }
                                    if (bounds(child).getMaxX() > limit + 2) {
                                        count++;
                                    }
                                }
                            }
                        }
                        clipped.set(count);
                    } catch (Throwable t) {
                        failure.set(t);
                    } finally {
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                failure.set(t);
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "页面加载超时：" + fxml);
        if (failure.get() != null) {
            throw new AssertionError("页面检查失败：" + fxml, failure.get());
        }
        return clipped.get();
    }

    @Test
    @DisplayName("窄窗口下关键列仍然够宽：日期列不被截成省略号，且表格在需要时能横向滚动")
    void keyColumnsStayReadableAtMinimumWidth() throws Exception {
        // 这一条是两个错误决定的对照：曾经为了去掉"表头右侧空白"改成"列宽自动铺满"，
        // 结果 8 列表格在 980px 窗口下每列只剩约 90px，日期被截成「2026-09-22 1...」。
        // 正确做法是列宽保持够读、需要时横向滚动。
        Parent page = loadPageAt("/fxml/txn_list.fxml", 980, 620);
        javafx.scene.control.TableView<?> table =
                (javafx.scene.control.TableView<?>) lookup(page, ".table-view");

        double timeColumnWidth = 0;
        for (var column : table.getColumns()) {
            if ("时间".equals(column.getText())) {
                timeColumnWidth = column.getWidth();
            }
        }
        assertTrue(timeColumnWidth >= 130,
                "时间列至少要有 130px 才能放下「2026-09-22 10:20」，实际 " + timeColumnWidth
                        + "px——列被挤窄之后日期会变成省略号，比横向滚动糟得多");

        // 表格总宽超出视口时应当允许横向滚动，而不是把列压到不可读
        double declared = table.getColumns().stream()
                .mapToDouble(javafx.scene.control.TableColumn::getWidth).sum();
        assertTrue(declared > table.getWidth() - 5 || declared >= 800,
                "列宽之和应当保持各列声明宽度（实际 " + declared + "px，表格 " + table.getWidth() + "px）");
    }

    /** 以指定窗口尺寸加载某个页面（用于"窄窗口"这类极端组合的检查）。 */
    private Parent loadPageAt(String fxml, int width, int height) throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(LayoutGeometryTest.class.getResource(fxml));
                Parent root = loader.load();
                if (loader.getController() instanceof PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, width, height);
                scene.getStylesheets().addAll(
                        LayoutGeometryTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        LayoutGeometryTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(5, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        result.set(root);
                    } catch (Throwable t) {
                        failure.set(t);
                    } finally {
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                failure.set(t);
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "页面加载超时：" + fxml);
        if (failure.get() != null) {
            throw new AssertionError("页面加载失败：" + fxml, failure.get());
        }
        return result.get();
    }

    // ==================================================================

    private static void assertEqualWidths(List<Node> nodes, String what) {
        double first = bounds(nodes.get(0)).getWidth();
        assertTrue(first > 0, what + " 宽度为 0");
        for (Node node : nodes) {
            assertEquals(first, bounds(node).getWidth(), TOLERANCE,
                    what + "必须等宽（宽度不一致是「看起来没排好」最常见的来源）");
        }
    }

    /**
     * 节点在场景里的<b>布局矩形</b>。
     *
     * <p>刻意用 {@code getLayoutBounds()} 而不是 {@code getBoundsInLocal()}：后者包含投影效果
     * （卡片有 8px 阴影，每边会把包围盒撑大约 8px），于是"两张卡之间 16px 的间距"会被算成 0，
     * 得到一个假的重叠结论。布局问题应该按布局矩形判断。
     */
    private static Bounds bounds(Node node) {
        return node.localToScene(node.getLayoutBounds());
    }

    private Node lookup(Parent root, String selector) {
        Node node = root.lookup(selector);
        assertNotNull(node, "找不到节点：" + selector);
        return node;
    }

    /** 读取 Label skin 最终绘制的文字，避免只检查源字符串而漏掉屏幕上的省略号。 */
    private void assertRenderedTextComplete(Label label, String what) {
        label.applyCss();
        Node rendered = label.lookup(".text");
        assertNotNull(rendered, what + " 没有生成实际文字节点");
        String displayed = rendered instanceof javafx.scene.text.Text text ? text.getText() : "";
        assertTrue(!displayed.contains("…") && !displayed.endsWith("..."),
                what + " 被截断为：" + displayed);
    }

    /** 加载外壳并推进若干次脉冲，直到布局收敛。 */
    private Parent loadShellWithPulses() throws Exception {
        return loadShellWithPulses(WIDTH);
    }

    private Parent loadShellWithPulses(int width) throws Exception {
        return loadShellAtSize(width, HEIGHT, 1.0);
    }

    /** 指定窗口尺寸与字号倍数加载外壳（用于"最窄窗口 + 最大字号"这类极端组合的检查）。 */
    private Parent loadShellAtSize(int width, int height, double fontScale) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(LayoutGeometryTest.class.getResource("/fxml/shell.fxml"));
                Parent root = loader.load();
                if (fontScale != 1.0) {
                    // 与 ThemeManager.applyFontScale 同一条路径：base.css 全部字号都是 em
                    root.setStyle(String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;",
                            com.billing.ui.shell.ThemeManager.BASE_FONT_SIZE * fontScale));
                }
                com.billing.ui.shell.ThemeManager.updateFontScaleStyleClass(root, fontScale);
                Scene scene = new Scene(root, width, height);
                scene.getStylesheets().addAll(
                        LayoutGeometryTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        LayoutGeometryTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(6, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        result.set(root);
                    } catch (Throwable t) {
                        failure.set(t);
                    } finally {
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                failure.set(t);
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "外壳布局超时");
        if (failure.get() != null) {
            throw new AssertionError("外壳布局失败：" + failure.get(), failure.get());
        }
        return result.get();
    }

    /** 见 {@code UiSnapshotTool}：每多一次 runLater，FX 线程就回到事件循环推进一次布局。 */
    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
    }

    /** 造出"每个区块都有内容"的数据：没有数据时布局收缩，就测不出真实的几何。 */
    private void seed(AppServices services) {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long bank = services.accounts().insert(Account.create("工资卡", AccountType.BANK_CARD,
                Money.parse("12000.00")));
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();

        LocalDate today = LocalDate.now();
        for (int i = 0; i < 8; i++) {
            services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                    .expense(Money.parse("68.00"), cash, food, today.minusDays(i).atTime(12, 0))
                    .confirmedByUser());
        }
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .income(Money.parse("15000.00"), bank, salary, today.atTime(9, 0))
                .confirmedByUser());
        services.budgetService().save(services.securitySession().requireCurrent(), BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("3000.00"), 80, 100, 120, null);
        services.recurringService().createRule(services.securitySession().requireCurrent(), "房租", TxnType.EXPENSE, Money.parse("3000.00"),
                cash, rent, null, RecurrenceFrequency.MONTHLY, 1, today.minusMonths(1), null, null);
        services.recurringService().generateDue(services.securitySession().requireCurrent(), today);
    }
}

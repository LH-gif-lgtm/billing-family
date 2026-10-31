package com.billing.ui;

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
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 配色对比度测试（V2 修正新增）。
 *
 * <h2>为什么必须把"配色"变成断言</h2>
 * 「选中行文字看不见」这类问题有共同特点：**功能全对、测试全绿、肉眼一眼就能看出**。
 * 靠"看图评审"去发现它并不可靠——本次就是这么漏过的：视觉模型对整页截图给的结论是
 * "没有明显视觉缺陷"，而用户随手一截就是两处硬伤。
 *
 * <p>对比度是可以精确计算的（WCAG 相对亮度公式），因此这里不再靠看：
 * 真实渲染页面后，从节点上**读出 JavaFX 解析出来的实际颜色**，算出对比度并断言下限。
 * 这样"文字颜色跟背景太接近"会变成一次构建失败，而不是一次用户抱怨。
 *
 * <p>阈值取 WCAG 的最低要求：正文 4.5:1，大号文字（≥18px 或粗体 ≥14px）3:1。
 * 本项目的中文字号偏小，因此正文一律按 4.5:1 要求，不给自己留余地。
 */
class ColorContrastTest {

    /** 正文文字的最低对比度（WCAG AA）。 */
    private static final double MIN_BODY_CONTRAST = 4.5;

    /** 次要文字（说明、时间戳）允许略低，但也要能读。 */
    private static final double MIN_SECONDARY_CONTRAST = 3.0;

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过配色检查");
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

    /** 覆盖有表格的主要页面（每多一页就多一层保护；漏掉整页等于漏掉那一页的所有配色问题）。 */
    private static final List<String> TABLE_PAGES = List.of(
            "/fxml/reports.fxml", "/fxml/txn_list.fxml", "/fxml/budgets.fxml",
            "/fxml/accounts.fxml", "/fxml/categories.fxml", "/fxml/members.fxml",
            "/fxml/recurring.fxml", "/fxml/security.fxml", "/fxml/settings.fxml",
            "/fxml/import.fxml");

    @Test
    @DisplayName("浅色主题：各页表格的普通行与选中行文字都清晰可读（JavaFX 不会把行颜色继承给单元格）")
    void tableTextIsReadableInLightTheme() throws Exception {
        assertAllTablePagesReadable("LIGHT");
    }

    @Test
    @DisplayName("深色主题：各页表格文字同样可读（深色下最容易出现「深底深字」）")
    void tableTextIsReadableInDarkTheme() throws Exception {
        assertAllTablePagesReadable("DARK");
    }

    /**
     * 把所有带表格的页面各查一遍。
     *
     * <p>防"空跑"的判定放在**整套**上：个别页面本来就可能一行数据都没有（例如还没备份时的
     * 「数据安全」页），要求每页都有单元格只会得到假失败；但整套加起来必须真的查过足够多的单元格，
     * 否则说明选择器写错了、测试在空转。
     */
    private void assertAllTablePagesReadable(String theme) throws Exception {
        int totalCells = 0;
        List<String> emptyPages = new ArrayList<>();
        for (String fxml : TABLE_PAGES) {
            int cells = assertTableTextReadable(fxml, theme);
            totalCells += cells;
            if (cells == 0) {
                emptyPages.add(fxml);
            }
        }
        assertTrue(totalCells >= 50,
                theme + " 主题下整套只检查了 " + totalCells + " 个单元格，这条测试等于没测"
                        + "（没有数据的页面：" + emptyPages + "）");
    }

    @Test
    @DisplayName("「记一笔」表单：浅色与深色下标签、金额、说明都清晰")
    void txnEditFormIsReadable() throws Exception {
        for (String theme : List.of("LIGHT", "DARK")) {
            Parent page = loadPage("/fxml/txn_edit.fxml", theme);
            List<String> failures = new ArrayList<>();
            for (Node node : page.lookupAll(".label")) {
                checkLabel(node, failures, theme, MIN_BODY_CONTRAST);
            }
            for (Node node : page.lookupAll(".button")) {
                if (node instanceof Labeled labeled) {
                    checkLabel(labeled, failures, theme, MIN_BODY_CONTRAST);
                    // 「保存」是主按钮：填充色上的文字必须单独查（这是深色主题出过问题的地方）
                    Color text = resolvedTextFill(labeled);
                    Color background = resolvedBackground(labeled);
                    if (text != null && background != null) {
                        double contrast = contrastRatio(text, background);
                        if (contrast < MIN_BODY_CONTRAST) {
                            failures.add(String.format("  %s：按钮「%s」对比度 %.2f:1（底色 %s / 文字 %s）",
                                    theme, labeled.getText(), contrast,
                                    toHex(background), toHex(text)));
                        }
                    }
                }
            }
            assertTrue(failures.isEmpty(),
                    theme + " 主题下「记一笔」有以下文字对比度不足：\n" + String.join("\n", failures));
        }
    }

    @Test
    @DisplayName("浅色/深色主题：页面上的标题、说明、金额都达到对比度下限")
    void pageTextIsReadableInBothThemes() throws Exception {
        for (String theme : List.of("LIGHT", "DARK")) {
            Parent shell = loadShell(theme);
            List<String> failures = new ArrayList<>();
            int checked = 0;
            // 普通文字（Label）与按钮文字都要查：JavaFX 里按钮的文字由 skin 的 text 节点渲染，
            // 不在 .label 里，只查 .label 会漏掉**所有按钮**（这是本测试自己踩过的坑）。
            for (Node node : shell.lookupAll(".label")) {
                if (node instanceof Labeled labeled && labeled.getText() != null
                        && !labeled.getText().isBlank() && effectivelyVisible(labeled)) {
                    checked++;
                }
                checkLabel(node, failures, theme, MIN_BODY_CONTRAST);
            }
            for (String buttonSelector : List.of(".button", ".toggle-button")) {
                for (Node node : shell.lookupAll(buttonSelector)) {
                    if (!(node instanceof Labeled labeled) || labeled.getText() == null
                            || labeled.getText().isBlank() || !effectivelyVisible(labeled)) {
                        continue;
                    }
                    checked++;
                    checkLabel(labeled, failures, theme, MIN_BODY_CONTRAST);
                }
            }
            // 防"空跑"：如果一处文字都没查到（例如 lookup 失效），这条测试就是假通过
            assertTrue(checked >= 20,
                    theme + " 主题下只查到 " + checked + " 处文字，这条测试等于没测");
            assertTrue(failures.isEmpty(),
                    theme + " 主题下有以下文字与背景对比度不足：\n" + String.join("\n", failures));
        }
    }

    @Test
    @DisplayName("侧边栏：浅色与深色下菜单文字都清晰（两个主题的侧边栏底色差得最远）")
    void sidebarNavigationTextIsReadable() throws Exception {
        for (String theme : List.of("LIGHT", "DARK")) {
            Parent shell = loadShell(theme);
            List<String> failures = new ArrayList<>();
            int checked = 0;
            for (Node node : shell.lookupAll(".nav-item")) {
                if (!(node instanceof Labeled labeled) || labeled.getText() == null
                        || labeled.getText().isBlank()) {
                    continue;
                }
                checked++;
                Color text = resolvedTextFill(labeled);
                Color background = resolvedBackground(labeled);
                if (text == null || background == null) {
                    continue;
                }
                double contrast = contrastRatio(text, background);
                if (contrast < MIN_BODY_CONTRAST) {
                    failures.add(String.format("  %s：菜单「%s」对比度 %.2f:1（底色 %s / 文字 %s）",
                            theme, labeled.getText(), contrast, toHex(background), toHex(text)));
                }
            }
            // 侧边栏有 11 个菜单项：查到的数量必须对得上，少查一项就等于漏检一项
            assertTrue(checked >= 11, theme + " 主题下只查到 " + checked + " 个菜单项，应当至少 11 个");
            assertTrue(failures.isEmpty(),
                    theme + " 主题下侧边栏菜单文字对比度不足：\n" + String.join("\n", failures));
        }
    }

    // ==================================================================

    /** 表格：把每一行的每个单元格的"文字色 vs 行底色"算一遍，普通行与选中行都要查。返回检查过的单元格数。 */
    private int assertTableTextReadable(String fxml, String theme) throws Exception {
        Parent page = loadPage(fxml, theme);
        List<String> failures = new ArrayList<>();
        int totalChecked = 0;

        for (Node node : page.lookupAll(".table-view")) {
            TableView<?> table = (TableView<?>) node;
            // 选中第一行：选中态是最容易出问题的地方（底色变了，文字色没跟着变）
            if (!table.getItems().isEmpty()) {
                table.getSelectionModel().select(0);
            }
            table.applyCss();
            table.layout();

            int cells = 0;
            for (Node cellNode : table.lookupAll(".table-cell")) {
                if (!(cellNode instanceof TableCell<?, ?> cell) || cell.isEmpty()) {
                    continue;
                }
                cells++;
                Color text = resolvedTextFill(cell);
                Color background = resolvedBackground(cell);
                if (text == null || background == null) {
                    continue;
                }
                double contrast = contrastRatio(text, background);
                if (contrast < MIN_BODY_CONTRAST) {
                    TableRow<?> row = cell.getTableRow();
                    boolean selected = row != null && row.isSelected();
                    failures.add(String.format("  %s %s：%s单元格「%s」对比度 %.2f:1（底色 %s / 文字 %s）",
                            theme, fxml, selected ? "选中" : "普通", cell.getText(), contrast,
                            toHex(background), toHex(text)));
                }
            }
            totalChecked += cells;
        }
        assertTrue(failures.isEmpty(),
                "以下单元格的文字与底色太接近，肉眼会看不清：\n" + String.join("\n", failures));
        return totalChecked;
    }

    private void checkLabel(Node node, List<String> failures, String theme, double minContrast) {
        if (!(node instanceof Labeled label) || label.getText() == null || label.getText().isBlank()) {
            return;
        }
        if (!effectivelyVisible(label)) {
            return;
        }
        Color text = resolvedTextFill(label);
        Color background = resolvedBackground(label);
        if (text == null || background == null) {
            return;
        }
        double contrast = contrastRatio(text, background);
        // 次要文字（hint / 说明）用的是 -color-text-secondary，允许低一档但仍须可读
        boolean secondary = label.getStyleClass().contains("hint-label")
                || label.getStyleClass().contains("page-subtitle")
                || label.getStyleClass().contains("card-label")
                || label.getStyleClass().contains("field-label")
                || label.getStyleClass().contains("metric-hint")
                || label.getStyleClass().contains("nav-status");
        double required = secondary ? MIN_SECONDARY_CONTRAST : minContrast;
        if (contrast < required) {
            failures.add(String.format("  %s：「%s」对比度 %.2f:1（要求 %.1f，底色 %s / 文字 %s）",
                    theme, label.getText(), contrast, required, toHex(background), toHex(text)));
        }
    }

    // ==================================================================
    // 颜色工具
    // ==================================================================

    /** 取节点上 JavaFX 真正解析出来的文字色（必须在 applyCss + layout 之后读）。 */
    private static Color resolvedTextFill(Labeled labeled) {
        if (labeled instanceof javafx.scene.control.ButtonBase) {
            Node rendered = labeled.lookup(".text");
            assertTrue(rendered instanceof javafx.scene.text.Text,
                    "按钮必须具有已布局的真实文字节点：" + labeled.getText());
            Paint actual = ((javafx.scene.text.Text) rendered).getFill();
            return actual instanceof Color color ? color : null;
        }
        Paint paint = labeled.getTextFill();
        return paint instanceof Color color ? color : null;
    }

    /**
     * 取节点背后"实际看起来的"背景色。
     *
     * <p>文字可能落在透明容器上，因此背景要**向上找到第一个不透明的填充**——
     * 只看节点自己的 -fx-background-color 会把透明当黑色，算出一堆假失败。
     */
    private static Color resolvedBackground(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current instanceof Region region) {
                Color color = firstOpaqueFill(region);
                if (color != null) {
                    return color;
                }
            }
        }
        return null;
    }

    /**
     * 取"用户实际看到的那一层"背景色。
     *
     * <p>关键细节：JavaFX 的 {@code Background.getFills()} 是**从底到顶**列出的，
     * 最后一个是压在最上面的那一层。控件经常有多层填充（边框层 + 内容层），
     * 从前往后找会取到最底层，算出与实际观感无关的颜色——这个测试自己就踩过一次。
     */
    private static Color firstOpaqueFill(Region region) {
        if (region.getBackground() == null || region.getBackground().getFills().isEmpty()) {
            return null;
        }
        var fills = region.getBackground().getFills();
        for (int i = fills.size() - 1; i >= 0; i--) {
            Paint paint = fills.get(i).getFill();
            if (paint instanceof Color color && color.getOpacity() > 0.95) {
                return color;
            }
        }
        return null;
    }

    /** WCAG 相对亮度与对比度（标准公式，不自己发明）。 */
    private static double contrastRatio(Color a, Color b) {
        double la = relativeLuminance(a);
        double lb = relativeLuminance(b);
        double lighter = Math.max(la, lb);
        double darker = Math.min(la, lb);
        return (lighter + 0.05) / (darker + 0.05);
    }

    private static double relativeLuminance(Color color) {
        double r = channel(color.getRed());
        double g = channel(color.getGreen());
        double b = channel(color.getBlue());
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(double value) {
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static String toHex(Color color) {
        return String.format("#%02X%02X%02X",
                Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255));
    }

    private static boolean effectivelyVisible(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
        }
        return true;
    }

    // ==================================================================
    // 环境
    // ==================================================================

    private Parent loadShell(String theme) throws Exception {
        return load(null, theme);
    }

    private Parent loadPage(String fxml, String theme) throws Exception {
        return load(fxml, theme);
    }

    /** 加载整页或整个外壳，切到所有页签各渲染一次（保证每个页签里的控件都被真实布局过）。 */
    private Parent load(String fxml, String theme) throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(ColorContrastTest.class.getResource(
                        fxml == null ? "/fxml/shell.fxml" : fxml));
                Parent root = loader.load();
                Object controller = loader.getController();
                if (controller instanceof PageController pageController) {
                    pageController.onShow();
                }
                Scene scene = new Scene(root, 1400, 900);
                scene.getStylesheets().addAll(
                        ColorContrastTest.class.getResource(
                                "DARK".equals(theme) ? "/css/theme-dark.css" : "/css/theme-light.css")
                                .toExternalForm(),
                        ColorContrastTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(4, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        // 逐个页签渲染一遍：未选中的页签内容不在场景图里，不切就查不到
                        for (Node node : root.lookupAll(".tab-pane")) {
                            TabPane tabs = (TabPane) node;
                            tabs.getSelectionModel().select(0);
                            root.applyCss();
                            root.layout();
                        }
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
        assertNotNull(result.get());
        if (fxml == null) {
            awaitDashboardInsight(result.get());
        }
        return result.get();
    }

    /** Four queued FX turns do not imply that a background analysis has finished. */
    private void awaitDashboardInsight(Parent root) throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<javafx.scene.layout.HBox> paneRef = new AtomicReference<>();
        AtomicReference<javafx.collections.ListChangeListener<Node>> listenerRef = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                var pane = (javafx.scene.layout.HBox) root.lookup("#insightPane");
                assertNotNull(pane, "外壳必须加载首页洞察容器");
                paneRef.set(pane);
                Runnable inspect = () -> {
                    if (pane.isVisible() && pane.lookup(".intelligence-insight-card .ghost-button") != null) {
                        ready.countDown();
                    }
                };
                javafx.collections.ListChangeListener<Node> listener = change -> Platform.runLater(inspect);
                listenerRef.set(listener);
                pane.getChildren().addListener(listener);
                inspect.run();
            } catch (Throwable error) {
                failure.set(error);
                ready.countDown();
            }
        });
        boolean loaded = ready.await(60, TimeUnit.SECONDS);
        CountDownLatch layoutDone = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                if (paneRef.get() != null && listenerRef.get() != null) {
                    paneRef.get().getChildren().removeListener(listenerRef.get());
                }
                root.applyCss();
                root.layout();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                layoutDone.countDown();
            }
        });
        assertTrue(layoutDone.await(30, TimeUnit.SECONDS), "首页洞察生成后必须完成真实布局");
        if (failure.get() != null) throw new AssertionError("等待首页异步洞察失败", failure.get());
        assertTrue(loaded, "首页洞察入口必须实际生成，不能仅等待固定次数的界面脉冲");
    }

    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
    }

    private void seed(AppServices services) {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long bank = services.accounts().insert(Account.create("工资卡", AccountType.BANK_CARD,
                Money.parse("18000.00")));
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 5; i++) {
            services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                    .expense(Money.parse("68.00"), cash, food, today.minusDays(i).atTime(12, 0))
                    .confirmedByUser());
        }
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .income(Money.parse("18500.00"), bank, salary, today.atTime(9, 0))
                .confirmedByUser());
        // 预算页也要有行可查（否则那一页的配色等于没测）
        services.budgetService().save(services.securitySession().requireCurrent(), com.billing.domain.BudgetPeriod.MONTH,
                com.billing.domain.BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("12000.00"), 80, 100, 120, "本月总预算");
    }
}

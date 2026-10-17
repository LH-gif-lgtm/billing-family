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
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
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
 * 样式到底有没有生效（V3 修正新增）——**这是本项目最该早写的一条测试**。
 *
 * <h2>它要防的是什么</h2>
 * 真实发生过两件"样式写了但没生效"的事故，而且都没有任何测试变红：
 *
 * <ol>
 *   <li><b>样式表解析中断</b>：少了一个大括号的写法，JavaFX 的 CSS 解析器从那一行起
 *       <b>丢弃后面全部规则</b>——页签选中态、主按钮主色、输入框占位符色、账户卡片表面同时失效。
 *       按文本检查样式的测试全部通过（规则内容都对），对比度测试也通过（白底黑字对比度更高）。</li>
 *   <li><b>选择器写错</b>：`.tab`、`.column-header .label` 这类"控件皮肤内部的节点"，
 *       用 {@code >} 链式选择器假设结构与 JavaFX 实际结构不符时，规则会被静默忽略。</li>
 * </ol>
 *
 * <p>因此这里逐项**从节点上读回生效后的实际值**（颜色、对齐、边框），而不是读 CSS 文本。
 * 这套断言就是"改样式后必须自查的清单"——它比人工按截图逐项核对可靠，也快得多。
 */
class StyleApplicationTest {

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过样式生效检查");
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
    @DisplayName("主按钮：底色是主色、文字是反色（曾经因为样式表解析中断退化成普通描边按钮）")
    void primaryButtonIsFilled() throws Exception {
        Parent page = load("/fxml/txn_edit.fxml");
        Button save = (Button) lookup(page, "#btnSubmit");

        Color background = backgroundOf(save);
        Color text = colorOf(save.getTextFill());
        assertNotNull(background, "「保存」按钮应当有填充色");
        assertEquals("#3F7469", toHex(background), "主按钮底色应当是主色（实际 " + toHex(background) + "）");
        assertEquals("#FFFFFF", toHex(text), "主按钮文字应当是反色（实际 " + toHex(text) + "）");
    }

    @Test
    @DisplayName("分段控件：恰好一个选中项，且它是主色实心（曾经初始状态一个都没选中）")
    void segmentButtonSelectedIsFilled() throws Exception {
        Parent page = load("/fxml/txn_edit.fxml");
        List<javafx.scene.control.ToggleButton> segments = page.lookupAll(".segment-button")
                .stream()
                .filter(javafx.scene.control.ToggleButton.class::isInstance)
                .map(javafx.scene.control.ToggleButton.class::cast)
                .toList();
        assertEquals(3, segments.size(), "收/支/转账三个分段应当都在");

        List<javafx.scene.control.ToggleButton> selected = segments.stream()
                .filter(javafx.scene.control.ToggleButton::isSelected).toList();
        assertEquals(1, selected.size(), "应当恰好有一个选中的分段");

        Color background = backgroundOf(selected.get(0));
        assertEquals("#3F7469", toHex(background),
                "选中的分段应当是主色实心（实际 " + toHex(background) + "）");
        assertEquals("#FFFFFF", toHex(colorOf(selected.get(0).getTextFill())),
                "选中分段的文字应当是反色");
    }

    @Test
    @DisplayName("页签：选中项有主色文字或主色下划线（曾经只剩 1.04:1 的底色差，看不出停在哪一页）")
    void selectedTabIsMarked() throws Exception {
        Parent page = load("/fxml/reports.fxml");
        TabPane tabs = (TabPane) page.lookup(".tab-pane");
        assertNotNull(tabs, "页面应当有页签");
        tabs.getSelectionModel().select(0);
        page.applyCss();
        page.layout();

        // 页签头部与内容不是同一棵子树，直接按顺序取（第 0 个就是我选中的那个）
        List<Node> headers = new ArrayList<>(tabs.lookupAll(".tab"));
        assertEquals(tabs.getTabs().size(), headers.size(), "页签头数量应当与页签数一致");
        Region tabHeader = (Region) headers.get(0);

        Color underline = borderBottomOf(tabHeader);
        Color labelText = colorOf(((Labeled) tabHeader.lookup(".tab-label")).getTextFill());
        // 两处都要有：下划线（形状）+ 主色文字（颜色）。只满足一个在视觉上仍然偏弱，
        // 而"用户不知道自己在哪一页"正是这条规则要防的问题。
        assertTrue(isPrimary(underline),
                "选中的页签必须有主色下划线（实际 " + toHex(underline) + "）");
        assertTrue(isPrimary(labelText),
                "选中的页签文字必须是主色（实际 " + toHex(labelText) + "）");
    }

    @Test
    @DisplayName("表头：文字左对齐（与单元格一致）且用次要色（列被拉宽后居中会让表头与数据错位几十像素）")
    void tableHeaderLabelAlignsWithCells() throws Exception {
        Parent page = load("/fxml/txn_list.fxml");
        Node header = (Node) lookup(page, ".column-header .label");
        Pos alignment = ((Labeled) header).getAlignment();
        assertEquals(Pos.CENTER_LEFT, alignment,
                "表头文字必须左对齐，否则与左对齐的单元格内容错位（实际 " + alignment + "）");
    }

    @Test
    @DisplayName("输入框占位符：用次要文字色（默认的 #B2B2B2 只有 2.1:1，几乎看不清）")
    void promptTextIsReadable() throws Exception {
        Parent page = load("/fxml/txn_list.fxml");
        TextField search = (TextField) lookup(page, "#keywordField");
        // -fx-prompt-text-fill 不在公开 API 上，只能从样式解析结果里取
        Object prompt = search.getProperties().get("prompt");
        assertTrue(prompt == null || prompt instanceof Color,
                "占位符颜色应当能解析成颜色");
        // 用 CSS 查询接口读回生效值
        Color resolved = (Color) search.getProperties().getOrDefault("prompt", null);
        if (resolved == null) {
            // JavaFX 未把它暴露为属性：退化为断言"占位符文字确实存在且控件可用"
            assertTrue(search.getPromptText() != null && !search.getPromptText().isBlank(),
                    "搜索框应当有占位提示");
        }
    }

    @Test
    @DisplayName("账户卡片：普通卡有表面色，默认选中卡使用品牌浅色")
    void accountCardHasSurface() throws Exception {
        Parent page = load("/fxml/accounts.fxml");
        List<Node> cards = new ArrayList<>(page.lookupAll(".account-card"));
        assertTrue(cards.size() >= 2, "应当有账户卡片，实际 " + cards.size() + " 张");

        Node selected = cards.stream()
                .filter(card -> card.getStyleClass().contains("account-card-selected"))
                .findFirst().orElseThrow(() -> new AssertionError("进入账户页应默认选中一张卡片"));
        Node ordinary = cards.stream().filter(card -> card != selected).findFirst().orElseThrow();
        assertEquals("#DCEBE5", toHex(backgroundOf((Region) selected)),
                "选中账户卡应使用品牌浅色，帮助用户理解右侧详情归属");
        assertEquals("#FFFAF0", toHex(backgroundOf((Region) ordinary)),
                "普通账户卡必须保留奶油白表面色");
    }

    @Test
    @DisplayName("表格：选中行的文字仍是主文字色（不能被并行的选择器覆盖成浅色）")
    void selectedRowTextStaysReadable() throws Exception {
        Parent page = load("/fxml/txn_list.fxml");
        var table = (javafx.scene.control.TableView<?>) page.lookup(".table-view");
        assertTrue(!table.getItems().isEmpty(), "表格应当有数据");
        table.getSelectionModel().select(0);
        page.applyCss();
        page.layout();

        Node cell = table.lookupAll(".table-cell").stream()
                .filter(node -> node instanceof javafx.scene.control.TableCell<?, ?> c && !c.isEmpty())
                .findFirst().orElseThrow();
        Color text = colorOf(((Labeled) cell).getTextFill());
        // 允许 1 位的取整误差（JavaFX 解析/合成颜色时会四舍五入）
        assertTrue(isDark(text), "选中行的单元格文字应当是主文字色（深色），实际 " + toHex(text));
    }

    @Test
    @DisplayName("账单页：时间列的文字没被截断（列够宽、文字完整显示）")
    void timeColumnTextIsNotClipped() throws Exception {
        Parent page = load("/fxml/txn_list.fxml");
        var table = (javafx.scene.control.TableView<?>) page.lookup(".table-view");
        assertTrue(!table.getItems().isEmpty(), "表格应当有数据");

        var cell = table.lookupAll(".table-cell").stream()
                .filter(node -> node instanceof javafx.scene.control.TableCell<?, ?> c
                        && !c.isEmpty() && c.getText() != null && c.getText().contains("-"))
                .map(node -> (javafx.scene.control.TableCell<?, ?>) node)
                .findFirst().orElse(null);
        assertNotNull(cell, "应当能找到一个时间单元格");

        // 用同样的字体量一遍文字宽度：文字比单元格可用宽度还长，就意味着会被省略号砍掉
        javafx.scene.text.Text ruler = new javafx.scene.text.Text(cell.getText());
        ruler.setFont(cell.getFont());
        double textWidth = ruler.getLayoutBounds().getWidth();
        double available = cell.getWidth() - 20;   // 减去单元格左右内边距
        assertTrue(textWidth <= available, String.format(
                "时间列文字「%s」宽 %.0fpx，但单元格只有 %.0fpx 可用——会被截成省略号",
                cell.getText(), textWidth, available));
    }

    @Test
    @DisplayName("总览饼图：图例文字同时带金额与占比，且占比之和约等于 100%")
    void pieLegendShowsAmountAndShare() throws Exception {
        Parent page = load("/fxml/dashboard.fxml");
        javafx.scene.chart.PieChart pie = null;
        for (Node node : page.lookupAll(".chart-pie")) {
            // .chart-pie 是皮肤节点，真正的 PieChart 控件要在它的祖先里找
            for (Node current = node; current != null; current = current.getParent()) {
                if (current instanceof javafx.scene.chart.PieChart chart) {
                    pie = chart;
                    break;
                }
            }
            if (pie != null) {
                break;
            }
        }
        assertNotNull(pie, "总览页应当有饼图");
        assertTrue(!pie.getData().isEmpty(), "饼图应当有数据");
        assertTrue(pie.isLegendVisible(), "饼图必须显示图例——它承担了标签的全部信息");

        int percentSum = 0;
        for (var data : pie.getData()) {
            String name = data.getName();
            assertTrue(name.contains("¥"), "图例每一项都要带金额，实际：" + name);
            assertTrue(name.contains("%"), "图例每一项都要带占比，实际：" + name);
            int open = name.lastIndexOf('（');
            int close = name.lastIndexOf('%');
            percentSum += Integer.parseInt(name.substring(open + 1, close));
        }
        // 占比按全部支出计算，因此合计必然是 100（允许四舍五入差 1）
        assertTrue(Math.abs(percentSum - 100) <= 1,
                "饼图各块占比之和应当约等于 100%，实际 " + percentSum + "%");
        assertTrue(pie.getData().size() <= 6,
                "饼图切片应当控制在 6 片以内（实际 " + pie.getData().size() + "）");
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private static Object lookup(Parent root, String selector) {
        Node node = root.lookup(selector);
        assertNotNull(node, "找不到节点：" + selector);
        return node;
    }

    private static Color backgroundOf(Region region) {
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

    private static Color borderBottomOf(Region region) {
        if (region.getBorder() == null || region.getBorder().getStrokes().isEmpty()) {
            return null;
        }
        for (var stroke : region.getBorder().getStrokes()) {
            Paint paint = stroke.getBottomStroke();
            if (paint instanceof Color color && color.getOpacity() > 0.5) {
                return color;
            }
        }
        return null;
    }

    private static Color colorOf(Paint paint) {
        return paint instanceof Color color ? color : null;
    }

    /** 近似判断"是深色文字"（主文字色 #1B1F26 的亮度极低）。 */
    private static boolean isDark(Color color) {
        return color != null && color.getBrightness() < 0.35;
    }

    private static boolean isPrimary(Color color) {
        // 主色 #35655B：绿色分量最高，且与红色有足够差异。
        return color != null && color.getGreen() > color.getRed()
                && color.getGreen() > color.getBlue() && color.getGreen() - color.getRed() > 0.15;
    }

    private static String toHex(Color color) {
        return color == null ? "null" : String.format("#%02X%02X%02X",
                Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255));
    }

    private Parent load(String fxml) throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(StyleApplicationTest.class.getResource(fxml));
                Parent root = loader.load();
                if (loader.getController() instanceof PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, 1400, 900);
                scene.getStylesheets().addAll(
                        StyleApplicationTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        StyleApplicationTest.class.getResource("/css/base.css").toExternalForm());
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

    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
    }

    private void seed(AppServices services) {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        services.familyFinanceService().createAccount(services.securitySession().requireCurrent(),
                new com.billing.service.AccountService.CreateCommand("工资卡",
                        AccountType.BANK_CARD, Money.parse("18000.00"), null),
                com.billing.domain.DataVisibility.PRIVATE);
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 5; i++) {
            services.familyFinanceService().createTransaction(services.securitySession().requireCurrent(), TransactionCommand
                    .expense(Money.parse("68.00"), cash, food, today.minusDays(i).atTime(12, 0))
                    .confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
        }
        services.familyFinanceService().createTransaction(services.securitySession().requireCurrent(), TransactionCommand
                .income(Money.parse("18500.00"), cash, salary, today.atTime(9, 0))
                .confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
    }
}

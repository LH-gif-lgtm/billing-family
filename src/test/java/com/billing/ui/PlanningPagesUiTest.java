package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageLoader;
import com.billing.ui.shell.ThemeManager;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TabPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 阶段三 E 第三批：预算、储蓄目标和固定账单的视觉结构及交互状态回归。 */
class PlanningPagesUiTest {

    private static boolean toolkitAvailable;

    @TempDir Path temp;
    private Database database;
    private AppServices services;
    private AccessContext actor;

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identity, "PIN", "482913".toCharArray());
        actor = services.authenticationService().authenticate(identity, "482913".toCharArray());
        services.securitySession().switchTo(actor);
        seedPlanningData();
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("预算页具有授权概览、风险说明和明确的选择后操作状态")
    void budgetPageHasOverviewAndSafeActions() throws Exception {
        Parent page = loadAndShow(NavItem.BUDGET, 1440, 900, false, false);
        assertEquals(4, page.lookupAll(".planning-summary-card").size());
        assertNotNull(page.lookup("#totalBudgetLabel"));
        assertNotNull(page.lookup("#totalUsedLabel"));
        assertNotNull(page.lookup("#totalRemainingLabel"));
        assertNotNull(page.lookup("#riskLabel"));
        TableView<?> table = (TableView<?>) page.lookup("#budgetTable");
        assertTrue(table.getPrefHeight() <= 125,
                "单条预算不应渲染大量固定空行，实际高度=" + table.getPrefHeight());
        assertTrue(table.getColumns().stream()
                        .filter(column -> "colBudgetThresholds".equals(column.getId()))
                        .findFirst().orElseThrow().getWidth() >= 210,
                "提醒阈值列必须完整展示三条提醒线");
        assertTrue(table.getColumns().stream()
                        .filter(column -> "colBudgetRemaining".equals(column.getId()))
                        .findFirst().orElseThrow().getWidth() >= 180,
                "剩余或超支金额列必须为完整金额预留空间");
        assertTrue(((Button) page.lookup("#btnEditBudget")).isDisabled());
        assertTrue(((Button) page.lookup("#btnToggleBudget")).isDisabled());
        onFx(() -> {
            ((javafx.scene.control.TableView<?>) page.lookup("#budgetTable"))
                    .getSelectionModel().selectFirst();
            return null;
        });
        assertFalse(((Button) page.lookup("#btnEditBudget")).isDisabled());
    }

    @Test
    @DisplayName("储蓄目标使用进度卡并明确不代表真实资金转移")
    void savingsGoalsAreProgressRecordsNotTransfers() throws Exception {
        Parent page = loadAndShow(NavItem.FAMILY, 1440, 900, false, false);
        TabPane tabs = (TabPane) page.lookup("#collaborationTabs");
        onFx(() -> {
            tabs.getSelectionModel().select(3);
            page.applyCss();
            page.layout();
            return null;
        });
        assertEquals(1, ((ListView<?>) page.lookup("#goalList")).getItems().size());
        ListView<?> budgets = (ListView<?>) page.lookup("#budgetList");
        assertTrue(budgets.getPrefHeight() <= 64,
                "单条当月预算列表应按内容收缩，实际高度=" + budgets.getPrefHeight());
        assertTrue(budgets.getBoundsInParent().getHeight() <= 70,
                "单条当月预算列表的实际布局高度应收缩，实际高度="
                        + budgets.getBoundsInParent().getHeight());
        assertNotNull(page.lookup("#goalCountLabel"));
        assertNotNull(page.lookup("#goalTargetLabel"));
        assertNotNull(page.lookup("#goalSavedLabel"));
        assertTrue(page.lookupAll(".savings-goal-card").size() >= 1);
        assertTrue(page.lookupAll(".warning-note").stream()
                .filter(node -> node instanceof javafx.scene.control.Label)
                .map(node -> ((javafx.scene.control.Label) node).getText())
                .anyMatch(text -> text.contains("不代表系统已经从账户转账")));
    }

    @Test
    @DisplayName("固定账单概览与待确认操作均以当前授权数据和选择状态驱动")
    void recurringPageHasOverviewAndSelectionGuard() throws Exception {
        Parent page = loadAndShow(NavItem.RECURRING, 1440, 900, false, false);
        assertEquals(4, page.lookupAll(".planning-summary-card").size());
        assertNotNull(page.lookup("#recurringCountLabel"));
        assertNotNull(page.lookup("#pendingCountLabel"));
        TableView<?> rules = (TableView<?>) page.lookup("#ruleTable");
        assertTrue(rules.getPrefHeight() <= 125,
                "单条固定规则不应渲染大量固定空行，实际高度=" + rules.getPrefHeight());
        TabPane tabs = (TabPane) page.lookup("#tabPane");
        onFx(() -> {
            tabs.getSelectionModel().select(1);
            page.applyCss();
            page.layout();
            return null;
        });
        Button confirm = (Button) page.lookup("#btnConfirm");
        assertTrue(confirm.isDisabled());
        onFx(() -> {
            ((javafx.scene.control.TableView<?>) page.lookup("#pendingTable"))
                    .getSelectionModel().selectFirst();
            return null;
        });
        assertFalse(confirm.isDisabled());
        assertTrue(((javafx.scene.control.Label) page.lookup("#pendingSelectionLabel"))
                .getText().contains("已选择"));
    }

    @Test
    @DisplayName("固定账单待确认列表在 1280x800 下保持可滚动和可操作")
    void recurringPendingListRemainsUsableAtMinimumWindow() throws Exception {
        Parent page = loadAndShow(NavItem.RECURRING, 1280, 800, false, false);
        TabPane tabs = (TabPane) page.lookup("#tabPane");
        onFx(() -> {
            tabs.getSelectionModel().select(1);
            page.applyCss();
            page.layout();
            return null;
        });

        ScrollPane scroll = (ScrollPane) page.lookup("#pendingTabScroll");
        TableView<?> pending = (TableView<?>) page.lookup("#pendingTable");
        assertNotNull(scroll);
        assertTrue(scroll.getViewportBounds().getHeight() > 0,
                "待确认页签必须保留可操作的滚动视口");
        assertTrue(pending.getBoundsInLocal().getHeight() >= 80,
                "待确认表格不能被压缩为不可操作高度，实际高度="
                        + pending.getBoundsInLocal().getHeight());
        assertTrue(scroll.getVmax() > scroll.getVmin(),
                "最小窗口下内容超出时必须允许纵向滚动");
    }

    @Test
    @DisplayName("第三批页面在三种尺寸、深色和 150% 大字号下完成真实布局")
    void planningPagesRenderAcrossThemesAndSizes() throws Exception {
        int[][] sizes = {{1280, 800}, {1440, 900}, {1586, 992}};
        for (NavItem item : java.util.List.of(NavItem.BUDGET, NavItem.RECURRING)) {
            for (int[] size : sizes) {
                Parent normal = loadAndShow(item, size[0], size[1], false, false);
                assertTrue(normal.getLayoutBounds().getWidth() >= 0);
            }
            Parent dark = loadAndShow(item, 1586, 992, true, false);
            assertTrue(dark.getLayoutBounds().getHeight() >= 0);
            Parent large = loadAndShow(item, 1280, 960, false, true);
            assertTrue(large.getStyleClass().contains(ThemeManager.LARGE_FONT_STYLE_CLASS));
        }
    }

    @Test
    @DisplayName("内容驱动列表在空、单条、多条和大量数据时使用有界高度")
    void contentDrivenListsUseBoundedHeights() throws Exception {
        onFx(() -> {
            TableView<String> table = new TableView<>();
            com.billing.ui.control.ContentDrivenHeight.bindTable(table, 7);
            assertEquals(156.0, table.getPrefHeight());
            table.getItems().add("一条");
            assertEquals(84.0, table.getPrefHeight());
            table.getItems().addAll("二", "三", "四", "五");
            assertEquals(244.0, table.getPrefHeight());
            for (int i = 0; i < 20; i++) table.getItems().add("更多" + i);
            assertEquals(324.0, table.getPrefHeight());

            ListView<String> list = new ListView<>();
            com.billing.ui.control.ContentDrivenHeight.bindList(list, 3);
            assertEquals(92.0, list.getPrefHeight());
            list.getItems().add("一条");
            assertEquals(56.0, list.getPrefHeight());
            list.getItems().addAll("二", "三", "四");
            assertEquals(152.0, list.getPrefHeight());
            return null;
        });
    }

    private void seedPlanningData() {
        long cash = services.familyFinanceService().accounts(actor, true).get(0).id();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        services.familyFinanceService().saveBudget(actor, BudgetPeriod.MONTH,
                BudgetPeriod.MONTH.keyOf(LocalDate.now()), null, Money.parse("5000"),
                80, 100, 120, "测试预算", DataVisibility.PRIVATE);
        services.familyFinanceService().createSavingsGoal(actor, "家庭旅行",
                Money.parse("30000"), Money.parse("12000"), LocalDate.now().plusMonths(8),
                DataVisibility.PRIVATE);
        services.familyFinanceService().createRecurringRule(actor, "每月生活费", TxnType.EXPENSE,
                Money.parse("800"), cash, food, RecurrenceFrequency.MONTHLY, 1,
                LocalDate.now(), null, "测试规则", DataVisibility.PRIVATE);
    }

    private Parent loadAndShow(NavItem item, int width, int height, boolean dark, boolean large)
            throws Exception {
        return onFx(() -> {
            PageLoader loader = new PageLoader();
            Parent page = loader.load(item);
            loader.notifyShown(item);
            Scene scene = new Scene(page, width, height);
            scene.getStylesheets().addAll(
                    PlanningPagesUiTest.class.getResource(
                            dark ? "/css/theme-dark.css" : "/css/theme-light.css").toExternalForm(),
                    PlanningPagesUiTest.class.getResource("/css/base.css").toExternalForm());
            double scale = large ? 1.5 : 1.0;
            page.setStyle("-fx-font-size: " + (ThemeManager.BASE_FONT_SIZE * scale) + "px;");
            ThemeManager.updateFontScaleStyleClass(page, scale);
            page.applyCss();
            page.layout();
            return page;
        });
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try { result.set(action.call()); }
            catch (Throwable t) { failure.set(t); }
            finally { done.countDown(); }
        });
        assertTrue(done.await(45, TimeUnit.SECONDS), "JavaFX 页面布局超时");
        if (failure.get() != null) throw new AssertionError("JavaFX 页面布局失败", failure.get());
        return result.get();
    }
}

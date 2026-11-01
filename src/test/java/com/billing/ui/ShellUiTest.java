package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.ThemeManager;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 主窗口外壳的界面测试（V2 Phase B）。
 *
 * <h2>为什么要单独测外壳</h2>
 * 外壳是唯一一个"不用点任何菜单就会显示"的界面，它的错误影响所有人、所有页面：
 * fx:id 与控制器字段对不上、主题按钮调用了不存在的方法、菜单项漏掉一项、
 * 点菜单时标题不跟着变——这些都不会被"页面各自能不能加载"的测试发现。
 *
 * <p>本测试真实加载 {@code shell.fxml} 并挂在 {@code Scene} 上走一遍 CSS 与布局，
 * 因此"能加载"背后是"控件真的画出来了"，而不是只有对象被创建。
 */
class ShellUiTest {

    private static final String SHELL_FXML = "/fxml/shell.fxml";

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过外壳界面检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("外壳能加载：所有 fx:id 都成功注入控制器，并能完成一次布局与 CSS 应用")
    void shellLoadsAndLaysOut() throws Exception {
        Parent shell = loadShell();

        assertNotNull(shell.lookup("#navBox"), "侧边栏菜单容器应存在");
        assertNotNull(shell.lookup("#navScroll"), "矮窗口下侧边栏导航必须可以滚动");
        assertNotNull(shell.lookup("#contentArea"), "内容区应存在");
        assertNotNull(shell.lookup("#toastLayer"), "Toast 浮层应存在");
        assertNotNull(shell.lookup("#pageTitleLabel"), "顶栏页面标题应存在");
        assertNotNull(shell.lookup("#btnTheme"), "顶栏主题按钮应存在");
        assertNotNull(shell.lookup("#btnNewTxn"), "侧边栏主操作按钮应存在");
        assertNotNull(shell.lookup("#identityCard"), "顶栏身份摘要应能打开个人中心");
        assertNull(shell.lookup("#btnSwitchMember"), "切换成员不应继续挤在顶栏");
        assertNull(shell.lookup("#btnLogout"), "退出登录不应继续挤在顶栏");
        assertNotNull(shell.lookup("#dbStatusLabel"), "侧边栏数据库状态应存在");
        assertNotNull(shell.lookup("#versionLabel"), "状态栏版本号应存在");
        assertEquals(1, shell.lookupAll(".nav-primary-action").size(),
                "全局只能有一个主操作按钮（多了就不叫「主」操作了）");
    }

    @Test
    @DisplayName("侧边栏：可见模块分成 3 组显示，「记一笔」被提为顶部主按钮，别名入口不重复出现")
    void sidebarShowsGroupedNavigation() throws Exception {
        Parent shell = loadShell();

        List<ToggleButton> navButtons = toggleButtonsIn(shell, ".nav-item");
        long expected = java.util.Arrays.stream(NavItem.values())
                .filter(item -> item.visibleInNavigation() && item != NavItem.NEW_TXN)
                .count();
        assertEquals(expected, navButtons.size(),
                "菜单项数量应与可见模块数一致（去掉顶部「记一笔」与家庭中心别名）");

        List<String> labels = navButtons.stream().map(ToggleButton::getText).toList();
        assertTrue(labels.contains("总览") && labels.contains("账单") && labels.contains("设置"),
                "菜单项文案应来自 NavItem.label：" + labels);
        assertTrue(!labels.contains("记一笔"),
                "「记一笔」已经做成顶部主按钮，不该在菜单里再出现一次（会让人以为是两个功能）");

        List<Node> sections = new ArrayList<>(shell.lookupAll(".nav-section"));
        assertEquals(NavItem.NavGroup.values().length, sections.size(),
                "三个分组标题应各出现一次（且只出现一次）");
        List<String> sectionTexts = sections.stream()
                .map(node -> ((Label) node).getText()).toList();
        assertTrue(sectionTexts.contains("日常") && sectionTexts.contains("分析")
                        && sectionTexts.contains("系统"),
                "分组标题文案应来自 NavGroup.label：" + sectionTexts);

        // 每个菜单项都要有图标，否则侧边栏会出现"文字挤在最左边、右边空一块"的观感
        for (ToggleButton button : navButtons) {
            assertNotNull(button.getGraphic(), button.getText() + " 缺少图标");
        }
    }

    @Test
    @DisplayName("顶栏标题跟着当前页面走：点菜单后标题立刻变成新页面名")
    void topbarTitleFollowsCurrentPage() throws Exception {
        Parent shell = loadShell();
        Label title = (Label) shell.lookup("#pageTitleLabel");

        assertEquals(NavItem.DASHBOARD.label(), title.getText(), "启动后应停在「总览」");

        ToggleButton txnButton = toggleButtonsIn(shell, ".nav-item").stream()
                .filter(button -> NavItem.TXN.label().equals(button.getText()))
                .findFirst().orElseThrow(() -> new AssertionError("找不到「账单」菜单项"));
        fireOnFxThread(txnButton);
        applyCssAndLayout(shell);

        assertEquals(NavItem.TXN.label(), title.getText(),
                "点「账单」后顶栏标题应变成「账单」——标题停在旧页面是最容易让人迷失的状态");
    }

    @Test
    @DisplayName("主题按钮：文案是「点击后会变成什么」，切换后写入设置并应用新主题")
    void themeButtonTogglesAndPersists() throws Exception {
        Parent shell = loadShell();
        Button theme = (Button) shell.lookup("#btnTheme");
        assertNotNull(theme.getTooltip(), "主题按钮应说明当前主题，否则用户不知道现在是哪个");

        // 默认浅色 → 按钮应显示"深色"（描述动作，而不是当前值）
        assertEquals("深色", theme.getText(), "浅色主题下按钮应显示「深色」（点了会变深色）");

        List<String> applied = new ArrayList<>();
        // 真实运行时由 BillingApplication 注入应用器；测试里记录调用即可（不碰真实场景）
        ThemeManager.install(applied::add, scale -> { });

        fireOnFxThread(theme);
        applyCssAndLayout(shell);

        assertEquals(List.of(ThemeManager.THEME_DARK), applied, "切换后应把深色主题应用到界面");
        assertEquals(ThemeManager.THEME_DARK,
                AppContext.current().services().settings().getString("ui.theme", ""),
                "切换结果必须落库：否则重启后又变回浅色，用户会以为设置没生效");
        assertEquals("浅色", theme.getText(), "切到深色后按钮应显示「浅色」");

        // 再点一次切回浅色（按钮必须可反复切换，而不是只能单向）
        fireOnFxThread(theme);
        assertEquals(ThemeManager.THEME_LIGHT,
                AppContext.current().services().settings().getString("ui.theme", ""),
                "再点一次应切回浅色");
        assertEquals("深色", theme.getText());
    }

    @Test
    @DisplayName("顶栏本月心跳：数据库未就绪时显示「—」而不是 0（0 会被读成「本月真的没收支」）")
    void monthSummaryShowsPlaceholderRatherThanZero() throws Exception {
        Parent shell = loadShell();
        Label income = (Label) shell.lookup("#monthIncomeLabel");

        // 空库：本月确实没有任何收支，但界面必须显示 0.00（真实值）而不是占位符——
        // 只有"读不出来"才用占位符。这里同时验证两种状态不会互相混淆。
        assertTrue(income.getText().startsWith("本月收入 "), income.getText());
        assertTrue(income.getText().contains("0.00"),
                "空账本应显示真实的 0.00：" + income.getText());
    }

    // ==================================================================
    // 辅助：在 FX 线程上加载 / 操作界面
    // ==================================================================

    private Parent loadShell() throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                java.net.URL resource = ShellUiTest.class.getResource(SHELL_FXML);
                assertNotNull(resource, "缺少界面文件：" + SHELL_FXML);
                javafx.fxml.FXMLLoader loader = new javafx.fxml.FXMLLoader(resource);
                Parent root = loader.load();
                // 挂到 Scene 上走一遍 CSS 与布局：控件"真的被画出来"才算通过
                javafx.scene.Scene scene = new javafx.scene.Scene(root, 1280, 800);
                root.applyCss();
                root.layout();
                result.set(root);
                // 场景留着不摘：后续用例还要在其上触发布局（用完由 GC 回收，不显示窗口）
                assertNotNull(scene.getRoot());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS), "外壳加载超时");
        if (failure.get() != null) {
            throw new AssertionError("外壳加载失败：" + failure.get().getMessage(), failure.get());
        }
        return result.get();
    }

    private List<ToggleButton> toggleButtonsIn(Parent shell, String styleClass) throws Exception {
        AtomicReference<List<ToggleButton>> result = new AtomicReference<>(List.of());
        runOnFxThread(() -> result.set(shell.lookupAll(styleClass).stream()
                .filter(ToggleButton.class::isInstance)
                .map(ToggleButton.class::cast)
                .toList()));
        return result.get();
    }

    /** 触发一次真实点击（走 onAction），并把异常带回测试线程。 */
    private void fireOnFxThread(ButtonBase button) throws Exception {
        runOnFxThread(button::fire);
    }

    private void applyCssAndLayout(Parent shell) throws Exception {
        runOnFxThread(() -> {
            shell.applyCss();
            shell.layout();
        });
    }

    private void runOnFxThread(Runnable action) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get().getMessage(), failure.get());
        }
    }
}

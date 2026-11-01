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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 全按钮冒烟测试（V3 复查新增）——把每一个按钮都真的按一遍。
 *
 * <h2>为什么需要它</h2>
 * 项目里共有 60 多个带 {@code fx:id} 的按钮，而在这条测试出现之前，
 * **测试真正点过的只有 2 个**（「保存」「清空重填」）。结果是一个 P0 缺陷长期藏着：
 * 「保存」按钮往已绑定的属性写值，点一下就抛 `A bound value cannot be set`，
 * 而异常在 try 之外 → finally 不执行 → 整页卡死、一笔账都记不进去。
 *
 * <p>"把每个按钮都按一遍"看起来笨，却正好覆盖了所有"按一下就崩"的可能性，
 * 而且**不需要为每个按钮写专门的断言**——只要问一句：按下去会不会抛异常、按完界面还活着吗。
 *
 * <h2>怎么处理弹出来的对话框</h2>
 * 不少按钮会弹模态框。{@code showAndWait} 会进入**嵌套事件循环**，
 * 因此事先排进 {@code Platform.runLater} 的"关闭对话框"任务仍然会被执行——
 * 于是我们能在不点真实按钮的情况下让流程优雅退出（等价于用户点了「取消」）。
 * 这样既不会误触发删除/恢复这类破坏性操作，也不会把测试挂死在没人点的模态框上。
 */
class AllButtonsSmokeTest {

    /**
     * 对话框关闭器：每 200ms 扫一遍并关掉对话框窗口。
     *
     * <p>为什么用定时器而不是"预先排几个 runLater 任务"：预排的任务在**第一次**嵌套事件循环里
     * 就被消耗光了，如果某个按钮连着弹两个对话框（先确认、再填原因），第二个对话框就没有人关，
     * 界面线程会永远停在那里——实测就是这样卡住的（下个页面加载超时）。
     * 定时器在整个按键过程中一直有效，弹多少个关多少个。
     *
     * <p>JavaFX 的动画在模态对话框的嵌套事件循环里照常运行，因此这个办法可靠。
     */
    private static final int DIALOG_WATCH_INTERVAL_MS = 200;

    /** 看门狗线程池：daemon 单线程，JVM 退出不阻拦。 */
    private static final java.util.concurrent.ScheduledExecutorService DIALOG_WATCHER_POOL =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "smoke-dialog-watcher");
                thread.setDaemon(true);
                return thread;
            });

    private static boolean toolkitAvailable;

    /** 按过的按钮数与失败清单（跨用例累计，最后统一断言）。 */
    private static final List<String> FAILURES = new ArrayList<>();
    private static final List<String> PRESSED = new ArrayList<>();
    private static int pressedCount;

    /** 当前正在按的按钮：卡住时靠它定位（否则只知道"某个页面之后卡了"）。 */
    private static volatile String currentTarget = "（无）";

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;

    @BeforeAll
    static void startToolkit() {
        try {
            // 关掉 JavaFX 的"隐式退出"。
            //
            // 这是本条测试能跑通的前提，也是一个很容易误判的坑：
            // 测试里的页面只挂在 Scene 上、没有自己的 Stage，因此**唯一的窗口就是对话框**。
            // 关掉那个对话框 = 关掉最后一个窗口 → 默认的 implicitExit 会**直接结束整个工具包**，
            // 界面线程随之消失，此后所有 runLater 都不再执行。
            // 现象是"某个按钮按完之后，后面的页面全都加载不出来"，看起来像界面卡死，
            // 而调用栈里连"JavaFX Application Thread"都找不到——实测就是这样查出来的。
            // （真实程序里主窗口一直在，所以隐式退出不会触发，这是测试环境特有的问题。）
            Platform.startup(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @BeforeEach
    void installContext() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过按钮冒烟");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        seed();
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("把每个页面上的每个按钮都按一遍：不抛异常、按完界面仍然活着")
    void everyButtonCanBePressedWithoutBlowingUp() throws Exception {
        for (NavItem item : NavItem.values()) {
            if (item.fxmlPath() == null) {
                continue;
            }
            pressAllButtonsOn(item);
        }
        assertTrue(pressedCount >= 40,
                "总共只按到 " + pressedCount + " 个按钮，这条测试等于没测（按钮没找到？）");
        assertTrue(FAILURES.isEmpty(),
                "以下按钮按下去出问题了：\n  " + String.join("\n  ", FAILURES));
    }

    /** 加载一个页面，选中表格首行（让依赖选中的按钮变为可用），然后逐个按过去。 */
    private void pressAllButtonsOn(NavItem item) throws Exception {
        AtomicReference<List<Button>> buttons = new AtomicReference<>(List.of());
        AtomicReference<Region> overlay = new AtomicReference<>();
        AtomicReference<Throwable> loadFailure = new AtomicReference<>();
        CountDownLatch loaded = new CountDownLatch(1);

        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(AllButtonsSmokeTest.class.getResource(item.fxmlPath()));
                Parent root = loader.load();
                if (loader.getController() instanceof PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, 1400, 900);
                scene.getStylesheets().addAll(
                        AllButtonsSmokeTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        AllButtonsSmokeTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(4, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        // 选中每张表的第一行：否则「编辑/作废/详情」这类按钮是禁用的，
                        // fire() 会被跳过，等于没测到
                        for (Node node : root.lookupAll(".table-view")) {
                            TableView<?> table = (TableView<?>) node;
                            if (!table.getItems().isEmpty()) {
                                table.getSelectionModel().select(0);
                            }
                        }
                        // 下拉框也选上第一项，覆盖"按了按钮但下拉框为空"的情况
                        for (Node node : root.lookupAll(".combo-box")) {
                            ComboBox<?> combo = (ComboBox<?>) node;
                            if (combo.getValue() == null && !combo.getItems().isEmpty()) {
                                combo.getSelectionModel().select(0);
                            }
                        }
                        // 再等两次脉冲：按钮的"禁用状态"是由绑定算出来的，
                        // 刚设完选中项时它们的值还没被重新求值（实测：同一个脉冲里读到的仍是 disabled）
                        afterPulses(2, () -> {
                            try {
                                root.applyCss();
                                root.layout();
                                List<Button> found = new ArrayList<>();
                                for (Node node : root.lookupAll(".button")) {
                                    if (!(node instanceof Button button)) {
                                        continue;
                                    }
                                    // 收集**所有可见按钮**（含当前禁用的）：
                                    // 禁用与否取决于选中状态，而选中会在脉冲之间被重置，
                                    // 因此"按之前再选一次"才是可靠的做法（见 pressOne）
                                    if (button.isVisible()) {
                                        found.add(button);
                                    }
                                }
                                buttons.set(found);
                                overlay.set((Region) root.lookup("#loadingOverlay"));
                            } catch (Throwable t) {
                                loadFailure.set(t);
                            } finally {
                                loaded.countDown();
                            }
                        });
                    } catch (Throwable t) {
                        loadFailure.set(t);
                        loaded.countDown();
                    }
                });
            } catch (Throwable t) {
                loadFailure.set(t);
                loaded.countDown();
            }
        });
        if (!loaded.await(30, TimeUnit.SECONDS)) {
            throw new AssertionError(String.format(
                    "%s 页面加载超时：界面线程被上一个按钮堵住了。最后一个按的是 %s%n"
                            + "界面线程当前调用栈（用来定位卡在哪一句）：%n%s",
                    item.label(), currentTarget, fxThreadStack()));
        }
        if (loadFailure.get() != null) {
            throw new AssertionError(item.label() + " 页面加载失败", loadFailure.get());
        }

        for (Button button : buttons.get()) {
            // 身份切换和退出会启动独立登录窗口并改变全局会话；它们由登录/会话专项测试覆盖，
            // 页面按钮冒烟测试不应在遍历过程中销毁后续页面的测试身份。
            if ("btnProfileSwitch".equals(button.getId())
                    || "btnProfileLogout".equals(button.getId())
                    || "btnChangeCredential".equals(button.getId())
                    // 打印会打开系统打印机对话框；由打印专项/人工验收覆盖，不能阻塞页面按钮冒烟。
                    || "btnPrint".equals(button.getId())) {
                continue;
            }
            pressOne(item, button);
        }
        // 页面必须还活着：加载遮罩收起、根节点还在场景里。
        // S1 之后长操作都是后台化的（体检、智能分析）：遮罩"立刻不可见"不再是必然，
        // 因此这里有界等待（最多 10 秒，200ms 一探）它收起——收不起才叫挡住界面。
        Region loading = overlay.get();
        if (loading != null && loading.isVisible() && !awaitOverlayHidden(loading, 10_000)) {
            FAILURES.add(item.label() + "：按完按钮后加载遮罩一直没收起来（界面被挡住）"
                    + System.lineSeparator() + fxThreadStack());
        }
    }

    /** 在界面线程上轮询遮罩是否收起（供后台化的长操作留出完成时间）。 */
    private boolean awaitOverlayHidden(Region overlay, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            java.util.concurrent.CountDownLatch probe = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicBoolean hidden =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            Platform.runLater(() -> {
                try {
                    hidden.set(!overlay.isVisible());
                } finally {
                    probe.countDown();
                }
            });
            if (!probe.await(5, TimeUnit.SECONDS)) {
                return false;
            }
            if (hidden.get()) {
                return true;
            }
            Thread.sleep(200);
        }
        return false;
    }

    /** 按一个按钮，并把过程中弹出的对话框关掉（等价于用户点「取消」）。 */
    private void pressOne(NavItem item, Button button) throws Exception {
        String label = item.label() + " → " + describe(button);
        currentTarget = label;
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            AutoCloseable watcher = startDialogWatcher();
            try {
                selectRowsFor(button);
                if (button.isDisabled()) {
                    // 仍然禁用说明这个按钮在当前数据下本来就不该可用（例如没有错误日志时的"刷新"），
                    // 跳过它，不算失败
                    done.countDown();
                    return;
                }
                button.fire();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                try {
                    watcher.close();
                } catch (Exception ignored) {
                    // 看门狗关闭失败不影响测试结论
                }
                closeDialogs();
                if (done.getCount() > 0) {
                    done.countDown();
                }
            }
        });
        if (!done.await(30, TimeUnit.SECONDS)) {
            // 超时最常见的原因：弹了一个必须点按钮的模态框，而我们的关闭任务没能覆盖它。
            // 附上界面线程调用栈：没有它只能猜"大概是某个对话框"，
            // 有了它一眼就能看到是 showAndWait、死循环、还是同步等待。
            FAILURES.add(label + "：按下后界面 30 秒没有返回（很可能卡在一个没人关的对话框上）"
                    + System.lineSeparator() + fxThreadStack());
            return;
        }
        pressedCount++;
        PRESSED.add(label);
        if (failure.get() != null) {
            FAILURES.add(label + "：" + failure.get());
        }
    }

    /**
     * 按按钮之前，把它所在页面上的表格重新选中一行、账户卡片重新点一下。
     *
     * <p>为什么每次都要重选：表格的选中状态会在**脉冲之间丢失**（实测：同一拍里设为 0 号行，
     * 两拍之后又变回"未选中"），而"编辑/作废/批量作废"这些按钮的可用性正是由选中决定的。
     * 不重选就永远按不到它们——那恰好是最需要覆盖的一批按钮。
     */
    private static void selectRowsFor(Button button) {
        Parent root = button.getParent() == null ? null : rootOf(button);
        if (root == null) {
            return;
        }
        for (Node node : root.lookupAll(".table-view")) {
            TableView<?> table = (TableView<?>) node;
            if (!table.getItems().isEmpty() && table.getSelectionModel().getSelectedIndex() < 0) {
                table.getSelectionModel().select(0);
            }
        }
        // 账户页的操作按钮由"选中的卡片"决定，这里把第一张卡片点上
        for (Node node : root.lookupAll(".account-card")) {
            if (node.getOnMouseClicked() != null
                    && !node.getStyleClass().contains("account-card-selected")) {
                node.getOnMouseClicked().handle(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false, true, false, false, false, false, false, null));
            }
        }
    }

    /** 向上找到页面根节点。 */
    private static Parent rootOf(Node node) {
        Node current = node;
        while (current.getParent() != null) {
            current = current.getParent();
        }
        return current instanceof Parent parent ? parent : null;
    }

    /** 启动一个持续关闭对话框的看门狗（在模态对话框的嵌套事件循环里也会继续跑）。
     *
     * <p>实现用「定时线程 + runLater」而不是 {@code Timeline}：动画关键帧依赖
     * JavaFX 的渲染脉冲，而关对话框只需要事件队列（嵌套事件循环里 runLater 一定被处理）。
     * 套件重载时动画脉冲可能长时间得不到调度，事件队列不会——这是本测试曾经
     * 间歇性卡死在 showAndWait 的根因。
     */
    private static AutoCloseable startDialogWatcher() {
        java.util.concurrent.atomic.AtomicBoolean stopped =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.ScheduledFuture<?> handle = DIALOG_WATCHER_POOL.scheduleAtFixedRate(
                () -> Platform.runLater(() -> {
                    if (!stopped.get()) {
                        closeDialogs();
                    }
                }),
                DIALOG_WATCH_INTERVAL_MS, DIALOG_WATCH_INTERVAL_MS, TimeUnit.MILLISECONDS);
        return () -> {
            stopped.set(true);
            handle.cancel(false);
        };
    }

    /**
     * 界面线程当前停在哪儿。
     *
     * <p>卡住时最需要的就是这份调用栈：没有它只能靠猜"大概是某个对话框"，
     * 而有了它一眼就能看到是 `showAndWait`、还是死循环、还是某个同步等待。
     */
    private static String fxThreadStack() {
        for (var entry : Thread.getAllStackTraces().entrySet()) {
            Thread thread = entry.getKey();
            if (!"JavaFX Application Thread".equals(thread.getName())) {
                continue;
            }
            StringBuilder builder = new StringBuilder();
            StackTraceElement[] stack = entry.getValue();
            for (int i = 0; i < Math.min(stack.length, 18); i++) {
                builder.append("    at ").append(stack[i]).append(System.lineSeparator());
            }
            return builder.toString();
        }
        return "    （找不到界面线程）" + System.lineSeparator();
    }

    /** 关掉所有"以对话框为根"的窗口。只关对话框，绝不碰主窗口。 */
    private static void closeDialogs() {
        for (Window window : List.copyOf(Window.getWindows())) {
            if (!(window instanceof Stage stage) || !stage.isShowing()) {
                continue;
            }
            if (stage.getScene() != null
                    && stage.getScene().getRoot() instanceof javafx.scene.control.DialogPane) {
                try {
                    stage.close();
                } catch (RuntimeException ignored) {
                    // 关不掉就留着，下一次任务再试
                }
            }
        }
    }

    /** 各表格当前选中的行数（诊断按钮为何是禁用态）。 */
    private static String selectedCount(Parent root) {
        StringBuilder builder = new StringBuilder();
        for (Node node : root.lookupAll(".table-view")) {
            TableView<?> table = (TableView<?>) node;
            builder.append(table.getId()).append('=')
                    .append(table.getSelectionModel().getSelectedItems().size()).append(' ');
        }
        return builder.toString().trim();
    }

    private static String describe(ButtonBase button) {
        String text = button.getText();
        if (text != null && !text.isBlank()) {
            return "「" + text.strip() + "」";
        }
        return "（无文字按钮 " + button.getId() + "）";
    }

    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
    }

    /** 造出"每个页面都有东西可点"的数据：账户、账单、预算、固定账单、分类与成员都在。 */
    private void seed() {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long bank = services.accounts().insert(Account.create("工资卡", AccountType.BANK_CARD,
                Money.parse("20000.00")));
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 6; i++) {
            services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                    .expense(Money.parse("68.00"), cash, food, today.minusDays(i).atTime(12, 0))
                    .withRemark("按钮冒烟")
                    .confirmedByUser());
        }
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .income(Money.parse("18500.00"), bank, salary, today.atTime(9, 0))
                .confirmedByUser());
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .transfer(Money.parse("1000.00"), bank, cash, today.minusDays(2).atTime(10, 0))
                .confirmedByUser());
        services.budgetService().save(services.securitySession().requireCurrent(), BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("8000.00"), 80, 100, 120, "按钮冒烟");
        services.recurringService().createRule(services.securitySession().requireCurrent(), "房租", TxnType.EXPENSE, Money.parse("5200.00"),
                bank, rent, null, RecurrenceFrequency.MONTHLY, 1, today.minusMonths(1), null, null);
        services.recurringService().generateDue(services.securitySession().requireCurrent(), today);
    }
}

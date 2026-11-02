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
import com.billing.domain.CategoryType;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 「记一笔」的**交互路径**测试（V3 修正新增）——本项目最该早写的一类测试。
 *
 * <h2>为什么必须有</h2>
 * 之前的界面测试只做两件事：页面能不能加载（FXML 对不对）、视图模型算得对不对。
 * **从来没有任何用例真的点过一次按钮**——于是一个"按一下就崩"的缺陷能长期藏着：
 *
 * <pre>
 * java.lang.RuntimeException: Button.text : A bound value cannot be set.
 *     at TxnEditController.submit(TxnEditController.java:346)
 * </pre>
 *
 * 该异常位于 {@code try} 之外，{@code finally} 因此不执行，
 * {@code submitting} 永远停在 {@code true}——按钮变灰、加载遮罩不消失、**一笔账都记不进去**。
 * 而 541 项测试全绿。这就是"测试覆盖率"与"测试有没有真的走用户路径"的区别。
 *
 * <p>因此这里的原则很简单：<b>凡是用户会点的按钮，至少要有一个用例真的 fire() 它一次</b>。
 */
class TxnEditInteractionTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;

    @BeforeAll
    static void startToolkit() {
        try {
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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过交互检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        // 给默认账户「现金」先记一笔收入。
        // 不这么做的话，支出会让余额变成负数 → 触发"余额将变成负数，确定吗"的确认框
        // → showAndWait 把界面线程堵在那里，测试直接超时（这是刻意的产品行为，不是缺陷）。
        fundDefaultAccount();
    }

    /** 让默认账户有正余额，避免负余额确认框打断交互测试。 */
    private void fundDefaultAccount() {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        services.familyFinanceService().createTransaction(services.securitySession().requireCurrent(),
                com.billing.service.TransactionCommand
                .income(com.billing.domain.Money.parse("1000.00"), cash, salary,
                        java.time.LocalDateTime.now().minusDays(3))
                .withRemark("交互测试用初始资金")
                .confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
    }

    @AfterEach
    void closeDatabase() {
        if (toolkitAvailable) {
            CountDownLatch closed = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    closeDialogs();
                } finally {
                    closed.countDown();
                }
            });
            try {
                closed.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("点「保存」而表单没填完：给出提示，且按钮不会卡在禁用状态（曾经整页卡死）")
    void saveWithIncompleteFormDoesNotFreezeThePage() throws Exception {
        Page page = loadTxnEdit();
        int beforeWindows = windowCount();
        long before = services.transactionService().search(com.billing.domain.TxnQuery.all()).totalCount();

        fireOnFx(page.saveButton());

        assertEquals("保存", page.saveButton().getText(),
                "保存失败后按钮文字应当回到「保存」——停在其他文字说明绑定被破坏了");
        assertFalse(page.saveButton().isDisable(),
                "保存失败后按钮必须仍然可点：禁用状态卡住就是「一笔也记不进去」");
        assertFalse(page.loadingOverlay().isVisible(),
                "加载遮罩必须收起来，否则整页被挡住");
        assertTrue(page.hintLabel().getText().contains("需要修改"),
                "应当告诉用户表单还缺东西，实际：" + page.hintLabel().getText());
        assertEquals(beforeWindows, javafx.stage.Window.getWindows().size(),
                "校验失败不该弹模态对话框（表单就在眼前，弹框只是多一次点击，还会堵住界面线程）");
        assertEquals(before, services.transactionService().search(
                com.billing.domain.TxnQuery.all()).totalCount(), "表单没填完不该写入任何账单");
    }

    @Test
    @DisplayName("点「保存」且表单填好：账单真的写进去了，表单回到空白，按钮回到可用")
    void saveWithCompleteFormWritesTheTransaction() throws Exception {
        Page page = loadTxnEdit();

        fillAmountAndPickers(page);
        long before = services.transactionService().search(com.billing.domain.TxnQuery.all()).totalCount();

        fireOnFx(page.saveButton());

        long after = services.transactionService().search(com.billing.domain.TxnQuery.all()).totalCount();
        assertEquals(before + 1, after, "点一次保存应当恰好写入一笔账单");
        assertEquals("保存", page.saveButton().getText(), "保存完成后按钮文字应当回到「保存」");
        assertFalse(page.saveButton().isDisable(), "保存完成后按钮必须仍然可点（要能连着记下一笔）");
        assertFalse(page.loadingOverlay().isVisible(), "保存完成后遮罩必须收起来");
    }

    @Test
    @DisplayName("连点两次「保存」只写一笔（G-07 幂等：按钮点了两次不该变成两笔账）")
    void doubleClickSavesOnlyOnce() throws Exception {
        Page page = loadTxnEdit();
        fillAmountAndPickers(page);
        long before = services.transactionService().search(com.billing.domain.TxnQuery.all()).totalCount();

        fireOnFx(page.saveButton());
        fireOnFx(page.saveButton());

        long after = services.transactionService().search(com.billing.domain.TxnQuery.all()).totalCount();
        assertEquals(before + 1, after,
                "连点两次应当只写一笔——重复提交必须被 Service 的提交令牌挡住");
    }

    @Test
    @DisplayName("点「清空重填」：金额被清掉，按钮仍然可用")
    void resetButtonClearsTheForm() throws Exception {
        Page page = loadTxnEdit();

        fillAmountAndPickers(page);
        assertFalse(page.amountField().getText().isBlank(), "填过金额之后输入框应当有内容");

        fireOnFx(page.resetButton());

        assertTrue(page.amountField().getText() == null || page.amountField().getText().isBlank(),
                "清空重填之后金额应当为空，实际：" + page.amountField().getText());
        assertFalse(page.saveButton().isDisable(), "清空之后按钮仍然可用");
    }

    @Test
    @DisplayName("超过二次验证窗口后编辑账单：先弹出重新验证，而不是保存后才报错")
    void editingAfterVerificationWindowPromptsForReverificationBeforeWrite() throws Exception {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        var current = services.securitySession().requireCurrent();
        long txnId = services.familyFinanceService().createTransaction(current,
                com.billing.service.TransactionCommand.expense(
                        com.billing.domain.Money.parse("10.00"), cash, food,
                        java.time.LocalDateTime.now().minusMinutes(1))
                        .withRemark("编辑前二次验证回归")
                        .confirmedByUser(),
                com.billing.domain.DataVisibility.PRIVATE).txnId();

        // 模拟用户已经使用超过五分钟：会话仍有效，但 lastVerifiedAt 已过期。
        services.securitySession().switchTo(new com.billing.security.AccessContext(
                current.sessionId(), current.identityId(), current.householdId(),
                current.memberId(), current.role(), current.authenticatedAt(),
                java.time.LocalDateTime.now().minusHours(1)));

        EditPage page = loadEditPage(txnId);
        onFx(() -> page.amountField().setText("12.00"));

        fireOnFxWithDialogsClosed(page.saveButton());

        assertEquals("已取消身份验证，本次操作未保存。", page.hintLabel().getText(),
                "编辑账单也必须先弹出二次验证；不能等 Service 拒绝后才显示错误框");
        assertEquals(com.billing.domain.Money.parse("10.00"),
                services.txns().findById(txnId).orElseThrow().amountMinor(),
                "取消二次验证后账单金额必须保持不变");
    }

    // ==================================================================

    /** 页面上的关键控件与控制器。 */
    private record Page(Parent root, Button saveButton, Button resetButton,
                        javafx.scene.control.TextField amountField, Label hintLabel,
                        Region loadingOverlay, ComboBox<com.billing.domain.Category> categoryBox,
                        ComboBox<com.billing.domain.Account> accountBox) {
    }

    private record EditPage(Parent root, Button saveButton,
                            javafx.scene.control.TextField amountField, Label hintLabel) {
    }

    private Page loadTxnEdit() throws Exception {
        AtomicReference<Page> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(TxnEditInteractionTest.class.getResource("/fxml/txn_edit.fxml"));
                Parent root = loader.load();
                if (loader.getController() instanceof PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, 1280, 800);
                scene.getStylesheets().addAll(
                        TxnEditInteractionTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        TxnEditInteractionTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(4, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        result.set(new Page(root,
                                (Button) root.lookup("#btnSubmit"),
                                (Button) root.lookup("#btnReset"),
                                (javafx.scene.control.TextField) root.lookup("#amountField"),
                                (Label) root.lookup("#hintLabel"),
                                (Region) root.lookup("#loadingOverlay"),
                                castCombo(root.lookup("#categoryBox")),
                                castCombo(root.lookup("#accountBox"))));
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
        assertTrue(done.await(60, TimeUnit.SECONDS), "「记一笔」页面加载超时");
        if (failure.get() != null) {
            throw new AssertionError("「记一笔」页面加载失败", failure.get());
        }
        assertNotNull(result.get());
        return result.get();
    }

    private EditPage loadEditPage(long txnId) throws Exception {
        AtomicReference<EditPage> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(TxnEditInteractionTest.class.getResource("/fxml/txn_edit.fxml"));
                Parent root = loader.load();
                if (loader.getController() instanceof com.billing.ui.txn.TxnEditController controller) {
                    controller.onShow();
                    controller.editExisting(txnId);
                }
                Scene scene = new Scene(root, 1280, 800);
                scene.getStylesheets().addAll(
                        TxnEditInteractionTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        TxnEditInteractionTest.class.getResource("/css/base.css").toExternalForm());
                afterPulses(6, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        result.set(new EditPage(root,
                                (Button) root.lookup("#btnSubmit"),
                                (javafx.scene.control.TextField) root.lookup("#amountField"),
                                (Label) root.lookup("#hintLabel")));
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
        assertTrue(done.await(60, TimeUnit.SECONDS), "「修改账单」页面加载超时");
        if (failure.get() != null) {
            throw new AssertionError("「修改账单」页面加载失败", failure.get());
        }
        assertNotNull(result.get());
        return result.get();
    }
    private static <T> ComboBox<T> castCombo(Object node) {
        return (ComboBox<T>) node;
    }

    /** 填金额、选分类（账户与成员已有默认值）。 */
    private void fillAmountAndPickers(Page page) throws Exception {
        onFx(() -> {
            page.amountField().setText("68.50");
            var categories = page.categoryBox().getItems();
            page.categoryBox().getSelectionModel().select(
                    categories.stream()
                            .filter(category -> category.type() == CategoryType.EXPENSE)
                            .findFirst().orElseThrow());
            if (page.accountBox().getValue() == null && !page.accountBox().getItems().isEmpty()) {
                page.accountBox().getSelectionModel().select(0);
            }
        });
    }

    /** 当前打开的窗口数量（用来断言"没有弹出对话框"）。 */
    private int windowCount() {
        return javafx.stage.Window.getWindows().size();
    }

    private void fireOnFx(Button button) throws Exception {
        onFx(button::fire);
    }

    private void onFx(Runnable action) throws Exception {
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
        assertTrue(done.await(60, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            // 这里必须把异常原样报出来：这个测试存在的意义就是"点一下会不会崩"
            throw new AssertionError("点按钮时抛出了异常：" + failure.get(), failure.get());
        }
    }

    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
    }

    // ================= 侧边栏导航守卫（V3 复查） =================

    @Test
    @DisplayName("访客登录后侧边栏家庭标识不能仍显示“本地管理员”")
    void householdFooterReflectsTheCurrentRole() throws Exception {
        var current = services.securitySession().requireCurrent();
        long guest = services.familyCollaborationService().createMember(current, "界面访客",
                com.billing.domain.FamilyRole.GUEST);
        services.authenticationService().initializeCredential(guest, "PIN", "112233".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(guest, "112233".toCharArray()));

        Parent shell = loadShellWithDemoData();
        Label household = (Label) shell.lookup("#householdNameLabel");
        Label role = (Label) shell.lookup("#identityRoleLabel");
        assertNotNull(household);
        assertEquals("我的家 · 访客", household.getText(),
                "访客不能看到“本地管理员”这种错误身份提示");
        assertEquals("访客 · 只读", role.getText());
    }

    @Test
    @DisplayName("从侧边栏切页时也要问「有未保存的修改」（侧边栏曾经绕过这道守卫）")
    void sidebarNavigationHonoursTheUnsavedChangesGuard() throws Exception {
        // 侧边栏按钮原来直接调用 showPage()，于是：在「记一笔」填了一半点侧边栏会被**静默切走**
        // （内容丢失、没有任何提示），而且 currentItem 与顶栏数字都不更新。
        // 改成走 select() 之后，这里应当弹出确认框；测试把对话框关掉 = 用户选择"继续编辑"，
        // 因此必须仍然停在「记一笔」，且填好的金额还在。
        Parent shell = loadShellWithDemoData();

        // ① 点侧边栏主按钮进「记一笔」（它不在菜单里，是独立的主操作按钮）
        javafx.scene.control.Button newTxn = (javafx.scene.control.Button) shell.lookup("#btnNewTxn");
        assertNotNull(newTxn, "侧边栏应当有「记一笔」主按钮");
        fireOnFxWithDialogsClosed(newTxn);
        shell.applyCss();
        shell.layout();

        // ② 填一笔（不保存）
        javafx.scene.control.TextField amount =
                (javafx.scene.control.TextField) shell.lookup("#amountField");
        assertNotNull(amount, "应当已经切到「记一笔」");
        onFx(() -> amount.setText("68.50"));

        // ③ 点侧边栏「账户」：应当被守卫拦住（对话框由测试关掉 = 选择继续编辑）
        javafx.scene.control.ToggleButton accountNav = shell.lookupAll(".nav-item").stream()
                .filter(javafx.scene.control.ToggleButton.class::isInstance)
                .map(javafx.scene.control.ToggleButton.class::cast)
                .filter(button -> "账户".equals(button.getText()))
                .findFirst().orElseThrow();
        fireOnFxWithDialogsClosed(accountNav);
        shell.applyCss();
        shell.layout();

        assertNotNull(shell.lookup("#amountField"),
                "被守卫拦下后必须仍然停在「记一笔」——静默切走会让用户填的内容消失");
        assertEquals("68.50", ((javafx.scene.control.TextField) shell.lookup("#amountField")).getText(),
                "填好的金额不能因为切页而丢失");
    }

    /** 点一个按钮，并把过程中弹出的对话框关掉（等价于用户点「取消」/「继续编辑」）。 */
    private void fireOnFxWithDialogsClosed(javafx.scene.control.ButtonBase button) throws Exception {
        onFx(() -> {
            for (int i = 0; i < 6; i++) {
                Platform.runLater(TxnEditInteractionTest::closeDialogs);
            }
            button.fire();
            closeDialogs();
        });
    }

    private static void closeDialogs() {
        for (javafx.stage.Window window : List.copyOf(javafx.stage.Window.getWindows())) {
            if (window instanceof javafx.stage.Stage stage && stage.isShowing()
                    && stage.getScene() != null
                    && stage.getScene().getRoot() instanceof javafx.scene.control.DialogPane) {
                stage.close();
            }
        }
    }

    /** 加载整个外壳（侧边栏 + 顶栏 + 内容区）。 */
    private Parent loadShellWithDemoData() throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        onFx(() -> {
            try {
                var loader = new FXMLLoader(TxnEditInteractionTest.class.getResource("/fxml/shell.fxml"));
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 800);
                scene.getStylesheets().addAll(
                        TxnEditInteractionTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        TxnEditInteractionTest.class.getResource("/css/base.css").toExternalForm());
                root.applyCss();
                root.layout();
                result.set(root);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        return result.get();
    }
}

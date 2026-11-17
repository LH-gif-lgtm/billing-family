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
import com.billing.support.TempDb;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 页面能否真正加载（阶段 8 的界面冒烟测试）。
 *
 * <p>为什么值得单独测：FXML 的错误（写错控件类型、fx:id 与控制器字段对不上、控制器缺无参构造）
 * 只会在运行时炸，而且往往在用户点进那个页面时才炸。把它们放在构建期检查，
 * 是"界面代码也能被自动化守住"的最低成本做法。
 *
 * <p>无界面环境（CI 无显示设备）下会跳过，并在报告里明确写出跳过原因，而不是假装通过。
 */
class FxmlLoadTest {

    /** 已实现页面的菜单项清单（每完成一个阶段就把它加进来，界面进度因此可被测试守住）。 */
    private static final List<NavItem> IMPLEMENTED = List.of(NavItem.DASHBOARD, NavItem.ACCOUNT,
            NavItem.CATEGORY, NavItem.MEMBER, NavItem.NEW_TXN, NavItem.TXN, NavItem.BUDGET,
            NavItem.RECURRING, NavItem.INTELLIGENCE, NavItem.REPORT, NavItem.IMPORT,
            NavItem.SECURITY, NavItem.SETTINGS, NavItem.FAMILY, NavItem.PROFILE, NavItem.TRADE,
            NavItem.DATASETS, NavItem.INVENTORY_AI);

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过界面加载检查");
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
    @DisplayName("全部已实现页面（含智能财务中心）都能加载且控制器注入成功")
    void allImplementedPagesLoad() throws Exception {
        PageLoader loader = new PageLoader();

        for (NavItem item : IMPLEMENTED) {
            Parent page = loadOnFxThread(loader, item);

            assertNotNull(page, item.label() + " 页面应能加载");
            assertNotNull(page.getProperties().get(PageLoader.CONTROLLER_KEY),
                    item.label() + " 页面应已记录控制器（用于 onShow 刷新）");
            assertTrue(page.getStyleClass().contains("page-root"),
                    item.label() + " 页面缺少 page-root 样式类");
        }
    }

    @Test
    @DisplayName("独立登录页能够加载并包含成员选择与凭据步骤")
    void standaloneLoginSurfaceLoads() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                var loader = new javafx.fxml.FXMLLoader(
                        FxmlLoadTest.class.getResource("/fxml/login.fxml"));
                Parent login = loader.load();
                var scene = new javafx.scene.Scene(login, 820, 580);
                scene.getStylesheets().addAll(
                        FxmlLoadTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        FxmlLoadTest.class.getResource("/css/base.css").toExternalForm());
                login.applyCss();
                login.layout();
                assertNotNull(login.lookup("#memberStep"), "登录页应先显示成员选择步骤");
                assertNotNull(login.lookup("#secretStep"), "登录页应包含 PIN/密码验证步骤");
                assertNotNull(login.lookup("#secretField"), "登录页应使用密码输入控件");
                assertNotNull(login.lookup("#btnLogin"), "登录页应有明确的安全登录按钮");
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "登录页加载超时");
        if (failure.get() != null) {
            throw new AssertionError("独立登录页加载失败", failure.get());
        }
    }

    @Test
    @DisplayName("个人中心包含修改凭据和管理员恢复入口")
    void profileContainsCredentialManagementActions() throws Exception {
        PageLoader loader = new PageLoader();
        Parent profile = loadOnFxThread(loader, NavItem.PROFILE);
        onShowOnFxThread(loader, NavItem.PROFILE);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                new javafx.scene.Scene(profile, 900, 700);
                profile.applyCss();
                profile.layout();
                assertNotNull(profile.lookup("#btnChangeCredential"),
                        "个人中心应提供修改登录凭据入口");
                assertNotNull(profile.lookup("#adminResetCard"),
                        "管理员应有成员凭据恢复区域");
                assertNotNull(profile.lookup("#resetMemberBox"),
                        "管理员应能选择需要恢复的成员");
                assertNotNull(profile.lookup("#btnResetCredential"),
                        "管理员应有明确的重置按钮");
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "个人中心控件检查超时");
        if (failure.get() != null) {
            throw new AssertionError("个人中心凭据管理控件检查失败", failure.get());
        }
    }

    @Test
    @DisplayName("尚未实现的菜单项没有页面路径（界面显示占位说明而不是空白）")
    void unimplementedItemsHaveNoPage() {
        for (NavItem item : NavItem.values()) {
            if (IMPLEMENTED.contains(item)) {
                assertNotNull(item.fxmlPath(), item.label() + " 已实现，应有页面路径");
                continue;
            }
            assertTrue(item.fxmlPath() == null,
                    item.label() + " 尚未实现，不应声明页面路径");
        }
    }

    @Test
    @DisplayName("页面在「有数据」时也能加载并完成首次刷新（onShow）——空表通过不算通过")
    void implementedPagesLoadWithData() throws Exception {
        seedData();
        PageLoader loader = new PageLoader();

        for (NavItem item : IMPLEMENTED) {
            Parent page = loadOnFxThread(loader, item);
            onShowOnFxThread(loader, item);
            assertNotNull(page, item.label() + " 页面应能加载");
        }
    }

    @Test
    @DisplayName("第四批页面切换到访客后清除管理员导入与备份信息")
    void batch4GuestCannotRetainManagementData() throws Exception {
        AppServices services = AppContext.current().services();
        services.backupService().backup(services.securitySession().requireCurrent(), com.billing.domain.BackupType.MANUAL,
                "MANUAL", "管理员临时备份");
        PageLoader loader = new PageLoader();
        Parent importPage = loadOnFxThread(loader, NavItem.IMPORT);
        Parent safetyPage = loadOnFxThread(loader, NavItem.SECURITY);
        onShowOnFxThread(loader, NavItem.IMPORT);
        onShowOnFxThread(loader, NavItem.SECURITY);

        long memberId = services.memberService().create("访客测试", null);
        long identityId = services.authenticationService().registerIdentity(
                services.securitySession().requireCurrent(), memberId,
                com.billing.domain.FamilyRole.GUEST);
        services.authenticationService().initializeCredential(identityId, "PIN",
                "246802".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "246802".toCharArray()));
        onShowOnFxThread(loader, NavItem.IMPORT);
        onShowOnFxThread(loader, NavItem.SECURITY);

        assertTrue(((javafx.scene.control.Button) importPage.lookup("#btnStartImport"))
                .isDisabled());
        assertTrue(((javafx.scene.control.TableView<?>) importPage.lookup("#batchTable"))
                .getItems().isEmpty());
        assertTrue(((javafx.scene.control.TableView<?>) importPage.lookup("#exportTable"))
                .getItems().isEmpty());
        assertTrue(((javafx.scene.control.TableView<?>) safetyPage.lookup("#backupTable"))
                .getItems().isEmpty());
        assertTrue(((javafx.scene.control.Label) safetyPage.lookup("#permissionNotice"))
                .isVisible());
    }

    @Test
    @DisplayName("预算 / 固定账单 / 财务分析页的表格能真正渲染出单元格（自定义单元格里的代码才算被执行过）")
    void budgetAndRecurringTablesRenderCells() throws Exception {
        seedData();
        PageLoader loader = new PageLoader();

        for (NavItem item : List.of(NavItem.BUDGET, NavItem.RECURRING, NavItem.REPORT)) {
            Parent page = loadOnFxThread(loader, item);
            onShowOnFxThread(loader, item);
            if (item == NavItem.REPORT) {
                awaitReportPageReady(page);
            }
            int cells = renderAndCountCellsOnFxThread(page);
            // 预算页有 8 列、固定账单页有 9 列，各至少有 1 行数据 → 单元格数量必然远大于 5
            assertTrue(cells >= 5, item.label() + " 页面在有数据时应当渲染出表格单元格，实际 "
                    + cells + " 个");
        }
    }

    @Test
    @DisplayName("报表工作台：范围与比较模式切换后重新装载真实报表")
    void reportCenterSwitchesRangeAndComparison() throws Exception {
        seedData();
        PageLoader loader = new PageLoader();
        Parent page = loadOnFxThread(loader, NavItem.REPORT);
        onShowOnFxThread(loader, NavItem.REPORT);
        awaitReportPageReady(page);
        runOnFxAndWait(() -> {
            new javafx.scene.Scene(page, 1280, 800);
            page.applyCss();
            page.layout();
        });

        runOnFxAndWait(() -> {
            @SuppressWarnings("unchecked")
            javafx.scene.control.ComboBox<com.billing.report.ReportPeriod> period =
                    (javafx.scene.control.ComboBox<com.billing.report.ReportPeriod>)
                            page.lookup("#periodBox");
            period.setValue(com.billing.report.ReportPeriod.LAST_MONTH);
        });
        String expected = com.billing.report.ReportPeriod.LAST_MONTH
                .range(java.time.LocalDate.now(), null).label();
        awaitFxCondition(() -> {
            javafx.scene.Node node = page.lookup("#metadataLabel");
            return node instanceof javafx.scene.control.Label label
                    && label.getText().contains(expected);
        }, "切换到上月后报表元数据应更新");

        runOnFxAndWait(() -> {
            @SuppressWarnings("unchecked")
            javafx.scene.control.ComboBox<com.billing.report.ComparisonMode> comparison =
                    (javafx.scene.control.ComboBox<com.billing.report.ComparisonMode>)
                            page.lookup("#comparisonBox");
            comparison.setValue(com.billing.report.ComparisonMode.NONE);
        });
        awaitFxCondition(() -> {
            javafx.scene.Node node = page.lookup("#overviewComparison");
            return node instanceof javafx.scene.control.Label label
                    && label.getText().contains("未选择比较期");
        }, "关闭比较后应显示未选择比较期");
    }

    @Test
    @DisplayName("报表工作台：非首屏页签按需装载，首屏不预取全部分类/成员/年度数据")
    void reportTabsLoadOnDemand() throws Exception {
        seedData();
        PageLoader loader = new PageLoader();
        Parent page = loadOnFxThread(loader, NavItem.REPORT);
        onShowOnFxThread(loader, NavItem.REPORT);
        awaitReportPageReady(page);
        runOnFxAndWait(() -> {
            new javafx.scene.Scene(page, 1280, 800);
            page.applyCss();
            page.layout();
        });

        runOnFxAndWait(() -> {
            javafx.scene.control.TableView<?> table =
                    (javafx.scene.control.TableView<?>) page.lookup("#expenseTable");
            assertTrue(table != null && table.getItems().isEmpty(),
                    "首屏只加载 summary；分类页签未打开前不应已有分类表数据");
            javafx.scene.control.TabPane tabs =
                    (javafx.scene.control.TabPane) page.lookup("#tabPane");
            tabs.getSelectionModel().select(1);
        });
        awaitFxCondition(() -> {
            javafx.scene.control.TableView<?> table =
                    (javafx.scene.control.TableView<?>) page.lookup("#expenseTable");
            return table != null && !table.getItems().isEmpty();
        }, "打开分类页签后应按需装载支出分类表");
        assertTrue(page.lookup("#summaryBox") instanceof javafx.scene.layout.HBox,
                "首屏汇总仍在，不因页签装载而清空");
    }

    @Test
    @DisplayName("报表工作台：快速切换页签与取消后重试不留下旧任务结果")
    void reportTabSwitchingAndCancelAreCoherent() throws Exception {
        seedData();
        PageLoader loader = new PageLoader();
        Parent page = loadOnFxThread(loader, NavItem.REPORT);
        onShowOnFxThread(loader, NavItem.REPORT);
        awaitReportPageReady(page);
        runOnFxAndWait(() -> {
            new javafx.scene.Scene(page, 1280, 800);
            page.applyCss();
            page.layout();
        });
        runOnFxAndWait(() -> {
            javafx.scene.control.TabPane tabs =
                    (javafx.scene.control.TabPane) page.lookup("#tabPane");
            tabs.getSelectionModel().select(1);
            tabs.getSelectionModel().select(2);
            tabs.getSelectionModel().select(3);
            tabs.getSelectionModel().select(4);
            tabs.getSelectionModel().select(5);
            tabs.getSelectionModel().select(6);
        });
        awaitFxCondition(() -> {
            javafx.scene.control.TableView<?> months =
                    (javafx.scene.control.TableView<?>) page.lookup("#monthTable");
            return months != null && months.getItems().size() == 12;
        }, "快速切换后最终年度页签应得到完整 12 个月");
        awaitFxCondition(() -> {
            javafx.scene.Node title = page.lookup("#stateTitle");
            return !(title instanceof javafx.scene.control.Label label)
                    || !"报表加载失败".equals(label.getText());
        }, "快速切换不得显示失败状态");

        runOnFxAndWait(() -> ((javafx.scene.control.Button) page.lookup("#btnRefresh")).fire());
        runOnFxAndWait(() -> ((javafx.scene.control.Button) page.lookup("#btnCancel")).fire());
        awaitFxCondition(() -> {
            javafx.scene.Node title = page.lookup("#stateTitle");
            return title instanceof javafx.scene.control.Label label
                    && "已取消".equals(label.getText());
        }, "取消后应显示已取消状态");
        runOnFxAndWait(() -> ((javafx.scene.control.Button) page.lookup("#btnRefresh")).fire());
        awaitFxCondition(() -> {
            javafx.scene.Node summary = page.lookup("#summaryBox");
            return summary instanceof javafx.scene.layout.HBox box && !box.getChildren().isEmpty();
        }, "取消后重试应重新加载出首屏汇总");
    }

    @Test
    @DisplayName("记一笔：初始状态必须有一个被选中的收支类型（否则用户不知道这笔会记成什么）")
    void txnEditFormHasExactlyOneSelectedType() throws Exception {
        PageLoader loader = new PageLoader();
        Parent page = loadOnFxThread(loader, NavItem.NEW_TXN);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<List<String>> states = new AtomicReference<>(List.of());
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                // 必须先挂到 Scene 上并走一遍布局：页面被包在 ScrollPane 里，
                // skin 没创建之前它的内容不在场景图中，lookupAll 会一个都找不到
                javafx.scene.Scene scene = new javafx.scene.Scene(page, 1280, 800);
                page.applyCss();
                page.layout();
                List<String> collected = new ArrayList<>();
                for (var node : page.lookupAll(".segment-button")) {
                    if (node instanceof ToggleButton toggle) {
                        collected.add(toggle.getText() + "=" + toggle.isSelected());
                    }
                }
                states.set(collected);
                scene.setRoot(new javafx.scene.layout.StackPane());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "分段控件检查超时");
        if (failure.get() != null) {
            throw new AssertionError("分段控件检查失败：" + failure.get(), failure.get());
        }

        List<String> segments = states.get();
        assertEquals(3, segments.size(), "收/支/转账三个分段按钮应当都在：" + segments);
        int selected = (int) segments.stream().filter(state -> state.endsWith("=true")).count();
        // 这一条曾经是坏的：默认类型与 startCreate() 设的类型相同 → 不触发变更事件 →
        // 三个分段一个都没被选中，用户看不出当前记的是支出还是收入。
        assertEquals(1, selected, "初始必须恰好有一个选中的类型分段，实际：" + segments);
    }

    @Test
    @DisplayName("导入向导能构造出来（五步界面装配不抛异常）")
    void importWizardBuilds() throws Exception {
        seedData();
        var services = AppContext.current().services();
        var viewModel = new com.billing.ui.viewmodel.ImportExportViewModel(
                services.importService(), services.exportService(), services.accountService(),
                services.categoryService());
        java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                // 只构造不显示：这一步会装配五个步骤的界面并按默认映射初始化
                var dialog = new com.billing.ui.importer.ImportWizardDialog(null, viewModel);
                assertTrue(dialog.getDialogPane().getContent() != null, "向导应当有内容");
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "向导构造超时");
        if (failure.get() != null) {
            throw new AssertionError("导入向导构造失败：" + failure.get().getMessage(), failure.get());
        }
    }

    @Test
    @DisplayName("界面在 150% 缩放（更大窗口 + 更大基准字号）下仍然能正常布局与渲染")
    void pagesRenderAtScaledUpSize() throws Exception {
        seedData();
        PageLoader loader = new PageLoader();

        for (NavItem item : List.of(NavItem.DASHBOARD, NavItem.TXN, NavItem.BUDGET, NavItem.SETTINGS)) {
            Parent page = loadOnFxThread(loader, item);
            onShowOnFxThread(loader, item);
            // 150% 的两层含义都覆盖：窗口更大、字号更大（base.css 里所有字号都是 em）
            page.setStyle(String.format("-fx-font-size: %.1fpx;",
                    com.billing.ui.shell.ThemeManager.BASE_FONT_SIZE * 1.5));
            int cells = renderAndCountCellsOnFxThread(page, 1770, 1080);
            assertTrue(cells >= 0, item.label() + " 页面在放大后应当仍能完成布局");
        }
    }

    /**
     * 把页面挂到一个真实 {@code Scene} 上走一遍 CSS 与布局，然后数一数渲染出来的单元格。
     *
     * <p>必要性：{@code TableView} 的单元格是<b>渲染时才创建</b>的。只加载页面、不布局的话，
     * 自定义单元格（预算的进度条与分级着色、固定账单的逾期标红）里的代码一行都不会执行——
     * 那里面的空指针要等到用户真的打开页面才炸。挂上 Scene 并布局一次，就能在构建期发现。
     */
    private int renderAndCountCellsOnFxThread(Parent page) throws Exception {
        return renderAndCountCellsOnFxThread(page, 1180, 720);
    }

    private int renderAndCountCellsOnFxThread(Parent page, double width, double height)
            throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Integer> cells = new AtomicReference<>(0);
        Platform.runLater(() -> {
            try {
                if (page.getScene() == null) {
                    // 不 show 窗口，只借用 Scene 的 CSS 与布局流程；用完即摘除，避免影响后续用例
                    javafx.scene.Scene scene = new javafx.scene.Scene(page, width, height);
                    page.applyCss();
                    page.layout();
                    cells.set(page.lookupAll(".table-cell").size());
                    scene.setRoot(new javafx.scene.layout.StackPane());
                }
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "页面渲染超时");
        if (failure.get() != null) {
            throw new AssertionError("页面渲染失败 -> " + failure.get().getMessage(), failure.get());
        }
        return cells.get();
    }

    /** 造出"每个页面都至少有一行"的数据：余额、分类、成员、账单、预算、固定账单与待确认草稿。 */
    private void seedData() {
        AppServices services = AppContext.current().services();
        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        long foodId = services.categoryService().resolveByName("买菜",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        long rentId = services.categoryService().resolveByName("房租",
                com.billing.domain.CategoryType.EXPENSE).orElseThrow().id();
        var actor = services.securitySession().requireCurrent();
        services.familyFinanceService().createAccount(actor,
                new com.billing.service.AccountService.CreateCommand("银行卡",
                        com.billing.domain.AccountType.BANK_CARD,
                        com.billing.domain.Money.parse("2000"), null),
                com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().createTransaction(actor, com.billing.service.TransactionCommand
                .expense(com.billing.domain.Money.parse("68"), cashId, foodId,
                        java.time.LocalDateTime.now())
                .withRemark("界面加载用例").confirmedByUser(),
                com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().saveBudget(actor, com.billing.domain.BudgetPeriod.MONTH,
                com.billing.domain.BudgetPeriod.MONTH.keyOf(java.time.LocalDate.now()), null,
                com.billing.domain.Money.parse("3000"), 80, 100, 120, null,
                com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().createRecurringRule(actor, "房租",
                com.billing.domain.TxnType.EXPENSE,
                com.billing.domain.Money.parse("3000"), cashId, rentId,
                com.billing.domain.RecurrenceFrequency.MONTHLY, 1,
                java.time.LocalDate.now().minusMonths(1), null, null,
                com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().generateDueRecurring(actor, java.time.LocalDate.now());
    }

    private void runOnFxAndWait(Runnable action) throws Exception {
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
        assertTrue(done.await(10, TimeUnit.SECONDS), "FX 操作超时");
        if (failure.get() != null) {
            throw new AssertionError("FX 操作失败", failure.get());
        }
    }

    private void awaitFxCondition(java.util.function.BooleanSupplier condition, String message)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            AtomicReference<Boolean> value = new AtomicReference<>(false);
            runOnFxAndWait(() -> value.set(condition.getAsBoolean()));
            if (value.get()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(message);
    }

    /** 报表页是异步装载；等待首屏汇总卡真正写入后再数单元格。 */
    private void awaitReportPageReady(Parent page) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<Boolean> ready = new AtomicReference<>(false);
            Platform.runLater(() -> {
                try {
                    javafx.scene.Node summary = page.lookup("#summaryBox");
                    ready.set(summary instanceof javafx.scene.layout.HBox box
                            && !box.getChildren().isEmpty());
                } finally {
                    done.countDown();
                }
            });
            assertTrue(done.await(5, TimeUnit.SECONDS), "报表异步状态检查超时");
            if (ready.get()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("报表页异步装载超时，未出现汇总卡");
    }

    /** 在 FX 线程上触发页面刷新，把刷新中的异常原样带回测试线程。 */
    private void onShowOnFxThread(PageLoader loader, NavItem item) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                loader.controllerOf(item)
                        .filter(PageController.class::isInstance)
                        .map(PageController.class::cast)
                        .ifPresent(PageController::onShow);
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "页面刷新超时：" + item.label());
        if (failure.get() != null) {
            throw new AssertionError("页面刷新失败：" + item.label() + " -> " + failure.get().getMessage(),
                    failure.get());
        }
    }

    /** 在 FX 线程上加载页面，并把加载异常原样带回测试线程。 */
    private Parent loadOnFxThread(PageLoader loader, NavItem item) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(loader.load(item));
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "页面加载超时：" + item.label());
        if (failure.get() != null) {
            throw new AssertionError("页面加载失败：" + item.label() + " -> " + failure.get().getMessage(),
                    failure.get());
        }
        return result.get();
    }
}

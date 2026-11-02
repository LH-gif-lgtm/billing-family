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
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import com.billing.domain.TxnType;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.txn.TxnListController;
import javafx.scene.control.ComboBox;
import com.billing.ui.control.DateField;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 「账单」页筛选的交互测试（V3 复查新增）。
 *
 * <h2>为什么需要它</h2>
 * "关键词"这个输入框看起来工作正常——有占位文字、能输入、按回车会刷新列表。
 * 但**它从来没有把文字交给视图模型**：查询时用的还是空关键词，于是"搜索备注"永远返回全量列表。
 * 这类"看起来能用、其实完全没接线"的功能，只有真的输入文字并断言结果变化才能发现。
 */
class TxnListInteractionTest {

    private static boolean toolkitAvailable;

    /**
     * 固定测试基准日（REG-DATE-BOUNDARY-01）：夹具账单与报表钻取统一使用它。
     * 原夹具以 {@code LocalDate.now()} 生成"今天/昨天/前天"三笔账单并按当前月钻取——
     * 每月 1–3 日跨月后当月只剩一笔，断言必然失败。改为固定基准日后，数据、钻取月份
     * 与日期选择器断言三者一致，测试不再依赖运行日期。
     */
    private static final LocalDate FIXTURE_DAY = LocalDate.of(2026, 10, 31);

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过账单页交互检查");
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
    @DisplayName("关键词搜索真的会筛掉数据（这个输入框曾经完全没有接线）")
    void keywordSearchActuallyFilters() throws Exception {
        Page page = loadTxnList();
        int total = page.table().getItems().size();
        assertTrue(total >= 3, "应当有多笔账单可筛，实际 " + total);

        // 只保留备注里含"超市"的那两笔
        onFx(() -> page.keyword().setText("超市"));
        fireOnFx(page.search());
        applyCss(page.root());

        int filtered = page.table().getItems().size();
        assertTrue(filtered > 0 && filtered < total,
                String.format("输入「超市」后应当只剩部分账单（筛选前 %d 笔 → 筛选后 %d 笔）",
                        total, filtered));
    }

    @Test
    @DisplayName("点「清空筛选」后列表恢复全量（否则用户会被困在筛选结果里）")
    void clearingFiltersRestoresEverything() throws Exception {
        Page page = loadTxnList();
        int total = page.table().getItems().size();

        onFx(() -> page.keyword().setText("超市"));
        fireOnFx(page.search());
        applyCss(page.root());
        assertTrue(page.table().getItems().size() < total, "先筛掉一部分");

        fireOnFx(page.clearFilters());
        applyCss(page.root());

        assertEquals(total, page.table().getItems().size(),
                "清空筛选之后应当恢复成全部账单");
        assertEquals("", page.keyword().getText(), "关键词输入框也应当被清空");
    }

    @Test
    @DisplayName("报表下钻携带月份和分类，仍只显示当前成员授权账单")
    void reportDrilldownAppliesExistingAuthorizedFilters() throws Exception {
        Page page = loadTxnList();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        onFx(() -> page.controller().applyDrilldown(new PageNavigator.TxnDrilldown(
                YearMonth.from(FIXTURE_DAY), TxnType.EXPENSE, food, null)));
        assertEquals(3, page.table().getItems().size());
        assertEquals(FIXTURE_DAY.withDayOfMonth(1),
                ((DateField) page.root().lookup("#dateFromPicker")).getValue());
        assertEquals(TxnType.EXPENSE,
                ((ComboBox<?>) page.root().lookup("#typeBox")).getValue());
        assertEquals(food,
                ((com.billing.domain.Category) ((ComboBox<?>) page.root().lookup("#categoryBox"))
                        .getValue()).id());
    }

    @Test
    @DisplayName("选择分类后列表立即按当前成员权限重新查询")
    void categorySelectionImmediatelyReloads() throws Exception {
        Page page = loadTxnList();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        onFx(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<com.billing.domain.Category> box =
                    (ComboBox<com.billing.domain.Category>) page.root().lookup("#categoryBox");
            box.setValue(box.getItems().stream().filter(item -> item.id() == salary)
                    .findFirst().orElseThrow());
        });
        assertEquals(1, page.table().getItems().size());
    }

    @Test
    @DisplayName("选中正常账单后「作废」可用、「撤销作废」不可用（曾经一直禁用）")
    void selectingNormalRowEnablesVoidAction() throws Exception {
        Page page = loadTxnList();
        Button voidButton = (Button) page.root().lookup("#btnVoid");
        Button unvoidButton = (Button) page.root().lookup("#btnUnvoid");
        assertNotNull(voidButton);
        assertNotNull(unvoidButton);
        assertFalse(!voidButton.isDisabled(), "没有选中行时「作废」应禁用");

        onFx(() -> page.table().getSelectionModel().select(0));
        applyCss(page.root());

        assertTrue(!voidButton.isDisabled(),
                "选中一笔正常账单后「作废」必须可用；只监听 selectedItems 会让它一直禁用");
        assertFalse(!unvoidButton.isDisabled(), "正常账单不应显示「撤销作废」");
    }

    @Test
    @DisplayName("关键词搜索不能把「没有备注」的账单也带出来（NULL LIKE 的经典陷阱）")
    void keywordSearchDoesNotIncludeNullRemarks() throws Exception {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        services.familyFinanceService().createTransaction(services.securitySession().requireCurrent(),
                TransactionCommand.expense(com.billing.domain.Money.parse("11.00"), cash, food,
                        FIXTURE_DAY.atTime(15, 0)).confirmedByUser(),
                com.billing.domain.DataVisibility.PRIVATE);

        Page page = loadTxnList();
        onFx(() -> page.controller().onShow());
        applyCss(page.root());
        assertTrue(page.table().getItems().size() >= 5, "应包含无备注账单");

        onFx(() -> page.keyword().setText("超市"));
        fireOnFx(page.search());
        applyCss(page.root());

        assertEquals(2, page.table().getItems().size(),
                "「超市」只匹配两笔备注；remark 为 NULL 的账单不能被 IFNULL(...,1) 放进来");
    }

    // ==================================================================

    private record Page(Parent root, TxnListController controller, TableView<?> table, TextField keyword,
                        Button search, Button clearFilters) {
    }

    private Page loadTxnList() throws Exception {
        AtomicReference<Page> result = new AtomicReference<>();
        onFx(() -> {
            try {
                var loader = new FXMLLoader(TxnListInteractionTest.class.getResource("/fxml/txn_list.fxml"));
                Parent root = loader.load();
                if (loader.getController() instanceof PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, 1400, 900);
                scene.getStylesheets().addAll(
                        TxnListInteractionTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        TxnListInteractionTest.class.getResource("/css/base.css").toExternalForm());
                root.applyCss();
                root.layout();
                result.set(new Page(root, (TxnListController) loader.getController(),
                        (TableView<?>) root.lookup(".table-view"),
                        (TextField) root.lookup("#keywordField"),
                        (Button) root.lookup("#btnSearch"),
                        (Button) root.lookup("#btnClearFilters")));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        assertNotNull(result.get());
        return result.get();
    }

    private void applyCss(Parent root) throws Exception {
        onFx(() -> {
            root.applyCss();
            root.layout();
        });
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
        assertTrue(done.await(30, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }

    private void seed() {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        LocalDate today = FIXTURE_DAY;
        var actor = services.securitySession().requireCurrent();
        services.familyFinanceService().createTransaction(actor, TransactionCommand
                .expense(com.billing.domain.Money.parse("68.00"), cash, food, today.atTime(12, 0))
                .withRemark("超市买菜").confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().createTransaction(actor, TransactionCommand
                .expense(com.billing.domain.Money.parse("35.50"), cash, food,
                        today.minusDays(1).atTime(19, 0))
                .withRemark("超市买水果").confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().createTransaction(actor, TransactionCommand
                .expense(com.billing.domain.Money.parse("22.00"), cash, food,
                        today.minusDays(2).atTime(8, 0))
                .withRemark("路边早餐").confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
        services.familyFinanceService().createTransaction(actor, TransactionCommand
                .income(com.billing.domain.Money.parse("18500.00"), cash, salary, today.atTime(9, 0))
                .withRemark("月薪").confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
    }
}

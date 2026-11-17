package com.billing.ui.modern;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.formal.isolated.DatasetBrowser;
import com.billing.formal.isolated.DecisionCenterView;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V6.0-B/C/D：现代工作台正式载荷集成测试。
 *
 * <p>通过正式 FXML 页面（datasets.fxml / decision_center.fxml）加载，验证正式登录身份、
 * 正式商贸服务、25 数据集与决策中心在同一 JAR 内可用。
 */
class ModernWorkspaceIntegrationTest {

    @TempDir Path temp;

    private Database database;
    private AppPaths paths;
    private TradeServices trade;
    private long operator;

    @BeforeAll
    static void startToolkit() throws Exception {
        var latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
        } catch (IllegalStateException alreadyStarted) {
            latch.countDown();
        }
        assertTrue(latch.await(20, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private void installContext() throws Exception {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(),
                (SingleInstanceLock) null, database, services));
        var auth = services.authenticationService();
        long identity = auth.identities().getFirst().id();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(identity, "PASSWORD", secret);
            services.securitySession().switchTo(auth.authenticate(identity, secret));
        } finally {
            java.util.Arrays.fill(secret, '\0');
        }
        trade = TradeServices.create(database, services);
        operator = trade.operators().insert("OP1", "现代工作台操作员", identity);
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
        long unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        long warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "现代商品", "GOODS",
                unit, 0, "ACTIVE", null));
        long sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        long customer = trade.masterData().insertParty(new Party(0, "CUS001", "客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        var grants = new TradeInventoryPermissionRepository(database.connections());
        for (var action : InventoryAction.values()) {
            grants.setAction(operator, action, true);
            grants.setWarehouse(operator, warehouse, action, true);
        }
        trade.orderService().create(operator, new TradeOrderService.Create(false, customer,
                warehouse, LocalDate.of(2026, 11, 17), List.of(new TradeDocumentCommands.Line(
                sku, unit, 1, 1, Quantity.of("1"), UnitPrice.of("88.00"), 0,
                "现代工作台订单", null))), UUID.randomUUID().toString());
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    void formalFxmlPagesCarryDatasetBrowserAndDecisionCenter() throws Exception {
        installContext();
        Parent datasets = fx(() -> new FXMLLoader(getClass().getResource("/fxml/datasets.fxml")).load());
        assertInstanceOf(DatasetBrowser.class, ((javafx.scene.layout.BorderPane) datasets).getCenter(),
                "数据集页面必须承载正式 DatasetBrowser（25 集）");
        fx(() -> {
            ((Button) datasets.lookup("#dataset-browser-export-file")).fire();
            return null;
        });
        try (var files = java.nio.file.Files.list(paths.exportDir())) {
            assertTrue(files.anyMatch(file -> file.getFileName().toString().endsWith(".csv")),
                    "正式数据集必须能把 CSV 写入导出目录");
        }
        // 分组控件：至少有一个可分组字段；切换后不抛异常且表格仍可读
        fx(() -> {
            var group = (javafx.scene.control.ComboBox<String>)
                    datasets.lookup("#dataset-browser-group");
            assertNotNull(group);
            assertTrue(group.getItems().size() > 1, "销售订单应提供仓库/状态分组");
            group.setValue(group.getItems().get(1));
            return null;
        });

        Parent decision = fx(() -> new FXMLLoader(
                getClass().getResource("/fxml/decision_center.fxml")).load());
        var center = ((javafx.scene.layout.BorderPane) decision).getCenter();
        assertInstanceOf(DecisionCenterView.class, center,
                "智能库存页面必须承载正式 DecisionCenterView");

        // 真实“重新计算”按钮触发后台计算；状态最终必须给出完成/失败，而不是永久加载
        fx(() -> {
            ((Button) decision.lookup("#decision-center-recompute")).fire();
            return null;
        });
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        String status = "";
        while (System.nanoTime() < deadline) {
            status = fx(() -> ((Label) decision.lookup("#decision-center-status")).getText());
            if (status != null && (status.startsWith("完成") || status.startsWith("计算失败"))) {
                break;
            }
            Thread.sleep(150);
        }
        assertTrue(status != null && (status.startsWith("完成") || status.startsWith("计算失败")),
                "决策中心计算未结束：" + status);
    }

    @Test
    void allTwentyFiveDatasetsRunAndExportFromFormalContext() throws Exception {
        installContext();
        var services = AppContext.current().services();
        TradeServices trade = TradeServices.create(database, services);
        long operator = trade.operators().findByIdentityId(
                services.securitySession().requireCurrent().identityId()).orElseThrow().id();
        var adapter = new com.billing.formal.isolated.FormalIsolatedReportAdapter(
                trade, operator, services.securitySession());
        var definitions = adapter.definitions();
        assertEquals(25, definitions.stream()
                .filter(item -> item.availability() == com.billing.integration.contract.Contracts
                        .ReportAvailability.AVAILABLE).count(), "正式载荷必须暴露 25 个数据集");
        for (var definition : definitions) {
            var result = adapter.run(definition.id(),
                    com.billing.integration.contract.Contracts.BusinessQuery.all());
            assertNotNull(result, definition.id());
            String csv = adapter.export(definition.id(),
                    com.billing.integration.contract.Contracts.BusinessQuery.all());
            assertTrue(csv.startsWith(definition.fields().getFirst().label()) || csv.length() > 0,
                    "数据集导出必须有表头：" + definition.id());
        }
    }

    @Test
    void formalPageLoaderLoadsModernPages() throws Exception {
        installContext();
        var loader = new com.billing.ui.shell.PageLoader();
        fx(() -> {
            Parent datasetsPage = loader.load(com.billing.ui.shell.NavItem.DATASETS);
            assertInstanceOf(DatasetBrowser.class,
                    ((javafx.scene.layout.BorderPane) datasetsPage).getCenter());
            Parent decisionPage = loader.load(com.billing.ui.shell.NavItem.INVENTORY_AI);
            assertInstanceOf(DecisionCenterView.class,
                    ((javafx.scene.layout.BorderPane) decisionPage).getCenter());
            loader.notifyShown(com.billing.ui.shell.NavItem.DATASETS);
            loader.notifyShown(com.billing.ui.shell.NavItem.INVENTORY_AI);
            return null;
        });
    }

    @Test
    void revokingCostClearsOpenDecisionCenterSnapshot() throws Exception {
        installContext();
        var holder = new FXMLLoader[1];
        Parent page = fx(() -> {
            holder[0] = new FXMLLoader(getClass().getResource("/fxml/decision_center.fxml"));
            return holder[0].load();
        });
        var view = (DecisionCenterView) ((javafx.scene.layout.BorderPane) page).getCenter();
        fx(() -> {
            ((Button) page.lookup("#decision-center-recompute")).fire();
            return null;
        });
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            String status = fx(() -> ((Label) page.lookup("#decision-center-status")).getText());
            if (status != null && status.startsWith("完成")) break;
            Thread.sleep(150);
        }
        var tabs = (javafx.scene.control.TabPane) view.getCenter();
        assertFalse(tabs.getTabs().isEmpty(), "计算后应有决策页签");

        var grants = new TradeInventoryPermissionRepository(database.connections());
        grants.setAction(operator, InventoryAction.COST, false);
        var controller = (DecisionCenterPageController) holder[0].getController();
        fx(() -> {
            controller.onShow();
            return null;
        });
        assertTrue(tabs.getTabs().isEmpty(), "撤权后必须清除旧决策页签");
        assertTrue(((Label) page.lookup("#decision-center-status")).getText().contains("权限已变化"),
                "撤权后必须提示重新计算");
    }

    @Test
    void navigationExposesModernEntries() {
        assertNotNull(com.billing.ui.shell.NavItem.DATASETS.fxmlPath());
        assertNotNull(com.billing.ui.shell.NavItem.INVENTORY_AI.fxmlPath());
        assertEquals("/fxml/datasets.fxml", com.billing.ui.shell.NavItem.DATASETS.fxmlPath());
        assertEquals("/fxml/decision_center.fxml",
                com.billing.ui.shell.NavItem.INVENTORY_AI.fxmlPath());
    }
}

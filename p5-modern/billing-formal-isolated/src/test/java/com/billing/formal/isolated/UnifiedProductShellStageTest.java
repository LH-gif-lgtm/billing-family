package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.8 统一产品壳真实 Stage 验收：单入口导航（首页/商贸/报表/数据集/智能库存/数据安全/家庭中心）、
 * 跨模块一致性（正式写入 → 首页计数/数据集/决策中心）、运行期撤权即时生效、关闭重启持久化。
 */
class UnifiedProductShellStageTest {
    @TempDir Path temp;

    private UnifiedIsolatedApp app;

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

    @AfterEach
    void tearDown() {
        if (app != null) {
            try {
                app.stop();
            } catch (RuntimeException ignored) {
                // 已停止
            }
        }
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(90, TimeUnit.SECONDS);
    }

    /** 页面切换后执行一次 CSS/布局，使 ScrollPane 内的正式页面进入场景图（lookup 前置条件）。 */
    private static void pump(javafx.scene.Parent root) {
        root.applyCss();
        root.layout();
    }

    private static String dumpIds(javafx.scene.Node node) {
        var found = new StringBuilder();
        if (node.getId() != null) found.append(node.getId()).append('|');
        if (node instanceof javafx.scene.Parent parent) {
            for (var child : parent.getChildrenUnmodifiable()) {
                found.append(dumpIds(child));
            }
        }
        var text = found.toString();
        return text.length() > 600 ? text.substring(0, 600) : text;
    }

    @Test
    void shellNavigatesAllModulesInOneStage() throws Exception {
        app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                stage.setScene(new Scene(root, 1600, 960));
                stage.show();
                var shell = app.shell();
                assertNotNull(root.lookup("#unified-product-shell"), "统一壳未渲染");
                assertNotNull(root.lookup("#shell-nav-home"));
                assertNotNull(root.lookup("#shell-user"));
                assertTrue(((Label) root.lookup("#shell-user")).getText().startsWith("用户："));
                // 首页：家庭驾驶舱 + 商贸/库存/往来/智能库存摘要
                pump(root);
                assertTrue(shell.currentPage().equals("home"));
                assertNotNull(root.lookup("#monthLabel"), "家庭驾驶舱页面未加载");
                // 商贸经营：正式工作台 FXML（TabPane #tabs）
                shell.navigate("trade");
                pump(root);
                assertEquals("trade", shell.currentPage());
                assertNotNull(root.lookup("#tabs"), "商贸工作台未加载：" + shell.statusText()
                        + " center=" + shell.centerClassName() + " ids=" + dumpIds(root));
                assertTrue(shell.statusText().contains("商贸经营"));
                // 财务分析：正式报表 FXML
                shell.navigate("reports");
                pump(root);
                assertNotNull(root.lookup("#periodBox"), "财务分析页面未加载");
                // 数据集：25 集浏览器
                shell.navigate("datasets");
                assertEquals(25, app.datasetBrowser().datasetCount());
                app.datasetBrowser().selectDataset("sales-orders");
                assertEquals(1, app.datasetBrowser().visibleRowCount());
                // 智能库存中心
                shell.navigate("decision");
                assertNotNull(root.lookup("#decision-center-recompute"));
                // 数据安全：正式备份页面
                shell.navigate("security");
                pump(root);
                assertNotNull(root.lookup("#backupTable"), "数据安全页面未加载");
                // 家庭中心：正式页面
                shell.navigate("family");
                pump(root);
                assertNotNull(root.lookup("#identityLabel"), "家庭中心页面未加载");
                // 回到首页
                shell.navigate("home");
                assertEquals("home", shell.currentPage());
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test
    void crossModuleConsistencyAndRestartPersistence() throws Exception {
        app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        var stageRef = new Stage[1];
        var shell = fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            stageRef[0] = stage;
            stage.setScene(new Scene(root, 1600, 960));
            stage.show();
            return app.shell();
        });
        try {
            // 正式写入（销售订单草稿）→ 数据集刷新可见（同一业务事实）
            fx(() -> {
                shell.navigate("datasets");
                app.datasetBrowser().selectDataset("sales-orders");
                assertEquals(1, app.datasetBrowser().visibleRowCount());
                app.createSaleOrder();
                app.datasetBrowser().refresh();
                assertEquals(2, app.datasetBrowser().visibleRowCount(),
                        "正式写入后数据集必须显示同一订单事实");
                // 首页计数同源（销售待办 +1）
                shell.navigate("home");
                assertEquals("2", shell.homeSummary().salesPending(),
                        "首页销售待办与数据集同源");
                // 智能库存：重算（后台线程）
                shell.navigate("decision");
                ((Button) root.lookup("#decision-center-recompute")).fire();
                return null;
            });
            // 等待后台计算完成（在测试线程轮询，不阻塞 FX 线程）
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            String status = "";
            while (System.nanoTime() < deadline) {
                status = fx(() -> shell.decisionCenterView().statusTextForTest());
                if (status.startsWith("完成") || status.startsWith("计算失败")) break;
                Thread.sleep(150);
            }
            assertTrue(status.startsWith("完成"), "决策中心计算未完成：" + status);
            fx(() -> {
                shell.navigate("home");
                assertNotEquals("未计算", shell.homeSummary().replenishmentCount(),
                        "智能库存摘要必须在计算后可读");
                return null;
            });
        } finally {
            fx(() -> {
                if (stageRef[0] != null) stageRef[0].close();
                return null;
            });
        }
        // 关闭 → 重启（同一隔离账套）→ 数据持久化
        app.stop();
        var reopened = new UnifiedIsolatedApp();
        try {
            var root2 = fx(() -> reopened.build(temp));
            fx(() -> {
                var stage = new Stage(StageStyle.UNDECORATED);
                try {
                    stage.setScene(new Scene(root2, 1600, 960));
                    stage.show();
                    reopened.shell().navigate("datasets");
                    reopened.datasetBrowser().selectDataset("sales-orders");
                    assertEquals(2, reopened.datasetBrowser().visibleRowCount(),
                            "重启后订单必须持久化");
                    assertTrue(((Label) root2.lookup("#shell-user")).getText().startsWith("用户："));
                } finally {
                    stage.close();
                }
                return null;
            });
        } finally {
            reopened.stop();
            app = null;
        }
    }

    @Test
    void fullWorkflowThroughRealControlsAndRestart() throws Exception {
        app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        var stageRef = new Stage[1];
        var shell = fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            stageRef[0] = stage;
            stage.setScene(new Scene(root, 1600, 960));
            stage.show();
            return app.shell();
        });
        try {
            // 采购/销售业务事实（正式服务写入）→ 数据集/首页同源可见
            fx(() -> {
                var trade = app.tradeServices();
                long supplier = trade.masterData().listParties().stream()
                        .filter(p -> "SUP001".equals(p.code())).findFirst().orElseThrow().id();
                long warehouse = trade.masterData().listWarehouses().stream()
                        .filter(w -> "WH01".equals(w.code())).findFirst().orElseThrow().id();
                long sku = trade.masterData().listSkus().stream()
                        .filter(s -> "SKU001".equals(s.skuCode())).findFirst().orElseThrow().id();
                long unit = trade.masterData().listUnits().stream()
                        .filter(u -> "PCS".equals(u.code())).findFirst().orElseThrow().id();
                trade.orderService().create(app.operatorId(), new TradeOrderService.Create(true,
                        supplier, warehouse, LocalDate.now(), List.of(
                        new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("5"),
                                UnitPrice.of("40.00"), 0, "V49 全流程采购订单", null))),
                        UUID.randomUUID().toString());
                app.createSaleOrder();
                shell.navigate("datasets");
                app.datasetBrowser().selectDataset("purchase-orders");
                assertEquals(2, app.datasetBrowser().visibleRowCount());
                assertTrue(app.datasetBrowser().totalsText().contains("2"),
                        app.datasetBrowser().totalsText());
                app.datasetBrowser().selectDataset("sales-orders");
                assertEquals(2, app.datasetBrowser().visibleRowCount());
                // 真实“导出预览”按钮
                app.datasetBrowser().exportNow();
                assertTrue(app.datasetBrowser().noticeText().contains("导出预览生成：3 行"),
                        app.datasetBrowser().noticeText());
                shell.navigate("home");
                assertEquals("2", shell.homeSummary().salesPending());
                assertEquals("2", shell.homeSummary().purchasePending());
                return null;
            });
            // 报表页真实加载
            fx(() -> {
                shell.navigate("reports");
                pump(root);
                assertNotNull(root.lookup("#periodBox"));
                return null;
            });
            // 智能库存真实“重新计算”按钮
            fx(() -> {
                shell.navigate("decision");
                ((Button) root.lookup("#decision-center-recompute")).fire();
                return null;
            });
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            String status = "";
            while (System.nanoTime() < deadline) {
                status = fx(() -> shell.decisionCenterView().statusTextForTest());
                if (status.startsWith("完成") || status.startsWith("计算失败")) break;
                Thread.sleep(150);
            }
            assertTrue(status.startsWith("完成"), "决策中心计算未完成：" + status);
            // 数据安全页真实加载（备份表）
            fx(() -> {
                shell.navigate("security");
                pump(root);
                assertNotNull(root.lookup("#backupTable"));
                shell.navigate("family");
                pump(root);
                assertNotNull(root.lookup("#identityLabel"));
                return null;
            });
        } finally {
            fx(() -> {
                if (stageRef[0] != null) stageRef[0].close();
                return null;
            });
        }
        // 关闭 → 重启 → 业务事实与页面仍可读
        app.stop();
        var reopened = new UnifiedIsolatedApp();
        try {
            var root2 = fx(() -> reopened.build(temp));
            fx(() -> {
                var stage = new Stage(StageStyle.UNDECORATED);
                try {
                    stage.setScene(new Scene(root2, 1600, 960));
                    stage.show();
                    reopened.shell().navigate("datasets");
                    reopened.datasetBrowser().selectDataset("purchase-orders");
                    assertEquals(2, reopened.datasetBrowser().visibleRowCount());
                    reopened.datasetBrowser().selectDataset("sales-orders");
                    assertEquals(2, reopened.datasetBrowser().visibleRowCount());
                    reopened.shell().navigate("home");
                    assertEquals("2", reopened.shell().homeSummary().salesPending());
                } finally {
                    stage.close();
                }
                return null;
            });
        } finally {
            reopened.stop();
            app = null;
        }
    }

    @Test
    void revocationTakesEffectImmediatelyInShell() throws Exception {
        app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                stage.setScene(new Scene(root, 1600, 960));
                stage.show();
                var shell = app.shell();
                shell.navigate("home");
                assertNotEquals("—", shell.homeSummary().skuRows(), "库存行数应可读");
                assertNotEquals("—", shell.homeSummary().inventoryValue(),
                        "初始 COST 可见时库存金额应有值");
                assertTrue(((Label) root.lookup("#shell-cost-badge")).getText().contains("✓"));
                // 运行期撤销 COST → 首页摘要立即隐藏金额（不显示旧数字）
                var grants = new TradeInventoryPermissionRepository(
                        app.ledgerDatabase().connections());
                grants.setAction(app.operatorId(), InventoryAction.COST, false);
                shell.navigate("home");
                assertEquals("—", shell.homeSummary().inventoryValue(),
                        "撤权后首页不得显示成本金额");
                // 重建壳顶部徽标验证（重新构建壳读取新权限）
                var rebuilt = new UnifiedProductShell(app.familyServices(), app.tradeServices(),
                        app.operatorId(), "隔离账套（dev）", app.datasetBrowser(),
                        new DecisionCenterService(app.tradeServices(), app.operatorId()));
                assertTrue(((Label) rebuilt.lookup("#shell-cost-badge")).getText().contains("—"));
            } finally {
                stage.close();
            }
            return null;
        });
    }
}

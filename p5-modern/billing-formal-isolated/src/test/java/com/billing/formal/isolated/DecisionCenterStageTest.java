package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billingmodern.inventory.DecisionTrace;
import com.billingmodern.inventory.ParameterGovernance;
import com.billingmodern.inventory.ReplenishmentEngine;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TabPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.7 决策中心真实 JavaFX Stage E2E：后台计算不阻塞 FX 线程；解释/采纳（正式采购草稿）/
 * 延后/重算过期全部走真实控件与正式服务；统一工作台第 4 Tab 渲染。
 */
class DecisionCenterStageTest {
    @TempDir Path temp;

    private static final LocalDate TODAY = LocalDate.now();

    private IsolatedLedgerBootstrap bootstrap;
    private DecisionCenterService service;
    private DecisionCenterView view;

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
        if (bootstrap != null) bootstrap.close();
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    /** 等待后台计算完成（轮询状态标签，最多 60 秒，不阻塞 FX 线程）。 */
    private void waitForCompute() throws Exception {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            var text = fx(() -> view.statusLabel.getText());
            if (text.startsWith("完成") || text.startsWith("计算失败")) return;
            Thread.sleep(200);
        }
        fail("后台计算超时");
    }

    private void buildCenter() throws Exception {
        bootstrap = IsolatedLedgerBootstrap.open(temp);
        var trade = bootstrap.trade();
        long operator = bootstrap.operatorId();
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        var current = java.time.YearMonth.from(TODAY);
        var previous = current.minusMonths(1);
        trade.periods().upsert(new BusinessPeriod(0, previous.toString(),
                previous.atDay(1), previous.atEndOfMonth(), "OPEN"));
        trade.periods().upsert(new BusinessPeriod(0, current.toString(),
                current.atDay(1), current.atEndOfMonth(), "OPEN"));
        var grants = new TradeInventoryPermissionRepository(bootstrap.database().connections());
        for (var action : InventoryAction.values()) grants.setAction(operator, action, true);
        for (var item : trade.masterData().listWarehouses()) {
            if ("SYS-TRANSIT".equals(item.code())) continue;
            for (var action : InventoryAction.values()) grants.setWarehouse(operator, item.id(), action, true);
        }
        // 夹具：期初 10 + 采购 4 − 14 个销售日×1 件 → 在库 0，加引导单在途 3 → 位置 3 < ROP 4 → 建议采购 2
        var customer = trade.masterData().listParties().stream()
                .filter(p -> p.name().equals("客户甲")).findFirst().orElseThrow();
        var supplier = trade.masterData().listParties().stream()
                .filter(p -> p.name().equals("供应商乙")).findFirst().orElseThrow();
        var sku = trade.masterData().listSkus().getFirst();
        var warehouse = trade.masterData().listWarehouses().stream()
                .filter(w -> w.name().equals("主仓")).findFirst().orElseThrow();
        postDocument(trade, operator, sku.id(), TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier.id(), warehouse.id(),
                "5.00", "4", TODAY, "gui-purchase");
        for (int i = 0; i < 14; i++) {
            postDocument(trade, operator, sku.id(), TradeDocumentType.SALE,
                    TradeDocumentSubtype.SALE, customer.id(), warehouse.id(),
                    "10.00", "1", TODAY.minusDays(28 - i * 2), "gui-sale-" + i);
        }
        service = new DecisionCenterService(trade, operator);
        view = new DecisionCenterView(service, true, () -> true);
    }

    private static void postDocument(com.billing.app.TradeServices trade, long operator, long skuId,
                                     TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                                     long warehouse, String price, String qty, LocalDate date,
                                     String key) {
        long id = trade.documentService().createDraft(operator, new TradeDocumentCommands.Create(
                type, subtype, date, party, warehouse, null, "决策中心 GUI 夹具",
                List.of(new TradeDocumentCommands.Line(skuId, trade.masterData().listSkus().getFirst()
                                .baseUnitId(), 1, 1, Quantity.of(qty), UnitPrice.of(price), 0,
                        "GUI 夹具行", null))), key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
    }

    @Test
    void decisionCenterComputesExplainsAdoptsAndTracesInRealStage() throws Exception {
        buildCenter();
        var stageRef = new Stage[1];
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            stageRef[0] = stage;
            stage.setScene(new Scene(view, 1600, 960));
            stage.show();
            return null;
        });
        try {
            // 真实按钮触发后台计算并等待完成
            fx(() -> {
                Button button = (Button) view.lookup("#decision-center-recompute");
                assertNotNull(button);
                button.fire();
                return null;
            });
            waitForCompute();
            var status = fx(() -> view.statusLabel.getText());
            assertTrue(status.startsWith("完成"), status);
            assertTrue(fx(() -> view.cutoffLabel.getText()).contains("数据截止"));
            var param = fx(() -> view.paramLabel.getText());
            assertTrue(param.contains("PROVISIONAL-1") && param.contains("临时"), param);
            assertTrue(fx(() -> view.currentSuggestedRows()) >= 1, "应存在补货建议行："
                    + fx(() -> view.debugAdviceSummary()));
            // 解释（真实对话框）
            fx(() -> {
                view.openExplanationForTest(0);
                return null;
            });
            var explanation = fx(() -> view.explanationForTest(0));
            assertTrue(explanation.contains("数据质量") && explanation.contains("安全库存")
                    && explanation.contains("PROVISIONAL-1"), explanation);
            // 延后登记（作用于当前待处理决策）
            fx(() -> {
                view.deferRowForTest(0);
                return null;
            });
            assertTrue(service.traces().stream().anyMatch(t -> "延后处理".equals(t.action())));
            // 重新计算 → 旧决策过期、新决策可用（历史不被覆盖）
            fx(() -> {
                ((Button) view.lookup("#decision-center-recompute")).fire();
                return null;
            });
            waitForCompute();
            assertTrue(service.traces().stream().anyMatch(t -> t.stale()), "重算后旧决策标记过期");
            assertEquals(1, service.traces().stream().filter(t -> !t.stale()).count(),
                    "新代次决策可用");
            // 采纳新代次决策 → 正式采购草稿（确认钩子已注入 true）
            fx(() -> {
                view.adoptRowForTest(0);
                return null;
            });
            var adoptStatus = fx(() -> view.statusLabel.getText());
            assertTrue(adoptStatus.contains("已生成采购草稿"), adoptStatus);
            assertTrue(service.traces().stream().anyMatch(t -> "采纳".equals(t.action())));
        } finally {
            fx(() -> {
                if (stageRef[0] != null) stageRef[0].close();
                return null;
            });
        }
    }

    @Test
    void unifiedWorkspaceShowsFourTabsIncludingDecisionCenter() throws Exception {
        var app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                stage.setScene(new Scene(root, 1600, 960));
                stage.show();
                var tabs = (TabPane) root.lookup("#formal-workspace-tabs");
                assertEquals(4, tabs.getTabs().size(), "决策中心应为第 4 个 Tab");
                assertEquals("workspace-decision-tab", tabs.getTabs().get(3).getId());
                tabs.getSelectionModel().select(3);
                assertNotNull(root.lookup("#decision-center-recompute"), "决策中心控件未渲染");
                assertNotNull(root.lookup("#decision-center-status"));
                app.stop();
            } finally {
                stage.close();
            }
            return null;
        });
    }
}

package com.billingprototype;

import static com.billingprototype.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Real JavaFX windows, actual controls; no OS input injection or official application classpath. */
@EnabledIfEnvironmentVariable(named = "P5_PROTOTYPE_STAGE", matches = "true")
final class PrototypeStageTest {
    private static final String CAPTURES = System.getenv("P5_PROTOTYPE_CAPTURES");

    @BeforeAll static void start() throws Exception {
        var latch = new CountDownLatch(1);
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            latch.countDown();
        });
        assertTrue(latch.await(15, TimeUnit.SECONDS), "JavaFX did not start");
    }

    @AfterAll static void stop() { Platform.exit(); }

    @Test void realControlsExercisePurchaseSalesInventoryFundsReturnsAndReports() throws Exception {
        fx(() -> {
            var rig = open(1440, 900);
            try {
                var scene = rig.stage().getScene();
                shot(scene, "centers/home-default");
                select(scene, "trend-period", 1);
                shot(scene, "centers/home-interaction");
                click(scene, "trend-detail"); shot(scene, "centers/home-detail"); click(scene, "close-drawer");
                for (Center center : List.of(Center.PURCHASE, Center.SALES)) {
                    String key = center.name().toLowerCase(Locale.ROOT);
                    click(scene, "nav-" + key); shot(scene, "centers/" + key + "-default");
                    if (center == Center.PURCHASE) {
                        click(scene, "tab-供应商"); click(scene, "primary-action");
                        text(scene, "contact-name", "黎川演示物料"); click(scene, "form-save");
                        assertTrue(rig.repo().contacts(Center.PURCHASE).stream().anyMatch(c -> c.name().equals("黎川演示物料（演示）")));
                        click(scene, "tab-订单");
                    }
                    int originalRows = table(scene).getItems().size();
                    assertEquals(6, originalRows);
                    click(scene, "page-next");
                    assertFalse(button(scene, "page-prev").isDisabled());
                    text(scene, "list-search", "no-such-demo");
                    assertTrue(table(scene).getItems().isEmpty());
                    click(scene, "list-clear");
                    assertEquals(6, table(scene).getItems().size());
                    select(scene, "list-filter", 2);
                    assertTrue(table(scene).getItems().stream().allMatch(r -> r.values().contains("待审核")));
                    click(scene, "list-clear");
                    click(scene, "primary-action");
                    click(scene, "form-save"); // blank fields, form stays open
                    assertFalse(node(scene, "form-error", Label.class).getText().isBlank());
                    text(scene, "line-qty-0", "5"); text(scene, "line-price-0", "42.50");
                    click(scene, "add-line"); select(scene, "line-sku-1", 1);
                    text(scene, "line-qty-1", "2"); text(scene, "line-price-1", "22.00");
                    shot(scene, "centers/" + key + "-interaction");
                    click(scene, "form-save");
                    var order = rig.repo().orders(center).getFirst();
                    assertEquals(2, order.lines().size());
                    click(scene, "order-submit");
                    click(scene, "order-withdraw");
                    assertEquals(Status.DRAFT, rig.repo().order(center, order.id()).status());
                    click(scene, "order-submit"); click(scene, "order-approve"); click(scene, "order-fulfill");
                    text(scene, "fulfill-qty", "2"); click(scene, "form-save");
                    assertEquals(Status.PARTIAL, rig.repo().order(center, order.id()).status());
                    assertEquals(2, rig.repo().order(center, order.id()).completed());
                    shot(scene, "centers/" + key + "-detail");
                    click(scene, "close-drawer");
                }
                click(scene, "nav-inventory"); shot(scene, "centers/inventory-default");
                detail(scene); click(scene, "sku-ledger"); shot(scene, "centers/inventory-ledger"); click(scene, "close-drawer");
                click(scene, "tab-质量"); detail(scene); click(scene, "inspect-stock");
                text(scene, "inspect-qty", "1"); click(scene, "form-save");
                assertTrue(rig.repo().ledger().stream().anyMatch(v -> v.type().equals("质检转可用")));
                click(scene, "close-drawer");
                click(scene, "tab-调拨"); click(scene, "primary-action"); text(scene, "transfer-qty", "5");
                shot(scene, "centers/inventory-interaction"); click(scene, "form-save");
                assertFalse(rig.repo().transfers().getFirst().arrived());
                shot(scene, "centers/inventory-detail"); click(scene, "transfer-receive");
                assertTrue(rig.repo().transfers().getFirst().arrived()); click(scene, "close-drawer");
                click(scene, "nav-funds"); shot(scene, "centers/funds-default");
                detail(scene); click(scene, "settle"); text(scene, "settle-amount", "10.00");
                shot(scene, "centers/funds-interaction");
                var prior = rig.repo().openItems().stream().filter(OpenItem::receivable).findFirst().orElseThrow();
                click(scene, "form-save");
                assertEquals(prior.remaining().subtract(new java.math.BigDecimal("10.00")),
                        rig.repo().openItems().stream().filter(i -> i.id().equals(prior.id())).findFirst().orElseThrow().remaining());
                shot(scene, "centers/funds-detail"); click(scene, "close-drawer");
                click(scene, "tab-预收预付"); assertEquals(2, table(scene).getItems().size());
                detail(scene); click(scene, "close-drawer");
                click(scene, "nav-returns"); shot(scene, "centers/returns-default"); click(scene, "primary-action");
                text(scene, "return-qty", "2"); shot(scene, "centers/returns-interaction"); click(scene, "form-save");
                click(scene, "return-review"); click(scene, "return-approved"); click(scene, "return-partial"); click(scene, "return-refund");
                click(scene, "form-save"); shot(scene, "centers/returns-detail"); click(scene, "return-reversed"); click(scene, "form-save");
                assertEquals(Status.REVERSED, rig.repo().returns().getFirst().status()); click(scene, "close-drawer");
                click(scene, "nav-finance"); shot(scene, "centers/finance-default"); click(scene, "tab-试算平衡");
                shot(scene, "centers/finance-interaction"); detail(scene); shot(scene, "centers/finance-detail"); click(scene, "close-drawer");
                click(scene, "nav-reports"); shot(scene, "centers/reports-default"); click(scene, "report-designer");
                select(scene, "report-group", 3); text(scene, "report-condition", "DEMO-SO");
                shot(scene, "centers/reports-interaction"); click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "centers/reports-detail"); click(scene, "report-save");
                assertEquals(1, rig.repo().reports().size());
                detail(scene); click(scene, "report-restore");
                assertEquals("DEMO-SO", node(scene, "cond-value-0", TextField.class).getText());
                assertEquals("仓库", node(scene, "report-group", ComboBox.class).getValue());
                click(scene, "report-export"); click(scene, "close-drawer");
                click(scene, "report-print"); click(scene, "close-drawer");
                text(scene, "global-search", "DEMO-PO-108"); click(scene, "global-search-go");
                assertTrue(node(scene, "detail-drawer", Node.class).isVisible()); click(scene, "close-drawer");
                click(scene, "notification"); click(scene, "close-drawer");
                return null;
            } finally { rig.stage().close(); }
        });
    }

    @Test void scenarioMenuRebuildsIsolatedDemoStateAndRestoresNormalData() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                var menu = node(scene, "scenario-menu", MenuButton.class);
                assertEquals("场景：正常经营", menu.getText());
                menu.getItems().stream().filter(item -> "低库存补货".equals(item.getText()))
                        .findFirst().orElseThrow().fire();
                assertEquals("场景：低库存补货", menu.getText());
                assertTrue(rig.repo().stock().stream().allMatch(stock -> stock.available() <= 6));
                assertTrue(rig.repo().reports().isEmpty());
                assertTrue(rig.repo().transfers().isEmpty());
                shot(scene, "scenarios/reorder");
                menu.getItems().stream().filter(item -> "正常经营".equals(item.getText()))
                        .findFirst().orElseThrow().fire();
                assertEquals("场景：正常经营", menu.getText());
                assertEquals(48, rig.repo().stock().getFirst().available());
                assertEquals("DEMO-TR-042", rig.repo().transfers().getFirst().id());
                shot(scene, "scenarios/normal-restored");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void dashboardTodoQueueCoversQueuesAndLinksIntelligence() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                var labels = scene.getRoot().lookupAll(".task-title").stream()
                        .map(n -> ((Label) n).getText()).toList();
                for (String title : List.of("待审核采购", "待处理收货", "待处理出库", "库存异常",
                        "应收催款", "退货审核", "在途调拨")) {
                    assertTrue(labels.contains(title), title);
                }
                var insight = scene.getRoot().lookupAll(".todo-insight-link").stream()
                        .map(n -> (Button) n).findFirst().orElseThrow();
                assertTrue(insight.getText().contains("智能分析")
                        && insight.getText().contains("条规则命中"), insight.getText());
                shot(scene, "dashboard/todo-queue");
                insight.fire();
                scene.getRoot().applyCss(); scene.getRoot().layout();
                assertEquals("智能经营分析", node(scene, "page-title", Label.class).getText());
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void intelligencePageExplainsRulesAndRoutesSuggestedAction() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                click(scene, "nav-intelligence");
                assertEquals("智能经营分析", node(scene, "page-title", Label.class).getText());
                var lowStock = button(scene, "insight-low-stock");
                assertFalse(lowStock.isDisabled());
                var texts = scene.getRoot().lookupAll(".section-title").stream()
                        .map(n -> ((Label) n).getText()).toList();
                assertTrue(texts.contains("低库存补货"));
                assertTrue(texts.contains("规则分析口径"));
                lowStock.fire();
                scene.getRoot().applyCss(); scene.getRoot().layout();
                var drawer = node(scene, "detail-drawer", Node.class);
                assertTrue(drawer.getParent().isVisible());
                var drawerTitle = scene.lookup(".drawer-title");
                assertTrue(((Label) drawerTitle).getText().contains("低库存补货"));
                assertTrue(scene.lookup("#close-drawer") != null);
                shot(scene, "intelligence/insight-drawer");
                click(scene, "close-drawer");
                shot(scene, "intelligence/overview");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void reportDesignerCoversInventoryFundsPartyDatasetsAndPermissions() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                click(scene, "nav-reports");
                assertNotNull(scene.lookup("#report-new-inventory-balance"));
                assertNotNull(scene.lookup("#report-new-party-aging"));
                shot(scene, "reports/catalog");
                click(scene, "report-designer");
                select(scene, "report-dataset", 2);
                assertNotNull(scene.lookup("#field-sku"));
                assertNotNull(scene.lookup("#field-unitCost"));
                click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "reports/inventory-balance-preview");
                click(scene, "close-drawer");
                select(scene, "report-dataset", 9);
                click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "reports/funds-flows-preview");
                click(scene, "close-drawer");
                select(scene, "report-dataset", 15);
                select(scene, "cond-field-0", 4);
                select(scene, "cond-op-0", 3);
                text(scene, "cond-value-0", "60");
                click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "reports/party-aging-filtered");
                click(scene, "close-drawer");
                shot(scene, "reports/designer-party-aging");
                role(scene, Role.READ_ONLY);
                click(scene, "nav-reports");
                click(scene, "report-designer");
                assertTrue(button(scene, "report-export").isDisabled());
                assertTrue(button(scene, "report-save").isDisabled());
                click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "reports/readonly-no-export");
                click(scene, "close-drawer");
                role(scene, Role.NO_COST);
                click(scene, "nav-reports");
                assertNull(scene.lookup("#report-new-inventory-valuation"));
                click(scene, "report-designer");
                select(scene, "report-dataset", 2);
                assertNull(scene.lookup("#field-unitCost"));
                click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "reports/no-cost-masked");
                click(scene, "close-drawer");
                role(scene, Role.A);
                click(scene, "nav-reports");
                click(scene, "report-designer");
                select(scene, "report-dataset", 2);
                click(scene, "report-preview");
                var summary = node(scene, "report-summary", Label.class).getText();
                assertTrue(summary.contains(rig.repo().stock().size() + " 条匹配"), summary);
                shot(scene, "reports/warehouse-a-only");
                click(scene, "close-drawer");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void reportPlansCanBeSavedRenamedDeletedAndRestored() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                click(scene, "nav-reports"); click(scene, "report-designer");
                text(scene, "report-name", "经营月报");
                select(scene, "report-group", 3);
                text(scene, "report-condition", "DEMO-SO");
                click(scene, "report-save");
                assertEquals(1, rig.repo().reports().size());
                assertEquals("经营月报", rig.repo().reports().getFirst().name());
                detail(scene); click(scene, "report-rename");
                text(scene, "report-rename-name", "经营月报 · 修订");
                click(scene, "report-rename-ok");
                assertEquals("经营月报 · 修订", rig.repo().reports().getFirst().name());
                detail(scene); click(scene, "report-restore");
                assertEquals("DEMO-SO", node(scene, "cond-value-0", TextField.class).getText());
                assertEquals("仓库", node(scene, "report-group", ComboBox.class).getValue());
                text(scene, "report-name", "经营月报副本");
                click(scene, "report-save-as");
                assertEquals(2, rig.repo().reports().size());
                detail(scene); click(scene, "report-delete");
                assertEquals(1, rig.repo().reports().size());
                shot(scene, "reports/history-after-delete");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void volumeScenarioPagesReportPreviewWithinResponseBound() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                node(scene, "scenario-menu", MenuButton.class).getItems().stream()
                        .filter(item -> "数据压力演示".equals(item.getText())).findFirst().orElseThrow().fire();
                var volumeSales = rig.repo().orders(Center.SALES).size();
                assertTrue(volumeSales >= 1500, "volume sales=" + volumeSales);
                click(scene, "nav-reports"); click(scene, "report-designer");
                long start = System.nanoTime();
                click(scene, "report-preview");
                long ms = (System.nanoTime() - start) / 1_000_000;
                var summary = node(scene, "report-summary", Label.class).getText();
                assertTrue(summary.contains(volumeSales + " 条匹配"), summary);
                assertTrue(summary.contains("第 1/"), summary);
                assertTrue(ms < 3_000, "千级预览响应超过 3 秒：" + ms + " ms");
                System.out.println("PERF stage-report-1500 " + ms + " ms · " + summary);
                click(scene, "report-page-next");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("第 2/"));
                shot(scene, "reports/volume-paged");
                click(scene, "close-drawer");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void decisionCenterCoversSixPagesWithRealControls() throws Exception {
        fx(() -> {
            var rig = open(1440, 900);
            try {
                var scene = rig.stage().getScene();
                long started = System.nanoTime();
                click(scene, "nav-decisions");
                long overviewMs = (System.nanoTime() - started) / 1_000_000;
                System.out.println("PERF stage-decisions-overview " + overviewMs + " ms");
                assertTrue(overviewMs < 3_000, "决策总览渲染超过 3 秒：" + overviewMs);
                assertEquals("智能库存决策", node(scene, "page-title", Label.class).getText());
                assertNotNull(scene.lookup("#data-table"));
                shot(scene, "decisions/overview");
                click(scene, "tab-风险");
                select(scene, "dec-risk-severity", 1);
                assertNotNull(scene.lookup("#data-table"));
                var risks = table(scene).getItems();
                assertFalse(risks.isEmpty());
                var firstRisk = risks.getFirst();
                firstRisk.open().run();
                scene.getRoot().applyCss(); scene.getRoot().layout();
                assertNotNull(scene.lookup("#dec-risk-handle"));
                shot(scene, "decisions/risk-drawer");
                click(scene, "close-drawer");
                click(scene, "tab-安全库存");
                long safetyStarted = System.nanoTime();
                select(scene, "dec-service", 3);
                long safetyMs = (System.nanoTime() - safetyStarted) / 1_000_000;
                System.out.println("PERF stage-decisions-safety " + safetyMs + " ms");
                assertTrue(safetyMs < 3_000, "安全库存重算超过 3 秒：" + safetyMs);
                float after = safetySum(scene);
                select(scene, "dec-service", 1);
                float before = safetySum(scene);
                assertTrue(after > before, "服务水平提高后安全库存应增加：" + before + " -> " + after);
                shot(scene, "decisions/safety-stock");
                click(scene, "tab-补货");
                assertNotNull(scene.lookup("#dec-plan-generate"));
                shot(scene, "decisions/replenishment");
                click(scene, "tab-预测");
                select(scene, "dec-horizon", 2);
                select(scene, "dec-model", 1);
                var forecastText = scene.getRoot().lookupAll(".stat-value").stream()
                        .map(n -> ((Label) n).getText()).toList();
                assertTrue(forecastText.stream().anyMatch(t -> t.contains("件")), forecastText.toString());
                shot(scene, "decisions/forecast");
                select(scene, "dec-horizon", 1);
                click(scene, "tab-多仓");
                shot(scene, "decisions/transfers");
                click(scene, "tab-资金");
                assertNotNull(scene.lookup("#data-table"));
                shot(scene, "decisions/capital");
                click(scene, "tab-总览");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static float safetySum(Scene scene) {
        var table = (TableView<Ui.Record>) scene.lookup("#data-table");
        float sum = 0;
        for (var row : table.getItems()) {
            sum += Float.parseFloat(row.values().get(6));
        }
        return sum;
    }

    @Test void decisionCenterRespectsReadOnlyAndCostPermissions() throws Exception {
        fx(() -> {
            var rig = open(1440, 900);
            try {
                var scene = rig.stage().getScene();
                role(scene, Role.READ_ONLY);
                click(scene, "nav-decisions");
                click(scene, "tab-补货");
                assertTrue(button(scene, "dec-plan-generate").isDisabled());
                click(scene, "tab-多仓");
                if (scene.lookup("#data-table") != null) {
                    var rows = table(scene).getItems();
                    if (!rows.isEmpty()) {
                        rows.getFirst().open().run();
                        scene.getRoot().applyCss(); scene.getRoot().layout();
                        assertTrue(button(scene, "dec-transfer-sim").isDisabled());
                        click(scene, "close-drawer");
                    }
                }
                shot(scene, "decisions/readonly");
                role(scene, Role.NO_COST);
                click(scene, "nav-decisions");
                click(scene, "tab-资金");
                assertTrue(scene.getRoot().lookupAll(".badge").stream()
                        .anyMatch(n -> ((Label) n).getText().contains("权限拒绝")));
                shot(scene, "decisions/no-cost-denied");
                click(scene, "tab-补货");
                assertTrue(scene.getRoot().lookupAll(".table-view").stream().findFirst().isPresent());
                var amounts = table(scene).getItems().stream().flatMap(r -> r.values().stream()).toList();
                assertTrue(amounts.contains("—"));
                role(scene, Role.A);
                click(scene, "nav-decisions");
                click(scene, "tab-多仓");
                assertTrue(scene.getRoot().lookupAll(".empty-state").isEmpty());
                shot(scene, "decisions/warehouse-a");
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void decisionDatasetsAppearInReportDesigner() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                click(scene, "nav-reports");
                assertNotNull(scene.lookup("#report-new-safety-stock"));
                assertNotNull(scene.lookup("#report-new-replenishment"));
                assertNotNull(scene.lookup("#report-new-abc"));
                click(scene, "report-designer");
                select(scene, "report-dataset", 17);
                click(scene, "report-preview");
                assertTrue(node(scene, "report-summary", Label.class).getText().contains("条匹配"));
                shot(scene, "decisions/report-dataset");
                click(scene, "close-drawer");
                role(scene, Role.NO_COST);
                click(scene, "nav-reports");
                assertNull(scene.lookup("#report-new-abc"));
                assertNotNull(scene.lookup("#report-new-safety-stock"));
            } finally { rig.stage().close(); }
            return null;
        });
    }

    @Test void independentApplicationEntryAndDensePagesAtLargeFont() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                new PrototypeApp().start(stage);
                assertTrue(stage.isShowing());
                assertTrue(stage.getTitle().contains("合成数据原型"));
                var scene = stage.getScene();
                assertEquals("经营总览", node(scene, "page-title", Label.class).getText());
            } finally { stage.close(); }
            var compact = open(1280, 720);
            try {
                var scene = compact.stage().getScene();
                click(scene, "theme-toggle");
                node(scene, "font-menu", MenuButton.class).getItems().getLast().fire();
                click(scene, "nav-purchase"); shot(scene, "states/compact-dark-purchase");
                click(scene, "primary-action"); shot(scene, "states/compact-dark-order-form"); click(scene, "close-drawer");
                click(scene, "nav-inventory"); shot(scene, "states/compact-dark-inventory");
                click(scene, "nav-funds"); shot(scene, "states/compact-dark-funds");
                click(scene, "nav-reports"); click(scene, "report-designer"); shot(scene, "states/compact-dark-report");
            } finally { compact.stage().close(); }
            return null;
        });
    }

    @Test void switchingIdentityRemovesSensitiveRowsAndActionsAndResetsOnFreshLaunch() throws Exception {
        fx(() -> {
            var rig = open(1280, 720);
            try {
                var scene = rig.stage().getScene();
                click(scene, "nav-inventory"); detail(scene);
                role(scene, Role.A);
                assertFalse(node(scene, "detail-drawer", Node.class).getParent().isVisible());
                click(scene, "tab-库存流水");
                var values = table(scene).getItems().stream().flatMap(r -> r.values().stream()).toList();
                assertTrue(values.contains("受限业务单据"));
                assertTrue(values.stream().noneMatch(v -> v.contains("DEMO-TR-042") || v.contains("云桥")));
                shot(scene, "states/a-warehouse");
                role(scene, Role.B); click(scene, "tab-库存查询");
                assertTrue(table(scene).getItems().stream().allMatch(r -> r.values().contains(Warehouse.B.title)));
                role(scene, Role.NO_COST);
                assertTrue(table(scene).getItems().stream().allMatch(r -> r.values().getLast().equals("—")));
                role(scene, Role.A); click(scene, "nav-funds"); shot(scene, "states/denied");
                assertNull(scene.lookup("#data-table"));
                role(scene, Role.READ_ONLY); click(scene, "nav-purchase");
                assertNull(scene.lookup("#primary-action"));
                detail(scene); assertNull(scene.lookup("#order-approve")); click(scene, "close-drawer");
                role(scene, Role.BUSINESS); assertNotNull(scene.lookup("#primary-action"));
                text(scene, "list-search", "没有这个演示单据"); shot(scene, "states/empty");
                menu(scene, "demo-error").fire(); assertNull(scene.lookup("#data-table"));
                shot(scene, "states/error");
                click(scene, "refresh"); shot(scene, "states/loading");
                rig.repo().saveReport("隔离方案", new ReportPlan("sales-orders", List.of("amount"), List.of(),
                        false, "id", false, "", true, true, java.util.Map.of()));
                assertFalse(rig.repo().reports().isEmpty());
            } finally { rig.stage().close(); }
            var fresh = open(1280, 720);
            try { assertTrue(fresh.repo().reports().isEmpty()); }
            finally { fresh.stage().close(); }
            return null;
        });
    }

    @Test void visualMatrixRunsEightRoutesAtThirtyWindowConfigurations() throws Exception {
        for (int[] dims : new int[][]{{1280,720}, {1366,768}, {1440,900}, {1600,900}, {1920,1080}}) {
            fx(() -> {
                var rig = open(dims[0], dims[1]);
                try {
                    var scene = rig.stage().getScene();
                    assertEquals(dims[0], scene.getWidth(), 1);
                    assertEquals(dims[1], scene.getHeight(), 1);
                    for (boolean dark : List.of(false, true)) {
                        if (dark) click(scene, "theme-toggle");
                        for (int scale : List.of(100,125,150)) {
                            node(scene, "font-menu", MenuButton.class).getItems().stream()
                                    .filter(i -> i.getText().equals(scale + "%")).findFirst().orElseThrow().fire();
                            for (Center center : Center.values()) {
                                click(scene, "nav-" + center.name().toLowerCase(Locale.ROOT));
                                assertEquals(center.heading, node(scene, "page-title", Label.class).getText());
                                assertNotNull(scene.lookup(".demo-message"));
                                assertTrue(scene.getRoot().lookupAll(".empty-state").isEmpty(), center + " failed at " + scale);
                            }
                            click(scene, "nav-home");
                            shot(scene, "matrix/" + dims[0] + "x" + dims[1] + "-" + (dark ? "dark" : "light") + "-" + scale);
                        }
                    }
                } finally { rig.stage().close(); }
                return null;
            });
        }
    }

    private record Rig(Stage stage, SyntheticBusinessRepository repo) {}
    private static Rig open(int width, int height) {
        var session = new SyntheticSessionProvider();
        session.switchTo(Role.ADMIN);
        var repo = new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), session);
        var stage = new Stage(StageStyle.UNDECORATED);
        new Workbench(repo, session).attach(stage, width, height);
        return new Rig(stage, repo);
    }

    private static void detail(Scene scene) {
        table(scene).getSelectionModel().selectFirst();
        click(scene, "list-detail");
    }
    @SuppressWarnings("unchecked")
    private static TableView<Ui.Record> table(Scene scene) {
        return (TableView<Ui.Record>) node(scene, "data-table", TableView.class);
    }
    private static void role(Scene scene, Role role) { menu(scene, "role-" + role.name()).fire(); }
    private static MenuItem menu(Scene scene, String id) {
        return node(scene, "role-menu", MenuButton.class).getItems().stream().filter(item -> id.equals(item.getId()))
                .findFirst().orElseThrow();
    }
    private static void click(Scene scene, String id) {
        var button = button(scene, id);
        assertFalse(button.isDisabled(), id);
        button.fire();
        scene.getRoot().applyCss(); scene.getRoot().layout();
    }
    private static Button button(Scene scene, String id) { return node(scene, id, Button.class); }
    private static void text(Scene scene, String id, String value) { node(scene, id, TextField.class).setText(value); }
    private static void select(Scene scene, String id, int index) { node(scene, id, ComboBox.class).getSelectionModel().select(index); }
    private static <T> T node(Scene scene, String id, Class<T> type) {
        scene.getRoot().applyCss(); scene.getRoot().layout();
        return type.cast(assertNotNullReturning(scene.lookup("#" + id), id));
    }
    private static Node assertNotNullReturning(Node value, String id) { assertNotNull(value, id); return value; }

    private static void shot(Scene scene, String name) throws Exception {
        scene.getRoot().applyCss(); scene.getRoot().layout();
        if (CAPTURES == null || CAPTURES.isBlank()) return;
        var pixels = scene.snapshot(null);
        int width = (int) pixels.getWidth(), height = (int) pixels.getHeight();
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            pixels.getPixelReader().getPixels(0, y, width, 1, javafx.scene.image.PixelFormat.getIntArgbInstance(), row, 0, width);
            image.setRGB(0, y, width, 1, row, 0, width);
        }
        Path destination = Path.of(CAPTURES).resolve(name + ".png");
        Files.createDirectories(destination.getParent());
        assertTrue(ImageIO.write(image, "png", destination.toFile()));
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var run = new FutureTask<>(action);
        Platform.runLater(run);
        return run.get(90, TimeUnit.SECONDS);
    }
}

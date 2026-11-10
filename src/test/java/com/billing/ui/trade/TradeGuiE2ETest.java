package com.billing.ui.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.infra.Messages;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import com.billing.trade.service.TradeRefundService;
import com.billing.trade.service.TradeReturnService;
import java.awt.image.BufferedImage;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P4-R1-CLOSURE-R2 真实 JavaFX GUI E2E（手动启用）。
 *
 * <p>启用方式：
 * <pre>
 *   BILLING_P4_R2_GUI_DIR=docs/trade-fusion/p4-r1-closure-r2/screenshots \
 *   mvn -q -Dtest=TradeGuiE2ETest test
 * </pre>
 *
 * <p>使用隔离临时账本和两个真实 Billing 登录身份；通过登录窗口、主窗口、TabPane、
 * 按钮与 DialogPane 控件完成操作，截图来自真实 Stage/Window 的 Scene 渲染。
 */
class TradeGuiE2ETest {

    private static final String OUTPUT_ENV = "BILLING_P4_R2_GUI_DIR";

    @Test
    @DisplayName("双身份采购闭环：建资料→草稿→提交→自审拒绝→B审核→三次收货→库存/成本/应付")
    void twoIdentityPurchaseClosureThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-p4r2-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));

        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA,
                "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "审核人B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());

        TradeServices trade = TradeServices.create(database);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", java.time.LocalDate.of(2026, 11, 1),
                java.time.LocalDate.of(2026, 11, 30), "OPEN"));
        AccessContext sessionA = loginThroughUi("我", "135790", out.resolve("12-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        cleanSnapshot(stageA, out.resolve("01-workbench-a.png"));

        createMasterDataThroughGui(stageA, trade);
        grantAllInventory(trade, database,
                trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id());
        cleanSnapshot(stageA, out.resolve("02-goods-management.png"), "基础资料", "商品");
        cleanSnapshot(stageA, out.resolve("04-supplier-management.png"), "基础资料", "供应商/客户");
        cleanSnapshot(stageA, out.resolve("05-warehouse-management.png"), "基础资料", "仓库");
        cleanSnapshot(stageA, out.resolve("06-unit-management.png"), "基础资料", "计量单位");

        selectOuter(stageA, "采购");
        long orderId = createPurchaseThroughGui(stageA, trade);
        cleanSnapshot(stageA, out.resolve("07-purchase-list.png"));
        filterPurchaseThroughGui(stageA, trade, orderId, out);
        editDraftThroughGui(stageA, trade, orderId, out);
        submitThroughGui(stageA, trade, orderId);
        cleanSnapshot(stageA, out.resolve("10-approval-a.png"), "采购审核", null);
        selfApproveRejectedThroughGui(stageA, trade, orderId, out);
        snapshot(stageA, out.resolve("11-self-approve-rejected.png"));
        showOrderDetail(stageA, out.resolve("08-order-detail.png"));

        // 关闭 A 的窗口，使用真实登录窗口登录 B，再打开新的主窗口。
        fxRun(stageA::close);
        AccessContext sessionB = loginThroughUi("审核人B", "246813",
                out.resolve("12-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        cleanSnapshot(stageB, out.resolve("01-workbench-b.png"));

        approveAsB(stageB, trade, orderId, out);
        selectOuter(stageB, "采购");
        cleanSnapshot(stageB, out.resolve("12-b-approved.png"));
        receiveThreeTimes(stageB, trade, orderId, out);
        cleanSnapshot(stageB, out.resolve("20-final-order.png"), "采购", null);
        showOrderDetail(stageB, out.resolve("20-final-order-detail.png"));
        cleanSnapshot(stageB, out.resolve("17-inventory.png"), "库存", "库存");
        cleanSnapshot(stageB, out.resolve("18-cost.png"), "库存", "成本");
        cleanSnapshot(stageB, out.resolve("19-payable.png"), "库存", "应付");

        disableAndEnableGoods(stageB, trade, out);
        visualMatrix(stageB, out);

        TradeOrderRepository.Order completed = trade.orders().find(orderId).orElseThrow();
        assertEquals("COMPLETED", completed.status());
        assertEquals(sessionB.identityId(), trade.operators()
                .findById(completed.approvedBy()).orElseThrow().identityId());
        assertEquals(sessionA.identityId(), trade.operators()
                .findById(completed.submittedBy()).orElseThrow().identityId());
        assertEquals(100_000L, trade.stock().balance(skuId(trade, "SKU-A"), warehouseId(trade)));
        assertEquals(200_000L, trade.stock().balance(skuId(trade, "SKU-B"), warehouseId(trade)));
        assertEquals(19_000L, trade.payables().sumOpenPayableBalance());
        assertEquals(3, trade.payables().listAll(10).size());
        assertEquals(6, trade.orders().fulfillments(orderId).size());
        assertEquals(6, com.billing.support.CostEngineFixture.from(database).recentEntries(20).size());

        fxRun(stageB::close);
        database.close();
        System.out.println("P4-R2 GUI E2E 截图输出：" + out);
    }

    private static void disableAndEnableGoods(Stage stage, TradeServices trade, Path out)
            throws Exception {
        long goodsId = trade.masterData().findGoodsByCode("SKU-A").orElseThrow().id();
        selectFirstRow(stage, "基础资料", "商品");
        clickInTab(stage, "基础资料", "商品", "启用/停用");
        Window disable = awaitWindow("停用商品");
        snapshot(disable, out.resolve("21-goods-disable-confirm.png"));
        ok(disable);
        waitFor(() -> "INACTIVE".equals(trade.masterData().findGoodsById(goodsId)
                .orElseThrow().status()), 10_000, "商品停用未生效");
        cleanSnapshot(stage, out.resolve("21-goods-disabled.png"), "基础资料", "商品");

        selectFirstRow(stage, "基础资料", "商品");
        clickInTab(stage, "基础资料", "商品", "启用/停用");
        Window enable = awaitWindow("启用商品");
        ok(enable);
        waitFor(() -> "ACTIVE".equals(trade.masterData().findGoodsById(goodsId)
                .orElseThrow().status()), 10_000, "商品启用未生效");
    }

    private static void visualMatrix(Stage stage, Path out) throws Exception {
        selectOuter(stage, "工作台");
        matrixShot(stage, out.resolve("visual-1280x720-light.png"), 1280, 720, false, 1.0);
        matrixShot(stage, out.resolve("visual-1366x768-light.png"), 1366, 768, false, 1.0);
        matrixShot(stage, out.resolve("visual-1440x900-light.png"), 1440, 900, false, 1.0);
        matrixShot(stage, out.resolve("visual-1600x900-light.png"), 1600, 900, false, 1.0);
        matrixShot(stage, out.resolve("visual-1920x1080-light.png"), 1920, 1080, false, 1.0);
        matrixShot(stage, out.resolve("visual-1440x900-dark.png"), 1440, 900, true, 1.0);
        matrixShot(stage, out.resolve("visual-1280x720-dark.png"), 1280, 720, true, 1.0);
        matrixShot(stage, out.resolve("visual-1280x720-scale125.png"), 1280, 720, false, 1.25);
        matrixShot(stage, out.resolve("visual-1280x720-scale150.png"), 1280, 720, false, 1.5);
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0,
                    TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle("");
            stage.setWidth(1440);
            stage.setHeight(900);
        });
    }

    private static void scrollTradePage(Stage stage, double value) {
        fxRun(() -> {
            ScrollPane pane = (ScrollPane) stage.getScene().getRoot().lookup(".page-scroll");
            if (pane != null) pane.setVvalue(value);
        });
    }

    private static void matrixShot(Stage stage, Path target, int width, int height,
                                   boolean dark, double scale) throws Exception {
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0, TradeGuiE2ETest.class.getResource(
                    dark ? "/css/theme-dark.css" : "/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle(scale == 1.0 ? ""
                    : String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;", 14.0 * scale));
            stage.setWidth(width);
            stage.setHeight(height);
        });
        Thread.sleep(700);
        snapshot(stage, target);
    }

    private static void matrixAndTable(Stage stage, Path target, int width, int height,
                                       boolean dark, double scale) throws Exception {
        scrollTradePage(stage, 0);
        matrixShot(stage, target, width, height, dark, scale);
        scrollTradePage(stage, 1);
        Thread.sleep(500);
        String name = target.getFileName().toString();
        snapshot(stage, target.resolveSibling(name.substring(0, name.length() - 4)
                + "-table.png"));
    }

    @Test
    @DisplayName("双身份销售闭环：客户订单→审核→三次出库→应收→两次收款→多应收核销→持久化")
    void twoIdentitySalesClosureThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-sales-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA,
                "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "销售审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());

        TradeServices trade = TradeServices.create(database);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));

        AccessContext sessionA = loginThroughUi("我", "135790", out.resolve("s00-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        createSalesMasterData(stageA, trade);
        grantAllInventory(trade, database,
                trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id());
        cleanSnapshot(stageA, out.resolve("s00-goods-management.png"), "基础资料", "商品");
        cleanSnapshot(stageA, out.resolve("s00-customer-management.png"), "基础资料", "供应商/客户");
        cleanSnapshot(stageA, out.resolve("s00-warehouse-management.png"), "基础资料", "仓库");
        cleanSnapshot(stageA, out.resolve("s00-unit-management.png"), "基础资料", "计量单位");
        cleanSnapshot(stageA, out.resolve("s00-fund-account.png"), "往来资金", "资金账户");
        seedSalesInventory(trade, sessionA, identityB);
        long orderId = createSalesOrderThroughGui(stageA, trade, out);
        cleanSnapshot(stageA, out.resolve("s01-sales-list.png"), "销售", "销售订单");
        filterSalesThroughGui(stageA, trade, orderId, out);
        editSalesDraft(stageA, trade, orderId, out);
        submitSales(stageA, trade, orderId);
        selfApproveSalesRejected(stageA, trade, orderId, out);

        fxRun(stageA::close);
        AccessContext sessionB = loginThroughUi("销售审核B", "246813",
                out.resolve("s00-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        approveSalesAsB(stageB, trade, orderId, out);
        shipSalesThreeTimes(stageB, trade, orderId, out);
        snapshot(stageB, out.resolve("s10-sales-completed.png"), "销售", "销售订单");
        showSalesDetail(stageB, out.resolve("s11-sales-order-detail.png"));
        snapshot(stageB, out.resolve("s12-inventory.png"), "库存", "库存");
        snapshot(stageB, out.resolve("s13-cost.png"), "库存", "成本");
        reviewArAndReceipts(stageB, trade, orderId, out);
        showSalesDetail(stageB, out.resolve("s20-final-sales-order.png"));
        selectOuter(stageB, "基础资料");
        selectInner(stageB, "供应商/客户");
        selectFirstRow(stageB, "基础资料", "供应商/客户");
        clickInTab(stageB, "基础资料", "供应商/客户", "详情/历史采购");
        Window customerDetail = awaitWindow("往来单位详情");
        snapshot(customerDetail, out.resolve("s20b-customer-sales-history.png"));
        close(customerDetail);
        salesVisualMatrix(stageB, out);

        fxRun(stageB::close);
        AccessContext reloginA = loginThroughUi("我", "135790", out.resolve("s21-relogin-a.png"));
        services.securitySession().switchTo(reloginA);
        Stage stageC = openShell();
        navigateToTrade(stageC);
        selectOuter(stageC, "销售");
        selectInner(stageC, "销售订单");
        Thread.sleep(500);
        assertEquals("COMPLETED", trade.orders().find(orderId).orElseThrow().status());
        assertEquals(0L, trade.settlements().sumOpenReceivableBalance());
        snapshot(stageC, out.resolve("s22-persisted-sales.png"));
        fxRun(stageC::close);

        var completed = trade.orders().find(orderId).orElseThrow();
        assertEquals(sessionA.identityId(), trade.operators()
                .findById(completed.submittedBy()).orElseThrow().identityId());
        assertEquals(sessionB.identityId(), trade.operators()
                .findById(completed.approvedBy()).orElseThrow().identityId());
        assertEquals(100_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("SKU-A").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("WH01").orElseThrow().id()));
        assertEquals(100_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("SKU-B").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("WH01").orElseThrow().id()));
        assertEquals(0L, trade.settlements().sumOpenReceivableBalance());
        assertEquals(34_000L, trade.fundLedger().netForAccount(
                trade.masterData().findFundAccountByCode("RC-CASH").orElseThrow().id()));
        assertEquals(2, trade.settlements().listPayments(null, null, null, 10).size());
        assertEquals(6, trade.orders().fulfillments(orderId).size());
        assertEquals(8, com.billing.support.CostEngineFixture.from(database).recentEntries(30).size());
        database.close();
        System.out.println("P4-R2 sales GUI E2E 截图输出：" + out);
    }

    private static void createSalesMasterData(Stage stage, TradeServices trade) throws Exception {
        createMasterDataThroughGui(stage, trade);
        selectOuter(stage, "基础资料");
        selectInner(stage, "供应商/客户");
        clickButton(stage, "新增供应商/客户");
        Window customer = awaitWindow("新增往来单位");
        setText(customer, "partyCode", "CUST01");
        setText(customer, "partyName", "演示销售客户");
        setText(customer, "partyContact", "李四");
        setText(customer, "partyPhone", "13900000000");
        setText(customer, "partyAddress", "销售客户地址");
        selectCombo(customer, "#partyRole", 2);
        ok(customer);

        selectOuter(stage, "往来资金");
        selectInner(stage, "资金账户");
        clickButton(stage, "新增资金账户");
        Window fund = awaitWindow("新增资金账户");
        setText(fund, "fundCode", "RC-CASH");
        setText(fund, "fundName", "销售收款现金");
        selectCombo(fund, "#fundType", 0);
        ok(fund);
        assertTrue(trade.masterData().findPartyByCode("CUST01").isPresent());
        assertTrue(trade.masterData().findFundAccountByCode("RC-CASH").isPresent());
    }

    private static void seedSalesInventory(TradeServices trade, AccessContext sessionA,
                                           long identityB) throws Exception {
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        long opB = opA;
        long supplier = trade.masterData().findPartyByCode("SUP01").orElseThrow().id();
        long warehouse = trade.masterData().findWarehouseByCode("WH01").orElseThrow().id();
        long skuA = trade.masterData().findSkuByCode("SKU-A").orElseThrow().id();
        long skuB = trade.masterData().findSkuByCode("SKU-B").orElseThrow().id();
        long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
        String key = "SALES-SEED-" + java.util.UUID.randomUUID();
        long doc = trade.documentService().createDraft(opA,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, LocalDate.now(),
                        supplier, warehouse, null, "销售测试备货",
                        List.of(new TradeDocumentCommands.Line(skuA, unit, 1, 1,
                                        Quantity.of("20"), UnitPrice.of("5.00"), 0, "A", null),
                                new TradeDocumentCommands.Line(skuB, unit, 1, 1,
                                        Quantity.of("30"), UnitPrice.of("7.00"), 0, "B", null))),
                key + "-create");
        trade.documentService().submit(doc, opA, key + "-submit");
        trade.documentService().approve(doc, opB, key + "-approve");
        trade.documentService().post(doc, opA, key + "-post");
    }

    private static long createSalesOrderThroughGui(Stage stage, TradeServices trade, Path out)
            throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售订单");
        clickButton(stage, "新建销售订单");
        Window order = awaitWindow("新建销售订单");
        selectCombo(order, "#saleCustomer", 0);
        selectCombo(order, "#saleWarehouse", 0);
        clickWindowButton(order, "添加明细");
        setText(order, "saleNote", "销售演示订单");
        setLineRows(order, List.of("9", "20"), List.of("10.00", "12.00"));
        selectLineSkus(order, List.of(0, 1));
        snapshot(order, out.resolve("s01-sales-new.png"));
        ok(order);
        waitFor(() -> trade.orders().countSearch("SALES", null, null, null,
                null, null, null, null) == 1, 10_000, "销售订单未创建");
        return trade.orders().search("SALES", null, null, null, null, null,
                null, null, 0, 1).get(0).id();
    }

    private static void filterSalesThroughGui(Stage stage, TradeServices trade, long orderId,
                                              Path out) throws Exception {
        String no = trade.orders().find(orderId).orElseThrow().orderNo();
        setText(stage, "salesNoFilter", no);
        clickInTab(stage, "销售", "销售订单", "查询");
        Thread.sleep(700);
        assertEquals(1, countRows(stage, "销售", "销售订单"));
        snapshot(stage, out.resolve("s01b-sales-filter.png"));
        setText(stage, "salesNoFilter", "");
        clickInTab(stage, "销售", "销售订单", "查询");
        Thread.sleep(500);
        assertEquals(1, countRows(stage, "销售", "销售订单"));
    }

    private static void editSalesDraft(Stage stage, TradeServices trade, long orderId, Path out)
            throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售订单");
        selectFirstRow(stage, "销售", "销售订单");
        clickInTab(stage, "销售", "销售订单", "编辑草稿");
        Window edit = awaitWindow("编辑销售订单草稿");
        setLineRows(edit, List.of("10", "20"), List.of("10.00", "12.00"));
        snapshot(edit, out.resolve("s02-sales-edit.png"));
        ok(edit);
        waitFor(() -> trade.orders().lines(orderId).get(0).orderedQuantityScaled()
                == 100_000L, 10_000, "销售草稿未保存");
        assertEquals(34_000L, trade.orders().find(orderId).orElseThrow().totalAmountMinor());
    }

    private static void submitSales(Stage stage, TradeServices trade, long orderId)
            throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售订单");
        selectFirstRow(stage, "销售", "销售订单");
        clickInTab(stage, "销售", "销售订单", "提交审核");
        waitFor(() -> trade.orders().find(orderId).orElseThrow().submittedBy() != null,
                10_000, "销售订单未提交");
    }

    private static void selfApproveSalesRejected(Stage stage, TradeServices trade, long orderId,
                                                 Path out) throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售审核");
        selectFirstRow(stage, "销售", "销售审核");
        clickInTab(stage, "销售", "销售审核", "审核通过");
        Window note = awaitWindow("审核销售订单");
        setFirstTextField(note, "A 自审销售");
        ok(note);
        Thread.sleep(900);
        assertEquals("DRAFT", trade.orders().find(orderId).orElseThrow().status());
        snapshot(stage, out.resolve("s03-sales-self-reject.png"));
    }

    private static void approveSalesAsB(Stage stage, TradeServices trade, long orderId, Path out)
            throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售审核");
        cleanSnapshot(stage, out.resolve("s04-sales-approval-b.png"));
        selectFirstRow(stage, "销售", "销售审核");
        clickInTab(stage, "销售", "销售审核", "审核通过");
        Window note = awaitWindow("审核销售订单");
        setFirstTextField(note, "B 销售复核通过");
        ok(note);
        waitFor(() -> "APPROVED".equals(trade.orders().find(orderId).orElseThrow().status()),
                10_000, "B 销售审核未生效");
    }

    private static void shipSalesThreeTimes(Stage stage, TradeServices trade, long orderId,
                                            Path out) throws Exception {
        String[][] quantities = {{"3", "5"}, {"4", "10"}, {"3", "5"}};
        for (int i = 0; i < quantities.length; i++) {
            selectOuter(stage, "销售");
            selectInner(stage, "销售出库");
            selectFirstRow(stage, "销售", "销售出库");
            clickInTab(stage, "销售", "销售出库", "分批出库");
            Window ship = awaitWindow("销售出库 ·");
            setReceiveRows(ship, quantities[i][0], quantities[i][1]);
            snapshot(ship, out.resolve(String.format("s0%d-sales-ship-%d.png", 5 + i, i + 1)));
            ok(ship);
            String expected = i < 2 ? "PARTIAL" : "COMPLETED";
            waitFor(() -> expected.equals(trade.orders().find(orderId).orElseThrow().status()),
                    10_000, "第 " + (i + 1) + " 次销售出库后状态不正确");
        }
    }

    private static void reviewArAndReceipts(Stage stage, TradeServices trade, long orderId,
                                            Path out) throws Exception {
        selectOuter(stage, "往来资金");
        selectInner(stage, "应收");
        cleanSnapshot(stage, out.resolve("s12-ar.png"));
        assertEquals(3, countRows(stage, "往来资金", "应收"));
        assertEquals(34_000L, trade.settlements().sumOpenReceivableBalance());

        selectInner(stage, "收款/核销");
        clickButton(stage, "新增收款");
        Window receipt1 = awaitWindow("新增收款");
        selectCombo(receipt1, "#receiptCustomer", 0);
        selectCombo(receipt1, "#receiptAccount", 0);
        setText(receipt1, "receiptAmount", "200.00");
        setText(receipt1, "receiptNote", "第一笔销售收款");
        snapshot(receipt1, out.resolve("s13-receipt-1.png"));
        ok(receipt1);
        waitFor(() -> trade.settlements().listPayments(null, null, null, 10).size() == 1,
                10_000, "第一笔收款未登记");

        allocate(stage, trade, "90.00", out.resolve("s14-allocation-1.png"));
        allocate(stage, trade, "110.00", out.resolve("s15-allocation-2.png"));
        assertEquals(14_000L, trade.settlements().sumOpenReceivableBalance());

        selectOuter(stage, "往来资金");
        selectInner(stage, "收款/核销");
        clickButton(stage, "新增收款");
        Window receipt2 = awaitWindow("新增收款");
        selectCombo(receipt2, "#receiptCustomer", 0);
        selectCombo(receipt2, "#receiptAccount", 0);
        setText(receipt2, "receiptAmount", "140.00");
        setText(receipt2, "receiptNote", "第二笔销售收款");
        ok(receipt2);
        waitFor(() -> trade.settlements().listPayments(null, null, null, 10).size() == 2,
                10_000, "第二笔收款未登记");
        allocate(stage, trade, "50.00", out.resolve("s16-allocation-3.png"));
        allocate(stage, trade, "90.00", out.resolve("s17-allocation-4.png"));
        assertEquals(0L, trade.settlements().sumOpenReceivableBalance());
        assertEquals(0L, trade.settlements().sumUnallocatedReceipts());
        cleanSnapshot(stage, out.resolve("s18-receipts-closed.png"), "往来资金", "收款/核销");
        selectInner(stage, "应收");
        cleanSnapshot(stage, out.resolve("s19-ar-closed.png"));
        selectFirstRow(stage, "往来资金", "应收");
        clickInTab(stage, "往来资金", "应收", "查看详情");
        Window arDetail = awaitWindow("应收详情");
        snapshot(arDetail, out.resolve("s19b-ar-detail.png"));
        close(arDetail);
        selectInner(stage, "收款/核销");
        selectFirstRow(stage, "往来资金", "收款/核销");
        clickInTab(stage, "往来资金", "收款/核销", "详情");
        Window paymentDetail = awaitWindow("收款详情");
        snapshot(paymentDetail, out.resolve("s19c-payment-detail.png"));
        close(paymentDetail);
    }

    private static void allocate(Stage stage, TradeServices trade, String amount, Path shot)
            throws Exception {
        selectOuter(stage, "往来资金");
        selectInner(stage, "收款/核销");
        selectFirstRow(stage, "往来资金", "收款/核销");
        clickInTab(stage, "往来资金", "收款/核销", "核销");
        Window allocation = awaitWindow("收款核销 ·");
        setText(allocation, "allocationAmount", amount);
        snapshot(allocation, shot);
        ok(allocation);
        Thread.sleep(300);
    }

    private static void salesVisualMatrix(Stage stage, Path out) throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售订单");
        matrixShot(stage, out.resolve("sales-visual-1280x720-light.png"), 1280, 720, false, 1.0);
        matrixShot(stage, out.resolve("sales-visual-1366x768-light.png"), 1366, 768, false, 1.0);
        matrixShot(stage, out.resolve("sales-visual-1440x900-light.png"), 1440, 900, false, 1.0);
        matrixShot(stage, out.resolve("sales-visual-1600x900-light.png"), 1600, 900, false, 1.0);
        matrixShot(stage, out.resolve("sales-visual-1920x1080-light.png"), 1920, 1080, false, 1.0);
        matrixShot(stage, out.resolve("sales-visual-1440x900-dark.png"), 1440, 900, true, 1.0);
        matrixShot(stage, out.resolve("sales-visual-1280x720-scale125.png"), 1280, 720, false, 1.25);
        matrixShot(stage, out.resolve("sales-visual-1280x720-scale150.png"), 1280, 720, false, 1.5);
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0,
                    TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle("");
            stage.setWidth(1440);
            stage.setHeight(900);
        });
    }

    private static void showSalesDetail(Stage stage, Path target) throws Exception {
        selectOuter(stage, "销售");
        selectInner(stage, "销售订单");
        selectFirstRow(stage, "销售", "销售订单");
        clickInTab(stage, "销售", "销售订单", "详情");
        Window detail = awaitWindow("销售订单详情");
        snapshot(detail, target);
        close(detail);
    }

    @Test
    @DisplayName("供应商付款 GUI：应付中心→付款→多单核销→付款流水→往来/对账")
    void supplierPaymentClosureThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-payment-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identity = authentication.identities().get(0).id();
        authentication.initializeCredential(identity, "PIN", "135790".toCharArray());
        AccessContext session = authentication.authenticate(identity,
                "135790".toCharArray());
        services.securitySession().switchTo(session);
        TradeServices trade = TradeServices.create(database);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));

        Stage stage = openShell();
        navigateToTrade(stage);
        bindCurrentIdentity(stage, trade, session);
        createMasterDataThroughGui(stage, trade);
        long op = trade.operators().findByIdentityId(session.identityId()).orElseThrow().id();
        trade.masterDataService().createFundAccount("operator:" + op, "PAY-CASH",
                "付款现金", "CASH", false);
        long ap1 = seedPayable(trade, op, "1000.00");
        long ap2 = seedPayable(trade, op, "500.00");
        clickButton(stage, "刷新");
        Thread.sleep(1200);

        selectOuter(stage, "往来资金");
        selectInner(stage, "应付");
        assertEquals(2, trade.payables().countPayables(null, null, null, null, null));
        assertEquals(2, countRows(stage, "往来资金", "应付"));
        cleanSnapshot(stage, out.resolve("r3-01-ap-center.png"));
        selectFirstRow(stage, "往来资金", "应付");
        clickInTab(stage, "往来资金", "应付", "详情/核销历史");
        Window apDetail = awaitWindow("应付详情");
        snapshot(apDetail, out.resolve("r3-01b-ap-detail.png"));
        close(apDetail);

        createPayment(stage, trade, op, out, "800.00", "第一次付款");
        allocatePayable(stage, trade, "800.00", out.resolve("r3-03-allocate-1.png"));
        assertEquals(20_000L, trade.payables().findPayable(ap1).orElseThrow().balanceMinor());

        createPayment(stage, trade, op, out, "500.00", "第二次付款");
        allocatePayable(stage, trade, "200.00", out.resolve("r3-04-allocate-2.png"));
        allocatePayable(stage, trade, "300.00", out.resolve("r3-05-allocate-3.png"));
        assertEquals(0L, trade.payables().findPayable(ap1).orElseThrow().balanceMinor());
        assertEquals(20_000L, trade.payables().findPayable(ap2).orElseThrow().balanceMinor());
        assertEquals(20_000L, trade.payables().sumOpenPayableBalance());
        assertEquals(0L, trade.payables().sumUnallocatedDisbursements());
        assertEquals(-130_000L, trade.fundLedger().netForAccount(
                trade.masterData().findFundAccountByCode("PAY-CASH").orElseThrow().id()));

        createPayment(stage, trade, op, out, "100.00", "预付款");
        assertEquals(10_000L, trade.payables().sumUnallocatedDisbursements());

        selectOuter(stage, "往来资金");
        selectInner(stage, "资金流水");
        selectCombo(stage, "#fundFlowTypeFilter", 2);
        clickInTab(stage, "往来资金", "资金流水", "查询");
        Thread.sleep(2000);
        cleanSnapshot(stage, out.resolve("r3-06-fund-flow.png"), "往来资金", "资金流水");
        selectFirstRow(stage, "往来资金", "付款/核销");
        clickInTab(stage, "往来资金", "付款/核销", "详情");
        Window paymentDetail = awaitWindow("付款详情");
        snapshot(paymentDetail, out.resolve("r3-05b-payment-detail.png"));
        close(paymentDetail);
        selectOuter(stage, "往来资金");
        selectInner(stage, "资金账户");
        cleanSnapshot(stage, out.resolve("r3-06b-fund-accounts.png"));

        selectOuter(stage, "往来资金");
        selectInner(stage, "往来中心");
        selectCombo(stage, "#partyCenterFilter", 0);
        Thread.sleep(500);
        cleanSnapshot(stage, out.resolve("r3-07-party-center.png"));

        selectOuter(stage, "往来资金");
        selectInner(stage, "对账");
        cleanSnapshot(stage, out.resolve("r3-08-reconciliation.png"));

        assertEquals(3, trade.payables().countDisbursements(null, null,
                null, null, null));
        assertEquals(10_000L, trade.payables().sumUnallocatedDisbursements());
        settlementVisualMatrix(stage, out);
        database.close();
        System.out.println("P4-R3 payment GUI E2E 截图输出：" + out);
    }

    private static void settlementVisualMatrix(Stage stage, Path out) throws Exception {
        selectOuter(stage, "往来资金");
        selectInner(stage, "应付");
        matrixShot(stage, out.resolve("r3-visual-1280x720-light.png"), 1280, 720, false, 1.0);
        matrixShot(stage, out.resolve("r3-visual-1366x768-light.png"), 1366, 768, false, 1.0);
        matrixShot(stage, out.resolve("r3-visual-1440x900-light.png"), 1440, 900, false, 1.0);
        matrixShot(stage, out.resolve("r3-visual-1600x900-light.png"), 1600, 900, false, 1.0);
        matrixShot(stage, out.resolve("r3-visual-1920x1080-light.png"), 1920, 1080, false, 1.0);
        matrixShot(stage, out.resolve("r3-visual-1440x900-dark.png"), 1440, 900, true, 1.0);
        matrixShot(stage, out.resolve("r3-visual-1280x720-scale150.png"), 1280, 720, false, 1.5);
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0,
                    TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle("");
            stage.setWidth(1440);
            stage.setHeight(900);
        });
    }

    private static long seedPayable(TradeServices trade, long operator, String amount)
            throws Exception {
        long supplier = trade.masterData().findPartyByCode("SUP01").orElseThrow().id();
        long warehouse = trade.masterData().findWarehouseByCode("WH01").orElseThrow().id();
        long sku = trade.masterData().findSkuByCode("SKU-A").orElseThrow().id();
        long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
        String key = "PAYABLE-SEED-" + java.util.UUID.randomUUID();
        long doc = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, LocalDate.now(), supplier,
                        warehouse, null, "付款 E2E 备货",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of("1"), UnitPrice.of(amount), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(doc, operator, key + "-submit");
        trade.documentService().approve(doc, operator, key + "-approve");
        trade.documentService().post(doc, operator, key + "-post");
        return trade.payables().findPayableByDocument(doc).orElseThrow().id();
    }

    private static void createPayment(Stage stage, TradeServices trade, long operator,
                                      Path out, String amount, String note) throws Exception {
        selectOuter(stage, "往来资金");
        selectInner(stage, "付款/核销");
        clickButton(stage, "新增付款");
        Window payment = awaitWindow("新增供应商付款");
        selectCombo(payment, "#paymentSupplier", 0);
        selectCombo(payment, "#paymentAccount", 0);
        setText(payment, "paymentAmount", amount);
        setText(payment, "paymentNote", note);
        snapshot(payment, out.resolve("r3-02-payment-" + amount.replace(".", "_") + ".png"));
        ok(payment);
        waitFor(() -> trade.payables().countDisbursements(null,
                null, null, null, null) > 0, 10_000, "付款未登记");
    }

    private static void allocatePayable(Stage stage, TradeServices trade, String amount,
                                        Path shot) throws Exception {
        selectOuter(stage, "往来资金");
        selectInner(stage, "付款/核销");
        selectFirstRow(stage, "往来资金", "付款/核销");
        clickInTab(stage, "往来资金", "付款/核销", "核销应付");
        Window allocation = awaitWindow("付款核销 ·");
        setText(allocation, "payableAllocationAmount", amount);
        snapshot(allocation, shot);
        ok(allocation);
        Thread.sleep(300);
    }

    @Test
    @DisplayName("采购/销售退货 GUI、双身份审核、供应商/客户退款与冲正")
    void returnRefundClosureThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-return-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA,
                "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "退货审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());

        TradeServices trade = TradeServices.create(database);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        AccessContext sessionA = loginThroughUi("我", "135790", out.resolve("r4-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedReturnMasters(trade);
        grantAllInventory(trade, database, opA);
        long purchase = seedPurchaseDoc(trade, opA, "20", "5.00");
        long sale = seedSaleDoc(trade, opA, "10", "10.00");
        seedPaymentAndReceipt(trade, opA, purchase, sale);

        createReturnThroughGui(stageA, trade, true, out, "3.00");
        submitReturnThroughGui(stageA, trade, true);
        assertThrows(BusinessException.class, () -> trade.returnService().approve(
                trade.documents().searchReturns(TradeDocumentSubtype.PURCHASE_RETURN, null, "SUBMITTED", null, null,
                        0, 1).get(0).id(), opA, "self"));
        createReturnThroughGui(stageA, trade, false, out, "3.00");
        submitReturnThroughGui(stageA, trade, false);

        fxRun(stageA::close);
        AccessContext sessionB = loginThroughUi("退货审核B", "246813",
                out.resolve("r4-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        approvePostReturnThroughGui(stageB, trade, true, out);
        approvePostReturnThroughGui(stageB, trade, false, out);

        assertEquals(100_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id()));
        var payables = trade.payables().searchPayables(null, null, null,
                null, null, 0, 10);
        assertEquals(1, payables.size());
        assertEquals(8_500L, payables.get(0).originalAmountMinor());
        var receivables = trade.settlements().searchReceivables(null, null,
                null, null, null, null, null, 0, 10);
        assertEquals(1, receivables.size());
        assertEquals(7_000L, receivables.get(0).originalAmountMinor());

        selectOuter(stageB, "退货退款");
        selectInner(stageB, "退款");
        cleanSnapshot(stageB, out.resolve("r4-refund-center.png"), "退货退款", "退款");
        executeRefundThroughGui(stageB, trade, 1, "10.00", "供应商部分退款", out);
        executeRefundThroughGui(stageB, trade, 0, "30.00", "客户退款", out);
        selectOuter(stageB, "退货退款");
        selectInner(stageB, "退款");
        selectRow(stageB, "退货退款", "退款", 0);
        clickInTab(stageB, "退货退款", "退款", "冲正退款");
        Window reverse = awaitWindow("冲正退款");
        setFirstTextField(reverse, "客户退款冲正");
        ok(reverse);
        Thread.sleep(500);

        var refunds = trade.refunds().searchRefunds(null, null, null, null, null, 0, 10);
        assertEquals(2, refunds.size());
        assertEquals(1, refunds.stream().filter(r -> "SUPPLIER".equals(r.refundType())).count());
        assertEquals(1, refunds.stream().filter(r -> "CUSTOMER".equals(r.refundType())).count());
        assertEquals(500L, refunds.stream().filter(r -> "SUPPLIER".equals(r.refundType()))
                .findFirst().orElseThrow().amountMinor()
                - refunds.stream().filter(r -> "SUPPLIER".equals(r.refundType()))
                        .findFirst().orElseThrow().refundedMinor());
        assertEquals("PENDING", refunds.stream().filter(r -> "CUSTOMER".equals(r.refundType()))
                .findFirst().orElseThrow().status());
        snapshot(stageB, out.resolve("r4-refund-reversed.png"), "退货退款", "退款");

        selectOuter(stageB, "退货退款");
        selectInner(stageB, "采购退货");
        selectRow(stageB, "退货退款", "采购退货", 0);
        clickInTab(stageB, "退货退款", "采购退货", "详情");
        Window purchaseDetail = awaitWindow("采购退货详情");
        snapshot(purchaseDetail, out.resolve("r4-purchase-return-detail.png"));
        close(purchaseDetail);
        selectOuter(stageB, "退货退款");
        selectInner(stageB, "销售退货");
        selectRow(stageB, "退货退款", "销售退货", 0);
        clickInTab(stageB, "退货退款", "销售退货", "详情");
        Window saleDetail = awaitWindow("销售退货详情");
        snapshot(saleDetail, out.resolve("r4-sales-return-detail.png"));
        close(saleDetail);

        selectOuter(stageB, "库存");
        selectInner(stageB, "库存");
        cleanSnapshot(stageB, out.resolve("r4-inventory.png"));
        selectOuter(stageB, "库存");
        selectInner(stageB, "成本");
        cleanSnapshot(stageB, out.resolve("r4-cost.png"));
        selectOuter(stageB, "往来资金");
        selectInner(stageB, "对账");
        cleanSnapshot(stageB, out.resolve("r4-reconciliation.png"));
        returnVisualMatrix(stageB, out);

        fxRun(stageB::close);
        AccessContext reloginA = loginThroughUi("我", "135790", out.resolve("r4-relogin-a.png"));
        services.securitySession().switchTo(reloginA);
        Stage stageC = openShell();
        navigateToTrade(stageC);
        selectOuter(stageC, "退货退款");
        selectInner(stageC, "采购退货");
        Thread.sleep(500);
        snapshot(stageC, out.resolve("r4-return-persisted.png"));
        selectOuter(stageC, "退货退款");
        selectInner(stageC, "销售退货");
        selectRow(stageC, "退货退款", "销售退货", 0);
        clickInTab(stageC, "退货退款", "销售退货", "冲正");
        Window reverseReturn = awaitWindow("冲正退货单");
        setFirstTextField(reverseReturn, "销售退货录错");
        ok(reverseReturn);
        Thread.sleep(700);
        cleanSnapshot(stageC, out.resolve("r4-sales-return-reversed.png"),
                "退货退款", "销售退货");
        fxRun(stageC::close);

        assertEquals("POSTED", trade.documents().searchReturns(TradeDocumentSubtype.PURCHASE_RETURN, null,
                "POSTED", null, null, 0, 1).get(0).status().name());
        assertEquals("VOIDED", trade.documents().searchReturns(TradeDocumentSubtype.SALE_RETURN, null,
                "VOIDED", null, null, 0, 1).get(0).status().name());
        var saleAr = trade.settlements().findReceivableByDocument(sale).orElseThrow();
        assertEquals(10_000L, saleAr.originalAmountMinor());
        assertEquals(10_000L, saleAr.receivedMinor());
        assertEquals(0L, saleAr.returnedMinor());
        assertEquals(70_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id()));
        assertEquals("CANCELLED", trade.refunds().searchRefunds(null, "CUSTOMER",
                null, null, null, 0, 1).get(0).status());
        assertEquals(1_000L, trade.fundLedger().netAll());
        database.close();
        System.out.println("P4-R4 return/refund GUI E2E 截图输出：" + out);
    }

    @Test
    @DisplayName("P4-R4-R1 合并退款、质量处置与冲正真实 GUI 闭环")
    void mergedRefundQualityClosureThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-r1-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA,
                "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "R1审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());

        TradeServices trade = TradeServices.create(database);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        AccessContext sessionA = loginThroughUi("我", "135790", out.resolve("r1-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedReturnMasters(trade);
        long qcWarehouse = trade.masterData().insertWarehouse(new Warehouse(0, "RET-QC",
                "退货待检仓", null, null, null, false, "ACTIVE"));
        long damageWarehouse = trade.masterData().insertWarehouse(new Warehouse(0, "RET-DM",
                "退货破损仓", null, null, null, false, "ACTIVE"));
        grantAllInventory(trade, database, opA);
        long purchase = seedPurchaseDoc(trade, opA, "20", "5.00");
        long sale = seedSaleDoc(trade, opA, "10", "10.00");
        seedPaymentAndReceipt(trade, opA, purchase, sale);

        createReturnThroughGui(stageA, trade, true, out, "2.00");
        submitReturnRow(stageA, true, 0);
        createReturnThroughGui(stageA, trade, true, out, "3.00");
        submitReturnRow(stageA, true, 0);
        createSaleReturnPendingThroughGui(stageA, out, "2.00", "RET-QC");
        submitReturnRow(stageA, false, 0);
        createSaleReturnPendingThroughGui(stageA, out, "3.00", "RET-QC");
        submitReturnRow(stageA, false, 0);

        fxRun(stageA::close);
        AccessContext sessionB = loginThroughUi("R1审核B", "246813",
                out.resolve("r1-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);

        approvePostReturnRow(stageB, true, 0);
        approvePostReturnRow(stageB, true, 1);
        approvePostReturnRow(stageB, false, 0);
        approvePostReturnRow(stageB, false, 1);
        selectOuter(stageB, "退货退款");
        selectInner(stageB, "采购退货");
        cleanSnapshot(stageB, out.resolve("r1-purchase-returns-posted.png"),
                "退货退款", "采购退货");
        selectOuter(stageB, "退货退款");
        selectInner(stageB, "销售退货");
        cleanSnapshot(stageB, out.resolve("r1-sales-returns-posted.png"),
                "退货退款", "销售退货");

        inspectQualityThroughGui(stageB, 0, "质检通过", "质检通过", null,
                "外观合格", out);
        inspectQualityThroughGui(stageB, 1, "标记破损", "破损", "RET-DM",
                "外箱破损", out);
        cleanSnapshot(stageB, out.resolve("r1-quality-records.png"),
                "退货退款", "质量处置");
        mergedRefundThroughGui(stageB, true, 2, 3, "10.00", "10.00", out);
        mergedRefundThroughGui(stageB, false, 0, 1, "20.00", "20.00", out);
        cleanSnapshot(stageB, out.resolve("r1-refund-payments.png"),
                "退货退款", "退款单");

        var payments = trade.refundPayments().searchPayments(null, null, null,
                null, null, 0, 20);
        assertEquals(2, payments.size());
        var supplierPayment = payments.stream().filter(p -> "SUPPLIER".equals(p.refundType()))
                .findFirst().orElseThrow();
        var customerPayment = payments.stream().filter(p -> "CUSTOMER".equals(p.refundType()))
                .findFirst().orElseThrow();
        assertEquals(2_000L, supplierPayment.totalAmountMinor());
        assertEquals(4_000L, customerPayment.totalAmountMinor());
        assertEquals(2, trade.refundPayments().allocations(supplierPayment.id()).size());
        assertEquals(2, trade.refundPayments().allocations(customerPayment.id()).size());
        assertEquals(70_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id()));
        assertEquals(30_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                damageWarehouse));
        assertEquals(0L, trade.stock().balance(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                qcWarehouse));
        assertEquals(3_500L, com.billing.support.CostEngineFixture.from(database).pool(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id())
                .orElseThrow().amountMinor());
        assertEquals(1_500L, com.billing.support.CostEngineFixture.from(database).pool(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                damageWarehouse).orElseThrow().amountMinor());
        assertEquals(-2_000L, trade.fundLedger().netAll());
        var ap = trade.payables().findPayableByDocument(purchase).orElseThrow();
        assertEquals(7_500L, ap.originalAmountMinor());
        assertEquals(7_500L, ap.paidMinor());
        var ar = trade.settlements().findReceivableByDocument(sale).orElseThrow();
        assertEquals(5_000L, ar.originalAmountMinor());
        assertEquals(5_000L, ar.receivedMinor());

        selectOuter(stageB, "退货退款");
        selectInner(stageB, "退款单");
        selectRow(stageB, "退货退款", "退款单", 0);
        clickInTab(stageB, "退货退款", "退款单", "冲正退款单");
        Window reverseCustomer = awaitWindow("冲正退款单");
        setFirstTextField(reverseCustomer, "客户合并退款冲正");
        ok(reverseCustomer);
        Thread.sleep(700);
        assertEquals("VOID", trade.refundPayments().findPayment(
                customerPayment.id()).orElseThrow().status());
        assertEquals(2_000L, trade.fundLedger().netAll());

        selectOuter(stageB, "退货退款");
        selectInner(stageB, "退款单");
        selectRow(stageB, "退货退款", "退款单", 1);
        clickInTab(stageB, "退货退款", "退款单", "冲正退款单");
        Window reverseSupplier = awaitWindow("冲正退款单");
        setFirstTextField(reverseSupplier, "供应商合并退款冲正");
        ok(reverseSupplier);
        Thread.sleep(700);
        assertEquals("VOID", trade.refundPayments().findPayment(
                supplierPayment.id()).orElseThrow().status());
        assertEquals(0L, trade.fundLedger().netAll());

        var saleReturns = trade.documents().searchReturns(TradeDocumentSubtype.SALE_RETURN, null, "POSTED",
                null, null, 0, 10);
        assertThrows(BusinessException.class, () -> trade.returnService().voidPosted(
                saleReturns.get(0).id(), opA, "质检后不能直接冲正", key("sale-void-blocked")));
        var purchaseReturns = trade.documents().searchReturns(TradeDocumentSubtype.PURCHASE_RETURN, null, "POSTED",
                null, null, 0, 10);
        long voidedReturn = purchaseReturns.get(0).id();
        trade.returnService().voidPosted(voidedReturn, opA, "合并退款冲正后退货冲正",
                key("purchase-void"));
        assertEquals("VOIDED", trade.documents().find(voidedReturn).orElseThrow().status().name());
        assertEquals(100_000L, trade.stock().balance(
                trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id(),
                trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id()));
        var restoredAp = trade.payables().findPayableByDocument(purchase).orElseThrow();
        assertEquals(9_000L, restoredAp.originalAmountMinor());
        assertEquals(9_000L, restoredAp.paidMinor());

        selectOuter(stageB, "库存");
        selectInner(stageB, "库存");
        cleanSnapshot(stageB, out.resolve("r1-inventory.png"));
        selectOuter(stageB, "库存");
        selectInner(stageB, "成本");
        cleanSnapshot(stageB, out.resolve("r1-cost.png"));
        selectOuter(stageB, "往来资金");
        selectInner(stageB, "对账");
        cleanSnapshot(stageB, out.resolve("r1-reconciliation.png"));
        r1VisualMatrix(stageB, out);
        fxRun(stageB::close);
        database.close();
        System.out.println("P4-R4-R1 合并退款/质检 GUI E2E 截图输出：" + out);
    }

    @Test
    @DisplayName("P4-R4-R1 退货/退款 45+45+45+45 真实 GUI 分页")
    void returnRefundPaginationThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-r1-page-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA,
                "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "分页审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        TradeServices trade = TradeServices.create(database);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        long seedOp = trade.operators().insert("PAGE-OP", "分页造数", null);
        long seedAud = trade.operators().insert("PAGE-AUD", "分页审核", null);
        for (long op : List.of(seedOp, seedAud)) {
            for (var module : com.billing.trade.security.TradeModule.values()) {
                for (var operation : com.billing.trade.security.TradeOperation.values()) {
                    trade.operators().grant(op, module, operation, true);
                }
            }
        }
        long purchase = seedPurchaseDoc(trade, seedOp, "100", "1.00");
        long sale = seedSaleDoc(trade, seedOp, "50", "1.00");
        seedPaymentAndReceipt(trade, seedOp, purchase, sale, "100.00", "50.00");
        long purchaseLine = trade.documents().lines(purchase).get(0).id();
        long saleLine = trade.documents().lines(sale).get(0).id();
        for (int i = 0; i < 45; i++) {
            long id = trade.returnService().createPurchaseReturn(seedOp, purchase,
                    LocalDate.now(), "分页采购退货", List.of(new TradeReturnService.ReturnLine(
                            purchaseLine, Quantity.of("1"))), key("page-pret"));
            trade.returnService().submit(id, seedOp, key("page-ps"));
            trade.returnService().approve(id, seedAud, key("page-pa"));
            trade.returnService().post(id, seedOp, key("page-pp"));
        }
        for (int i = 0; i < 45; i++) {
            long id = trade.returnService().createSaleReturn(seedOp, sale, LocalDate.now(),
                    "分页销售退货", List.of(new TradeReturnService.ReturnLine(
                            saleLine, Quantity.of("1"))), key("page-sret"));
            trade.returnService().submit(id, seedOp, key("page-ss"));
            trade.returnService().approve(id, seedAud, key("page-sa"));
            trade.returnService().post(id, seedOp, key("page-sp"));
        }
        long supplier = trade.masterData().findPartyByCode("RET-SUP").orElseThrow().id();
        long customer = trade.masterData().findPartyByCode("RET-CUS").orElseThrow().id();
        long fund = trade.masterData().findFundAccountByCode("RET-CASH").orElseThrow().id();
        var supplierObligations = trade.refunds().openObligations(supplier,
                "SUPPLIER");
        assertEquals(45, supplierObligations.size());
        for (var obligation : supplierObligations) {
            trade.refundService().createMergedRefund(seedOp, "SUPPLIER", supplier, fund,
                    LocalDate.now(), "分页供应商退款",
                    List.of(new TradeRefundService.AllocationLine(obligation.id(),
                            TradeAmount.ofYuan("1.00"))), key("page-sup-ref"));
        }
        var customerObligations = trade.refunds().openObligations(customer,
                "CUSTOMER");
        assertEquals(45, customerObligations.size());
        for (var obligation : customerObligations) {
            trade.refundService().createMergedRefund(seedOp, "CUSTOMER", customer, fund,
                    LocalDate.now(), "分页客户退款",
                    List.of(new TradeRefundService.AllocationLine(obligation.id(),
                            TradeAmount.ofYuan("1.00"))), key("page-cus-ref"));
        }
        assertEquals(90, trade.refundPayments().countPayments(null, null, null,
                null, null));

        AccessContext sessionA = loginThroughUi("我", "135790", out.resolve("r1-page-login.png"));
        services.securitySession().switchTo(sessionA);
        Stage stage = openShell();
        navigateToTrade(stage);
        bindCurrentIdentity(stage, trade, sessionA);

        selectOuter(stage, "退货退款"); selectInner(stage, "采购退货");
        assertEquals(20, countRows(stage, "退货退款", "采购退货"));
        assertTrue(pageLabel(stage, "退货退款", "采购退货").contains("共 45 张"));
        clickInTab(stage, "退货退款", "采购退货", "下一页");
        Thread.sleep(400);
        assertEquals(20, countRows(stage, "退货退款", "采购退货"));
        clickInTab(stage, "退货退款", "采购退货", "下一页");
        Thread.sleep(400);
        assertEquals(5, countRows(stage, "退货退款", "采购退货"));
        cleanSnapshot(stage, out.resolve("r1-page-purchase-last.png"),
                "退货退款", "采购退货");
        jumpToPage(stage, "退货退款", "采购退货", "2");
        assertEquals(20, countRows(stage, "退货退款", "采购退货"));
        selectPageSize(stage, "退货退款", "采购退货", 50);
        Thread.sleep(400);
        assertEquals(45, countRows(stage, "退货退款", "采购退货"));
        selectStatusFilter(stage, "退货退款", "采购退货", "DRAFT");
        Thread.sleep(400);
        assertEquals(0, countRows(stage, "退货退款", "采购退货"));
        clickInTab(stage, "退货退款", "采购退货", "清空筛选");
        Thread.sleep(400);
        assertEquals(45, countRows(stage, "退货退款", "采购退货"));

        selectOuter(stage, "退货退款"); selectInner(stage, "销售退货");
        assertEquals(20, countRows(stage, "退货退款", "销售退货"));
        jumpToPage(stage, "退货退款", "销售退货", "2");
        assertEquals(20, countRows(stage, "退货退款", "销售退货"));
        jumpToPage(stage, "退货退款", "销售退货", "3");
        assertEquals(5, countRows(stage, "退货退款", "销售退货"));

        selectOuter(stage, "退货退款"); selectInner(stage, "退款");
        assertEquals(20, countRows(stage, "退货退款", "退款"));
        jumpToPage(stage, "退货退款", "退款", "3");
        assertEquals(20, countRows(stage, "退货退款", "退款"));
        jumpToPage(stage, "退货退款", "退款", "5");
        assertEquals(10, countRows(stage, "退货退款", "退款"));

        selectOuter(stage, "退货退款"); selectInner(stage, "退款单");
        assertEquals(20, countRows(stage, "退货退款", "退款单"));
        jumpToPage(stage, "退货退款", "退款单", "3");
        assertEquals(20, countRows(stage, "退货退款", "退款单"));
        jumpToPage(stage, "退货退款", "退款单", "5");
        assertEquals(10, countRows(stage, "退货退款", "退款单"));
        cleanSnapshot(stage, out.resolve("r1-page-refund-payment-last.png"),
                "退货退款", "退款单");

        selectOuter(stage, "退货退款"); selectInner(stage, "质量处置");
        assertEquals(20, countRows(stage, "退货退款", "质量处置"));
        jumpToPage(stage, "退货退款", "质量处置", "2");
        assertEquals(20, countRows(stage, "退货退款", "质量处置"));
        jumpToPage(stage, "退货退款", "质量处置", "3");
        assertEquals(5, countRows(stage, "退货退款", "质量处置"));
        cleanSnapshot(stage, out.resolve("r1-page-quality-last.png"),
                "退货退款", "质量处置");
        fxRun(stage::close);
        database.close();
        System.out.println("P4-R4-R1 分页 GUI E2E 截图输出：" + out);
    }

    @Test
    @DisplayName("P4-R4-R1 10000 笔资金流水 GUI 首开/翻页性能")
    void fundFlowPerformanceThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-r1-fund-gui-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA,
                "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        TradeServices trade = TradeServices.create(database);
        seedReturnMasters(trade);
        long seedOp = trade.operators().insert("FUND-GUI-OP", "资金性能造数", null);
        long party = trade.masterData().findPartyByCode("RET-CUS").orElseThrow().id();
        long fund = trade.masterData().findFundAccountByCode("RET-CASH").orElseThrow().id();
        String event = trade.audit().beginEvent("operator:" + seedOp, "perf.seed",
                "trade.perf", "FUND_GUI", "10000", null, null,
                java.util.Map.of("kind", "fund-gui")).value();
        seedFundEntries(database, 10_000, party, fund, seedOp, event);

        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r1-fund-perf-login.png"));
        services.securitySession().switchTo(sessionA);
        Stage stage = openShell();
        navigateToTrade(stage);
        long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        long t0 = System.nanoTime();
        bindCurrentIdentity(stage, trade, sessionA);
        long openMs = (System.nanoTime() - t0) / 1_000_000;
        long heapAfter = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        t0 = System.nanoTime();
        selectOuter(stage, "往来资金");
        selectInner(stage, "资金流水");
        long tabMs = (System.nanoTime() - t0) / 1_000_000;
        assertEquals(20, countRows(stage, "往来资金", "资金流水"));
        cleanSnapshot(stage, out.resolve("r1-fund-flow-10000.png"),
                "往来资金", "资金流水");
        System.out.printf("PERF_GUI_FUND rows=10000 openMs=%d tabMs=%d heapDeltaBytes=%d%n",
                openMs, tabMs, heapAfter - heapBefore);
        fxRun(stage::close);
        database.close();
    }

    private static void seedFundEntries(Database database, int count, long party, long fund,
                                        long operator, String event) {
        database.transactions().inTransaction(() -> {
            String now = "2026-11-07 12:00:00";
            try (java.sql.PreparedStatement payment = database.connections().writeConnection()
                    .prepareStatement("INSERT INTO biz_payment(payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,0,'OPEN',?,?,?,?,?)");
                 java.sql.PreparedStatement ledger = database.connections().writeConnection()
                    .prepareStatement("INSERT INTO biz_fund_ledger(fund_account_id,direction,amount_minor,payment_id,business_event_id,created_at) VALUES(?, 'IN',?,?,?,?)");
                 java.sql.PreparedStatement last = database.connections().writeConnection()
                    .prepareStatement("SELECT last_insert_rowid()")) {
                for (int i = 0; i < count; i++) {
                    payment.setString(1, "FUND-GUI-" + i);
                    payment.setLong(2, party);
                    payment.setLong(3, fund);
                    payment.setLong(4, 100);
                    payment.setString(5, "2026-11-07");
                    payment.setLong(6, operator);
                    payment.setString(7, event);
                    payment.setString(8, now);
                    payment.setString(9, now);
                    payment.executeUpdate();
                    long paymentId;
                    try (java.sql.ResultSet rs = last.executeQuery()) {
                        paymentId = rs.next() ? rs.getLong(1) : 0L;
                    }
                    ledger.setLong(1, fund);
                    ledger.setLong(2, 100);
                    ledger.setLong(3, paymentId);
                    ledger.setString(4, event);
                    ledger.setString(5, now);
                    ledger.executeUpdate();
                }
            } catch (Exception e) {
                throw new IllegalStateException("GUI 资金流水性能数据准备失败", e);
            }
            return null;
        });
    }

    private static void r1VisualMatrix(Stage stage, Path out) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, "退款单");
        matrixAndTable(stage, out.resolve("r1-visual-1280x720-refund-150.png"),
                1280, 720, false, 1.5);
        matrixAndTable(stage, out.resolve("r1-visual-1440x900-refund-150.png"),
                1440, 900, false, 1.5);
        matrixAndTable(stage, out.resolve("r1-visual-1920x1080-refund-150.png"),
                1920, 1080, false, 1.5);
        selectOuter(stage, "退货退款");
        selectInner(stage, "质量处置");
        matrixAndTable(stage, out.resolve("r1-visual-1280x720-quality-150.png"),
                1280, 720, false, 1.5);
        matrixAndTable(stage, out.resolve("r1-visual-1440x900-quality-150.png"),
                1440, 900, false, 1.5);
        matrixAndTable(stage, out.resolve("r1-visual-1920x1080-quality-150.png"),
                1920, 1080, false, 1.5);
        fxRun(() -> {
            stage.setWidth(1440);
            stage.setHeight(900);
        });
        selectOuter(stage, "退货退款");
        selectInner(stage, "质量处置");
        selectRow(stage, "退货退款", "质量处置", 0);
        clickInTab(stage, "退货退款", "质量处置", "详情");
        Window qualityDetail = awaitWindow("质量详情");
        snapshot(qualityDetail, out.resolve("r1-quality-detail-150.png"));
        close(qualityDetail);
        selectOuter(stage, "退货退款");
        selectInner(stage, "退款单");
        selectRow(stage, "退货退款", "退款单", 0);
        clickInTab(stage, "退货退款", "退款单", "详情");
        Window paymentDetail = awaitWindow("退款单详情");
        snapshot(paymentDetail, out.resolve("r1-refund-payment-detail-150.png"));
        close(paymentDetail);
        selectOuter(stage, "退货退款");
        selectInner(stage, "采购退货");
        scrollTradePage(stage, 1);
        snapshot(stage, out.resolve("r1-visual-1440x900-purchase-150-table.png"));
        selectOuter(stage, "退货退款");
        selectInner(stage, "销售退货");
        scrollTradePage(stage, 1);
        snapshot(stage, out.resolve("r1-visual-1440x900-sales-150-table.png"));
        selectOuter(stage, "往来资金");
        selectInner(stage, "资金流水");
        scrollTradePage(stage, 1);
        snapshot(stage, out.resolve("r1-visual-1440x900-fund-150-table.png"));
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0,
                    TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle("");
            stage.setWidth(1440);
            stage.setHeight(900);
        });
    }

    @Test
    @DisplayName("P4-R5 多仓库调拨真实 GUI：部分调出/调入与在途")
    void transferPartialThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);

        Path home = Files.createTempDirectory("billing-r5-transfer-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "库存审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        long target = trade.masterData().insertWarehouse(new Warehouse(0, "RET-WH2",
                "调拨分仓", null, null, null, false, "ACTIVE"));
        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r5-transfer-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedPurchaseDoc(trade, opA, "20", "5.00");

        selectOuter(stageA, "库存");
        selectInner(stageA, "调拨");
        clickButton(stageA, "新建调拨");
        Window create = awaitWindow("新建仓库调拨");
        selectComboByCode(create, "transferSource", "RET-WH");
        selectComboByCode(create, "transferTarget", "RET-WH2");
        setText(create, "inventoryQty", "5");
        snapshot(create, out.resolve("r5-transfer-new.png"));
        ok(create);
        selectOuter(stageA, "库存");
        selectInner(stageA, "调拨");
        selectRow(stageA, "库存", "调拨", 0);
        clickInTab(stageA, "库存", "调拨", "提交");
        Thread.sleep(500);
        fxRun(stageA::close);

        AccessContext sessionB = loginThroughUi("库存审核B", "246813",
                out.resolve("r5-transfer-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        selectOuter(stageB, "库存");
        selectInner(stageB, "调拨");
        selectRow(stageB, "库存", "调拨", 0);
        clickInTab(stageB, "库存", "调拨", "审核");
        Thread.sleep(700);
        moveTransferThroughGui(stageB, "调出", "2", out, "r5-transfer-ship-2.png");
        moveTransferThroughGui(stageB, "调入", "2", out, "r5-transfer-receive-2.png");
        moveTransferThroughGui(stageB, "调出", "3", out, "r5-transfer-ship-3.png");
        moveTransferThroughGui(stageB, "调入", "3", out, "r5-transfer-receive-3.png");
        selectOuter(stageB, "库存");
        selectInner(stageB, "调拨");
        cleanSnapshot(stageB, out.resolve("r5-transfer-completed.png"), "库存", "调拨");
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long source = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        assertEquals(150_000L, trade.stock().balance(sku, source));
        assertEquals(50_000L, trade.stock().balance(sku, target));
        assertEquals(0L, trade.stock().balance(sku,
                trade.masterData().findWarehouseByCode("SYS-TRANSIT").orElseThrow().id()));
        assertEquals(7_500L, com.billing.support.CostEngineFixture.from(database).pool(sku, source).orElseThrow()
                .amountMinor());
        assertEquals(2_500L, com.billing.support.CostEngineFixture.from(database).pool(sku, target).orElseThrow()
                .amountMinor());
        assertEquals("POSTED", trade.inventoryOperationService().search(
                trade.operators().findByIdentityId(sessionB.identityId()).orElseThrow().id(),
                TradeDocumentType.TRANSFER, "POSTED", true, 0, 1).get(0).status().name());
        fxRun(stageB::close);
        database.close();
    }

    @Test
    @DisplayName("E2E-02 盘点：新建/提交/独立审核/过账，快照与库存结果真实落库")
    void stocktakeThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-r5-stocktake-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "盘点审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r5-stocktake-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedPurchaseDoc(trade, opA, "20", "5.00");
        selectOuter(stageA, "库存");
        selectInner(stageA, "盘点");
        clickButton(stageA, "新建盘点");
        Window create = awaitWindow("新建库存盘点");
        selectComboByCode(create, "stocktakeWarehouse", "RET-WH");
        setText(create, "inventoryQty", "18");
        setText(create, "inventoryReason", "GUI 盘点盘亏");
        snapshot(create, out.resolve("r5-stocktake-new.png"));
        ok(create);
        Thread.sleep(700);
        selectOuter(stageA, "库存");
        selectInner(stageA, "盘点");
        selectRow(stageA, "库存", "盘点", 0);
        clickInTab(stageA, "库存", "盘点", "提交");
        Thread.sleep(500);
        fxRun(stageA::close);

        AccessContext sessionB = loginThroughUi("盘点审核B", "246813",
                out.resolve("r5-stocktake-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        long opB = trade.operators().findByIdentityId(sessionB.identityId()).orElseThrow().id();
        selectOuter(stageB, "库存");
        selectInner(stageB, "盘点");
        selectRow(stageB, "库存", "盘点", 0);
        clickInTab(stageB, "库存", "盘点", "审核");
        Thread.sleep(700);
        selectRow(stageB, "库存", "盘点", 0);
        clickInTab(stageB, "库存", "盘点", "过账");
        Thread.sleep(900);
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long wh = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        assertEquals(180_000L, trade.stock().balance(sku, wh));
        var documents = trade.inventoryOperationService().search(opB,
                TradeDocumentType.STOCKTAKE, "POSTED", false, 0, 10);
        assertEquals(1, documents.size());
        assertEquals("POSTED", documents.get(0).status().name());
        cleanSnapshot(stageB, out.resolve("r5-stocktake-posted.png"), "库存", "盘点");
        fxRun(stageB::close);
        database.close();
    }

    @Test
    @DisplayName("E2E-03 普通报损：新建/提交/审核/过账/二次确认冲正")
    void scrapAndReversalThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-r5-scrap-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "报损审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r5-scrap-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedPurchaseDoc(trade, opA, "20", "5.00");
        selectOuter(stageA, "库存");
        selectInner(stageA, "报损");
        clickButton(stageA, "新建报损");
        Window create = awaitWindow("新建库存报损");
        selectComboByCode(create, "scrapWarehouse", "RET-WH");
        setText(create, "inventoryQty", "2");
        setText(create, "inventoryReason", "GUI 普通报损");
        snapshot(create, out.resolve("r5-scrap-new.png"));
        ok(create);
        Thread.sleep(600);
        selectOuter(stageA, "库存");
        selectInner(stageA, "报损");
        selectRow(stageA, "库存", "报损", 0);
        clickInTab(stageA, "库存", "报损", "提交");
        Thread.sleep(500);
        fxRun(stageA::close);

        AccessContext sessionB = loginThroughUi("报损审核B", "246813",
                out.resolve("r5-scrap-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        long opB = trade.operators().findByIdentityId(sessionB.identityId()).orElseThrow().id();
        selectOuter(stageB, "库存");
        selectInner(stageB, "报损");
        selectRow(stageB, "库存", "报损", 0);
        clickInTab(stageB, "库存", "报损", "审核");
        Thread.sleep(700);
        selectRow(stageB, "库存", "报损", 0);
        clickInTab(stageB, "库存", "报损", "过账");
        Thread.sleep(900);
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long wh = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        assertEquals(180_000L, trade.stock().balance(sku, wh));
        var docs = trade.inventoryOperationService().search(opB, TradeDocumentType.DAMAGE,
                "POSTED", false, 0, 10);
        assertEquals(1, docs.size());
        long docId = docs.get(0).id();
        cleanSnapshot(stageB, out.resolve("r5-scrap-posted.png"), "库存", "报损");
        selectRow(stageB, "库存", "报损", 0);
        clickInTab(stageB, "库存", "报损", "冲正");
        Window reverse = awaitWindow("报损冲正二次确认");
        setText(reverse, "scrapReverseReason", "GUI 冲正验证");
        selectCheckBox(reverse, "scrapReverseConfirm");
        snapshot(reverse, out.resolve("r5-scrap-reverse-confirm.png"));
        ok(reverse);
        Thread.sleep(900);
        assertEquals(200_000L, trade.stock().balance(sku, wh));
        assertEquals("VOIDED", trade.documents().find(docId).orElseThrow().status().name());
        assertEquals(1, trade.inventoryOperationService().moves(opB, docId).size(),
                "冲正必须保留原移动事实，不得物理删除");
        cleanSnapshot(stageB, out.resolve("r5-scrap-reversed.png"), "库存", "报损");
        fxRun(stageB::close);
        database.close();
    }

    @Test
    @DisplayName("E2E-05 内部领料：部分发料 2+2 与完成")
    void materialIssueThroughRealWindows() throws Exception {
        materialThroughRealWindows(false);
    }

    @Test
    @DisplayName("E2E-06 领料退回：部分退料恢复库存与成本")
    void materialReturnThroughRealWindows() throws Exception {
        materialThroughRealWindows(true);
    }

    private void materialThroughRealWindows(boolean withReturn) throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-r5-material-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "领料审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r5-material-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        bindCurrentIdentity(stageA, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedPurchaseDoc(trade, opA, "20", "5.00");
        selectOuter(stageA, "库存");
        selectInner(stageA, "领料");
        clickButton(stageA, "新建领料");
        Window create = awaitWindow("新建内部领料");
        selectComboByCode(create, "materialWarehouse", "RET-WH");
        setText(create, "inventoryQty", "4");
        setText(create, "inventoryDepartment", "生产部");
        setText(create, "inventoryProject", "P4-R5");
        setText(create, "inventoryPurpose", "GUI 领料");
        snapshot(create, out.resolve("r5-material-new.png"));
        ok(create);
        Thread.sleep(600);
        selectOuter(stageA, "库存");
        selectInner(stageA, "领料");
        selectRow(stageA, "库存", "领料", 0);
        clickInTab(stageA, "库存", "领料", "提交");
        Thread.sleep(500);
        fxRun(stageA::close);

        AccessContext sessionB = loginThroughUi("领料审核B", "246813",
                out.resolve("r5-material-login-b.png"));
        services.securitySession().switchTo(sessionB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        bindCurrentIdentity(stageB, trade, sessionB);
        long opB = trade.operators().findByIdentityId(sessionB.identityId()).orElseThrow().id();
        selectOuter(stageB, "库存");
        selectInner(stageB, "领料");
        selectRow(stageB, "库存", "领料", 0);
        clickInTab(stageB, "库存", "领料", "审核");
        Thread.sleep(700);
        if (withReturn) {
            moveMaterialThroughGui(stageB, "发料", "2", null, out, "r5-material-issue-2.png");
            moveMaterialThroughGui(stageB, "发料", "1", null, out, "r5-material-issue-1.png");
            moveMaterialThroughGui(stageB, "退料", "1", "未使用退回", out,
                    "r5-material-return-1.png");
            moveMaterialThroughGui(stageB, "发料", "1", null, out,
                    "r5-material-issue-final.png");
        } else {
            moveMaterialThroughGui(stageB, "发料", "2", null, out, "r5-material-issue-2.png");
            moveMaterialThroughGui(stageB, "发料", "2", null, out,
                    "r5-material-issue-final.png");
        }
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long wh = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        assertEquals(withReturn ? 170_000L : 160_000L, trade.stock().balance(sku, wh));
        var docs = trade.inventoryOperationService().search(opB,
                TradeDocumentType.MATERIAL_ISSUE, "POSTED", false, 0, 10);
        assertEquals(1, docs.size());
        var moves = trade.inventoryOperationService().moves(opB, docs.get(0).id());
        assertEquals(withReturn ? 3 : 2,
                moves.stream().filter(m -> "ISSUE".equals(m.moveType())).count());
        assertEquals(withReturn ? 1 : 0,
                moves.stream().filter(m -> "RETURN".equals(m.moveType())).count());
        if (withReturn) {
            var returned = moves.stream().filter(m -> "RETURN".equals(m.moveType()))
                    .findFirst().orElseThrow();
            assertTrue(returned.costMinor() > 0, "退料移动必须记录真实成本");
        }
        cleanSnapshot(stageB, out.resolve("r5-material-completed.png"), "库存", "领料");
        fxRun(stageB::close);
        database.close();
    }

    private static void moveMaterialThroughGui(Stage stage, String action, String quantity,
                                               String reason, Path out, String screenshot)
            throws Exception {
        selectOuter(stage, "库存");
        selectInner(stage, "领料");
        selectRow(stage, "库存", "领料", 0);
        clickInTab(stage, "库存", "领料", action);
        Window dialog = awaitWindow("发料".equals(action) ? "仓库发料" : "领料退回");
        setText(dialog, "inventoryQty", quantity);
        if (reason != null) setText(dialog, "inventoryReason", reason);
        snapshot(dialog, out.resolve(screenshot));
        ok(dialog);
        Thread.sleep(700);
    }

    @Test
    @DisplayName("E2E-04 质量部分报损：3+2+5 累计、独立审核/过账、剩余量归零")
    void qualityPartialScrapThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-r5-quality-scrap-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        long identityB = services.familyCollaborationService().createMember(bootstrapA,
                "质量审核B", FamilyRole.ADMIN);
        authentication.initializeCredential(identityB, "PIN", "246813".toCharArray());
        AccessContext seedB = authentication.authenticate(identityB, "246813".toCharArray());
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        long damageWh = trade.masterData().insertWarehouse(
                new com.billing.trade.domain.Warehouse(0, "RET-DM", "质量破损仓",
                        null, null, null, false, "ACTIVE"));
        long opBSeed = trade.operators().insert("RET-QA-B", "质量审核B", identityB);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(opBSeed, module, operation, true);
            }
        }
        grantAllInventory(trade, database, opBSeed);
        AccessContext sessionA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(sessionA);
        long opA = trade.operators().insert("RET-QA-A", "质量制单A", identityA);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(opA, module, operation, true);
            }
        }
        grantAllInventory(trade, database, opA);
        seedPurchaseDoc(trade, opA, "20", "5.00");
        long sale = seedSaleDoc(trade, opA, "10", "10.00");
        long saleLine = trade.documents().lines(sale).get(0).id();
        String key = "RET-QS-" + java.util.UUID.randomUUID();
        long returned = trade.returnService().createSaleReturn(opA, sale, LocalDate.now(),
                "damage", TradeReturnService.QualityDisposition.DAMAGED, damageWh,
                List.of(new TradeReturnService.ReturnLine(saleLine, Quantity.of("10"))),
                key);
        trade.returnService().submit(returned, opA, key + "-s");
        services.securitySession().switchTo(seedB);
        trade.returnService().approve(returned, opBSeed, key + "-a");
        services.securitySession().switchTo(sessionA);
        trade.returnService().post(returned, opA, key + "-p");
        var authorizedQuality = trade.qualityService().search(opA, null, null, null, null, 0, 10);
        assertEquals(1, authorizedQuality.size());
        long qualityId = authorizedQuality.get(0).id();
        assertEquals(100_000L, trade.qualityService().find(opA, qualityId).quantityScaled());

        AccessContext loginA = loginThroughUi("我", "135790",
                out.resolve("r5-quality-scrap-login-a.png"));
        services.securitySession().switchTo(loginA);
        Stage stageA = openShell();
        navigateToTrade(stageA);
        selectOuter(stageA, "退货退款");
        selectInner(stageA, "质量处置");
        selectRow(stageA, "退货退款", "质量处置", 0);
        createQualityScrapThroughGui(stageA, "3", out, "r5-quality-scrap-3.png");
        selectOuter(stageA, "退货退款");
        selectInner(stageA, "质量处置");
        selectRow(stageA, "退货退款", "质量处置", 0);
        createQualityScrapThroughGui(stageA, "2", out, "r5-quality-scrap-2.png");
        selectOuter(stageA, "退货退款");
        selectInner(stageA, "质量处置");
        selectRow(stageA, "退货退款", "质量处置", 0);
        createQualityScrapThroughGui(stageA, "5", out, "r5-quality-scrap-5.png");
        assertEquals(0L, trade.inventoryOperationService().qualityScrapRemaining(opA, qualityId));
        fxRun(stageA::close);

        AccessContext loginB = loginThroughUi("质量审核B", "246813",
                out.resolve("r5-quality-scrap-login-b.png"));
        services.securitySession().switchTo(loginB);
        Stage stageB = openShell();
        navigateToTrade(stageB);
        long opB = trade.operators().findByIdentityId(loginB.identityId()).orElseThrow().id();

        selectOuter(stageB, "库存");
        selectInner(stageB, "报损");
        for (int row : new int[]{2, 1, 0}) {
            selectRow(stageB, "库存", "报损", row);
            clickInTab(stageB, "库存", "报损", "审核");
            Thread.sleep(500);
            selectRow(stageB, "库存", "报损", row);
            clickInTab(stageB, "库存", "报损", "过账");
            Thread.sleep(600);
        }
        var scrapDocs = trade.inventoryOperationService().search(opB, TradeDocumentType.DAMAGE,
                "POSTED", false, 0, 10);
        assertEquals(3, scrapDocs.size());
        long total = scrapDocs.stream().mapToLong(d -> d.totalQuantityScaled()).sum();
        assertEquals(100_000L, total);
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        assertEquals(0L, trade.stock().balance(sku, damageWh));
        cleanSnapshot(stageB, out.resolve("r5-quality-scrap-posted.png"), "库存", "报损");
        fxRun(stageB::close);
        database.close();
    }

    private static void createQualityScrapThroughGui(Stage stage, String quantity, Path out,
                                                     String screenshot) throws Exception {
        clickInTab(stage, "退货退款", "质量处置", "质量报损");
        Window dialog = awaitWindow("质量报损（部分数量）");
        setText(dialog, "qualityScrapQty", quantity);
        setText(dialog, "qualityScrapReason", "GUI 质量部分报损");
        snapshot(dialog, out.resolve(screenshot));
        ok(dialog);
        Thread.sleep(800);
    }

    private static void grantAllInventory(TradeServices trade, Database database, long operator) {
        var permissions = new com.billing.trade.repository.TradeInventoryPermissionRepository(
                database.connections());
        var warehouses = trade.masterData().listWarehouses().stream()
                .filter(w -> !"SYS-TRANSIT".equals(w.code())).toList();
        for (var action : com.billing.trade.security.InventoryAction.values()) {
            permissions.setAction(operator, action, true);
            for (var warehouse : warehouses) {
                permissions.setWarehouse(operator, warehouse.id(), action, true);
            }
        }
    }

    @Test
    @DisplayName("E2E-07 综合库存查询：筛选/分页台账、SKU 卡片、流水穿透、独立复算")
    void inventoryLedgerThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-r5-ledger-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        long target = trade.masterData().insertWarehouse(
                new com.billing.trade.domain.Warehouse(0, "RET-WH2", "台账分仓",
                        null, null, null, false, "ACTIVE"));
        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r5-ledger-login-a.png"));
        services.securitySession().switchTo(sessionA);
        Stage stage = openShell();
        navigateToTrade(stage);
        bindCurrentIdentity(stage, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedPurchaseDoc(trade, opA, "20", "5.00");
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
        long source = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        trade.transferService().transfer(opA, source, target, LocalDate.now(),
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("5"),
                        UnitPrice.of("0.00"), 0, "台账调拨", null)),
                "RET-LEDGER-TR-" + java.util.UUID.randomUUID());
        selectOuter(stage, "库存");
        selectInner(stage, "库存");
        setText(stage, "inventoryKeyword", "RET-SKU");
        clickInTab(stage, "库存", "库存", "查询");
        Thread.sleep(700);
        assertEquals(2, tableRowCount(stage, "库存", "库存"));
        cleanSnapshot(stage, out.resolve("r5-ledger-overview.png"), "库存", "库存");

        selectRow(stage, "库存", "库存", 0);
        clickInTab(stage, "库存", "库存", "SKU 卡片");
        Window card = awaitWindow("SKU 库存卡片 · RET-SKU");
        snapshot(card, out.resolve("r5-ledger-card.png"));
        fxRun(card::hide);
        Thread.sleep(300);
        selectRow(stage, "库存", "库存", 0);
        clickInTab(stage, "库存", "库存", "库存流水");
        Window ledger = awaitWindow("库存流水穿透 · RET-SKU");
        snapshot(ledger, out.resolve("r5-ledger-flow.png"));
        selectRowInWindow(ledger, 0);
        clickWindowButtonOpeningDialog(ledger, "查看原始单据");
        Window document = awaitWindow("原始单据 · ");
        snapshot(document, out.resolve("r5-ledger-document.png"));
        fxRun(document::hide);
        fxRun(ledger::hide);
        Thread.sleep(300);
        clickInTab(stage, "库存", "库存", "独立复算");
        Window reconcile = awaitWindow("独立库存复算");
        snapshot(reconcile, out.resolve("r5-ledger-reconcile.png"));
        fxRun(reconcile::hide);
        assertEquals("PASS", trade.inventoryReconcileService().run(opA).status());
        setText(stage, "inventoryKeyword", "NO-SUCH-SKU");
        clickInTab(stage, "库存", "库存", "查询");
        Thread.sleep(500);
        assertEquals(0, tableRowCount(stage, "库存", "库存"));
        clickInTab(stage, "库存", "库存", "清空筛选");
        Thread.sleep(500);
        assertEquals(2, tableRowCount(stage, "库存", "库存"));
        fxRun(stage::close);
        database.close();
    }

    @Test
    @DisplayName("P5-R5 库存流水跨仓关联：真实窗口登录、调拨、检索、下钻与同会话撤权")
    void inventorySourceLinkAuthorizationThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(), "未设置 " + OUTPUT_ENV);
        Path out = Path.of(env).resolve("link-authorization").toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-p5-r5-link-gui-");
        try (Database db = TempDb.freshDatabase(home)) {
            AppServices family = AppServices.create(db, TempDb.paths(home), AppVersion.VERSION);
            AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null, db, family));
            var auth = family.authenticationService();
            String pin = Integer.toString(java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 999999));
            long adminIdentity = auth.identities().getFirst().id();
            auth.initializeCredential(adminIdentity, "PIN", pin.toCharArray());
            var admin = loginThroughUi("我", pin, out.resolve("01-admin-login.png"));
            family.securitySession().switchTo(admin);
            long reviewer = family.familyCollaborationService().createMember(admin, "调拨审核", FamilyRole.ADMIN);
            auth.initializeCredential(reviewer, "PIN", pin.toCharArray());
            var trade = TradeServices.create(db, family);
            LocalDate date = LocalDate.now();
            trade.periods().upsert(new BusinessPeriod(0, java.time.YearMonth.from(date).toString(),
                    date.withDayOfMonth(1), java.time.YearMonth.from(date).atEndOfMonth(), "OPEN"));
            seedReturnMasters(trade);
            long a = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
            long b = trade.masterData().insertWarehouse(new Warehouse(0, "LINK-GUI-B", "隔离目标仓",
                    null, null, null, false, "ACTIVE"));
            long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
            Stage draft = openShell();
            long operator;
            try {
                navigateToTrade(draft);
                bindCurrentIdentity(draft, trade, admin);
                operator = trade.operators().findByIdentityId(adminIdentity).orElseThrow().id();
                seedPurchaseDoc(trade, operator, "20", "5.00");
                selectOuter(draft, "库存");
                selectInner(draft, "调拨");
                clickButton(draft, "新建调拨");
                Window form = awaitWindow("新建仓库调拨");
                selectComboByCode(form, "transferSource", "RET-WH");
                selectComboByCode(form, "transferTarget", "LINK-GUI-B");
                setText(form, "inventoryQty", "8");
                ok(form);
                selectOuter(draft, "库存");
                selectInner(draft, "调拨");
                selectRow(draft, "库存", "调拨", 0);
                clickInTab(draft, "库存", "调拨", "提交");
            } finally {
                fxRun(draft::close);
            }
            var reviewerSession = loginThroughUi("调拨审核", pin, out.resolve("02-reviewer-login.png"));
            family.securitySession().switchTo(reviewerSession);
            Stage shipping = openShell();
            long parent;
            String parentNo;
            long parentLine;
            try {
                navigateToTrade(shipping);
                bindCurrentIdentity(shipping, trade, reviewerSession);
                long reviewerOperator = trade.operators().findByIdentityId(reviewer).orElseThrow().id();
                selectOuter(shipping, "库存");
                selectInner(shipping, "调拨");
                selectRow(shipping, "库存", "调拨", 0);
                clickInTab(shipping, "库存", "调拨", "审核");
                awaitFx(() -> findButton(tabContent(shipping, "库存", "调拨"), "调出") != null,
                        10_000, "未找到调出入口");
                moveTransferThroughGui(shipping, "调出", "5", out, "03-partial-ship.png");
                moveTransferThroughGui(shipping, "调入", "2", out, "04-partial-receive.png");
                var document = trade.inventoryOperationService()
                        .search(reviewerOperator, TradeDocumentType.TRANSFER, null, true, 0, 20).getFirst();
                parent = document.id();
                parentNo = document.documentNo();
                parentLine = trade.documents().lines(parent).getFirst().id();
                assertEquals(2, trade.inventoryOperationService().moves(reviewerOperator, parent).size());
            } finally {
                fxRun(shipping::close);
            }
            var manager = AppServices.create(db, TempDb.paths(home), AppVersion.VERSION);
            manager.securitySession().switchTo(admin);
            var managerTrade = TradeServices.create(db, manager);
            var grants = new com.billing.trade.repository.TradeInventoryPermissionRepository(db.connections());
            for (String role : List.of("A", "B", "AB")) {
                String name = "仓范围 " + role;
                long identity = manager.familyCollaborationService().createMember(admin, name, FamilyRole.MEMBER);
                auth.initializeCredential(identity, "PIN", pin.toCharArray());
                long reader = trade.operators().insert("LINK-GUI-" + role, name, identity);
                trade.operators().grant(reader, com.billing.trade.security.TradeModule.INVENTORY,
                        com.billing.trade.security.TradeOperation.BROWSE, true);
                List<Long> warehouses = role.equals("A") ? List.of(a) : role.equals("B") ? List.of(b) : List.of(a, b);
                var readActions = List.of(com.billing.trade.security.InventoryAction.OVERVIEW,
                        com.billing.trade.security.InventoryAction.DETAIL,
                        com.billing.trade.security.InventoryAction.LEDGER);
                for (var action : readActions) {
                    grants.setAction(reader, action, true);
                    for (long wh : warehouses) grants.setWarehouse(reader, wh, action, true);
                }
                var session = loginThroughUi(name, pin, out.resolve(role + "-login.png"));
                family.securitySession().switchTo(session);
                Stage viewer = openShell();
                try {
                    navigateToTrade(viewer);
                    selectOuter(viewer, "库存");
                    selectInner(viewer, "库存");
                    assertEquals(warehouses.size(), tableRowCount(viewer, "库存", "库存"));
                    selectRow(viewer, "库存", "库存", 0);
                    clickInTab(viewer, "库存", "库存", "库存流水");
                    Window ledger = awaitWindow("库存流水穿透");
                    try {
                        boolean full = role.equals("AB");
                        fxRun(() -> {
                            var table = sourceLinkTable(ledger);
                            var row = table.getItems().stream().filter(r -> "TRANSFER".equals(r.documentType()))
                                    .findFirst().orElseThrow();
                            table.getSelectionModel().select(row);
                            assertEquals(full ? parentNo : null, row.parentDocumentNo());
                            assertEquals(full ? Long.valueOf(parent) : null, row.sourceDocumentId());
                            assertEquals(full, row.documentId() != null);
                            assertEquals(role.equals("B") ? "IN" : full ? row.direction() : "OUT", row.direction());
                            assertEquals(full ? row.documentNo() : "受限业务单据",
                                    table.getColumns().get(1).getCellData(row));
                        });
                        snapshot(ledger, out.resolve(role + "-ledger.png"));
                        setText(ledger, "inventoryLedgerDocNo", parentNo);
                        clickWindowButton(ledger, "查询");
                        assertEquals(full ? 1 : 0, fxGet(() -> sourceLinkTable(ledger).getItems().size()));
                        snapshot(ledger, out.resolve(role + "-search.png"));
                        if (full) {
                            selectRowInWindow(ledger, 0);
                            clickWindowButtonOpeningDialog(ledger, "查看原始单据");
                            Window original = awaitWindow("原始单据 · ");
                            snapshot(original, out.resolve("AB-original.png"));
                            fxRun(original::hide);
                            assertEquals(parentNo, trade.inventoryOperationService().requireVisible(reader, parent).documentNo());
                        }
                    } finally {
                        fxRun(ledger::hide);
                    }
                    if (role.equals("A")) {
                        for (var action : readActions) {
                            managerTrade.inventoryAccessService().setWarehouse(operator, reader, a, action, false);
                        }
                        clickButton(viewer, "刷新");
                        selectOuter(viewer, "库存");
                        selectInner(viewer, "库存");
                        assertEquals(0, tableRowCount(viewer, "库存", "库存"));
                        assertEquals(session.sessionId(), family.securitySession().requireCurrent().sessionId());
                        cleanSnapshot(viewer, out.resolve("A-revoked.png"), "库存", "库存");
                    }
                } finally {
                    fxRun(viewer::close);
                }
            }
            assertEquals(150_000, trade.stock().balance(sku, a));
            assertEquals(20_000, trade.stock().balance(sku, b));
            assertEquals(30_000, trade.stock().balance(sku,
                    trade.masterData().findWarehouseByCode("SYS-TRANSIT").orElseThrow().id()));
            family.securitySession().switchTo(reviewerSession);
            long reviewerOperator = trade.operators().findByIdentityId(reviewer).orElseThrow().id();
            assertEquals(50_000, trade.inventoryOperationService().progress(reviewerOperator, parentLine).shippedScaled());
            assertEquals(20_000, trade.inventoryOperationService().progress(reviewerOperator, parentLine).receivedScaled());
        }
    }

    @SuppressWarnings("unchecked")
    private static TableView<com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerRow>
    sourceLinkTable(Window ledger) {
        return (TableView<com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerRow>)
                ledger.getScene().getRoot().lookup("#inventoryLedgerRows");
    }

    @Test
    @DisplayName("P5-R4 工作台多身份库存与成本授权真实 JavaFX")
    void workbenchWarehousePermissionsThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(), "未设置 " + OUTPUT_ENV);
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-p5-r4-gui-");
        try (Database database = TempDb.freshDatabase(home)) {
            AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
            AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null, database, services));
            var auth = services.authenticationService();
            long identityA = auth.identities().get(0).id();
            String pin = Integer.toString(java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 999999));
            auth.initializeCredential(identityA, "PIN", pin.toCharArray());
            var sessionA = loginThroughUi("我", pin, out.resolve("r4-admin-login.png"));
            services.securitySession().switchTo(sessionA);
            TradeServices trade = TradeServices.create(database, services);
            trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                    LocalDate.of(2026, 11, 30), "OPEN"));
            seedReturnMasters(trade);
            long warehouseA = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
            long warehouseB = trade.masterData().insertWarehouse(new Warehouse(0, "R4-WH-B", "R4 分仓",
                    null, null, null, false, "ACTIVE"));
            Stage admin = openShell();
            long adminOperator;
            try {
                navigateToTrade(admin);
                bindCurrentIdentity(admin, trade, sessionA);
                adminOperator = trade.operators().findByIdentityId(identityA).orElseThrow().id();
                seedPurchaseDoc(trade, adminOperator, "20", "5.00");
                long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
                long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
                trade.transferService().transfer(adminOperator, warehouseA, warehouseB, LocalDate.now(),
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("5"),
                                UnitPrice.ZERO, 0, "R4 多仓", null)), "R4-" + java.util.UUID.randomUUID());
                clickButton(admin, "刷新");
                selectOuter(admin, "库存");
                selectInner(admin, "库存");
                assertEquals(2, tableRowCount(admin, "库存", "库存"));
                cleanSnapshot(admin, out.resolve("r4-admin-inventory.png"), "库存", "库存");
                selectInner(admin, "成本");
                assertEquals(2, tableRowCount(admin, "库存", "成本"));
                cleanSnapshot(admin, out.resolve("r4-admin-cost.png"), "库存", "成本");
            } finally {
                fxRun(admin::close);
            }

            var permissions = new com.billing.trade.repository.TradeInventoryPermissionRepository(
                    database.connections());
            var managerContext = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
            managerContext.securitySession().switchTo(sessionA);
            var manager = TradeServices.create(database, managerContext).inventoryAccessService();
            for (String role : List.of("B", "C", "D")) {
                String name = "R4 " + role;
                long id = managerContext.familyCollaborationService().createMember(sessionA, name, FamilyRole.MEMBER);
                auth.initializeCredential(id, "PIN", pin.toCharArray());
                long operator = trade.operators().insert("R4-" + role, name, id);
                long warehouse = role.equals("C") ? warehouseB : warehouseA;
                for (var action : List.of(com.billing.trade.security.InventoryAction.OVERVIEW,
                        com.billing.trade.security.InventoryAction.DETAIL,
                        com.billing.trade.security.InventoryAction.LEDGER)) {
                    permissions.setAction(operator, action, true);
                    permissions.setWarehouse(operator, warehouse, action, true);
                }
                if (!role.equals("D")) {
                    permissions.setAction(operator, com.billing.trade.security.InventoryAction.COST, true);
                    permissions.setWarehouse(operator, warehouse, com.billing.trade.security.InventoryAction.COST, true);
                    trade.operators().grant(operator, com.billing.trade.security.TradeModule.RECEIVABLE_PAYABLE,
                            com.billing.trade.security.TradeOperation.BROWSE, true);
                }
                var current = loginThroughUi(name, pin, out.resolve("r4-" + role + "-login.png"));
                services.securitySession().switchTo(current);
                Stage stage = openShell();
                try {
                    navigateToTrade(stage);
                    cleanSnapshot(stage, out.resolve("r4-" + role + "-summary.png"));
                    selectOuter(stage, "库存");
                    selectInner(stage, "库存");
                    Parent inventory = tabContent(stage, "库存", "库存");
                    fxRun(() -> {
                        var table = (TableView<?>) inventory.lookup("#inventoryLedgerTable");
                        assertEquals(1, table.getItems().size());
                        var row = (com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow)
                                table.getItems().get(0);
                        assertEquals(warehouse, row.warehouseId());
                        var warehouseFilter = (ComboBox<?>) inventory.lookup("#inventoryWarehouseFilter");
                        assertEquals(1, warehouseFilter.getItems().stream().filter(java.util.Objects::nonNull).count());
                        assertEquals(!role.equals("D"), table.getColumns().stream()
                                .anyMatch(column -> "金额".equals(column.getText())));
                    });
                    cleanSnapshot(stage, out.resolve("r4-" + role + "-inventory.png"), "库存", "库存");
                    selectInner(stage, "成本");
                    if (!role.equals("D")) {
                        assertEquals(1, tableRowCount(stage, "库存", "成本"));
                    }
                    cleanSnapshot(stage, out.resolve("r4-" + role + "-cost.png"), "库存", "成本");
                    if (role.equals("B")) {
                        for (var action : List.of(com.billing.trade.security.InventoryAction.DETAIL,
                                com.billing.trade.security.InventoryAction.OVERVIEW,
                                com.billing.trade.security.InventoryAction.COST)) {
                            manager.setWarehouse(adminOperator, operator, warehouse, action, false);
                        }
                        clickButton(stage, "刷新");
                        selectOuter(stage, "库存");
                        selectInner(stage, "库存");
                        assertEquals(0, tableRowCount(stage, "库存", "库存"));
                        assertEquals(current.sessionId(), services.securitySession().requireCurrent().sessionId());
                        cleanSnapshot(stage, out.resolve("r4-B-revoked.png"), "库存", "库存");
                    }
                } finally {
                    fxRun(stage::close);
                }
            }
        }
    }

    private static int tableRowCount(Stage stage, String outerTab, String innerTab) {
        Parent content = tabContent(stage, outerTab, innerTab);
        return fxGet(() -> {
            TableView<?> table = (TableView<?>) content.lookup(".table-view");
            return table == null ? -1 : table.getItems().size();
        });
    }

    @Test
    @DisplayName("Gate 0 真实 JavaFX 会计凭证页：管理员、授权成员、撤权、无会计权限")
    void legacyPostedVoucherPageThroughRealWindows() throws Exception {
        String folder = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(folder != null && !folder.isBlank(), "未设置 " + OUTPUT_ENV);
        Path out = Files.createDirectories(Path.of(folder).toAbsolutePath());
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-p5-voucher-gui-");
        var module = com.billing.trade.security.TradeModule.REPORT_FINANCE;
        var browse = com.billing.trade.security.TradeOperation.BROWSE;
        try (Database database = TempDb.freshDatabase(home)) {
            var family = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
            AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null, database, family));
            var auth = family.authenticationService();
            long admin = auth.identities().getFirst().id();
            String pin = Integer.toString(java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 999999));
            auth.initializeCredential(admin, "PIN", pin.toCharArray());
            var a = loginThroughUi("我", pin, out.resolve("closure-voucher-A-login.png"));
            family.securitySession().switchTo(a);
            var trade = TradeServices.create(database, family);
            trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                    LocalDate.of(2026, 11, 30), "OPEN"));
            seedReturnMasters(trade);
            Stage first = openShell();
            int count;
            try {
                navigateToTrade(first);
                bindCurrentIdentity(first, trade, a);
                long adminOperator = trade.operators().findByIdentityId(admin).orElseThrow().id();
                seedPurchaseDoc(trade, adminOperator, "20", "5.00");
                trade.voucherService().processAndPostPending(adminOperator, 50);
                count = trade.workbenchReadService().postedVouchers(50).size();
                assertTrue(count > 0);
                clickButton(first, "刷新");
                selectOuter(first, "会计");
                assertEquals(count, tableRowCount(first, "会计", null));
                snapshot(first, out.resolve("closure-voucher-A-posted.png"));
            } finally {
                fxRun(first::close);
            }
            for (boolean allowed : List.of(true, false)) {
                String suffix = allowed ? "B" : "C";
                String name = "凭证测试 " + suffix;
                long id = family.familyCollaborationService().createMember(a, name, FamilyRole.MEMBER);
                auth.initializeCredential(id, "PIN", pin.toCharArray());
                long op = trade.operators().insert("CLOSURE-V-" + suffix, name, id);
                trade.operators().grant(op, module, browse, allowed);
                var current = loginThroughUi(name, pin, out.resolve("closure-voucher-" + suffix + "-login.png"));
                family.securitySession().switchTo(current);
                Stage stage = openShell();
                try {
                    navigateToTrade(stage);
                    selectOuter(stage, "会计");
                    assertEquals(allowed ? count : -1, tableRowCount(stage, "会计", null));
                    snapshot(stage, out.resolve("closure-voucher-" + suffix + "-posted.png"));
                    if (allowed) {
                        trade.operators().grant(op, module, browse, false);
                        family.securitySession().notifyPermissionsChanged();
                        clickButton(stage, "刷新");
                        selectOuter(stage, "会计");
                        assertEquals(-1, tableRowCount(stage, "会计", null));
                        assertEquals(current.sessionId(), family.securitySession().requireCurrent().sessionId());
                        snapshot(stage, out.resolve("closure-voucher-B-revoked.png"));
                    }
                } finally {
                    fxRun(stage::close);
                }
                family.securitySession().switchTo(a);
            }
        }
    }

    @Test
    @DisplayName("Gate 0 Windows 原生保存框：保存、取消、窗口仍打开时撤销导出权限")
    void nativeInventorySaveThroughWindowsPicker() throws Exception {
        String folder = System.getenv("BILLING_P5_NATIVE_EXPORT_DIR");
        Assumptions.assumeTrue(folder != null && !folder.isBlank(),
                "需独立 Windows 交互会话和 BILLING_P5_NATIVE_EXPORT_DIR");
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Path out = Files.createDirectories(Path.of(folder).toAbsolutePath());
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-p5-native-picker-");
        try (Database database = TempDb.freshDatabase(home)) {
            AppServices family = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
            AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null, database, family));
            var auth = family.authenticationService();
            long identity = auth.identities().getFirst().id();
            String pin = Integer.toString(java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 999999));
            auth.initializeCredential(identity, "PIN", pin.toCharArray());
            var current = loginThroughUi("我", pin, out.resolve("login.png"));
            family.securitySession().switchTo(current);
            var trade = TradeServices.create(database, family);
            trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                    LocalDate.of(2026, 11, 30), "OPEN"));
            seedReturnMasters(trade);
            long visibleWarehouse = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
            long otherWarehouse = trade.masterData().insertWarehouse(new Warehouse(
                    0, "EXPORT-OTHER", "非授权仓", null, null, null, false, "ACTIVE"));
            Stage stage = openShell();
            long adminOperator;
            try {
                navigateToTrade(stage);
                bindCurrentIdentity(stage, trade, current);
                adminOperator = trade.operators().findByIdentityId(identity).orElseThrow().id();
                seedPurchaseDoc(trade, adminOperator, "20", "5.00");
                clickButton(stage, "刷新");
                selectOuter(stage, "库存");
                selectInner(stage, "库存");
                Parent pane = tabContent(stage, "库存", "库存");
                Button export = fxGet(() -> findButton(pane, "导出 CSV"));
                assertFalse(fxGet(export::isDisabled));
                snapshot(stage, out.resolve("before.png"));
                Path saved = nativePicker(export, out, "saved", false, null);
                waitFor(() -> Files.isRegularFile(saved), 10_000, "实际 CSV 未生成");
                var rows = Files.readAllLines(saved);
                assertEquals(3, rows.size()); // All warehouses, including the zero-stock fixture warehouse.
                assertEquals(17, rows.getFirst().split(",", -1).length);
                assertTrue(rows.getFirst().contains("单位成本,库存金额"));
                assertTrue(rows.stream().anyMatch(row -> row.contains("EXPORT-OTHER")));
                String[] values = rows.stream().filter(row -> row.contains("RET-WH"))
                        .findFirst().orElseThrow().split(",", -1);
                assertEquals("\"RET-SKU\"", values[0]);
                assertEquals("200000", values[8]);
                assertEquals("500", values[14]);
                assertEquals("10000", values[15]);
                assertTrue(trade.audit().history("INVENTORY_LEDGER", "2").stream()
                        .anyMatch(event -> "inventory.ledger.export".equals(event.action())));
                snapshot(stage, out.resolve("saved-stage.png"));
                clickButton(stage, "刷新");
                Parent refreshed = tabContent(stage, "库存", "库存");
                Button cancelExport = fxGet(() -> findButton(refreshed, "导出 CSV"));
                assertFalse(Files.exists(nativePicker(cancelExport, out, "cancelled", true, null)));
            } finally {
                fxRun(stage::close);
            }
            long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
            long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
            trade.transferService().transfer(adminOperator, visibleWarehouse, otherWarehouse,
                    LocalDate.now(), List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                            Quantity.of("5"), UnitPrice.ZERO, 0, "导出隔离夹具", null)),
                    "EXPORT-" + java.util.UUID.randomUUID());
            var managerFamily = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
            managerFamily.securitySession().switchTo(current);
            var manager = TradeServices.create(database, managerFamily).inventoryAccessService();
            String memberName = "原生导出成员";
            long memberId = managerFamily.familyCollaborationService().createMember(current, memberName, FamilyRole.MEMBER);
            auth.initializeCredential(memberId, "PIN", pin.toCharArray());
            long memberOperator = trade.operators().insert("EXPORT-MEMBER", memberName, memberId);
            var permissions = new com.billing.trade.repository.TradeInventoryPermissionRepository(database.connections());
            for (var action : List.of(com.billing.trade.security.InventoryAction.OVERVIEW,
                    com.billing.trade.security.InventoryAction.DETAIL)) {
                permissions.setAction(memberOperator, action, true);
                permissions.setWarehouse(memberOperator, visibleWarehouse, action, true);
            }
            var member = loginThroughUi(memberName, pin, out.resolve("member-login.png"));
            family.securitySession().switchTo(member);
            Stage memberStage = openShell();
            try {
                var exportAction = com.billing.trade.security.InventoryAction.EXPORT;
                navigateToTrade(memberStage);
                selectOuter(memberStage, "库存");
                selectInner(memberStage, "库存");
                Parent denied = tabContent(memberStage, "库存", "库存");
                assertTrue(fxGet(() -> findButton(denied, "导出 CSV").isDisabled()));
                snapshot(memberStage, out.resolve("member-denied.png"));
                manager.setAction(adminOperator, memberOperator, exportAction, true);
                manager.setWarehouse(adminOperator, memberOperator, visibleWarehouse, exportAction, true);
                clickButton(memberStage, "刷新");
                Parent allowed = tabContent(memberStage, "库存", "库存");
                Button export = fxGet(() -> findButton(allowed, "导出 CSV"));
                assertFalse(fxGet(export::isDisabled));
                Path memberFile = nativePicker(export, out, "member-saved", false, null);
                waitFor(() -> Files.isRegularFile(memberFile), 10_000, "授权仓 CSV 未生成");
                var memberRows = Files.readAllLines(memberFile);
                assertEquals(2, memberRows.size());
                assertFalse(memberRows.get(1).contains("EXPORT-OTHER"));
                assertTrue(memberRows.get(1).contains("RET-WH"));
                assertEquals("150000", memberRows.get(1).split(",", -1)[8]);
                assertEquals("0", memberRows.get(1).split(",", -1)[14]);
                assertEquals("0", memberRows.get(1).split(",", -1)[15]);
                clickButton(memberStage, "刷新");
                Parent beforeRevoke = tabContent(memberStage, "库存", "库存");
                Button staleExport = fxGet(() -> findButton(beforeRevoke, "导出 CSV"));
                Path revoked = nativePicker(staleExport, out, "revoked", false, () -> manager.setAction(
                        adminOperator, memberOperator, exportAction, false));
                fxRun(() -> {});
                assertFalse(Files.exists(revoked));
                assertEquals(member.sessionId(), family.securitySession().requireCurrent().sessionId());
                clickButton(memberStage, "刷新");
                Parent refreshed = tabContent(memberStage, "库存", "库存");
                assertTrue(fxGet(() -> findButton(refreshed, "导出 CSV").isDisabled()));
                snapshot(memberStage, out.resolve("revoked-stage.png"));
                try (var files = Files.list(out)) {
                    assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
                }
            } finally {
                fxRun(memberStage::close);
            }
        }
    }

    private static Path nativePicker(Button export, Path out, String name, boolean cancel,
                                     Runnable beforeSave) throws Exception {
        Path file = out.resolve(name + ".csv");
        Path ready = out.resolve(name + ".handle");
        Path proceed = out.resolve(name + ".proceed");
        assertFalse(Files.exists(file) || Files.exists(ready) || Files.exists(proceed),
                "原生测试需使用新输出目录");
        String script = Path.of("src/test/resources/ui/native-save-picker.ps1").toAbsolutePath().toString();
        var args = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-NonInteractive",
                "-File", script, "-OwnerPid", Long.toString(ProcessHandle.current().pid()),
                "-Title", "导出库存台账", "-Target", file.toString(), "-Ready", ready.toString()));
        if (cancel) args.add("-Cancel");
        if (beforeSave != null) args.addAll(List.of("-Proceed", proceed.toString()));
        if (!cancel && beforeSave == null && "1".equals(System.getenv("BILLING_P5_NATIVE_CAPTURE"))) {
            args.addAll(List.of("-Screenshot",
                    out.resolve(name + "-native.png").toString()));
        }
        Path log = out.resolve(name + "-uia.txt");
        assertFalse(fxGet(export::isDisabled));
        assertNotNull(fxGet(export::getScene));
        Process automation = new ProcessBuilder(args).redirectErrorStream(true)
                .redirectOutput(log.toFile()).start();
        Platform.runLater(export::fire);
        if (beforeSave != null) {
            waitFor(() -> Files.isRegularFile(ready) || !automation.isAlive(), 30_000,
                    "原生保存框未就绪");
            assertTrue(Files.isRegularFile(ready), Files.readString(log));
            try { beforeSave.run(); } finally { Files.writeString(proceed, "continue"); }
        }
        assertTrue(automation.waitFor(55, TimeUnit.SECONDS), "原生保存框超时：" + log);
        assertEquals(0, automation.exitValue(), () -> "原生保存框失败：" + log);
        assertTrue(Files.isRegularFile(ready));
        return file;
    }

    private static void selectRowInWindow(Window window, int index) {
        fxRun(() -> {
            TableView<?> table = (TableView<?>) window.getScene().getRoot().lookup(".table-view");
            if (table == null || table.getItems().size() <= index) {
                throw new IllegalStateException("对话框表格行不足：" + index);
            }
            table.getSelectionModel().select(index);
        });
    }

    @Test
    @DisplayName("R5 视觉矩阵：5 分辨率 × 2 主题 × 3 逻辑缩放，库存台账真实 Stage")
    void inventoryVisualMatrixThroughRealWindows() throws Exception {
        String env = System.getenv(OUTPUT_ENV);
        Assumptions.assumeTrue(env != null && !env.isBlank(),
                "未设置 " + OUTPUT_ENV + "，跳过真实 GUI E2E");
        Path out = Path.of(env).toAbsolutePath();
        Files.createDirectories(out);
        startToolkit();
        Platform.setImplicitExit(false);
        Path home = Files.createTempDirectory("billing-r5-visual-");
        Database database = TempDb.freshDatabase(home);
        AppServices services = AppServices.create(database, TempDb.paths(home), AppVersion.VERSION);
        AppContext.install(AppContext.normal(TempDb.paths(home), AppConfig.empty(), null,
                database, services));
        var authentication = services.authenticationService();
        long identityA = authentication.identities().get(0).id();
        authentication.initializeCredential(identityA, "PIN", "135790".toCharArray());
        AccessContext bootstrapA = authentication.authenticate(identityA, "135790".toCharArray());
        services.securitySession().switchTo(bootstrapA);
        TradeServices trade = TradeServices.create(database, services);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        seedReturnMasters(trade);
        long target = trade.masterData().insertWarehouse(
                new com.billing.trade.domain.Warehouse(0, "RET-WH2", "视觉分仓",
                        null, null, null, false, "ACTIVE"));
        AccessContext sessionA = loginThroughUi("我", "135790",
                out.resolve("r5-visual-login.png"));
        services.securitySession().switchTo(sessionA);
        Stage stage = openShell();
        navigateToTrade(stage);
        bindCurrentIdentity(stage, trade, sessionA);
        long opA = trade.operators().findByIdentityId(sessionA.identityId()).orElseThrow().id();
        seedPurchaseDoc(trade, opA, "20", "5.00");
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
        trade.transferService().transfer(opA,
                trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id(), target,
                LocalDate.now(), List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                        Quantity.of("5"), UnitPrice.of("0.00"), 0, "视觉调拨", null)),
                "RET-VIS-TR-" + java.util.UUID.randomUUID());
        selectOuter(stage, "库存");
        selectInner(stage, "库存");
        int[][] sizes = {{1280, 720}, {1366, 768}, {1440, 900}, {1600, 900}, {1920, 1080}};
        double[] scales = {1.0, 1.25, 1.5};
        String[] dpi = {"100", "125", "150"};
        for (int[] size : sizes) {
            for (boolean dark : new boolean[]{false, true}) {
                for (int s = 0; s < scales.length; s++) {
                    matrixShot(stage, out.resolve("r5-visual-" + size[0] + "x" + size[1]
                                    + "-" + (dark ? "dark" : "light") + "-dpi" + dpi[s] + ".png"),
                            size[0], size[1], dark, scales[s]);
                }
            }
        }
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0,
                    TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle("");
        });
        fxRun(stage::close);
        database.close();
    }

    private static void moveTransferThroughGui(Stage stage, String action, String quantity,
                                               Path out, String screenshot) throws Exception {
        selectOuter(stage, "库存");
        selectInner(stage, "调拨");
        selectRow(stage, "库存", "调拨", 0);
        clickInTab(stage, "库存", "调拨", action);
        Window dialog = awaitWindow(action.equals("调出") ? "调拨调出" : "调拨调入");
        setText(dialog, "inventoryQty", quantity);
        snapshot(dialog, out.resolve(screenshot));
        ok(dialog);
        Thread.sleep(700);
    }

    private static String key(String prefix) {
        return prefix + "-" + java.util.UUID.randomUUID();
    }

    private static void returnVisualMatrix(Stage stage, Path out) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, "采购退货");
        int[][] sizes = {{1280, 720}, {1366, 768}, {1440, 900}, {1600, 900}, {1920, 1080}};
        for (int[] size : sizes) {
            matrixShot(stage, out.resolve("r4-visual-" + size[0] + "x" + size[1]
                    + "-light.png"), size[0], size[1], false, 1.0);
        }
        for (int[] size : sizes) {
            matrixShot(stage, out.resolve("r4-visual-" + size[0] + "x" + size[1]
                    + "-dark.png"), size[0], size[1], true, 1.0);
        }
        for (double scale : new double[]{1.25, 1.5}) {
            String suffix = scale == 1.25 ? "scale125" : "scale150";
            matrixShot(stage, out.resolve("r4-visual-1280x720-light-" + suffix + ".png"),
                    1280, 720, false, scale);
            matrixShot(stage, out.resolve("r4-visual-1920x1080-light-" + suffix + ".png"),
                    1920, 1080, false, scale);
            matrixShot(stage, out.resolve("r4-visual-1440x900-dark-" + suffix + ".png"),
                    1440, 900, true, scale);
        }
        fxRun(() -> {
            stage.getScene().getStylesheets().set(0,
                    TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm());
            stage.getScene().getRoot().setStyle("");
            stage.setWidth(1440);
            stage.setHeight(900);
        });
    }

    private static void seedReturnMasters(TradeServices trade) {
        long unit = trade.masterData().insertUnit(new com.billing.trade.domain.Unit(
                0, "PCS", "个", 0, "ACTIVE"));
        long warehouse = trade.masterData().insertWarehouse(new com.billing.trade.domain.Warehouse(
                0, "RET-WH", "退货主仓", null, null, null, false, "ACTIVE"));
        long supplier = trade.masterData().insertParty(new com.billing.trade.domain.Party(
                0, "RET-SUP", "退货供应商", null, null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        long customer = trade.masterData().insertParty(new com.billing.trade.domain.Party(
                0, "RET-CUS", "退货客户", null, null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        long goods = trade.masterData().insertGoods(new com.billing.trade.domain.Goods(
                0, "RET-GOODS", "退货商品", "GOODS", unit, 0, "ACTIVE", null));
        long sku = trade.masterData().insertSku(new com.billing.trade.domain.Sku(
                0, goods, "RET-SKU", null, unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        trade.masterData().insertFundAccount(new com.billing.trade.domain.FundAccount(
                0, "RET-CASH", "退货现金", "CASH", "CNY", false, "ACTIVE", null));
    }

    private static long seedPurchaseDoc(TradeServices trade, long operator, String quantity,
                                        String price) {
        long supplier = trade.masterData().findPartyByCode("RET-SUP").orElseThrow().id();
        long warehouse = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
        String key = "RET-PUR-" + java.util.UUID.randomUUID();
        long doc = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, LocalDate.now(), supplier,
                        warehouse, null, "退货测试入库",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-c");
        trade.documentService().submit(doc, operator, key + "-s");
        trade.documentService().approve(doc, operator, key + "-a");
        trade.documentService().post(doc, operator, key + "-p");
        return doc;
    }

    private static long seedSaleDoc(TradeServices trade, long operator, String quantity,
                                    String price) {
        long customer = trade.masterData().findPartyByCode("RET-CUS").orElseThrow().id();
        long warehouse = trade.masterData().findWarehouseByCode("RET-WH").orElseThrow().id();
        long sku = trade.masterData().findSkuByCode("RET-SKU").orElseThrow().id();
        long unit = trade.masterData().findUnitByCode("PCS").orElseThrow().id();
        String key = "RET-SALE-" + java.util.UUID.randomUUID();
        long doc = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.SALE,
                        TradeDocumentSubtype.SALE, LocalDate.now(), customer,
                        warehouse, null, "退货测试出库",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-c");
        trade.documentService().submit(doc, operator, key + "-s");
        trade.documentService().approve(doc, operator, key + "-a");
        trade.documentService().post(doc, operator, key + "-p");
        return doc;
    }

    private static void seedPaymentAndReceipt(TradeServices trade, long operator,
                                              long purchase, long sale) {
        seedPaymentAndReceipt(trade, operator, purchase, sale, "100.00", "100.00");
    }

    private static void seedPaymentAndReceipt(TradeServices trade, long operator,
                                              long purchase, long sale,
                                              String payableAmount, String receiptAmount) {
        long supplier = trade.masterData().findPartyByCode("RET-SUP").orElseThrow().id();
        long customer = trade.masterData().findPartyByCode("RET-CUS").orElseThrow().id();
        long fund = trade.masterData().findFundAccountByCode("RET-CASH").orElseThrow().id();
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payablePayment = trade.payableService().recordDisbursement(operator, supplier,
                fund, TradeAmount.ofYuan(payableAmount), LocalDate.now(), null,
                "RET-DS-" + java.util.UUID.randomUUID());
        trade.payableService().allocate(operator, payablePayment, payable,
                TradeAmount.ofYuan(payableAmount), "RET-DS-ALLOC-" + java.util.UUID.randomUUID());
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan(receiptAmount), LocalDate.now(), null,
                "RET-RC-" + java.util.UUID.randomUUID());
        trade.settlementService().allocate(operator, receipt, receivable,
                TradeAmount.ofYuan(receiptAmount), "RET-RC-ALLOC-" + java.util.UUID.randomUUID());
    }

    private static void createReturnThroughGui(Stage stage, TradeServices trade, boolean purchase,
                                               Path out, String quantity) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, purchase ? "采购退货" : "销售退货");
        clickButton(stage, "新建" + (purchase ? "采购" : "销售") + "退货");
        Window dialog = awaitWindow(purchase ? "新建采购退货" : "新建销售退货");
        setText(dialog, "returnReason", purchase ? "采购部分退货" : "销售部分退货");
        List<TextField> qty = sortedFields(dialog.getScene().getRoot(), ".return-qty");
        qty.get(0).setText(quantity);
        snapshot(dialog, out.resolve(purchase ? "r4-purchase-return-new.png"
                : "r4-sales-return-new.png"));
        ok(dialog);
        selectOuter(stage, "退货退款");
        selectInner(stage, purchase ? "采购退货" : "销售退货");
        Thread.sleep(400);
        assertTrue(countRows(stage, "退货退款", purchase ? "采购退货" : "销售退货") >= 1);
        cleanSnapshot(stage, out.resolve(purchase ? "r4-purchase-return-list.png"
                : "r4-sales-return-list.png"));
    }

    private static void createSaleReturnPendingThroughGui(Stage stage, Path out, String quantity,
                                                          String qcCode) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, "销售退货");
        clickButton(stage, "新建销售退货");
        Window dialog = awaitWindow("新建销售退货");
        setText(dialog, "returnReason", "待检销售退货");
        fxRun(() -> {
            ComboBox<?> quality = (ComboBox<?>) dialog.getScene().getRoot()
                    .lookup("#returnQuality");
            quality.getSelectionModel().select(1);
        });
        selectComboByCode(dialog, "returnQualityWarehouse", qcCode);
        List<TextField> qty = sortedFields(dialog.getScene().getRoot(), ".return-qty");
        qty.get(0).setText(quantity);
        snapshot(dialog, out.resolve("r1-sales-return-pending-new.png"));
        ok(dialog);
        selectOuter(stage, "退货退款");
        selectInner(stage, "销售退货");
        Thread.sleep(400);
    }

    private static void selectRows(Stage stage, String outerTab, String innerTab, int... rows) {
        Parent content = tabContent(stage, outerTab, innerTab);
        fxRun(() -> {
            TableView<?> table = (TableView<?>) content.lookup(".table-view");
            if (table == null) throw new IllegalStateException("当前页找不到表格");
            table.getSelectionModel().clearSelection();
            for (int row : rows) table.getSelectionModel().select(row);
        });
    }

    private static void mergedRefundThroughGui(Stage stage, boolean supplier, int row1, int row2,
                                               String firstAmount, String secondAmount,
                                               Path out) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, "退款");
        selectRows(stage, "退货退款", "退款", row1, row2);
        clickInTab(stage, "退货退款", "退款", "合并退款");
        Window dialog = awaitWindow(supplier ? "合并供应商退款（资金流入）"
                : "合并客户退款（资金流出）");
        List<TextField> amounts = sortedFields(dialog.getScene().getRoot(), ".merge-amount");
        fxRun(() -> {
            amounts.get(0).setText(firstAmount);
            amounts.get(1).setText(secondAmount);
        });
        setText(dialog, "refundReason", supplier ? "合并供应商退款" : "合并客户退款");
        Thread.sleep(200);
        long expectedTotal = TradeAmount.ofYuan(firstAmount).toMinor()
                + TradeAmount.ofYuan(secondAmount).toMinor();
        String totalText = fxGet(() -> ((Label) dialog.getScene().getRoot()
                .lookup("#mergeTotal")).getText());
        assertTrue(totalText.contains(TradeAmount.ofMinor(expectedTotal).toPlainString()), totalText);
        snapshot(dialog, out.resolve(supplier ? "r1-merged-supplier-dialog.png"
                : "r1-merged-customer-dialog.png"));
        ok(dialog);
        Thread.sleep(600);
        selectOuter(stage, "退货退款");
        selectInner(stage, "退款单");
        Thread.sleep(400);
    }

    private static void inspectQualityThroughGui(Stage stage, int row, String button,
                                                 String title, String targetCode, String note,
                                                 Path out) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, "质量处置");
        selectRow(stage, "退货退款", "质量处置", row);
        clickInTab(stage, "退货退款", "质量处置", button);
        Window dialog = awaitWindow(title);
        setText(dialog, "qualityNote", note);
        if (targetCode != null) selectComboByCode(dialog, "qualityTargetWarehouse", targetCode);
        String slug = "标记破损".equals(button) ? "damaged"
                : "标记不可售".equals(button) ? "unsaleable" : "saleable";
        snapshot(dialog, out.resolve("r1-quality-" + slug + ".png"));
        ok(dialog);
        Thread.sleep(600);
        selectOuter(stage, "退货退款");
        selectInner(stage, "质量处置");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void selectComboByCode(Window dialog, String id, String code) {
        fxRun(() -> {
            ComboBox combo = (ComboBox) dialog.getScene().getRoot().lookup("#" + id);
            if (combo == null) throw new IllegalStateException("找不到下拉框：" + id);
            for (Object item : combo.getItems()) {
                if (item instanceof Warehouse warehouse && warehouse.code().equals(code)) {
                    combo.setValue(item);
                    return;
                }
            }
            throw new IllegalStateException("找不到仓库：" + code);
        });
    }

    private static void submitReturnRow(Stage stage, boolean purchase, int row) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, purchase ? "采购退货" : "销售退货");
        selectRow(stage, "退货退款", purchase ? "采购退货" : "销售退货", row);
        clickInTab(stage, "退货退款", purchase ? "采购退货" : "销售退货", "提交");
        Thread.sleep(500);
    }

    private static void jumpToPage(Stage stage, String outer, String inner, String page)
            throws Exception {
        Parent content = tabContent(stage, outer, inner);
        fxRun(() -> sortedFields(content, ".page-jump").get(0).setText(page));
        clickInTab(stage, outer, inner, "跳转");
        Thread.sleep(400);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void selectPageSize(Stage stage, String outer, String inner, int size) {
        Parent content = tabContent(stage, outer, inner);
        fxRun(() -> {
            ComboBox combo = (ComboBox) content.lookup(".page-size");
            combo.setValue(size);
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void selectStatusFilter(Stage stage, String outer, String inner, String value) {
        Parent content = tabContent(stage, outer, inner);
        fxRun(() -> {
            for (Node node : content.lookupAll(".combo-box")) {
                if (node instanceof ComboBox<?> combo
                        && combo.getItems().stream().anyMatch(item -> "DRAFT".equals(item))) {
                    ((ComboBox) combo).setValue(value);
                    return;
                }
            }
            throw new IllegalStateException("找不到状态筛选框");
        });
        clickInTab(stage, outer, inner, "查询");
    }

    private static String pageLabel(Stage stage, String outer, String inner) {
        Parent content = tabContent(stage, outer, inner);
        return fxGet(() -> content.lookupAll(".label").stream()
                .filter(Label.class::isInstance).map(Label.class::cast)
                .map(Label::getText).filter(text -> text != null && text.startsWith("第 "))
                .findFirst().orElse(""));
    }

    private static void approvePostReturnRow(Stage stage, boolean purchase, int row)
            throws Exception {
        String tab = purchase ? "采购退货" : "销售退货";
        selectOuter(stage, "退货退款");
        selectInner(stage, tab);
        selectRow(stage, "退货退款", tab, row);
        clickInTab(stage, "退货退款", tab, "审核");
        Thread.sleep(700);
        selectOuter(stage, "退货退款");
        selectInner(stage, tab);
        selectRow(stage, "退货退款", tab, row);
        clickInTab(stage, "退货退款", tab, "过账");
        Thread.sleep(3200);
        selectOuter(stage, "退货退款");
        selectInner(stage, tab);
    }

    private static void submitReturnThroughGui(Stage stage, TradeServices trade,
                                               boolean purchase) throws Exception {
        selectRow(stage, "退货退款", purchase ? "采购退货" : "销售退货", 0);
        clickInTab(stage, "退货退款", purchase ? "采购退货" : "销售退货", "提交");
        Thread.sleep(500);
    }

    private static void approvePostReturnThroughGui(Stage stage, TradeServices trade,
                                                    boolean purchase, Path out) throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, purchase ? "采购退货" : "销售退货");
        selectRow(stage, "退货退款", purchase ? "采购退货" : "销售退货", 0);
        clickInTab(stage, "退货退款", purchase ? "采购退货" : "销售退货", "审核");
        Thread.sleep(700);
        selectOuter(stage, "退货退款");
        selectInner(stage, purchase ? "采购退货" : "销售退货");
        selectRow(stage, "退货退款", purchase ? "采购退货" : "销售退货", 0);
        clickInTab(stage, "退货退款", purchase ? "采购退货" : "销售退货", "过账");
        Thread.sleep(3200);
        selectOuter(stage, "退货退款");
        selectInner(stage, purchase ? "采购退货" : "销售退货");
        snapshot(stage, out.resolve(purchase ? "r4-purchase-return-posted.png"
                : "r4-sales-return-posted.png"));
    }

    private static void executeRefundThroughGui(Stage stage, TradeServices trade, int row,
                                                String amount, String reason, Path out)
            throws Exception {
        selectOuter(stage, "退货退款");
        selectInner(stage, "退款");
        selectRow(stage, "退货退款", "退款", row);
        clickInTab(stage, "退货退款", "退款", "执行退款");
        Window dialog = awaitWindow("执行");
        setText(dialog, "refundAmount", amount);
        setText(dialog, "refundReason", reason);
        snapshot(dialog, out.resolve("r4-refund-" + row + ".png"));
        ok(dialog);
        Thread.sleep(500);
    }

    private static void selectRow(Stage stage, String outerTab, String innerTab, int index) {
        Parent content = tabContent(stage, outerTab, innerTab);
        fxRun(() -> {
            TableView<?> table = (TableView<?>) content.lookup(".table-view");
            if (table == null || table.getItems().size() <= index) {
                throw new IllegalStateException("表格行不足：" + index);
            }
            table.getSelectionModel().select(index);
        });
    }

    // =====================================================================
    // 业务 GUI 操作
    // =====================================================================

    private static void createMasterDataThroughGui(Stage stage, TradeServices trade)
            throws Exception {
        selectOuter(stage, "基础资料");
        selectInner(stage, "计量单位");
        clickButton(stage, "新增单位");
        Window unit = awaitWindow("新增计量单位");
        setText(unit, "unitCode", "PCS");
        setText(unit, "unitName", "件");
        setText(unit, "unitDecimals", "0");
        snapshot(unit, output(unit, "03-unit-new.png"));
        ok(unit);
        selectFirstRow(stage, "基础资料", "计量单位");
        clickInTab(stage, "基础资料", "计量单位", "编辑");
        Window unitEdit = awaitWindow("编辑计量单位");
        setText(unitEdit, "unitName", "件（已改）");
        snapshot(unitEdit, output(unitEdit, "06-unit-edit.png"));
        ok(unitEdit);
        waitFor(() -> trade.masterData().findUnitByCode("PCS").orElseThrow()
                .name().contains("已改"), 10_000, "单位编辑未保存");

        selectOuter(stage, "基础资料");
        selectInner(stage, "商品");
        createGoods(stage, "SKU-A", "商品A", "规格A");
        createGoods(stage, "SKU-B", "商品B", "规格B");
        selectFirstRow(stage, "基础资料", "商品");
        clickInTab(stage, "基础资料", "商品", "编辑");
        Window goodsEdit = awaitWindow("编辑商品");
        snapshot(goodsEdit, output(goodsEdit, "03-goods-edit.png"));
        cancel(goodsEdit);
        selectFirstRow(stage, "基础资料", "商品");
        clickInTab(stage, "基础资料", "商品", "详情");
        Window goodsDetail = awaitWindow("商品详情");
        snapshot(goodsDetail, output(goodsDetail, "03-goods-detail.png"));
        close(goodsDetail);

        selectOuter(stage, "基础资料");
        selectInner(stage, "供应商/客户");
        clickButton(stage, "新增供应商/客户");
        Window party = awaitWindow("新增往来单位");
        setText(party, "partyCode", "SUP01");
        setText(party, "partyName", "演示供应商");
        setText(party, "partyContact", "张三");
        setText(party, "partyPhone", "13800000000");
        setText(party, "partyAddress", "本地演示地址");
        selectFirstCombo(party);
        snapshot(party, output(party, "04-supplier-new.png"));
        ok(party);
        selectFirstRow(stage, "基础资料", "供应商/客户");
        clickInTab(stage, "基础资料", "供应商/客户", "详情/历史采购");
        Window partyDetail = awaitWindow("往来单位详情");
        snapshot(partyDetail, output(partyDetail, "04-supplier-detail.png"));
        close(partyDetail);

        selectOuter(stage, "基础资料");
        selectInner(stage, "仓库");
        clickButton(stage, "新增仓库");
        Window warehouse = awaitWindow("新增仓库");
        setText(warehouse, "warehouseCode", "WH01");
        setText(warehouse, "warehouseName", "主仓");
        setText(warehouse, "warehouseAddress", "一号库");
        snapshot(warehouse, output(warehouse, "05-warehouse-new.png"));
        ok(warehouse);
        selectFirstRow(stage, "基础资料", "仓库");
        clickInTab(stage, "基础资料", "仓库", "详情");
        Window warehouseDetail = awaitWindow("仓库详情");
        snapshot(warehouseDetail, output(warehouseDetail, "05-warehouse-detail.png"));
        close(warehouseDetail);
        assertTrue(trade.masterData().findGoodsByCode("SKU-A").isPresent());
        assertTrue(trade.masterData().findPartyByCode("SUP01").isPresent());
        assertTrue(trade.masterData().findWarehouseByCode("WH01").isPresent());
    }

    private static void createGoods(Stage stage, String code, String name, String spec)
            throws Exception {
        selectOuter(stage, "基础资料");
        selectInner(stage, "商品");
        clickButton(stage, "新增商品");
        Window goods = awaitWindow("新增商品与 SKU");
        setText(goods, "goodsCode", code);
        setText(goods, "goodsName", name);
        setText(goods, "goodsSpec", spec);
        setText(goods, "goodsBarcode", "");
        selectFirstCombo(goods);
        if ("SKU-A".equals(code)) {
            snapshot(goods, output(goods, "02-goods-new.png"));
        }
        ok(goods);
    }

    private static long createPurchaseThroughGui(Stage stage, TradeServices trade)
            throws Exception {
        selectOuter(stage, "采购");
        clickButton(stage, "新建采购订单");
        Window purchase = awaitWindow("新建采购订单");
        selectCombo(purchase, "#purchaseSupplier", 0);
        selectCombo(purchase, "#purchaseWarehouse", 0);
        clickWindowButton(purchase, "添加明细");
        setText(purchase, "purchaseNote", "演示采购订单");
        setLineRows(purchase, List.of("9", "20"), List.of("5.00", "7.00"));
        selectLineSkus(purchase, List.of(0, 1));
        snapshot(purchase, output(purchase, "07-purchase-new.png"));
        ok(purchase);
        waitFor(() -> trade.orders().countSearch("PURCHASE", null, null, null,
                null, null, null, null) == 1, 10_000, "采购订单未创建");
        return trade.orders().search("PURCHASE", null, null, null, null, null,
                null, null, 0, 1).get(0).id();
    }

    private static void filterPurchaseThroughGui(Stage stage, TradeServices trade, long orderId,
                                                 Path out) throws Exception {
        String orderNo = trade.orders().find(orderId).orElseThrow().orderNo();
        setText(stage, "purchaseNoFilter", orderNo);
        clickInTab(stage, "采购", null, "查询");
        Thread.sleep(700);
        assertEquals(1, countRows(stage, "采购", null), "订单编号筛选应只返回一张订单");
        snapshot(stage, out.resolve("07b-purchase-filter.png"));
        setText(stage, "purchaseNoFilter", "");
        clickInTab(stage, "采购", null, "查询");
        Thread.sleep(500);
        assertEquals(1, countRows(stage, "采购", null));
    }

    private static int countRows(Stage stage, String outerTab, String innerTab) {
        Parent content = tabContent(stage, outerTab, innerTab);
        return fxGet(() -> {
            TableView<?> table = (TableView<?>) content.lookup(".table-view");
            return table == null ? -1 : table.getItems().size();
        });
    }

    private static void editDraftThroughGui(Stage stage, TradeServices trade, long orderId,
                                            Path out) throws Exception {
        selectOuter(stage, "采购");
        selectFirstRow(stage, "采购", null);
        clickInTab(stage, "采购", null, "编辑草稿");
        Window edit = awaitWindow("编辑采购订单草稿");
        setLineRows(edit, List.of("10", "20"), List.of("5.00", "7.00"));
        snapshot(edit, out.resolve("09-purchase-edit.png"));
        ok(edit);
        waitFor(() -> trade.orders().lines(orderId).get(0).orderedQuantityScaled() == 100_000L,
                10_000, "草稿明细未保存");
        assertEquals(19_000L, trade.orders().find(orderId).orElseThrow().totalAmountMinor());
    }

    private static void submitThroughGui(Stage stage, TradeServices trade, long orderId)
            throws Exception {
        selectOuter(stage, "采购");
        selectFirstRow(stage, "采购", null);
        clickInTab(stage, "采购", null, "提交审核");
        waitFor(() -> trade.orders().find(orderId).orElseThrow().submittedBy() != null,
                10_000, "订单未提交");
    }

    private static void selfApproveRejectedThroughGui(Stage stage, TradeServices trade,
                                                      long orderId, Path out) throws Exception {
        selectOuter(stage, "采购审核");
        selectFirstRow(stage, "采购审核", null);
        clickInTab(stage, "采购审核", null, "审核通过");
        Window note = awaitWindow("审核采购订单");
        setFirstTextField(note, "A 自审");
        ok(note);
        Thread.sleep(900);
        assertEquals("DRAFT", trade.orders().find(orderId).orElseThrow().status(),
                "A 不能审核自己提交的订单");
        assertNotNull(trade.orders().find(orderId).orElseThrow().submittedBy());
        snapshot(stage, out.resolve("11-self-approve-rejected.png"));
    }

    private static void approveAsB(Stage stage, TradeServices trade, long orderId, Path out)
            throws Exception {
        selectOuter(stage, "采购审核");
        snapshot(stage, out.resolve("12-approval-b.png"));
        selectFirstRow(stage, "采购审核", null);
        clickInTab(stage, "采购审核", null, "审核通过");
        Window note = awaitWindow("审核采购订单");
        setFirstTextField(note, "B 复核通过");
        ok(note);
        waitFor(() -> "APPROVED".equals(trade.orders().find(orderId).orElseThrow().status()),
                10_000, "B 审核未生效");
    }

    private static void receiveThreeTimes(Stage stage, TradeServices trade, long orderId, Path out)
            throws Exception {
        String[][] quantities = {{"3", "5"}, {"4", "10"}, {"3", "5"}};
        for (int i = 0; i < quantities.length; i++) {
            selectOuter(stage, "采购入库");
            selectFirstRow(stage, "采购入库", null);
            clickInTab(stage, "采购入库", null, "分批入库");
            Window receive = awaitWindow("采购入库 ·");
            setReceiveRows(receive, quantities[i][0], quantities[i][1]);
            snapshot(receive, out.resolve(String.format("1%d-receipt-%d.png", i + 4, i + 1)));
            ok(receive);
            String expected = i < 2 ? "PARTIAL" : "COMPLETED";
            waitFor(() -> expected.equals(trade.orders().find(orderId).orElseThrow().status()),
                    10_000, "第 " + (i + 1) + " 次收货后订单状态不正确");
        }
    }

    private static void showOrderDetail(Stage stage, Path target) throws Exception {
        selectOuter(stage, "采购");
        selectFirstRow(stage, "采购", null);
        clickInTab(stage, "采购", null, "详情");
        Window detail = awaitWindow("采购订单详情");
        snapshot(detail, target);
        close(detail);
    }

    // =====================================================================
    // 登录与主窗口
    // =====================================================================

    private static AccessContext loginThroughUi(String memberName, String pin, Path screenshot)
            throws Exception {
        AtomicReference<Optional<AccessContext>> result = new AtomicReference<>();
        Platform.runLater(() -> result.set(
                com.billing.ui.security.MemberLoginDialog.show(null)));
        Window login = awaitWindow("家庭成员登录");
        Thread.sleep(400);
        snapshot(login, screenshot);
        fxRun(() -> {
            ToggleButton member = findToggle(login.getScene().getRoot(), memberName);
            if (member == null) {
                throw new IllegalStateException("登录窗口找不到成员：" + memberName);
            }
            if (!member.isSelected()) {
                member.fire();
            }
            Button next = findButton(login.getScene().getRoot(), "下一步");
            if (next == null) {
                throw new IllegalStateException("登录窗口找不到下一步按钮");
            }
            next.fire();
        });
        awaitFx(() -> {
            Window window = awaitWindowNow("家庭成员登录");
            if (window == null) return false;
            Node field = window.getScene().lookup("#secretField");
            return field != null && effectivelyVisible(field);
        }, 10_000, "登录 PIN 步骤未出现");
        fxRun(() -> {
            Window window = awaitWindowNow("家庭成员登录");
            PasswordField field = (PasswordField) window.getScene().lookup("#secretField");
            field.setText(pin);
            Button button = (Button) window.getScene().lookup("#btnLogin");
            button.fire();
        });
        try {
            waitFor(() -> result.get() != null, 20_000, "登录窗口未返回结果");
        } catch (AssertionError failure) {
            Window window = awaitWindowNow("家庭成员登录");
            String error = fxGet(() -> {
                Node node = window == null || window.getScene() == null
                        ? null : window.getScene().lookup("#errorLabel");
                return node instanceof javafx.scene.control.Label label ? label.getText() : "（无错误标签）";
            });
            if (window != null) snapshot(window, screenshot.resolveSibling(
                    screenshot.getFileName().toString().replace(".png", "-failure.png")));
            throw new AssertionError(failure.getMessage() + "；登录错误：" + error, failure);
        }
        return result.get().orElseThrow(() -> new IllegalStateException("登录被取消"));
    }

    private static Stage openShell() {
        return fxGet(() -> {
            try {
                FXMLLoader loader = new FXMLLoader(
                        TradeGuiE2ETest.class.getResource("/fxml/shell.fxml"));
                Parent root = loader.load();
                Scene scene = new Scene(root, 1440, 900);
                scene.getStylesheets().addAll(
                        TradeGuiE2ETest.class.getResource("/css/theme-light.css").toExternalForm(),
                        TradeGuiE2ETest.class.getResource("/css/base.css").toExternalForm());
                Stage stage = new Stage();
                stage.setScene(scene);
                stage.setTitle(Messages.App.WINDOW_TITLE);
                stage.show();
                stage.toFront();
                return stage;
            } catch (Exception failure) {
                throw new IllegalStateException("主窗口加载失败", failure);
            }
        });
    }

    private static void navigateToTrade(Stage stage) throws Exception {
        fxRun(() -> {
            ToggleButton nav = findToggle(stage.getScene().getRoot(), "商贸经营");
            if (nav == null) throw new IllegalStateException("导航中找不到商贸经营");
            nav.fire();
        });
        awaitFx(() -> findTabPane(stage.getScene().getRoot(), "基础资料") != null,
                10_000, "商贸工作台未加载");
        Thread.sleep(500);
    }

    private static void bindCurrentIdentity(Stage stage, TradeServices trade,
                                            AccessContext context) throws Exception {
        clickButton(stage, "绑定当前身份");
        waitFor(() -> trade.operators().findByIdentityId(context.identityId()).isPresent(),
                10_000, "商贸操作员未绑定");
        // Explicit test-fixture grants: production admins use the 权限 tab. Default binding
        // intentionally creates no warehouse scope.
        long operator = trade.operators().findByIdentityId(context.identityId())
                .orElseThrow().id();
        var permissions = new com.billing.trade.repository.TradeInventoryPermissionRepository(
                AppContext.current().database().connections());
        var warehouses = trade.masterData().listWarehouses().stream()
                .filter(w -> !"SYS-TRANSIT".equals(w.code())).toList();
        for (var action : com.billing.trade.security.InventoryAction.values()) {
            permissions.setAction(operator, action, true);
            for (var warehouse : warehouses) {
                permissions.setWarehouse(operator, warehouse.id(), action, true);
            }
        }
        Thread.sleep(200);
        clickButton(stage, "刷新");
        Thread.sleep(400);
    }

    // =====================================================================
    // UI 选择与截图
    // =====================================================================

    private static void selectOuter(Stage stage, String tabText) {
        fxRun(() -> {
            TabPane pane = findTabPane(stage.getScene().getRoot(), "基础资料");
            if (pane == null) {
                pane = findTabPane(stage.getScene().getRoot(), "采购");
            }
            if (pane == null) throw new IllegalStateException("找不到商贸 TabPane");
            Tab tab = pane.getTabs().stream().filter(t -> tabText.equals(t.getText()))
                    .findFirst().orElseThrow();
            pane.getSelectionModel().select(tab);
        });
    }

    private static void selectInner(Stage stage, String tabText) {
        fxRun(() -> {
            TabPane outer = largestTabPane(stage.getScene().getRoot());
            Parent scope = stage.getScene().getRoot();
            if (outer != null && outer.getSelectionModel().getSelectedItem() != null
                    && outer.getSelectionModel().getSelectedItem().getContent() instanceof Parent p) {
                scope = p;
            }
            TabPane pane = findSmallestTabPane(scope, tabText);
            if (pane == null) throw new IllegalStateException("找不到内层 TabPane：" + tabText);
            Tab tab = pane.getTabs().stream().filter(t -> tabText.equals(t.getText()))
                    .findFirst().orElseThrow();
            pane.getSelectionModel().select(tab);
        });
    }

    private static TabPane largestTabPane(Parent root) {
        TabPane result = null;
        for (Node node : root.lookupAll(".tab-pane")) {
            if (node instanceof TabPane pane) {
                if (result == null || pane.getTabs().size() > result.getTabs().size()) {
                    result = pane;
                }
            }
        }
        return result;
    }

    private static TabPane findSmallestTabPane(Parent root, String tabText) {
        TabPane result = null;
        for (Node node : root.lookupAll(".tab-pane")) {
            if (node instanceof TabPane pane && pane.getTabs().stream()
                    .anyMatch(tab -> tabText.equals(tab.getText()))) {
                if (result == null || pane.getTabs().size() < result.getTabs().size()) {
                    result = pane;
                }
            }
        }
        return result;
    }

    private static Parent tabContent(Stage stage, String outerTab, String innerTab) {
        selectOuter(stage, outerTab);
        if (innerTab != null) {
            selectInner(stage, innerTab);
        }
        return fxGet(() -> {
            TabPane outer = findTabPane(stage.getScene().getRoot(), outerTab);
            if (outer == null) outer = findTabPane(stage.getScene().getRoot(), "基础资料");
            if (outer == null) throw new IllegalStateException("找不到外层 TabPane：" + outerTab);
            Tab requested = outer.getTabs().stream()
                    .filter(t -> outerTab.equals(t.getText())).findFirst().orElseThrow();
            outer.getSelectionModel().select(requested);
            Node content = requested.getContent();
            if (innerTab != null && content instanceof Parent parent) {
                TabPane inner = findTabPane(parent, innerTab);
                if (inner != null) {
                    Tab tab = inner.getTabs().stream().filter(t -> innerTab.equals(t.getText()))
                            .findFirst().orElseThrow();
                    inner.getSelectionModel().select(tab);
                    content = tab.getContent();
                }
            }
            if (!(content instanceof Parent parent)) {
                throw new IllegalStateException("页签内容不是 Parent：" + outerTab + "/" + innerTab);
            }
            return parent;
        });
    }

    private static void selectFirstRow(Stage stage, String outerTab, String innerTab) {
        Parent content = tabContent(stage, outerTab, innerTab);
        fxRun(() -> {
            TableView<?> table = (TableView<?>) content.lookup(".table-view");
            if (table == null) throw new IllegalStateException("当前页找不到表格");
            table.getSelectionModel().selectFirst();
        });
    }

    private static void clickInTab(Stage stage, String outerTab, String innerTab, String text) {
        Parent content = tabContent(stage, outerTab, innerTab);
        Button button = fxGet(() -> findButton(content, text));
        if (button == null) throw new IllegalStateException("找不到按钮：" + text);
        Platform.runLater(button::fire);
    }

    private static void snapshot(Stage stage, Path target) throws Exception {
        snapshot((Window) stage, target);
    }

    private static void cleanSnapshot(Stage stage, Path target) throws Exception {
        Thread.sleep(2800);
        snapshot(stage, target);
    }

    private static void cleanSnapshot(Stage stage, Path target, String outerTab, String innerTab)
            throws Exception {
        selectOuter(stage, outerTab);
        if (innerTab != null) {
            selectInner(stage, innerTab);
        }
        Thread.sleep(2800);
        snapshot(stage, target);
    }

    private static void snapshot(Window window, Path target) throws Exception {
        Files.createDirectories(target.getParent());
        fxRun(() -> {
            try {
                WritableImage image = window.getScene().snapshot(null);
                writePng(image, target);
            } catch (Exception failure) {
                throw new IllegalStateException("截图失败：" + target, failure);
            }
        });
    }

    private static void snapshot(Stage stage, Path target, String outerTab, String innerTab)
            throws Exception {
        selectOuter(stage, outerTab);
        if (innerTab != null) {
            selectInner(stage, innerTab);
        }
        Thread.sleep(350);
        snapshot(stage, target);
    }

    private static void writePng(WritableImage image, Path target) throws Exception {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height,
                PixelFormat.getIntArgbInstance(), pixels, 0, width);
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, pixels, 0, width);
        javax.imageio.ImageIO.write(buffered, "png", target.toFile());
    }

    // =====================================================================
    // 控件操作
    // =====================================================================

    private static void clickButton(Stage stage, String text) {
        Button button = fxGet(() -> findButton(stage.getScene().getRoot(), text));
        if (button == null) throw new IllegalStateException("找不到按钮：" + text);
        Platform.runLater(button::fire);
    }

    private static void clickWindowButton(Window window, String text) {
        Button button = fxGet(() -> findButton(window.getScene().getRoot(), text));
        if (button == null) throw new IllegalStateException("对话框找不到按钮：" + text);
        fxRun(button::fire);
    }

    private static void clickWindowButtonOpeningDialog(Window window, String text) {
        Button button = fxGet(() -> findButton(window.getScene().getRoot(), text));
        if (button == null) throw new IllegalStateException("对话框找不到按钮：" + text);
        Platform.runLater(button::fire);
    }

    private static void selectCheckBox(Window window, String id) {
        fxRun(() -> {
            javafx.scene.control.CheckBox box =
                    (javafx.scene.control.CheckBox) window.getScene().lookup("#" + id);
            if (box == null) throw new IllegalStateException("找不到复选框：" + id);
            box.setSelected(true);
        });
    }

    private static void setText(Window window, String id, String value) {
        fxRun(() -> {
            TextField field = (TextField) window.getScene().lookup("#" + id);
            if (field == null) throw new IllegalStateException("找不到输入框：" + id);
            field.setText(value);
        });
    }

    private static void setFirstTextField(Window window, String value) {
        fxRun(() -> {
            TextField field = window.getScene().getRoot().lookupAll(".text-field").stream()
                    .filter(TextField.class::isInstance).map(TextField.class::cast)
                    .findFirst().orElseThrow();
            field.setText(value);
        });
    }

    private static void selectCombo(Window window, String selector, int index) {
        fxRun(() -> {
            ComboBox<?> combo = (ComboBox<?>) window.getScene().lookup(selector);
            if (combo == null) throw new IllegalStateException("找不到下拉框：" + selector);
            combo.getSelectionModel().select(index);
        });
    }

    private static void selectFirstCombo(Window window) {
        fxRun(() -> {
            ComboBox<?> combo = window.getScene().getRoot().lookupAll(".combo-box").stream()
                    .filter(ComboBox.class::isInstance).map(ComboBox.class::cast)
                    .findFirst().orElseThrow();
            if (!combo.getItems().isEmpty()) {
                combo.getSelectionModel().selectFirst();
            }
        });
    }

    private static void setLineRows(Window window, List<String> quantities, List<String> prices) {
        fxRun(() -> {
            Parent root = window.getScene().getRoot();
            root.applyCss();
            root.layout();
            List<TextField> qty = sortedFields(root, ".purchase-line-qty");
            List<TextField> price = sortedFields(root, ".purchase-line-price");
            for (int i = 0; i < quantities.size(); i++) {
                qty.get(i).setText(quantities.get(i));
                price.get(i).setText(prices.get(i));
            }
        });
    }

    private static void selectLineSkus(Window window, List<Integer> indices) {
        fxRun(() -> {
            Parent root = window.getScene().getRoot();
            root.applyCss();
            root.layout();
            List<ComboBox<?>> combos = new ArrayList<>();
            for (Node node : root.lookupAll(".purchase-line-sku")) {
                if (node instanceof ComboBox<?> combo) {
                    combos.add(combo);
                }
            }
            combos.sort(Comparator.comparingDouble(TradeGuiE2ETest::sceneY));
            for (int i = 0; i < indices.size(); i++) {
                combos.get(i).getSelectionModel().select(indices.get(i));
            }
        });
    }

    private static void setReceiveRows(Window window, String a, String b) {
        fxRun(() -> {
            Parent root = window.getScene().getRoot();
            root.applyCss();
            root.layout();
            List<TextField> fields = sortedFields(root, ".receive-qty");
            fields.get(0).setText(a);
            fields.get(1).setText(b);
        });
    }

    private static List<TextField> sortedFields(Parent root, String selector) {
        return root.lookupAll(selector).stream().filter(TextField.class::isInstance)
                .map(TextField.class::cast)
                .sorted(Comparator.comparingDouble(TradeGuiE2ETest::sceneY))
                .toList();
    }

    private static double sceneY(Node node) {
        return node.localToScene(node.getBoundsInLocal()).getMinY();
    }

    private static void ok(Window window) throws Exception {
        DialogPane pane = (DialogPane) window.getScene().getRoot();
        Button button = (Button) pane.lookupButton(ButtonType.OK);
        if (button == null) button = findButton(pane, "确定");
        if (button == null) throw new IllegalStateException("对话框没有确定按钮");
        Button target = button;
        fxRun(target::fire);
        awaitClosed(window.getScene().getWindow() == null ? "" : title(window));
    }

    private static void cancel(Window window) throws Exception {
        DialogPane pane = (DialogPane) window.getScene().getRoot();
        Button button = (Button) pane.lookupButton(ButtonType.CANCEL);
        if (button == null) button = findButton(pane, "取消");
        Button target = button;
        fxRun(target::fire);
        awaitClosed(title(window));
    }

    private static void close(Window window) throws Exception {
        DialogPane pane = (DialogPane) window.getScene().getRoot();
        Button button = (Button) pane.lookupButton(ButtonType.CLOSE);
        if (button == null) button = findButton(pane, "关闭");
        Button target = button;
        fxRun(target::fire);
        awaitClosed(title(window));
    }

    private static boolean effectivelyVisible(Node node) {
        Node current = node;
        while (current != null) {
            if (!current.isVisible()) return false;
            current = current.getParent();
        }
        return node.getScene() != null;
    }

    private static Button findButton(Parent root, String text) {
        for (Node node : root.lookupAll(".button")) {
            if (node instanceof Button button && text.equals(button.getText())) {
                return button;
            }
        }
        return null;
    }

    private static ToggleButton findToggle(Parent root, String text) {
        for (Node node : root.lookupAll(".toggle-button")) {
            if (node instanceof ToggleButton toggle && toggle.getText() != null
                    && toggle.getText().contains(text)) {
                return toggle;
            }
        }
        return null;
    }

    private static TabPane findTabPane(Parent root, String tabText) {
        for (Node node : root.lookupAll(".tab-pane")) {
            if (node instanceof TabPane pane && pane.getTabs().stream()
                    .anyMatch(tab -> tabText.equals(tab.getText()))) {
                return pane;
            }
        }
        return null;
    }

    private static String title(Window window) {
        return window instanceof Stage stage && stage.getTitle() != null
                ? stage.getTitle() : "";
    }

    private static Path output(Window window, String name) {
        // 截图目录由调用方传入；对话框截图统一放在当前目录。
        return Path.of(System.getenv(OUTPUT_ENV)).toAbsolutePath().resolve(name);
    }

    // =====================================================================
    // 等待与线程
    // =====================================================================

    private static Window awaitWindow(String titlePrefix) throws Exception {
        return awaitWindow(titlePrefix, 15_000);
    }

    private static Window awaitWindow(String titlePrefix, long timeoutMillis) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            Window window = awaitWindowNow(titlePrefix);
            if (window != null) return window;
            Thread.sleep(100);
        }
        throw new IllegalStateException("等待窗口超时：" + titlePrefix);
    }

    private static Window awaitWindowNow(String titlePrefix) {
        return fxGet(() -> Window.getWindows().stream()
                .filter(Window::isShowing)
                .filter(window -> title(window).startsWith(titlePrefix))
                .findFirst().orElse(null));
    }

    private static void awaitClosed(String title) throws Exception {
        waitFor(() -> fxGet(() -> Window.getWindows().stream().filter(Window::isShowing)
                .noneMatch(window -> title(window).equals(title))), 10_000, "窗口未关闭：" + title);
    }

    private static void awaitFx(BooleanSupplier condition, long timeoutMillis, String message)
            throws Exception {
        waitFor(() -> fxGet(condition::getAsBoolean), timeoutMillis, message);
    }

    private static void waitFor(BooleanSupplier condition, long timeoutMillis, String message)
            throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(100);
        }
        throw new AssertionError(message);
    }

    private static void startToolkit() {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // 已在其他测试中启动
        }
    }

    private static void fxRun(Runnable action) {
        fxGet(() -> {
            action.run();
            return null;
        });
    }

    private static <T> T fxGet(Supplier<T> supplier) {
        if (Platform.isFxApplicationThread()) {
            return supplier.get();
        }
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(supplier.get());
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                done.countDown();
            }
        });
        try {
            if (!done.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("FX 操作超时");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("FX 操作被中断", interrupted);
        }
        if (failure.get() != null) {
            throw new IllegalStateException("FX 操作失败", failure.get());
        }
        return result.get();
    }

    private static long skuId(TradeServices trade, String code) {
        return trade.masterData().findSkuByCode(code).orElseThrow().id();
    }

    private static long warehouseId(TradeServices trade) {
        return trade.masterData().findWarehouseByCode("WH01").orElseThrow().id();
    }
}

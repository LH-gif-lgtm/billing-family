package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderFulfillmentService;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeOrderTransferTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);

    @TempDir
    Path temp;
    private Database database;
    private AppServices family;
    private TradeServices trade;
    private AccessContext operatorSession;
    private AccessContext approverSession;
    private long operator;
    private long approver;
    private long supplier;
    private long customer;
    private long wh1;
    private long wh2;
    private long sku;
    private long unit;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        family = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION);
        var auth = family.authenticationService();
        long operatorIdentity = auth.identities().get(0).id();
        operatorSession = login(operatorIdentity);
        family.securitySession().switchTo(operatorSession);
        long approverIdentity = family.familyCollaborationService().createMember(
                operatorSession, "验收审核员", FamilyRole.MEMBER);
        approverSession = login(approverIdentity);
        trade = TradeServices.create(database, family);
        operator = trade.operators().insert("OP1", "验收操作员", operatorIdentity);
        approver = trade.operators().insert("OP2", "验收审核员", approverIdentity);
        for (long granted : List.of(operator, approver)) {
            for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                    TradeModule.SALES, TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE)) {
                for (TradeOperation op : TradeOperation.values()) {
                    trade.operators().grant(granted, module, op, true);
                }
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        wh1 = wh("WH01", "主仓");
        wh2 = wh("WH02", "分仓");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", null, unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        grantInventory(operator);
        grantInventory(approver);
        supplier = party("SUP001", "供应商", "SUPPLIER");
        customer = party("CUS001", "客户", "CUSTOMER");
        trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("采购订单分三次收货，订单状态与库存正确；重复履约不重复")
    void purchaseOrderPartialReceipts() {
        long order = trade.orderService().create(operator, order(true, supplier, "10", "5.00"),
                key("po"));
        approve(order);
        assertEquals(0, trade.stock().balance(sku, wh1), "订单审核不能直接入库");
        long line = trade.orders().lines(order).get(0).id();

        String receiveKey = key("recv1");
        long first = trade.fulfillmentService().receive(order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("3"))),
                receiveKey);
        assertEquals(30_000, trade.stock().balance(sku, wh1));
        assertEquals("PARTIAL", trade.orders().find(order).orElseThrow().status());
        long replay = trade.fulfillmentService().receive(order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("3"))),
                receiveKey);
        assertEquals(first, replay);
        assertEquals(30_000, trade.stock().balance(sku, wh1), "重放不能重复入库");

        trade.fulfillmentService().receive(order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("7"))),
                key("recv2"));
        assertEquals(100_000, trade.stock().balance(sku, wh1));
        assertEquals("COMPLETED", trade.orders().find(order).orElseThrow().status());
        assertThrows(BusinessException.class, () -> trade.fulfillmentService().receive(
                order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("1"))),
                key("over")));
    }

    @Test
    @DisplayName("销售订单分两次发货，库存与应收按实际发货形成")
    void salesOrderPartialShipments() {
        receivePurchase("10");
        long order = trade.orderService().create(operator, order(false, customer, "5", "10.00"),
                key("so"));
        approve(order);
        long line = trade.orders().lines(order).get(0).id();

        trade.fulfillmentService().ship(order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("2"))),
                key("ship1"));
        assertEquals(80_000, trade.stock().balance(sku, wh1));
        assertEquals("PARTIAL", trade.orders().find(order).orElseThrow().status());
        trade.fulfillmentService().ship(order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("3"))),
                key("ship2"));
        assertEquals(50_000, trade.stock().balance(sku, wh1));
        assertEquals("COMPLETED", trade.orders().find(order).orElseThrow().status());
        assertThrows(BusinessException.class, () -> trade.fulfillmentService().ship(
                order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("1"))),
                key("over-ship")));
    }

    @Test
    @DisplayName("部分收货后关闭订单；关闭后不能再收货")
    void closePartiallyReceivedOrder() {
        long order = trade.orderService().create(operator, order(true, supplier, "5", "5.00"),
                key("close-po"));
        approve(order);
        long line = trade.orders().lines(order).get(0).id();
        trade.fulfillmentService().receive(order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("2"))),
                key("close-recv"));
        trade.orderService().close(order, operator);
        assertEquals("CLOSED", trade.orders().find(order).orElseThrow().status());
        assertThrows(BusinessException.class, () -> trade.fulfillmentService().receive(
                order, operator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(line, Quantity.of("1"))),
                key("after-close")));
    }

    @Test
    @DisplayName("仓库调拨：来源减少、目标增加、总量守恒；超量调拨拒绝")
    void transferConservesQuantity() {
        receivePurchase("10");
        long transfer = trade.transferService().transfer(as(operator), wh1, wh2, DATE,
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("4"),
                        UnitPrice.ZERO, 0, "调拨", null)), key("transfer"));
        assertEquals(60_000, trade.stock().balance(sku, wh1));
        assertEquals(40_000, trade.stock().balance(sku, wh2));
        assertEquals(100_000, trade.stock().balance(sku, wh1) + trade.stock().balance(sku, wh2));
        assertTrue(transfer > 0);

        assertThrows(BusinessException.class, () -> trade.transferService().transfer(
                operator, wh1, wh2, DATE,
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("7"),
                        UnitPrice.ZERO, 0, "超量调拨", null)), key("transfer-over")));
        assertEquals(60_000, trade.stock().balance(sku, wh1));
        assertEquals(40_000, trade.stock().balance(sku, wh2));
    }

    @Test
    @DisplayName("盘点：盘亏生成差异流水；账面快照过期时拒绝过账")
    void stocktakeAdjustsStockAndRejectsStaleSnapshot() {
        receivePurchase("10");
        String countKey = key("count");
        long count = trade.stocktakeService().createDraft(as(operator), wh1, DATE,
                List.of(new com.billing.trade.service.TradeStocktakeService.Count(
                        sku, unit, Quantity.of("7"), "盘亏")), countKey);
        trade.documentService().submit(count, as(operator), countKey + "-submit");
        trade.documentService().approve(count, as(approver), countKey + "-approve");
        trade.documentService().post(count, as(operator), countKey + "-post");
        assertEquals(70_000, trade.stock().balance(sku, wh1));

        String staleKey = key("stale");
        long stale = trade.stocktakeService().createDraft(as(operator), wh1, DATE,
                List.of(new com.billing.trade.service.TradeStocktakeService.Count(
                        sku, unit, Quantity.of("6"), "盘亏")), staleKey);
        receivePurchase("2");
        assertEquals(90_000, trade.stock().balance(sku, wh1));
        trade.documentService().submit(stale, as(operator), staleKey + "-submit");
        trade.documentService().approve(stale, as(approver), staleKey + "-approve");
        assertThrows(BusinessException.class, () -> trade.documentService().post(
                stale, as(operator), staleKey + "-post"));
        assertEquals(90_000, trade.stock().balance(sku, wh1));

        String overKey = key("overage");
        long over = trade.stocktakeService().createDraft(as(operator), wh1, DATE,
                List.of(new com.billing.trade.service.TradeStocktakeService.Count(
                        sku, unit, Quantity.of("12"), "盘盈")), overKey);
        trade.documentService().submit(over, as(operator), overKey + "-submit");
        trade.documentService().approve(over, as(approver), overKey + "-approve");
        trade.documentService().post(over, as(operator), overKey + "-post");
        assertEquals(120_000, trade.stock().balance(sku, wh1));
    }

    @Test
    @DisplayName("调拨撤销：目标库存回退、来源恢复，数量守恒")
    void transferVoidReversesBothSides() {
        receivePurchase("10");
        String transferKey = key("transfer-void");
        long transfer = trade.transferService().transfer(as(operator), wh1, wh2, DATE,
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("4"),
                        UnitPrice.ZERO, 0, "调拨", null)), transferKey);
        assertEquals(60_000, trade.stock().balance(sku, wh1));
        assertEquals(40_000, trade.stock().balance(sku, wh2));
        trade.documentService().voidPosted(transfer, as(operator), "调拨错误",
                transferKey + "-void");
        assertEquals(100_000, trade.stock().balance(sku, wh1));
        assertEquals(0, trade.stock().balance(sku, wh2));
        assertEquals(100_000, trade.stock().balance(sku, wh1) + trade.stock().balance(sku, wh2));
    }

    @Test
    @DisplayName("领料出库：库存减少；撤销后回补")
    void materialIssueAndVoid() {
        receivePurchase("5");
        String key = key("material");
        long issue = trade.documentService().createDraft(as(operator),
                new TradeDocumentCommands.Create(TradeDocumentType.MATERIAL_ISSUE,
                        TradeDocumentSubtype.MATERIAL_ISSUE, DATE, null, wh1, null, "领料",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of("2"), UnitPrice.ZERO, 0, "领料", null))),
                key + "-create");
        trade.documentService().submit(issue, as(operator), key + "-submit");
        trade.documentService().approve(issue, as(approver), key + "-approve");
        trade.documentService().post(issue, as(operator), key + "-post");
        assertEquals(30_000, trade.stock().balance(sku, wh1));
        trade.documentService().voidPosted(issue, as(operator), "领料错误", key + "-void");
        assertEquals(50_000, trade.stock().balance(sku, wh1));
    }

    private void approve(long order) {
        trade.orderService().submit(order, operator);
        trade.orderService().approve(order, approver, "同意");
    }

    private void receivePurchase(String quantity) {
        String k = key("purchase");
        long doc = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, wh1, null, "基础入库",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of("5.00"), 0, "商品", null))), k + "-create");
        trade.documentService().submit(doc, operator, k + "-submit");
        trade.documentService().approve(doc, operator, k + "-approve");
        trade.documentService().post(doc, operator, k + "-post");
    }

    private TradeOrderService.Create order(boolean purchase, long party, String quantity,
                                           String price) {
        return new TradeOrderService.Create(purchase, party, wh1, DATE,
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                        Quantity.of(quantity), UnitPrice.of(price), 0, "订单", null)));
    }

    private AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally { java.util.Arrays.fill(secret, '\0'); }
    }

    private long as(long operator) {
        family.securitySession().switchTo(operator == this.operator ? operatorSession : approverSession);
        return operator;
    }

    private void grantInventory(long operator) {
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

    private long wh(String code, String name) {
        return trade.masterData().insertWarehouse(new Warehouse(0, code, name, null,
                null, null, false, "ACTIVE"));
    }

    private long party(String code, String name, String role) {
        long id = trade.masterData().insertParty(new Party(0, code, name, null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(id, role);
        return id;
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

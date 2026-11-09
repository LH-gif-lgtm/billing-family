package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeRefundService;
import com.billing.trade.service.TradeReturnService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 独立复算：采购/销售净数量、库存、成本池、AR/AP、退款、质量数量、资金净额。 */
class ReturnRefundReconciliationTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private AccessContext creatorSession;
    private long creator;
    private long approver;
    private long supplierId;
    private long customerId;
    private long warehouseId;
    private long qcWarehouseId;
    private long damageWarehouseId;
    private long unitId;
    private long skuId;
    private long fundAccountId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        family = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION);
        var auth = family.authenticationService();
        long creatorIdentity = auth.identities().get(0).id();
        creatorSession = login(creatorIdentity);
        family.securitySession().switchTo(creatorSession);
        long approverIdentity = family.familyCollaborationService().createMember(
                creatorSession, "复算审核员", FamilyRole.MEMBER);
        trade = TradeServices.create(database, family);
        creator = trade.operators().insert("REC-OP", "复算操作员", creatorIdentity);
        approver = trade.operators().insert("REC-AUD", "复算审核员", approverIdentity);
        for (long op : List.of(creator, approver)) {
            for (var module : com.billing.trade.security.TradeModule.values()) {
                for (var operation : com.billing.trade.security.TradeOperation.values()) {
                    trade.operators().grant(op, module, operation, true);
                }
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unitId = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        qcWarehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "QC01", "待检仓",
                null, null, null, false, "ACTIVE"));
        damageWarehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "DM01", "破损仓",
                null, null, null, false, "ACTIVE"));
        supplierId = party("SUP01", "供应商", "SUPPLIER");
        customerId = party("CUS01", "客户", "CUSTOMER");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goods, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
        fundAccountId = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01",
                "现金", "CASH", "CNY", true, "ACTIVE", null));
        grantInventory(creator);
        grantInventory(approver);
    }

    private AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally { java.util.Arrays.fill(secret, '\0'); }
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

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("独立复算：净数量、库存、成本池、AR/AP、退款、质量、资金净额一致")
    void allInvariantsAfterMergedRefundsAndQuality() {
        long purchase = purchaseReceipt("20", "5.00");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payment = trade.payableService().recordDisbursement(creator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("pay"));
        trade.payableService().allocate(creator, payment, payable, TradeAmount.ofYuan("100.00"),
                key("alloc"));
        long sale = saleDoc("10", "10.00");
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("receipt"));
        trade.settlementService().allocate(creator, receipt, receivable,
                TradeAmount.ofYuan("100.00"), key("ar-alloc"));

        long purchaseReturn1 = purchaseReturn(purchase, "2");
        long purchaseReturn2 = purchaseReturn(purchase, "3");
        long saleReturn1 = saleReturn(sale, "2");
        long saleReturn2 = saleReturn(sale, "3");
        var qualities = trade.qualityService().search(creator, null, customerId, null, null,
                0, 100);
        assertEquals(2, qualities.size());
        assertEquals(50_000L, qualities.stream().mapToLong(
                com.billing.trade.repository.TradeQualityRepository.Quality::quantityScaled)
                .sum());
        var pending = trade.qualityService().search(creator, "PENDING_INSPECTION", customerId,
                null, null, 0, 100);
        assertEquals(2, pending.size());
        trade.qualityService().inspect(creator, pending.get(0).id(),
                com.billing.trade.service.TradeQualityService.Result.SALEABLE, null,
                "复算质检通过", key("q-pass"));
        var stillPending = trade.qualityService().search(creator, "PENDING_INSPECTION",
                customerId, null, null, 0, 100);
        assertEquals(1, stillPending.size());
        trade.qualityService().inspect(creator, stillPending.get(0).id(),
                com.billing.trade.service.TradeQualityService.Result.DAMAGED,
                damageWarehouseId, "复算破损", key("q-damage"));

        long purchaseObligation1 = trade.refunds().findByReturnDocument(purchaseReturn1).orElseThrow()
                .id();
        long purchaseObligation2 = trade.refunds().findByReturnDocument(purchaseReturn2).orElseThrow()
                .id();
        long saleObligation1 = trade.refunds().findByReturnDocument(saleReturn1).orElseThrow().id();
        long saleObligation2 = trade.refunds().findByReturnDocument(saleReturn2).orElseThrow().id();
        trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId, fundAccountId,
                DATE, "复算供应商退款",
                List.of(new TradeRefundService.AllocationLine(purchaseObligation1,
                                TradeAmount.ofYuan("10.00")),
                        new TradeRefundService.AllocationLine(purchaseObligation2,
                                TradeAmount.ofYuan("10.00"))),
                key("sup-ref"));
        trade.refundService().createMergedRefund(creator, "CUSTOMER", customerId, fundAccountId,
                DATE, "复算客户退款",
                List.of(new TradeRefundService.AllocationLine(saleObligation1,
                                TradeAmount.ofYuan("20.00")),
                        new TradeRefundService.AllocationLine(saleObligation2,
                                TradeAmount.ofYuan("20.00"))),
                key("cus-ref"));

        long purchaseNet = trade.documents().lines(purchase).stream()
                .mapToLong(line -> line.quantityScaled()
                        - trade.documents().postedReturnedQuantity(line.id())).sum();
        long saleNet = trade.documents().lines(sale).stream()
                .mapToLong(line -> line.quantityScaled()
                        - trade.documents().postedReturnedQuantity(line.id())).sum();
        assertEquals(150_000L, purchaseNet);
        assertEquals(50_000L, saleNet);

        var ap = trade.payables().findPayable(payable).orElseThrow();
        assertEquals(7_500L, ap.originalAmountMinor());
        assertEquals(7_500L, ap.paidMinor());
        assertEquals(0L, ap.balanceMinor());
        assertEquals(ap.grossAmountMinor() - ap.paidMinor() - ap.returnedMinor()
                - ap.offsetMinor(), ap.balanceMinor());

        var ar = trade.settlements().findReceivable(receivable).orElseThrow();
        assertEquals(5_000L, ar.originalAmountMinor());
        assertEquals(5_000L, ar.receivedMinor());
        assertEquals(0L, ar.balanceMinor());
        assertEquals(ar.grossAmountMinor() - ar.receivedMinor() - ar.returnedMinor()
                - ar.offsetMinor(), ar.balanceMinor());

        long mainQty = trade.stock().balance(skuId, warehouseId);
        long damageQty = trade.stock().balance(skuId, damageWarehouseId);
        assertEquals(80_000L, mainQty);
        assertEquals(20_000L, damageQty);
        assertEquals(100_000L, mainQty + damageQty);
        assertEquals(mainQty, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .quantityScaled());
        assertEquals(damageQty, com.billing.support.CostEngineFixture.from(database).pool(skuId, damageWarehouseId).orElseThrow()
                .quantityScaled());
        assertEquals(4_000L, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
        assertEquals(1_000L, com.billing.support.CostEngineFixture.from(database).pool(skuId, damageWarehouseId).orElseThrow()
                .amountMinor());

        assertEquals(1_000L, trade.refunds().find(purchaseObligation2).orElseThrow()
                .refundedMinor());
        assertEquals(2_000L, trade.refunds().find(saleObligation2).orElseThrow()
                .refundedMinor());
        assertEquals(-2_000L, trade.fundLedger().netAll());
        assertTrue(trade.fundLedger().netAll() == 2_000L - 4_000L);
    }

    private long purchaseReceipt(String quantity, String price) {
        String key = key("purchase");
        long doc = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplierId, warehouseId, null,
                        "复算采购入库",
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-c");
        trade.documentService().submit(doc, creator, key + "-s");
        trade.documentService().approve(doc, approver, key + "-a");
        trade.documentService().post(doc, creator, key + "-p");
        return doc;
    }

    private long saleDoc(String quantity, String price) {
        long order = trade.orderService().create(creator,
                new com.billing.trade.service.TradeOrderService.Create(false, customerId,
                        warehouseId, DATE,
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "销售", null))),
                key("sale"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        long line = trade.orders().lines(order).get(0).id();
        trade.fulfillmentService().ship(order, creator, DATE,
                List.of(new com.billing.trade.service.TradeOrderFulfillmentService.FulfillLine(
                        line, Quantity.of(quantity))), key("ship"));
        return trade.orders().fulfillments(order).get(0).documentId();
    }

    private long purchaseReturn(long source, String quantity) {
        long id = trade.returnService().createPurchaseReturn(creator, source, DATE, "复算采购退货",
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(source).get(0).id(), Quantity.of(quantity))),
                key("pret"));
        trade.returnService().submit(id, creator, key("ps"));
        trade.returnService().approve(id, approver, key("pa"));
        trade.returnService().post(id, creator, key("pp"));
        return id;
    }

    private long saleReturn(long source, String quantity) {
        long id = trade.returnService().createSaleReturn(creator, source, DATE, "复算销售退货",
                TradeReturnService.QualityDisposition.PENDING_INSPECTION, qcWarehouseId,
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(source).get(0).id(), Quantity.of(quantity))),
                key("sret"));
        trade.returnService().submit(id, creator, key("ss"));
        trade.returnService().approve(id, approver, key("sa"));
        trade.returnService().post(id, creator, key("sp"));
        return id;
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

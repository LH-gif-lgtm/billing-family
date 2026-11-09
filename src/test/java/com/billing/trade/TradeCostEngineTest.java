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
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeStocktakeService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P3-B 成本引擎：MAVG、FIFO、退货/调拨/盘点、调整与故障回滚。 */
class TradeCostEngineTest {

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
    private long unit;
    private long skuMavg;
    private long skuFifo;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        family = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION);
        var auth = family.authenticationService();
        long operatorIdentity = auth.identities().get(0).id();
        operatorSession = login(operatorIdentity);
        family.securitySession().switchTo(operatorSession);
        long approverIdentity = family.familyCollaborationService().createMember(
                operatorSession, "成本复核", FamilyRole.MEMBER);
        approverSession = login(approverIdentity);
        trade = TradeServices.create(database, family);
        operator = trade.operators().insert("COST1", "成本验收员", operatorIdentity);
        approver = trade.operators().insert("COST2", "成本复核", approverIdentity);
        for (long granted : List.of(operator, approver))
        for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                TradeModule.SALES, TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.FUND)) {
            for (TradeOperation op : TradeOperation.values()) {
                trade.operators().grant(granted, module, op, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        wh1 = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓", null,
                null, null, true, "ACTIVE"));
        wh2 = trade.masterData().insertWarehouse(new Warehouse(0, "WH02", "次仓", null,
                null, null, false, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unit, 0, "ACTIVE", null));
        skuMavg = trade.masterData().insertSku(new Sku(0, goods, "SKU-MAVG", null, unit,
                "ACTIVE"));
        skuFifo = trade.masterData().insertSku(new Sku(0, goods, "SKU-FIFO", null, unit,
                "ACTIVE"));
        grantInventory(operator);
        grantInventory(approver);
        trade.masterData().insertSkuUnit(skuMavg, unit, 1, 1, true);
        trade.masterData().insertSkuUnit(skuFifo, unit, 1, 1, true);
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
    @DisplayName("移动加权：连续两次采购后按当前均价出库，数量金额双核对")
    void movingAverageContinuousPurchaseAndSale() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "5.00", "10", key("mav-p1"));
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "7.00", "10", key("mav-p2"));
        assertPool(skuMavg, wh1, 200_000, 12_000);

        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuMavg,
                "20.00", "5", key("mav-sale"));
        assertPool(skuMavg, wh1, 150_000, 9_000);
        var entry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(sale).get(0);
        assertEquals("OUT", entry.direction());
        assertEquals(50_000, entry.quantityScaled());
        assertEquals(3_000, entry.amountMinor());
        assertEquals("MOVING_AVERAGE", entry.algorithm());
        assertEquals(1, entry.algorithmVersion());
        assertTrue(trade.costReconciliationService().reconcile().isEmpty());
    }

    @Test
    @DisplayName("FIFO：跨两个成本层出库，耗层明细与剩余层正确")
    void fifoConsumesOldestLayers() {
        com.billing.support.CostEngineFixture.from(database).setAlgorithm(skuFifo, "FIFO", 1);
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuFifo,
                "5.00", "10", key("fifo-p1"));
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuFifo,
                "7.00", "10", key("fifo-p2"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuFifo,
                "20.00", "15", key("fifo-sale"));

        var entry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(sale).get(0);
        assertEquals("FIFO", entry.algorithm());
        assertEquals(150_000, entry.quantityScaled());
        assertEquals(8_500, entry.amountMinor(), "10×5 + 5×7");
        var layers = com.billing.support.CostEngineFixture.from(database).layers(skuFifo, wh1);
        assertEquals(1, layers.size(), "第一层耗尽，只剩第二层 5 个");
        assertEquals(50_000, layers.get(0).remainingQuantityScaled());
        assertEquals(3_500, layers.get(0).remainingAmountMinor());
        assertPool(skuFifo, wh1, 50_000, 3_500);
        assertTrue(trade.costReconciliationService().reconcile().isEmpty());
    }

    @Test
    @DisplayName("销售退货按来源销售成本回库；采购退货按来源采购层冲减")
    void returnsUseSourceCost() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "5.00", "10", key("ret-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuMavg,
                "10.00", "4", key("ret-sale"));
        long saleLine = trade.documents().find(sale).orElseThrow().lines().get(0).id();
        long returnDoc = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN,
                skuMavg, "10.00", "2", key("ret-sale-return"), sale, saleLine);
        assertPool(skuMavg, wh1, 80_000, 4_000);
        var returnEntry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(returnDoc).get(0);
        assertEquals("IN", returnEntry.direction());
        assertEquals(1_000, returnEntry.amountMinor());

        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                skuMavg, "5.00", "10", key("ret-purchase2"));
        long purchaseLine = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long purchaseReturn = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RETURN, skuMavg, "5.00", "3",
                key("ret-purchase-return"), purchase, purchaseLine);
        var outEntry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(purchaseReturn).get(0);
        assertEquals("OUT", outEntry.direction());
        assertEquals(1_500, outEntry.amountMinor());
        assertTrue(outEntry.sourceLayerId() != null);
    }

    @Test
    @DisplayName("调拨：源仓出库成本 = 目标仓入库成本，总金额守恒")
    void transferConservesCost() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "5.00", "10", key("tr-purchase"));
        long transfer = trade.transferService().transfer(as(operator), wh1, wh2, DATE,
                List.of(new TradeDocumentCommands.Line(skuMavg, unit, 1, 1,
                        Quantity.of("4"), UnitPrice.of("5.00"), 0, "调拨", null)),
                key("tr"));
        assertPool(skuMavg, wh1, 60_000, 3_000);
        assertPool(skuMavg, wh2, 40_000, 2_000);
        var entries = com.billing.support.CostEngineFixture.from(database).entriesForDocument(transfer);
        assertEquals(2, entries.size());
        assertEquals(2_000, entries.get(0).amountMinor());
        assertEquals(2_000, entries.get(1).amountMinor());
        assertEquals(5_000, com.billing.support.CostEngineFixture.from(database).pool(skuMavg, wh1).orElseThrow()
                .amountMinor() + com.billing.support.CostEngineFixture.from(database).pool(skuMavg, wh2).orElseThrow()
                .amountMinor(), "调拨前后总成本守恒");
        assertTrue(trade.costReconciliationService().reconcile().isEmpty());
    }

    @Test
    @DisplayName("盘亏与报损按当前成本出库；库存数量与成本池同步")
    void stocktakeShortageAndDamageUseCurrentCost() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "5.00", "10", key("st-purchase"));
        long stocktake = trade.stocktakeService().createDraft(as(operator), wh1, DATE,
                List.of(new TradeStocktakeService.Count(skuMavg, unit, Quantity.of("8"),
                        "盘亏")), key("st"));
        trade.documentService().submit(stocktake, as(operator), key("st-submit"));
        trade.documentService().approve(stocktake, as(approver), key("st-approve"));
        trade.documentService().post(stocktake, as(operator), key("st-post"));
        assertPool(skuMavg, wh1, 80_000, 4_000);
        var stocktakeEntry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(stocktake).get(0);
        assertEquals("OUT", stocktakeEntry.direction());
        assertEquals(1_000, stocktakeEntry.amountMinor());

        long damage = post(TradeDocumentType.DAMAGE, TradeDocumentSubtype.DAMAGE, skuMavg,
                "0.00", "1", key("damage"));
        assertPool(skuMavg, wh1, 70_000, 3_500);
        var damageEntry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(damage).get(0);
        assertEquals("OUT", damageEntry.direction());
        assertEquals(500, damageEntry.amountMinor());
    }

    @Test
    @DisplayName("成本调整：幂等、正负调整、关账与权限拒绝")
    void costAdjustmentIsControlled() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "5.00", "10", key("adj-purchase"));
        String k = key("adj");
        long first = trade.costAdjustmentService().adjust(operator, skuMavg, wh1,
                TradeAmount.ofYuan("2.00"), DATE, "运杂费", k);
        long replay = trade.costAdjustmentService().adjust(operator, skuMavg, wh1,
                TradeAmount.ofYuan("2.00"), DATE, "运杂费", k);
        assertEquals(first, replay);
        assertPool(skuMavg, wh1, 100_000, 5_200);
        trade.costAdjustmentService().adjust(operator, skuMavg, wh1,
                TradeAmount.ofYuan("-1.00"), DATE, "调整", key("adj-minus"));
        assertPool(skuMavg, wh1, 100_000, 5_100);
        assertThrows(BusinessException.class, () -> trade.costAdjustmentService().adjust(
                operator, skuMavg, wh1, TradeAmount.ofYuan("-60.00"), DATE, "超额",
                key("adj-over")));
        assertThrows(BusinessException.class, () -> trade.costAdjustmentService().adjust(
                operator, skuMavg, wh1, TradeAmount.ZERO, DATE, "零",
                key("adj-zero")));

        long denied = trade.operators().insert("COST-DENIED", "无权限", null);
        assertThrows(TradeAccessDeniedException.class, () -> trade.costAdjustmentService()
                .adjust(denied, skuMavg, wh1, TradeAmount.ofYuan("1.00"), DATE, "权限",
                        key("adj-denied")));

        trade.periods().upsert(new BusinessPeriod(0, "2026-10", LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 31), "CLOSED"));
        assertThrows(BusinessException.class, () -> trade.costAdjustmentService().adjust(
                operator, skuMavg, wh1, TradeAmount.ofYuan("1.00"),
                LocalDate.of(2026, 10, 15), "关账", key("adj-closed")));
        trade.costAdjustmentService().adjustCorrection(operator, skuMavg, wh1,
                TradeAmount.ofYuan("0.50"), "2026-10", DATE, "跨期成本差异更正",
                key("adj-correction"));
        assertPool(skuMavg, wh1, 100_000, 5_150);
    }

    @Test
    @DisplayName("成本不足时整笔过账回滚：库存、应收、单据状态不留半套数据")
    void costFailureRollsBackPosting() {
        trade.stock().applyDelta(skuMavg, wh1, 10_000);
        long sale = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuMavg,
                "10.00", "1", key("cost-fault"));
        assertThrows(BusinessException.class, () -> trade.documentService().post(sale,
                operator, key("cost-fault-post")));
        assertEquals(10_000, trade.stock().balance(skuMavg, wh1));
        assertEquals(TradeDocumentStatus.APPROVED,
                trade.documents().find(sale).orElseThrow().status());
        assertTrue(trade.settlements().findReceivableByDocument(sale).isEmpty());
        assertTrue(com.billing.support.CostEngineFixture.from(database).entriesForDocument(sale).isEmpty());
    }

    @Test
    @DisplayName("FIFO 成本层被消耗后禁止切换算法；有库存时切换被拒绝")
    void algorithmSwitchBlockedWithStock() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg,
                "5.00", "1", key("switch-purchase"));
        assertThrows(BusinessException.class, () -> com.billing.support.CostEngineFixture.from(database).setAlgorithm(
                skuMavg, "FIFO", 2));
        assertEquals("MOVING_AVERAGE", com.billing.support.CostEngineFixture.from(database).algorithm(skuMavg));
    }

    @Test
    @DisplayName("FIFO 销售退货按来源成本建新层；后续出库按层顺序消耗")
    void fifoSaleReturnUsesSourceCostLayer() {
        com.billing.support.CostEngineFixture.from(database).setAlgorithm(skuFifo, "FIFO", 1);
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuFifo,
                "5.00", "10", key("fifo-ret-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuFifo,
                "10.00", "4", key("fifo-ret-sale"));
        long saleLine = trade.documents().find(sale).orElseThrow().lines().get(0).id();
        post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN, skuFifo,
                "10.00", "2", key("fifo-ret-return"), sale, saleLine);
        assertPool(skuFifo, wh1, 80_000, 4_000);
        assertEquals(2, com.billing.support.CostEngineFixture.from(database).layers(skuFifo, wh1).size());

        long finalSale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuFifo,
                "10.00", "8", key("fifo-ret-final-sale"));
        assertPool(skuFifo, wh1, 0, 0);
        assertEquals(4_000, com.billing.support.CostEngineFixture.from(database).entriesForDocument(finalSale).get(0)
                .amountMinor());
    }

    @Test
    @DisplayName("单据撤销反做成本：成本分录 REVERSED，池与成本层恢复，不删除历史")
    void voidRestoresCostAndMarksEntryReversed() {
        long purchase = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, skuMavg, "5.00", "4", key("void-cost-p"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuMavg,
                "10.00", "4", key("void-cost-sale"));
        assertPool(skuMavg, wh1, 0, 0);
        trade.documentService().voidPosted(sale, operator, "成本撤销", key("void-cost"));
        assertPool(skuMavg, wh1, 40_000, 2_000);
        var entries = com.billing.support.CostEngineFixture.from(database).entriesForDocument(sale);
        assertEquals("REVERSED", entries.get(0).status());
        assertEquals(1, com.billing.support.CostEngineFixture.from(database).layers(skuMavg, wh1).size());
        assertEquals("POSTED", trade.documents().find(purchase).orElseThrow().status().name());
        assertTrue(trade.costReconciliationService().reconcile().isEmpty());
    }

    @Test
    @DisplayName("FIFO 来源层已消耗：采购退货按当前 FIFO 层受控替代计价，不建负层")
    void fifoConsumedSourceLayerUsesControlledFallback() {
        com.billing.support.CostEngineFixture.from(database).setAlgorithm(skuFifo, "FIFO", 1);
        long purchaseA = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, skuFifo, "5.00", "2",
                key("fb-purchase-a"));
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, skuFifo,
                "7.00", "10", key("fb-purchase-b"));
        post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, skuFifo, "10.00", "2",
                key("fb-sale"));
        long sourceLine = trade.documents().find(purchaseA).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RETURN, skuFifo, "5.00", "2",
                key("fb-return"), purchaseA, sourceLine);

        var entry = com.billing.support.CostEngineFixture.from(database).entriesForDocument(returned).get(0);
        assertEquals(1_400, entry.amountMinor(), "2×当前 FIFO 层 7.00");
        assertEquals("CURRENT_FIFO", entry.costBasis());
        assertTrue(entry.fallbackReason() != null && !entry.fallbackReason().isBlank());
        assertPool(skuFifo, wh1, 80_000, 5_600);
        assertEquals(1, com.billing.support.CostEngineFixture.from(database).layers(skuFifo, wh1).size());
        assertTrue(trade.costReconciliationService().reconcile().isEmpty());
    }

    // ============================ helpers ============================

    private void assertPool(long skuId, long warehouseId, long quantity, long amount) {
        var pool = com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow();
        assertEquals(quantity, pool.quantityScaled());
        assertEquals(amount, pool.amountMinor());
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long skuId,
                      String price, String quantity, String key) {
        long id = draft(type, subtype, skuId, price, quantity, key);
        trade.documentService().post(id, as(operator), key + "-post");
        return id;
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long skuId,
                      String price, String quantity, String key, long sourceDoc,
                      long sourceLine) {
        long party = type == TradeDocumentType.PURCHASE ? supplier : customer;
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh1, sourceDoc,
                        "P3B", List.of(new TradeDocumentCommands.Line(skuId, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品",
                                sourceLine))), key + "-create");
        trade.documentService().submit(id, as(operator), key + "-submit");
        trade.documentService().approve(id, as(approver), key + "-approve");
        trade.documentService().post(id, as(operator), key + "-post");
        return id;
    }

    private long draft(TradeDocumentType type, TradeDocumentSubtype subtype, long skuId,
                       String price, String quantity, String key) {
        long party = type == TradeDocumentType.PURCHASE ? supplier : customer;
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh1, null,
                        "P3B", List.of(new TradeDocumentCommands.Line(skuId, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(id, as(operator), key + "-submit");
        trade.documentService().approve(id, as(approver), key + "-approve");
        return id;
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

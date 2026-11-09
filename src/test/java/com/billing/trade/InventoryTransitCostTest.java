package com.billing.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.*;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeInventoryOperationService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Source-cost isolation, not just company-wide conservation. Real sessions, synthetic SQLite only. */
class InventoryTransitCostTest {
    private static final LocalDate DATE = LocalDate.of(2026, 11, 8);
    @TempDir Path temp;
    private Database db;
    private AppServices family;
    private TradeServices trade;
    private AccessContext creatorSession, approverSession;
    private long creator, approver, sourceA, sourceB, targetA, targetB, transit, sku, unit, supplier;

    @BeforeEach void setup() {
        db = TempDb.freshDatabase(temp);
        family = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION);
        long identityA = family.authenticationService().identities().get(0).id();
        creatorSession = login(identityA);
        family.securitySession().switchTo(creatorSession);
        long identityB = family.familyCollaborationService().createMember(creatorSession, "成本复核B", FamilyRole.MEMBER);
        approverSession = login(identityB);
        trade = TradeServices.create(db, family);
        creator = operator("COST-A", identityA);
        approver = operator("COST-B", identityB);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", DATE.withDayOfMonth(1), DATE.withDayOfMonth(30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "件", 0, "ACTIVE"));
        sourceA = warehouse("SA"); sourceB = warehouse("SB");
        targetA = warehouse("TA"); targetB = warehouse("TB");
        transit = trade.masterData().findWarehouseByCode("SYS-TRANSIT").orElseThrow().id();
        long goods = trade.masterData().insertGoods(new Goods(0, "TG", "合成商品", "GOODS", unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "TS", null, unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        grantInventory(creator);
        grantInventory(approver);
        supplier = trade.masterData().insertParty(new Party(0, "SUP", "合成供应商", null, null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
    }

    @AfterEach void close() { if (db != null) db.close(); }

    @ParameterizedTest @ValueSource(strings = {"MOVING_AVERAGE", "FIFO"})
    void differentMotherCostsStayIsolatedWhenCheapReceiptComesFirst(String algorithm) {
        mixedReceipts(algorithm, false);
    }

    @ParameterizedTest @ValueSource(strings = {"MOVING_AVERAGE", "FIFO"})
    void differentMotherCostsStayIsolatedWhenExpensiveReceiptComesFirst(String algorithm) {
        mixedReceipts(algorithm, true);
    }

    private void mixedReceipts(String algorithm, boolean expensiveFirst) {
        com.billing.support.CostEngineFixture.from(db).setAlgorithm(sku, algorithm, 1);
        purchase(sourceA, "5", "5.00"); purchase(sourceB, "5", "15.00");
        long a = approved(sourceA, targetA, "5"), b = approved(sourceB, targetB, "5");
        ship(a, "5"); ship(b, "5");
        if (expensiveFirst) { receive(b, "2"); receive(a, "3"); }
        else { receive(a, "3"); receive(b, "2"); }
        assertPool(targetA, 30_000, 1500); assertPool(targetB, 20_000, 3000);
        assertPool(transit, 50_000, 5500);
        assertEquals(1000, progress(a).inTransitCostMinor());
        assertEquals(4500, progress(b).inTransitCostMinor());
        receive(a, "2"); receive(b, "3");
        assertPool(targetA, 50_000, 2500); assertPool(targetB, 50_000, 7500);
        assertPool(transit, 0, 0);
        assertEquals(0, progress(a).inTransitCostMinor()); assertEquals(0, progress(b).inTransitCostMinor());
        assertTrue(com.billing.support.CostEngineFixture.from(db).layers(sku, transit).isEmpty(), "来源层不能在收货后仍假装未消耗");
        trade.inventoryOperationService().reverseTransfer(a, as(approver), "独立冲正低成本单", key());
        assertPool(sourceA, 50_000, 2500); assertPool(targetA, 0, 0);
        assertPool(targetB, 50_000, 7500); assertPool(transit, 0, 0);
        trade.inventoryOperationService().reverseTransfer(b, as(approver), "再冲正另一单", key());
        assertPool(sourceB, 50_000, 7500); assertPool(targetB, 0, 0); assertPool(transit, 0, 0);
    }

    @ParameterizedTest @ValueSource(strings = {"MOVING_AVERAGE", "FIFO"})
    void multipleShipmentsAllocateExactMinorUnitsAndReverseTheirOwnLayers(String algorithm) {
        com.billing.support.CostEngineFixture.from(db).setAlgorithm(sku, algorithm, 1);
        purchase(sourceA, "3", "0.003333");
        long a = approved(sourceA, targetA, "6"); ship(a, "3");
        purchase(sourceA, "3", "0.006667"); ship(a, "3");
        assertPool(transit, 60_000, 3);
        receive(a, "4"); assertPool(targetA, 40_000, 2); assertPool(transit, 20_000, 1);
        var receipt = trade.inventoryOperationService().moves(as(creator), a).stream().filter(m -> "RECEIVE".equals(m.moveType())).findFirst().orElseThrow();
        var out = com.billing.support.CostEngineFixture.from(db).entriesForDocument(receipt.childDocumentId()).stream().filter(e -> "OUT".equals(e.direction())).findFirst().orElseThrow();
        assertEquals(2, new TradeCostRepository(db.connections()).entryLayers(out.id()).size());
        receive(a, "1"); receive(a, "1");
        assertPool(targetA, 60_000, 3); assertPool(transit, 0, 0);
        trade.inventoryOperationService().reverseTransfer(a, as(approver), "分币冲正", key());
        assertPool(sourceA, 60_000, 3); assertPool(targetA, 0, 0); assertPool(transit, 0, 0);
    }

    @Test void receiptReplayDoesNotConsumeLayersOrCostTwice() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5");
        String request = key(); var moves = moves(a, "2");
        trade.inventoryOperationService().receive(a, as(creator), moves, request);
        String before = facts();
        trade.inventoryOperationService().receive(a, as(creator), moves, request);
        assertEquals(before, facts()); assertPool(targetA, 20_000, 1000); assertPool(transit, 30_000, 1500);
    }

    @Test void genericTransferCannotTakeUnownedTransitStock() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5");
        String before = facts();
        assertThrows(BusinessException.class, () -> trade.transferService().transfer(as(creator), transit, targetB,
                DATE, List.of(line("1", "0")), key()));
        assertEquals(before, facts()); assertPool(transit, 50_000, 2500);
    }

    @Test void genericPostingCannotRedirectOneMothersCostToAnotherWarehouse() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5");
        long wrongTarget = trade.documentService().createDraft(as(creator), new TradeDocumentCommands.Create(
                TradeDocumentType.TRANSFER, TradeDocumentSubtype.TRANSFER_SAME_PRICE, DATE, null, transit, a,
                "合成越来源目标检查", List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of("1"),
                UnitPrice.ZERO, 0, "合成", parentLine(a)))), key());
        trade.documents().setTargetWarehouse(wrongTarget, targetB);
        trade.documentService().submit(wrongTarget, as(creator), key());
        trade.documentService().approve(wrongTarget, as(approver), key());
        String before = facts();
        assertThrows(BusinessException.class, () -> trade.documentService().post(wrongTarget, as(creator), key()));
        assertEquals(before, facts()); assertPool(transit, 50_000, 2500);
    }

    @Test void historicUntrackedReceiptLayersRequireReviewNotSilentRepricing() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5"); receive(a, "2");
        // Reproduce the old moving-average receipt: pool/progress moved, but source layer never consumed.
        try (var ps = db.connections().writeConnection().prepareStatement("UPDATE biz_cost_layer SET remaining_quantity_scaled=original_quantity_scaled,remaining_amount_minor=original_amount_minor,status='OPEN' WHERE warehouse_id=?")) {
            ps.setLong(1, transit); assertEquals(1, ps.executeUpdate());
        }
        String before = facts();
        assertThrows(BusinessException.class, () -> receive(a, "1"));
        assertEquals(before, facts());
    }

    @Test void insufficientMotherCostIsRejectedNotClampedToZero() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5");
        try (var ps = db.connections().writeConnection().prepareStatement("UPDATE biz_inventory_progress SET in_transit_cost_minor=0 WHERE document_line_id=?")) {
            ps.setLong(1, parentLine(a)); assertEquals(1, ps.executeUpdate());
        }
        String before = facts(); assertThrows(BusinessException.class, () -> receive(a, "1")); assertEquals(before, facts());
    }

    @Test void repositoryCannotHideCostOverdrawBehindAZeroClamp() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5");
        String before = facts();
        var operations = new com.billing.trade.repository.TradeInventoryOperationRepository(db.connections());
        assertThrows(BusinessException.class, () -> operations.addReceived(parentLine(a), 10_000, 2501));
        assertEquals(before, facts());
    }

    @Test void concurrentReceiptsCannotConsumeTheSameSourceCostTwice() throws Exception {
        purchase(sourceA, "5", "5"); long a = approved(sourceA, targetA, "5"); ship(a, "5");
        var requests = moves(a, "4"); as(creator);
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> receive = () -> {
                ready.countDown();
                assertTrue(start.await(10, java.util.concurrent.TimeUnit.SECONDS));
                try { trade.inventoryOperationService().receive(a, creator, requests, key()); return true; }
                catch (BusinessException denied) { return false; }
            };
            var first = executor.submit(receive); var second = executor.submit(receive);
            assertTrue(ready.await(10, java.util.concurrent.TimeUnit.SECONDS)); start.countDown();
            int successes = (first.get(15, java.util.concurrent.TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(15, java.util.concurrent.TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, successes);
        }
        assertPool(targetA, 40_000, 2000); assertPool(transit, 10_000, 500);
        assertEquals(2, trade.inventoryOperationService().moves(as(creator), a).size(), "一笔调出、一笔成功调入");
    }

    @ParameterizedTest @ValueSource(strings = {"MOVING_AVERAGE", "FIFO"})
    void partialReceiptReversalRestoresSourceAndDoesNotTouchOtherMother(String algorithm) throws Exception {
        com.billing.support.CostEngineFixture.from(db).setAlgorithm(sku, algorithm, 1);
        purchase(sourceA, "5", "5"); purchase(sourceB, "5", "15");
        long a = approved(sourceA, targetA, "5"), b = approved(sourceB, targetB, "5");
        ship(a, "5"); ship(b, "5"); receive(a, "2");
        trade.inventoryOperationService().reverseTransfer(a, as(approver), "取消部分收货", key());
        assertPool(sourceA, 50_000, 2500); assertPool(targetA, 0, 0); assertPool(transit, 50_000, 7500);
        receive(b, "5"); assertPool(targetB, 50_000, 7500); assertPool(transit, 0, 0);
        String before = facts(); assertThrows(BusinessException.class, () -> receive(a, "1")); assertEquals(before, facts());
    }

    private void grantInventory(long operator) {
        var permissions = new com.billing.trade.repository.TradeInventoryPermissionRepository(
                db.connections());
        var warehouses = trade.masterData().listWarehouses().stream()
                .filter(w -> !"SYS-TRANSIT".equals(w.code())).toList();
        for (var action : com.billing.trade.security.InventoryAction.values()) {
            permissions.setAction(operator, action, true);
            for (var warehouse : warehouses) {
                permissions.setWarehouse(operator, warehouse.id(), action, true);
            }
        }
    }

    private AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try { family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally { java.util.Arrays.fill(secret, '\0'); }
    }
    private long operator(String code, long identity) {
        long id = trade.operators().insert(code, code, identity);
        for (var module : com.billing.trade.security.TradeModule.values())
            for (var op : com.billing.trade.security.TradeOperation.values()) trade.operators().grant(id, module, op, true);
        return id;
    }
    private long as(long operator) { family.securitySession().switchTo(operator == creator ? creatorSession : approverSession); return operator; }
    private long warehouse(String code) { return trade.masterData().insertWarehouse(new Warehouse(0, code, code, null, null, null, false, "ACTIVE")); }
    private TradeDocumentCommands.Line line(String quantity, String price) { return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(quantity), UnitPrice.of(price), 0, "合成", null); }
    private void purchase(long wh, String quantity, String price) {
        long d = trade.documentService().createDraft(as(creator), new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, wh, null, "合成采购", List.of(line(quantity, price))), key());
        trade.documentService().submit(d, as(creator), key()); trade.documentService().approve(d, as(approver), key());
        trade.documentService().post(d, as(creator), key());
    }
    private long approved(long source, long target, String quantity) {
        long d = trade.inventoryOperationService().createTransfer(as(creator), source, target, DATE, List.of(line(quantity, "0")), "合成母单", key());
        trade.inventoryOperationService().submitTransfer(d, as(creator), key());
        trade.inventoryOperationService().approveTransfer(d, as(approver), key()); return d;
    }
    private long parentLine(long doc) { return trade.documents().lines(doc).get(0).id(); }
    private List<TradeInventoryOperationService.MoveLine> moves(long doc, String quantity) { return List.of(new TradeInventoryOperationService.MoveLine(parentLine(doc), Quantity.of(quantity))); }
    private void ship(long doc, String quantity) { trade.inventoryOperationService().ship(doc, as(creator), moves(doc, quantity), key()); }
    private void receive(long doc, String quantity) { trade.inventoryOperationService().receive(doc, as(creator), moves(doc, quantity), key()); }
    private com.billing.trade.repository.TradeInventoryOperationRepository.Progress progress(long doc) { return trade.inventoryOperationService().progress(as(creator), parentLine(doc)); }
    private void assertPool(long wh, long qty, long amount) { var pool = com.billing.support.CostEngineFixture.from(db).pool(sku, wh).orElseThrow(); assertEquals(qty, pool.quantityScaled()); assertEquals(amount, pool.amountMinor()); assertEquals(qty, trade.stock().balance(sku, wh)); }
    private String key() { return UUID.randomUUID().toString(); }
    private String facts() throws Exception {
        var text = new StringBuilder();
        for (String table : List.of("biz_document", "biz_document_line", "biz_stock_balance", "biz_stock_ledger", "biz_cost_pool", "biz_cost_layer", "biz_cost_entry", "biz_cost_entry_layer", "biz_inventory_progress", "biz_inventory_move")) {
            try (var ps = db.connections().writeConnection().prepareStatement("SELECT * FROM " + table + " ORDER BY rowid"); var rs = ps.executeQuery()) {
                text.append(table); while (rs.next()) for (int c = 1; c <= rs.getMetaData().getColumnCount(); c++) text.append('|').append(rs.getString(c));
            }
        }
        return text.toString();
    }
}

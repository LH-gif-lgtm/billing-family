package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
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
import com.billing.trade.service.TradeInventoryOperationService;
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

class InventoryOperationsTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 8);

    @TempDir
    Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private AccessContext creatorSession;
    private AccessContext approverSession;
    private long creator;
    private long approver;
    private long supplierId;
    private long warehouseId;
    private long targetWarehouseId;
    private long unitId;
    private long skuId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        family = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION);
        var auth = family.authenticationService();
        long identityCreator = auth.identities().get(0).id();
        creatorSession = login(identityCreator);
        family.securitySession().switchTo(creatorSession);
        long identityApprover = family.familyCollaborationService().createMember(
                creatorSession, "库存审核员", FamilyRole.MEMBER);
        approverSession = login(identityApprover);
        trade = TradeServices.create(database, family);
        creator = trade.operators().insert("INV-OP", "库存操作员", identityCreator);
        approver = trade.operators().insert("INV-AUD", "库存审核员", identityApprover);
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
        targetWarehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH02", "分仓",
                null, null, null, false, "ACTIVE"));
        supplierId = trade.masterData().insertParty(new Party(0, "SUP01", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplierId, "SUPPLIER");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goods, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
        grantInventory(creator);
        grantInventory(approver);
        purchase("20", "5.00");
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("调拨：部分调出/部分调入、在途守恒、成本守恒、完成后冲正")
    void transferPartialAndReversal() {
        long transfer = transfer("5");
        trade.inventoryOperationService().submitTransfer(transfer, as(creator), key("ts"));
        trade.inventoryOperationService().approveTransfer(transfer, as(approver), key("ta"));
        long line = trade.documents().lines(transfer).get(0).id();
        trade.inventoryOperationService().ship(transfer, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("2"))),
                key("ship1"));
        trade.inventoryOperationService().ship(transfer, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("3"))),
                key("ship2"));
        assertEquals(150_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(0L, trade.stock().balance(skuId, targetWarehouseId));
        long transit = trade.masterData().findWarehouseByCode(TradeInventoryOperationService.TRANSIT_WAREHOUSE_CODE)
                .orElseThrow().id();
        assertEquals(50_000L, trade.stock().balance(skuId, transit));
        trade.inventoryOperationService().receive(transfer, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("2"))),
                key("recv1"));
        assertEquals(30_000L, trade.stock().balance(skuId, transit));
        trade.inventoryOperationService().receive(transfer, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("3"))),
                key("recv2"));
        assertEquals(0L, trade.stock().balance(skuId, transit));
        assertEquals(50_000L, trade.stock().balance(skuId, targetWarehouseId));
        assertEquals(150_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(7_500L, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
        assertEquals(2_500L, com.billing.support.CostEngineFixture.from(database).pool(skuId, targetWarehouseId).orElseThrow()
                .amountMinor());
        assertEquals("POSTED", trade.documents().find(transfer).orElseThrow().status().name());
        trade.inventoryOperationService().reverseTransfer(transfer, as(approver), "调拨冲正",
                key("tr"));
        assertEquals("VOIDED", trade.documents().find(transfer).orElseThrow().status().name());
        assertEquals(200_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(0L, trade.stock().balance(skuId, targetWarehouseId));
        assertEquals(10_000L, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
    }

    @Test
    @DisplayName("领料：部分发料、退料、完成；不超过批准/已发数量")
    void materialIssueAndReturn() {
        long request = trade.inventoryOperationService().createMaterialRequest(as(creator),
                warehouseId, DATE, "生产部", "项目A", "生产领用",
                List.of(line("4")), key("mr"));
        trade.inventoryOperationService().submitMaterial(request, as(creator), key("ms"));
        trade.inventoryOperationService().approveMaterial(request, as(approver), key("ma"));
        long line = trade.documents().lines(request).get(0).id();
        trade.inventoryOperationService().issue(request, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("2"))),
                key("i1"));
        trade.inventoryOperationService().issue(request, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("1"))),
                key("i2"));
        trade.inventoryOperationService().returnMaterial(request, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("1"))),
                "退回未使用", key("r1"));
        assertEquals(180_000L, trade.stock().balance(skuId, warehouseId));
        var returned = trade.inventoryOperationService().moves(as(creator), request).stream()
                .filter(m -> "RETURN".equals(m.moveType())).findFirst().orElseThrow();
        assertEquals(500L, returned.costMinor(), "退料移动必须记录实际入库成本，不能记录为零");
        assertEquals(returned.costMinor(), com.billing.support.CostEngineFixture.from(database).entriesForDocument(returned.childDocumentId())
                .stream().filter(e -> "IN".equals(e.direction())).mapToLong(e -> e.amountMinor()).sum());
        trade.inventoryOperationService().issue(request, as(creator),
                List.of(new TradeInventoryOperationService.MoveLine(line, Quantity.of("1"))),
                key("i3"));
        assertEquals(170_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals("POSTED", trade.documents().find(request).orElseThrow().status().name());
        assertThrows(BusinessException.class, () -> trade.inventoryOperationService().issue(
                request, as(creator), List.of(new TradeInventoryOperationService.MoveLine(
                        line, Quantity.of("1"))), key("over-issue")));
        assertThrows(BusinessException.class, () -> trade.inventoryOperationService().returnMaterial(
                request, as(creator), List.of(new TradeInventoryOperationService.MoveLine(
                        line, Quantity.of("4"))), "超退", key("over-return")));
    }

    @Test
    @DisplayName("报损与盘点：库存/成本调整、快照过期拒绝、重复报损拒绝")
    void scrapAndStocktake() {
        assertThrows(BusinessException.class, () -> trade.inventoryOperationService().ship(
                0, as(creator), List.of(), key("none")));
        long scrap = trade.inventoryOperationService().createScrap(as(creator), warehouseId,
                DATE, List.of(line("2")), null, "破损", key("scrap"));
        trade.inventoryOperationService().submitScrap(scrap, as(creator), key("ss"));
        trade.inventoryOperationService().approveScrap(scrap, as(approver), key("sa"));
        trade.inventoryOperationService().postScrap(scrap, as(creator), null, key("sp"));
        assertEquals(180_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(9_000L, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .amountMinor());

        long count = trade.stocktakeService().createDraft(as(creator), warehouseId, DATE,
                List.of(new TradeStocktakeService.Count(skuId, unitId, Quantity.of("19"),
                        "盘盈")), key("count"));
        trade.documentService().submit(count, as(creator), key("cs"));
        trade.documentService().approve(count, as(approver), key("ca"));
        trade.documentService().post(count, as(creator), key("cp"));
        assertEquals(190_000L, trade.stock().balance(skuId, warehouseId));

        long stale = trade.stocktakeService().createDraft(as(creator), warehouseId, DATE,
                List.of(new TradeStocktakeService.Count(skuId, unitId, Quantity.of("18"),
                        "过期快照")), key("stale"));
        trade.documentService().submit(stale, as(creator), key("sts"));
        trade.documentService().approve(stale, as(approver), key("sta"));
        purchase("1", "5.00");
        assertThrows(BusinessException.class,
                () -> trade.documentService().post(stale, as(creator), key("stp")));
    }

    @Test
    @DisplayName("盘点：数量回到原值仍须拒绝过期快照，且不得产生盘点库存写入")
    void stocktakeRejectsNetZeroInterveningMovements() {
        long count = stocktake("19");
        purchase("1", "15.00");
        long scrap = trade.inventoryOperationService().createScrap(as(creator), warehouseId,
                DATE, List.of(line("1")), null, "期间移动", key("scrap-net-zero"));
        trade.inventoryOperationService().submitScrap(scrap, as(creator), key("ss"));
        trade.inventoryOperationService().approveScrap(scrap, as(approver), key("sa"));
        trade.inventoryOperationService().postScrap(scrap, as(creator), null, key("sp"));
        assertEquals(200_000L, trade.stock().balance(skuId, warehouseId));
        long watermark = trade.stock().ledgerWatermark(skuId, warehouseId);
        long cost = com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow().amountMinor();
        assertThrows(BusinessException.class, () -> trade.documentService().post(count, as(creator), key("stale-post")));
        assertEquals(watermark, trade.stock().ledgerWatermark(skuId, warehouseId));
        assertEquals(cost, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow().amountMinor());
        assertEquals("APPROVED", trade.documents().find(count).orElseThrow().status().name());
    }

    @Test
    void stocktakeRecordsRealCostAndWatermarkAndRejectsHistoricUnknown() throws Exception {
        long count = stocktake("19");
        var snapshots = new com.billing.trade.repository.TradeInventoryOperationRepository(database.connections()).snapshots(count);
        assertEquals(10_000L, snapshots.get(0).bookCostMinor());
        assertEquals(trade.stock().ledgerWatermark(skuId, warehouseId), snapshots.get(0).ledgerWatermark());
        // Synthetic V15 historical snapshot, not a production data update.
        try (var ps = database.connections().writeConnection().prepareStatement(
                "UPDATE biz_stocktake_snapshot SET ledger_watermark=NULL WHERE document_id=?")) {
            ps.setLong(1, count); assertEquals(1, ps.executeUpdate());
        }
        assertThrows(BusinessException.class, () -> trade.documentService().post(count, as(creator), key("historic-post")));
        assertEquals(200_000L, trade.stock().balance(skuId, warehouseId));
    }

    @Test
    void unrelatedWarehouseMovementDoesNotInvalidateSnapshot() {
        long count = stocktake("19");
        String request = key("other-warehouse");
        long purchase = trade.documentService().createDraft(as(creator), new TradeDocumentCommands.Create(
                TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, DATE,
                supplierId, targetWarehouseId, null, "另一仓库入库", List.of(line("1"))), request);
        trade.documentService().submit(purchase, as(creator), request + "s");
        trade.documentService().approve(purchase, as(approver), request + "a");
        trade.documentService().post(purchase, as(creator), request + "p");
        trade.documentService().post(count, as(creator), key("count-post"));
        assertEquals(190_000L, trade.stock().balance(skuId, warehouseId));
    }

    @Test
    void missingCostEvidenceRollsBackSnapshotAndDraft() throws Exception {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "DELETE FROM biz_cost_pool WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, skuId); ps.setLong(2, warehouseId); assertEquals(1, ps.executeUpdate());
        }
        long before;
        try (var ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM biz_document"); var rs = ps.executeQuery()) {
            rs.next(); before = rs.getLong(1);
        }
        assertThrows(BusinessException.class, () -> stocktake("19"));
        try (var ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM biz_document"); var rs = ps.executeQuery()) {
            rs.next(); assertEquals(before, rs.getLong(1));
        }
    }

    private long stocktake(String quantity) {
        long count = trade.stocktakeService().createDraft(as(creator), warehouseId, DATE,
                List.of(new TradeStocktakeService.Count(skuId, unitId, Quantity.of(quantity), "测试盘点")), key("count"));
        trade.documentService().submit(count, as(creator), key("count-submit"));
        trade.documentService().approve(count, as(approver), key("count-approve"));
        return count;
    }

    @Test
    void emptyTransferReversalStillRequiresVoidPermissionAndCorrectType() {
        long id = transfer("2");
        trade.inventoryOperationService().submitTransfer(id, as(creator), key("submit"));
        trade.inventoryOperationService().approveTransfer(id, as(approver), key("approve"));
        long reader = trade.operators().insert("READER", "只读操作员", null);
        trade.operators().grant(reader, com.billing.trade.security.TradeModule.INVENTORY,
                com.billing.trade.security.TradeOperation.BROWSE, true);
        assertThrows(com.billing.trade.security.TradeAccessDeniedException.class,
                () -> trade.inventoryOperationService().reverseTransfer(id, reader, "拒绝", key("reverse")));
        assertEquals("APPROVED", trade.documents().find(id).orElseThrow().status().name());
        assertEquals(0, trade.inventoryOperationService().moves(as(creator), id).size());
        long count = stocktake("19");
        assertThrows(BusinessException.class, () -> trade.inventoryOperationService().reverseTransfer(
                count, as(approver), "错误类型", key("wrong-type")));
        assertEquals("APPROVED", trade.documents().find(count).orElseThrow().status().name());
    }

    @Test
    void scrapReplayDoesNotRepeatProgressOrMoves() {
        long id = trade.inventoryOperationService().createScrap(as(creator), warehouseId, DATE,
                List.of(line("2")), null, "报损", key("create"));
        trade.inventoryOperationService().submitScrap(id, as(creator), key("submit"));
        trade.inventoryOperationService().approveScrap(id, as(approver), key("approve"));
        String post = key("post");
        trade.inventoryOperationService().postScrap(id, as(creator), null, post);
        long watermark = trade.stock().ledgerWatermark(skuId, warehouseId);
        trade.inventoryOperationService().postScrap(id, as(creator), null, post);
        assertEquals(180_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(watermark, trade.stock().ledgerWatermark(skuId, warehouseId));
        assertEquals(1, trade.inventoryOperationService().moves(as(creator), id).size());
        assertEquals(20_000L, trade.inventoryOperationService().progress(as(creator), trade.documents().lines(id).get(0).id()).scrappedScaled());
        assertThrows(BusinessException.class, () -> trade.inventoryOperationService().postScrap(id, as(creator), null, key("different-post")));
    }

    private long transfer(String quantity) {
        long id = trade.inventoryOperationService().createTransfer(as(creator), warehouseId,
                targetWarehouseId, DATE, List.of(line(quantity)), "调拨测试", key("tr"));
        return id;
    }

    private TradeDocumentCommands.Line line(String quantity) {
        return new TradeDocumentCommands.Line(skuId, unitId, 1, 1, Quantity.of(quantity),
                UnitPrice.of("1.00"), 0, "库存作业", null);
    }

    private AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally { java.util.Arrays.fill(secret, '\0'); }
    }

    private long as(long operator) {
        family.securitySession().switchTo(operator == creator ? creatorSession : approverSession);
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

    private void purchase(String quantity, String price) {
        String key = key("purchase");
        long doc = trade.documentService().createDraft(as(creator),
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplierId, warehouseId, null,
                        "库存测试入库",
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-c");
        trade.documentService().submit(doc, as(creator), key + "-s");
        trade.documentService().approve(doc, as(approver), key + "-a");
        trade.documentService().post(doc, as(creator), key + "-p");
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

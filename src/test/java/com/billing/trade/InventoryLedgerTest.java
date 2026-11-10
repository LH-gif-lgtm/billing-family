package com.billing.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.domain.FamilyRole;
import com.billing.infra.BusinessException;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryLedgerRepository.Filter;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeInventoryOperationService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.channels.FileChannel;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Unified inventory ledger: database facts, warehouse/cost/export permissions, pagination. */
class InventoryLedgerTest {
    private static final LocalDate DATE = LocalDate.of(2026, 11, 9);
    @TempDir Path temp;
    private com.billing.db.Database db;
    private AppServices family;
    private TradeServices trade;
    private AccessContext adminSession;
    private AccessContext approverSession;
    private AccessContext readerSessionValue;
    private long operator, approver, reader, wh1, wh2, unit, sku, supplier;

    @BeforeEach void setup() {
        db = TempDb.freshDatabase(temp);
        family = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION);
        var auth = family.authenticationService();
        long adminIdentity = auth.identities().get(0).id();
        adminSession = login(adminIdentity);
        family.securitySession().switchTo(adminSession);
        trade = TradeServices.create(db, family);
        operator = trade.operators().insert("LEDGER-OP", "台账员", adminIdentity);
        long approverIdentity = family.familyCollaborationService().createMember(
                adminSession, "台账审核", FamilyRole.MEMBER);
        approverSession = login(approverIdentity);
        long readerIdentity = family.familyCollaborationService().createMember(
                adminSession, "只读成员", FamilyRole.MEMBER);
        readerSessionValue = login(readerIdentity);
        approver = trade.operators().insert("LEDGER-APP", "台账审核", approverIdentity);
        reader = trade.operators().insert("LEDGER-READ", "只读员", readerIdentity);
        for (long id : List.of(operator, approver, reader)) {
            for (var module : com.billing.trade.security.TradeModule.values()) {
                for (var op : com.billing.trade.security.TradeOperation.values()) {
                    trade.operators().grant(id, module, op, true);
                }
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "件", 0, "ACTIVE"));
        wh1 = trade.masterData().insertWarehouse(new Warehouse(0, "LEDGER-A", "主仓",
                null, null, null, true, "ACTIVE"));
        wh2 = trade.masterData().insertWarehouse(new Warehouse(0, "LEDGER-B", "分仓",
                null, null, null, false, "ACTIVE"));
        supplier = party("LEDGER-SUP", "供应商", "SUPPLIER");
        long goods = trade.masterData().insertGoods(new Goods(0, "LEDGER-G", "台账商品",
                "GOODS", unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "LEDGER-SKU", "规格A",
                unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        trade.masterData().insertBarcode(sku, "690000000001", unit, true);
        grant(operator, true, wh1, wh2);
        grant(approver, true, wh1, wh2);
        grant(reader, false, wh1);
        purchase("20", "5.00");
        long transfer = trade.inventoryOperationService().createTransfer(operator, wh1, wh2,
                DATE, List.of(line("5", "0")), "台账调拨", key());
        trade.inventoryOperationService().submitTransfer(transfer, operator, key());
        family.securitySession().switchTo(approverSession);
        trade.inventoryOperationService().approveTransfer(transfer, approver, key());
        family.securitySession().switchTo(adminSession);
        long parentLine = trade.documents().lines(transfer).get(0).id();
        trade.inventoryOperationService().ship(transfer, operator,
                List.of(new TradeInventoryOperationService.MoveLine(parentLine, Quantity.of("5"))), key());
        trade.inventoryOperationService().receive(transfer, operator,
                List.of(new TradeInventoryOperationService.MoveLine(parentLine, Quantity.of("5"))), key());
    }

    @AfterEach void close() { if (db != null) db.close(); }

    @Test void overviewFiltersAndPaginatesAndShowsZeroRows() {
        var page = trade.inventoryLedgerService().overview(operator, Filter.empty(), 0, 20);
        assertEquals(2, page.total());
        assertEquals(2, page.rows().size());
        assertEquals(150_000L, page.rows().stream().filter(r -> r.warehouseId() == wh1)
                .findFirst().orElseThrow().onHandScaled());
        assertEquals(50_000L, page.rows().stream().filter(r -> r.warehouseId() == wh2)
                .findFirst().orElseThrow().onHandScaled());
        assertEquals(2_500L, page.rows().stream().filter(r -> r.warehouseId() == wh2)
                .findFirst().orElseThrow().costAmountMinor());

        var byKeyword = trade.inventoryLedgerService().overview(operator,
                new Filter("690000000001", null, null, null, null, null, null, null, true), 0, 20);
        assertEquals(2, byKeyword.total());
        var byCategory = trade.inventoryLedgerService().overview(operator,
                new Filter(null, wh1, null, null, null, null, null, null, true), 0, 20);
        assertEquals(1, byCategory.total());
        var zero = trade.inventoryLedgerService().overview(operator,
                new Filter(null, null, null, "ZERO", null, null, null, null, true), 0, 20);
        assertEquals(0, zero.total());
        var qty = trade.inventoryLedgerService().overview(operator,
                new Filter(null, null, null, null, 100_000L, null, null, null, true), 0, 20);
        assertEquals(1, qty.total());
        assertEquals(wh1, qty.rows().get(0).warehouseId());
        assertThrows(com.billing.infra.BusinessException.class,
                () -> trade.inventoryLedgerService().overview(operator, Filter.empty(), 0, 30));
    }

    @Test void cardAndLedgerDrillDownKeepParentChildVisible() {
        var card = trade.inventoryLedgerService().card(operator, sku);
        assertEquals("LEDGER-SKU", card.header().skuCode());
        assertEquals(2, card.warehouses().size());
        assertTrue(card.documents().stream().anyMatch(d -> "TRANSFER".equals(d.documentType())));
        var ledger = trade.inventoryLedgerService().ledger(operator, sku, wh2, null, null,
                null, null, null, 0, 20);
        assertTrue(ledger.total() >= 1);
        assertTrue(ledger.rows().stream().anyMatch(r -> "TRANSFER".equals(r.documentType())));
        var filtered = trade.inventoryLedgerService().ledger(operator, sku, wh2, null,
                "TRANSFER", "IN", null, null, 0, 20);
        assertTrue(filtered.rows().stream().allMatch(r -> "IN".equals(r.direction())));
    }

    @Test void readerSeesOnlyAuthorizedWarehouseAndMaskedCost() {
        family.securitySession().switchTo(readerSessionValue);
        var page = trade.inventoryLedgerService().overview(reader, Filter.empty(), 0, 20);
        assertEquals(1, page.total());
        assertEquals(wh1, page.rows().get(0).warehouseId());
        assertEquals(0L, page.rows().get(0).costAmountMinor());
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().overview(reader,
                        new Filter(null, wh2, null, null, null, null, null, null, true), 0, 20));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().ledger(reader, sku, wh2, null, null,
                        null, null, null, 0, 20));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().exportCsv(reader, Filter.empty(),
                        temp.resolve("denied.csv")));
        assertFalse(Files.exists(temp.resolve("denied.csv")));
    }

    @Test void exportWritesFilteredRowsOnly() throws Exception {
        Path target = temp.resolve("ledger.csv");
        long rows = trade.inventoryLedgerService().exportCsv(operator,
                new Filter(null, wh2, null, null, null, null, null, null, true), target);
        assertEquals(1, rows);
        String text = Files.readString(target);
        assertTrue(text.contains("LEDGER-SKU"));
        assertTrue(text.contains("LEDGER-B"));
        assertFalse(text.contains("LEDGER-A"));
    }

    @Test void exportReplacesExistingFileWithCompleteCsv() throws Exception {
        Path directory = Files.createDirectory(temp.resolve("overwrite"));
        Path target = Files.writeString(directory.resolve("existing.csv"), "old,contents\n");
        assertEquals(1, trade.inventoryLedgerService().exportCsv(operator,
                new Filter(null, wh2, null, null, null, null, null, null, true), target));
        String csv = Files.readString(target);
        assertTrue(csv.startsWith("\uFEFFSKU,"));
        assertEquals(2, csv.lines().count());
        assertTrue(csv.contains("LEDGER-B"));
        assertFalse(csv.contains("old,contents"));
        assertEquals(List.of("existing.csv"), exportEntries(directory));
    }

    @Test void exportIoFailureBeforeStagingLeavesUnwritableParentUntouched() throws Exception {
        Path directory = Files.createDirectory(temp.resolve("invalid-parent"));
        Path parent = Files.writeString(directory.resolve("regular-file"), "keep");
        var failure = assertThrows(BusinessException.class, () ->
                trade.inventoryLedgerService().exportCsv(operator, Filter.empty(), parent.resolve("new.csv")));
        assertEquals("导出库存台账失败。", failure.getMessage());
        assertEquals("keep", Files.readString(parent));
        assertEquals(List.of("regular-file"), exportEntries(directory));
    }

    @Test void exportMoveIoFailurePreservesDestinationAndCleansStagedCsv() throws Exception {
        Path directory = Files.createDirectory(temp.resolve("move-failure"));
        Path target = Files.createDirectory(directory.resolve("occupied.csv"));
        Path sentinel = Files.writeString(target.resolve("keep.txt"), "untouched");
        var failure = assertThrows(BusinessException.class, () ->
                trade.inventoryLedgerService().exportCsv(operator, Filter.empty(), target));
        assertEquals("导出库存台账失败。", failure.getMessage());
        assertTrue(Files.isDirectory(target));
        assertEquals("untouched", Files.readString(sentinel));
        assertEquals(List.of("keep.txt"), exportEntries(target));
        assertEquals(List.of("occupied.csv"), exportEntries(directory));
        assertTrue(trade.audit().history("INVENTORY_LEDGER", "2").stream()
                .noneMatch(event -> "inventory.ledger.export".equals(event.action())));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void exportCannotReplaceFileLockedAgainstDeletion() throws Exception {
        Path directory = Files.createDirectory(temp.resolve("locked-target"));
        Path target = Files.writeString(directory.resolve("locked.csv"), "keep-original");
        try (var lock = FileChannel.open(target, StandardOpenOption.READ,
                com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE)) {
            var failure = assertThrows(BusinessException.class, () ->
                    trade.inventoryLedgerService().exportCsv(operator, Filter.empty(), target));
            assertEquals("导出库存台账失败。", failure.getMessage());
            assertTrue(lock.isOpen());
            assertEquals("keep-original", Files.readString(target));
            assertEquals(List.of("locked.csv"), exportEntries(directory));
        }
    }

    private static List<String> exportEntries(Path directory) throws Exception {
        try (var entries = Files.list(directory)) {
            return entries.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    @Test void exportCannotReplaceForeignWarehouseTarget() throws Exception {
        var permissions = new TradeInventoryPermissionRepository(db.connections());
        permissions.setAction(reader, InventoryAction.EXPORT, true);
        permissions.setWarehouse(reader, wh1, InventoryAction.EXPORT, true);
        family.securitySession().switchTo(readerSessionValue);
        Path target = temp.resolve("protected.csv");
        Files.writeString(target, "original");
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().exportCsv(reader,
                        new Filter(null, wh2, null, null, null, null, null, null, true), target));
        assertEquals("original", Files.readString(target));
        assertEquals(1, trade.inventoryLedgerService().exportCsv(reader, Filter.empty(), target));
        assertTrue(Files.readString(target).contains("LEDGER-A"));
        assertFalse(Files.readString(target).contains("LEDGER-B"));
    }

    @Test void costPredicateCannotRevealMaskedCostsThroughCount() {
        family.securitySession().switchTo(readerSessionValue);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().overview(reader,
                        new Filter(null, wh1, null, null, null, null, 1L, null, true), 0, 20));
        for (String status : List.of("COST_MISSING", "COST_MISMATCH", "ANOMALY", "M", "X")) {
            assertThrows(TradeAccessDeniedException.class,
                    () -> trade.inventoryLedgerService().overview(reader,
                            new Filter(null, wh1, null, status, null, null, null, null, true), 0, 20));
        }
        assertEquals(1, trade.inventoryLedgerService().overview(reader, Filter.empty(), 0, 20).total());
    }

    @Test void ledgerCostRequiresTheSpecificWarehouseGrant() {
        var permissions = new TradeInventoryPermissionRepository(db.connections());
        permissions.setAction(reader, InventoryAction.COST, true);
        permissions.setWarehouse(reader, wh2, InventoryAction.COST, true);
        family.securitySession().switchTo(readerSessionValue);
        var page = trade.inventoryLedgerService().ledger(reader, sku, wh1, null, null,
                null, null, null, 0, 20);
        assertTrue(page.total() > 0);
        assertTrue(page.rows().stream().allMatch(row -> row.amountMinor() == 0
                && row.unitCostScaled() == 0));
    }

    @Test void cardDoesNotListDocumentsFromAnUnauthorizedWarehouse() {
        family.securitySession().switchTo(readerSessionValue);
        var card = trade.inventoryLedgerService().card(reader, sku);
        assertEquals(1, card.warehouses().size());
        assertFalse(card.documents().isEmpty());
        assertTrue(card.documents().stream().allMatch(row -> "LEDGER-A".equals(row.warehouseCode())));
    }

    @Test void quantitySummaryAndStockReadRecheckWarehouseGrantsWithoutRelogin() {
        assertEquals(200_000L, trade.inventoryLedgerService().totalQuantity(operator));
        family.securitySession().switchTo(readerSessionValue);
        assertEquals(150_000L, trade.inventoryLedgerService().totalQuantity(reader));
        var administrator = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION);
        administrator.securitySession().switchTo(adminSession);
        var manager = TradeServices.create(db, administrator).inventoryAccessService();
        manager.setWarehouse(operator, reader, wh1, InventoryAction.OVERVIEW, false);
        manager.setWarehouse(operator, reader, wh1, InventoryAction.DETAIL, false);
        assertEquals(readerSessionValue.sessionId(), family.securitySession().requireCurrent().sessionId());
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().totalQuantity(reader));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().overview(reader, Filter.empty(), 0, 20));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryLedgerService().card(reader, sku));
    }

    @Test void workbenchSummaryAndCostLayersUseDifferentPermissions() {
        assertNotNull(trade.workbenchReadService().summary(operator).receivable());
        assertFalse(trade.financialReportService().costLayers(operator, sku, wh1).isEmpty());
        trade.operators().grant(reader, com.billing.trade.security.TradeModule.RECEIVABLE_PAYABLE,
                com.billing.trade.security.TradeOperation.BROWSE, false);
        family.securitySession().switchTo(readerSessionValue);
        var result = trade.workbenchReadService().summary(reader);
        assertEquals(150_000L, result.quantity());
        assertNull(result.receivable());
        assertNull(result.payable());
        assertThrows(TradeAccessDeniedException.class, () -> trade.workbenchReadService().summary(operator));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.financialReportService().costLayers(reader, sku, wh1));
    }

    @Test void workbenchOrderSummaryCannotReadForeignWarehouses() {
        long local = trade.orders().insertOrder("CLOSURE-A", "PURCHASE", supplier, wh1, DATE, 100L, operator);
        long foreign = trade.orders().insertOrder("CLOSURE-B", "PURCHASE", supplier, wh2, DATE, 200L, operator);
        assertEquals(2L, trade.workbenchReadService().summary(operator).purchases());
        family.securitySession().switchTo(readerSessionValue);
        var summary = trade.workbenchReadService().summary(reader);
        assertEquals(1L, summary.purchases());
        assertEquals(List.of("CLOSURE-A"),
                summary.recentOrders().stream().map(row -> row.orderNo()).toList());
        assertEquals(local, trade.orderService().search("PURCHASE", null, null, null,
                null, null, null, null, 0, 1).getFirst().id());
        assertEquals(local, trade.orderService().require(local).id());
        assertThrows(TradeAccessDeniedException.class, () -> trade.orderService().require(foreign));
        assertThrows(TradeAccessDeniedException.class, () -> trade.orderService().lines(foreign));
        assertThrows(TradeAccessDeniedException.class, () -> trade.orderService().history(foreign));
        new TradeInventoryPermissionRepository(db.connections())
                .setWarehouse(reader, wh1, InventoryAction.DETAIL, false);
        assertEquals(0L, trade.workbenchReadService().summary(reader).purchases());
        assertThrows(TradeAccessDeniedException.class, () -> trade.orderService().require(local));
    }

    @Test void newlyCreatedWarehouseStaysHiddenUntilExplicitGrant() {
        long freshWarehouse = trade.masterData().insertWarehouse(new Warehouse(0,
                "LEDGER-NEW", "新仓", null, null, null, false, "ACTIVE"));
        long local = trade.orders().insertOrder("CLOSURE-LOCAL", "PURCHASE", supplier, wh1,
                DATE, 100L, operator);
        long hidden = trade.orders().insertOrder("CLOSURE-NEW", "PURCHASE", supplier,
                freshWarehouse, DATE, 200L, operator);
        assertFalse(trade.inventoryAccessService().visibleWarehouseIds(operator,
                InventoryAction.DETAIL).contains(freshWarehouse));
        assertEquals(1L, trade.workbenchReadService().summary(operator).purchases());
        assertEquals(List.of(local), trade.orderService().search("PURCHASE", null, null,
                null, null, null, null, null, 0, 10).stream().map(row -> row.id()).toList());
        assertThrows(TradeAccessDeniedException.class, () -> trade.orderService().require(hidden));

        trade.inventoryAccessService().setWarehouse(operator, operator, freshWarehouse,
                InventoryAction.DETAIL, true);
        assertTrue(trade.inventoryAccessService().visibleWarehouseIds(operator,
                InventoryAction.DETAIL).contains(freshWarehouse));
        assertEquals(2L, trade.workbenchReadService().summary(operator).purchases());
        assertEquals(hidden, trade.orderService().require(hidden).id());
    }

    @Test void legacyPaymentReadRejectsSpoofedOrMissingSession() {
        assertEquals(0L, trade.settlementService().countPayments(operator, null, null, null, null, null));
        family.securitySession().switchTo(readerSessionValue);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.settlementService().countPayments(operator, null, null, null, null, null));
        family.securitySession().logout();
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.settlementService().countPayments(reader, null, null, null, null, null));
    }

    @Test void fundAndVoucherReadsUseSeparateLiveModuleGrants() {
        trade.voucherService().processAndPostPending(operator, 100);
        var read = trade.workbenchReadService();
        var vouchers = read.postedVouchers(100);
        assertFalse(vouchers.isEmpty());
        long voucher = vouchers.getFirst().id();
        assertFalse(read.postedVoucherLines(voucher).isEmpty());
        assertNotNull(read.fundAccounts());
        family.securitySession().switchTo(readerSessionValue);
        trade.operators().grant(reader, com.billing.trade.security.TradeModule.FUND,
                com.billing.trade.security.TradeOperation.BROWSE, false);
        assertThrows(TradeAccessDeniedException.class, read::fundAccounts);
        assertThrows(TradeAccessDeniedException.class, () -> read.fundNet(null));
        assertThrows(TradeAccessDeniedException.class, () -> read.fundEntries(null, null, null, null, 0, 10));
        assertFalse(read.postedVoucherLines(voucher).isEmpty());
        trade.operators().grant(reader, com.billing.trade.security.TradeModule.REPORT_FINANCE,
                com.billing.trade.security.TradeOperation.BROWSE, false);
        assertThrows(TradeAccessDeniedException.class, () -> read.postedVouchers(100));
        assertThrows(TradeAccessDeniedException.class, () -> read.postedVoucherLines(voucher));
        family.securitySession().logout();
        assertThrows(TradeAccessDeniedException.class, () -> read.postedVoucherLines(voucher));
    }

    @Test void returnSourceListAndLinesFilterBeforeLimit() {
        var returns = trade.returnService();
        var source = returns.returnableSources(operator, true, 10).getFirst();
        assertFalse(returns.returnableLines(operator, source.id(), true).isEmpty());
        family.securitySession().switchTo(readerSessionValue);
        assertEquals(source.id(), returns.returnableSources(reader, true, 1).getFirst().id());
        assertThrows(TradeAccessDeniedException.class, () -> returns.returnableSources(operator, true, 10));
        new TradeInventoryPermissionRepository(db.connections())
                .setWarehouse(reader, wh1, InventoryAction.DETAIL, false);
        assertTrue(returns.returnableSources(reader, true, 1).isEmpty());
        assertThrows(TradeAccessDeniedException.class, () -> returns.returnableLines(reader, source.id(), true));
    }

    @Test void inventoryMoveAndProgressCannotReadForeignTransfer() {
        var operations = trade.inventoryOperationService();
        long transfer = operations.search(operator, TradeDocumentType.TRANSFER, null, true, 0, 20)
                .getFirst().id();
        long line = trade.documents().lines(transfer).getFirst().id();
        assertFalse(operations.moves(operator, transfer).isEmpty());
        family.securitySession().switchTo(readerSessionValue);
        assertThrows(TradeAccessDeniedException.class, () -> operations.moves(reader, transfer));
        assertThrows(TradeAccessDeniedException.class, () -> operations.progress(reader, line));
        var grants = new TradeInventoryPermissionRepository(db.connections());
        grants.setWarehouse(reader, wh2, InventoryAction.DETAIL, true);
        grants.setWarehouse(reader, wh2, InventoryAction.LEDGER, true);
        var redacted = operations.movementPreview(reader, transfer);
        assertFalse(redacted.costsVisible());
        assertFalse(redacted.moves().isEmpty());
        assertTrue(redacted.moves().stream().allMatch(move -> move.costMinor() == 0L));
    }

    @Test void oneWarehouseCostGrantDoesNotAuthorizeGlobalReconciliation() {
        assertEquals("PASS", trade.inventoryReconcileService().run(operator).status());
        var permissions = new TradeInventoryPermissionRepository(db.connections());
        permissions.setWarehouse(operator, wh2, InventoryAction.COST, false);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryReconcileService().run(operator));
    }

    @Test void transferListCountAndDetailsRequireBothWarehouses() {
        var operations = trade.inventoryOperationService();
        var visible = operations.search(operator, TradeDocumentType.TRANSFER, null, true, 0, 20);
        assertEquals(1, visible.size());
        assertEquals(1, operations.count(operator, TradeDocumentType.TRANSFER, null, true));
        long transfer = visible.get(0).id();
        assertEquals(transfer, operations.requireVisible(operator, transfer).id());
        family.securitySession().switchTo(readerSessionValue);
        assertTrue(operations.search(reader, TradeDocumentType.TRANSFER, null, true, 0, 20).isEmpty());
        assertEquals(0, operations.count(reader, TradeDocumentType.TRANSFER, null, true));
        assertThrows(TradeAccessDeniedException.class, () -> operations.requireVisible(reader, transfer));
        assertThrows(TradeAccessDeniedException.class,
                () -> operations.search(reader, TradeDocumentType.PURCHASE, null, false, 0, 20));
    }

    @Test void independentRecomputePassesAndDetectsTamperedFacts() throws Exception {
        var clean = trade.inventoryReconcileService().run(operator);
        assertEquals("PASS", clean.status(), clean.toString());
        assertTrue(clean.checks().stream().anyMatch(c -> "BALANCE_LEDGER_NET".equals(c.code())
                && "PASS".equals(c.status())));
        assertTrue(clean.checks().stream().anyMatch(c -> "COST_POOL_ENTRY_NET".equals(c.code())
                && "PASS".equals(c.status())));
        try (var ps = db.connections().writeConnection().prepareStatement(
                "UPDATE biz_stock_balance SET quantity_scaled=quantity_scaled+1 WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, sku); ps.setLong(2, wh1); ps.executeUpdate();
        }
        var quantityDiff = trade.inventoryReconcileService().run(operator);
        assertEquals("DIFFERENCE", quantityDiff.status());
        assertTrue(quantityDiff.checks().stream().anyMatch(
                c -> "BALANCE_LEDGER_NET".equals(c.code()) && "DIFFERENCE".equals(c.status())));
        try (var ps = db.connections().writeConnection().prepareStatement(
                "UPDATE biz_stock_balance SET quantity_scaled=quantity_scaled-1 WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, sku); ps.setLong(2, wh1); ps.executeUpdate();
        }
        try (var ps = db.connections().writeConnection().prepareStatement(
                "UPDATE biz_cost_pool SET amount_minor=amount_minor+100 WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, sku); ps.setLong(2, wh2); ps.executeUpdate();
        }
        var costDiff = trade.inventoryReconcileService().run(operator);
        assertEquals("DIFFERENCE", costDiff.status());
        assertTrue(costDiff.checks().stream().anyMatch(
                c -> "COST_POOL_ENTRY_NET".equals(c.code()) && "DIFFERENCE".equals(c.status())));
        try (var ps = db.connections().writeConnection().prepareStatement(
                "UPDATE biz_cost_pool SET amount_minor=amount_minor-100 WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, sku); ps.setLong(2, wh2); ps.executeUpdate();
        }
        family.securitySession().switchTo(readerSessionValue);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryReconcileService().run(reader));
    }

    @Test void noFamilySessionCannotReadLedger() {
        var unbound = TradeServices.create(db);
        assertThrows(TradeAccessDeniedException.class, unbound::inventoryLedgerService);
    }

    private void purchase(String quantity, String price) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        com.billing.trade.domain.TradeDocumentSubtype.PURCHASE_RECEIPT,
                        DATE, supplier, wh1, null, "台账入库", List.of(line(quantity, price))),
                key());
        trade.documentService().submit(id, operator, key());
        trade.documentService().approve(id, approver, key());
        trade.documentService().post(id, operator, key());
    }

    private TradeDocumentCommands.Line line(String qty, String price) {
        return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                UnitPrice.of(price), 0, "台账", null);
    }

    private long party(String code, String name, String role) {
        long id = trade.masterData().insertParty(new Party(0, code, name, null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(id, role);
        return id;
    }

    private void grant(long id, boolean cost, long... warehouses) {
        var permissions = new TradeInventoryPermissionRepository(db.connections());
        for (var action : InventoryAction.values()) {
            boolean allowed = cost || (action != InventoryAction.COST
                    && action != InventoryAction.EXPORT && !action.writes());
            permissions.setAction(id, action, allowed);
            if (allowed) {
                for (long warehouse : warehouses) {
                    permissions.setWarehouse(id, warehouse, action, true);
                }
            }
        }
    }

    private AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally { java.util.Arrays.fill(secret, '\0'); }
    }

    private static String key() { return "LEDGER-" + UUID.randomUUID(); }
}

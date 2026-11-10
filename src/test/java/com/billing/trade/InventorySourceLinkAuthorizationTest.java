package com.billing.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.*;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.*;
import com.billing.trade.repository.TradeInventoryLedgerRepository.Filter;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.*;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeInventoryOperationService.MoveLine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InventorySourceLinkAuthorizationTest {
    private static final LocalDate DATE = LocalDate.of(2026, 11, 9);
    @TempDir Path temp;
    private com.billing.db.Database db;
    private AppServices family;
    private TradeServices trade;
    private long a, b, sku, parent, parentLine, creator, approver;
    private AccessContext admin;
    private String parentNo;
    private List<TradeDocument> children;

    private record Actor(long id, AccessContext session) {}

    @BeforeEach void setup() {
        db = TempDb.freshDatabase(temp);
        family = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION);
        admin = login(family.authenticationService().identities().getFirst().id());
        family.securitySession().switchTo(admin);
        trade = TradeServices.create(db, family);
        a = warehouse("LINK-A");
        b = warehouse("LINK-B");
        creator = trade.operators().insert("LINK-ADMIN", "库存制单", admin.identityId());
        grant(creator, a, b);
        var reviewer = member("REVIEW", a, b);
        approver = reviewer.id();
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", DATE.withDayOfMonth(1),
                DATE.withDayOfMonth(30), "OPEN"));
        long unit = trade.masterData().insertUnit(new Unit(0, "PCS", "件", 0, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "LINK-G", "授权商品",
                "GOODS", unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "LINK-SKU", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        long supplier = trade.masterData().insertParty(new Party(0, "LINK-SUP", "供应商",
                null, null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        long purchase = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, a, null, "",
                        List.of(line(unit, "20", "5"))), key());
        trade.documentService().submit(purchase, creator, key());
        trade.documentService().approve(purchase, approver, key());
        trade.documentService().post(purchase, creator, key());
        var operations = trade.inventoryOperationService();
        parent = operations.createTransfer(creator, a, b, DATE,
                List.of(line(unit, "8", "0")), "PRIVATE-TRANSFER-REMARK", key());
        operations.submitTransfer(parent, creator, key());
        family.securitySession().switchTo(reviewer.session());
        operations.approveTransfer(parent, approver, key());
        family.securitySession().switchTo(admin);
        parentLine = trade.documents().lines(parent).getFirst().id();
        operations.ship(parent, creator, List.of(new MoveLine(parentLine, Quantity.of("5"))), key());
        operations.receive(parent, creator, List.of(new MoveLine(parentLine, Quantity.of("2"))), key());
        parentNo = trade.documents().find(parent).orElseThrow().documentNo();
        children = operations.moves(creator, parent).stream()
                .map(m -> trade.documents().find(m.childDocumentId()).orElseThrow()).toList();
        assertEquals(2, children.size());
    }

    @AfterEach void close() { if (db != null) db.close(); }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void singleWarehouseKeepsLocalFactsButNeverReturnsLinkage(boolean source) throws Exception {
        long local = source ? a : b;
        long other = source ? b : a;
        String localCode = source ? "LINK-A" : "LINK-B";
        String otherCode = source ? "LINK-B" : "LINK-A";
        var reader = member("ONE", local);
        family.securitySession().switchTo(reader.session());
        var page = ledger(reader, local, null, 0);
        assertEquals(1, page.total());
        var row = page.rows().getFirst();
        assertEquals(localCode, row.warehouseCode());
        assertEquals(source ? "OUT" : "IN", row.direction());
        assertEquals(source ? 50_000 : 20_000, row.quantityScaled());
        assertNull(row.id());
        assertNull(row.documentId());
        assertNull(row.documentLineId());
        assertNull(row.documentNo());
        assertNull(row.parentDocumentNo());
        assertNull(row.sourceDocumentId());
        assertNull(row.sourceQualityId());
        assertNull(row.remark());
        assertNull(row.operatorName());
        assertEquals(0, row.amountMinor());
        assertEquals(0, row.unitCostScaled());
        assertFalse(row.toString().contains(otherCode));
        assertEquals(0, ledger(reader, local, parentNo, 0).total());
        for (var child : children) {
            assertEquals(0, ledger(reader, local, child.documentNo(), 0).total());
            assertThrows(TradeAccessDeniedException.class,
                    () -> trade.inventoryOperationService().requireVisible(reader.id(), child.id()));
        }
        var outOfRange = ledger(reader, local, null, 20);
        assertTrue(outOfRange.rows().isEmpty());
        assertEquals(1, outOfRange.total());
        var ops = trade.inventoryOperationService();
        assertThrows(TradeAccessDeniedException.class, () -> ops.requireVisible(reader.id(), parent));
        assertThrows(TradeAccessDeniedException.class, () -> ops.progress(reader.id(), parentLine));
        assertThrows(TradeAccessDeniedException.class, () -> ops.moves(reader.id(), parent));
        assertThrows(TradeAccessDeniedException.class, () -> ops.visibleHistory(reader.id(), parent));
        assertEquals(0, ops.count(reader.id(), TradeDocumentType.TRANSFER, null, false));
        assertThrows(TradeAccessDeniedException.class, () -> ledger(reader, other, null, 0));
        var overview = trade.inventoryLedgerService().overview(reader.id(), Filter.empty(), 0, 20);
        assertEquals(List.of(local), overview.rows().stream().map(r -> r.warehouseId()).toList());
        var card = trade.inventoryLedgerService().card(reader.id(), sku);
        assertTrue(card.documents().stream().noneMatch(d -> "TRANSFER".equals(d.documentType())));
        assertTrue(card.transitProgress().isEmpty());
        assertEquals(List.of(local), card.warehouses().stream().map(r -> r.warehouseId()).toList());
        assertTrue(trade.financialReportService().costEntriesForDocument(reader.id(), parent).isEmpty());
        for (var child : children) {
            assertTrue(trade.financialReportService().costEntriesForDocument(reader.id(), child.id()).isEmpty());
        }
        Path csv = temp.resolve("local.csv");
        assertEquals(1, trade.inventoryLedgerService().exportCsv(reader.id(), Filter.empty(), csv));
        String exported = Files.readString(csv);
        assertTrue(exported.contains(localCode));
        assertFalse(exported.contains(otherCode));
        assertFalse(exported.contains(parentNo));
        children.forEach(child -> assertFalse(exported.contains(child.documentNo())));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryReconcileService().run(reader.id()));
    }

    @Test void bothWarehousesStillRequireModuleAndRetainFullTrace() {
        var reader = member("BOTH", a, b);
        family.securitySession().switchTo(reader.session());
        var ops = trade.inventoryOperationService();
        assertEquals(parentNo, ops.requireVisible(reader.id(), parent).documentNo());
        assertEquals(50_000, ops.progress(reader.id(), parentLine).shippedScaled());
        assertEquals(20_000, ops.progress(reader.id(), parentLine).receivedScaled());
        assertEquals(2, ops.moves(reader.id(), parent).size());
        for (var child : children) {
            assertEquals(parent, ops.requireVisible(reader.id(), child.id()).sourceDocumentId());
        }
        for (long local : List.of(a, b)) {
            var result = ledger(reader, local, parentNo, 0);
            assertEquals(1, result.total());
            assertEquals(parentNo, result.rows().getFirst().parentDocumentNo());
            assertEquals(parent, result.rows().getFirst().sourceDocumentId());
            assertNotNull(result.rows().getFirst().documentId());
        }
        var card = trade.inventoryLedgerService().card(reader.id(), sku);
        assertTrue(card.documents().stream().anyMatch(row -> row.documentId() == parent));
        assertEquals(30_000, card.transitProgress().getFirst().inTransitScaled());
        trade.operators().grant(reader.id(), TradeModule.INVENTORY, TradeOperation.BROWSE, false);
        assertThrows(TradeAccessDeniedException.class, () -> ops.requireVisible(reader.id(), parent));
        assertNull(ledger(reader, a, null, 0).rows().getFirst().documentId());
        assertEquals(0, ledger(reader, b, parentNo, 0).total());
    }

    @Test void noWarehouseAndRevocationDenyWithoutCountsOrFiles() {
        var reader = member("REVOKED", a);
        family.securitySession().switchTo(reader.session());
        assertEquals(1, ledger(reader, a, null, 0).total());
        // A separate application identity administers the grants; the reader session stays installed.
        var manager = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION);
        manager.securitySession().switchTo(admin);
        var access = TradeServices.create(db, manager).inventoryAccessService();
        for (var action : List.of(InventoryAction.DETAIL, InventoryAction.LEDGER,
                InventoryAction.OVERVIEW, InventoryAction.COST, InventoryAction.EXPORT)) {
            access.setWarehouse(creator, reader.id(), a, action, false);
        }
        assertNoScope(reader);
        family.securitySession().switchTo(admin);
        var neverGranted = member("NONE");
        family.securitySession().switchTo(neverGranted.session());
        assertNoScope(neverGranted);
    }

    private void assertNoScope(Actor reader) {
        var service = trade.inventoryLedgerService();
        assertThrows(TradeAccessDeniedException.class, () -> ledger(reader, a, null, 0));
        assertThrows(TradeAccessDeniedException.class, () -> service.overview(reader.id(), Filter.empty(), 0, 20));
        assertThrows(TradeAccessDeniedException.class, () -> service.card(reader.id(), sku));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryOperationService().count(reader.id(), TradeDocumentType.TRANSFER, null, false));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryReconcileService().run(reader.id()));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.financialReportService().inventoryValuation(reader.id()));
        Path path = temp.resolve("denied.csv");
        assertThrows(TradeAccessDeniedException.class,
                () -> service.exportCsv(reader.id(), Filter.empty(), path));
        assertFalse(Files.exists(path));
    }

    private com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerPage ledger(
            Actor reader, long warehouse, String number, int offset) {
        return trade.inventoryLedgerService().ledger(reader.id(), sku, warehouse, number, "TRANSFER",
                null, null, null, offset, 20);
    }

    private Actor member(String code, long... warehouses) {
        long identity = family.familyCollaborationService().createMember(admin, code, FamilyRole.MEMBER);
        var context = login(identity);
        long operator = trade.operators().insert("LINK-" + code, code, identity);
        grant(operator, warehouses);
        return new Actor(operator, context);
    }

    private void grant(long operator, long... warehouses) {
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) trade.operators().grant(operator, module, operation, true);
        }
        var permissions = new TradeInventoryPermissionRepository(db.connections());
        for (var action : InventoryAction.values()) {
            permissions.setAction(operator, action, true);
            for (long warehouse : warehouses) permissions.setWarehouse(operator, warehouse, action, true);
        }
    }

    private AccessContext login(long id) {
        var auth = family.authenticationService();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(id, "PASSWORD", secret);
            return auth.authenticate(id, secret);
        } finally { Arrays.fill(secret, '\0'); }
    }

    private long warehouse(String code) {
        return trade.masterData().insertWarehouse(new Warehouse(0, code, code, null, null, null, false, "ACTIVE"));
    }

    private TradeDocumentCommands.Line line(long unit, String quantity, String price) {
        return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(quantity),
                UnitPrice.of(price), 0, "", null);
    }

    private static String key() { return "LINK-" + UUID.randomUUID(); }
}

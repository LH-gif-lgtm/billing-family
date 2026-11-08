import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.*;
import com.billing.trade.security.*;
import com.billing.trade.service.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/** P0 diagnostic, NOT a passing regression suite. Uses a fresh synthetic database per probe. */
public final class InventoryClosureProbe {
    private static final LocalDate DATE = LocalDate.of(2026, 11, 8);
    private static int differences;

    public static void main(String[] args) throws Exception {
        // No path argument: callers cannot point this tool at a production database.
        probeNoSession();
        probeSelfApproval();
        probeUnauthorizedEmptyReversal();
        probeMaterialCost();
        probeTransitCost();
        probeScrapReplay();
        probeStocktakeNetZeroMovement();
        probeQualityOverScrap();
        System.out.println("PROBE_SUMMARY|scenarios=8|differences=" + differences
                + "|not_a_full_regression_or_GUI_acceptance");
        if (differences != 0) System.exit(1);
    }

    private static void observation(String id, Object expected, Object actual) {
        boolean equal = expected.equals(actual);
        if (!equal) differences++;
        System.out.println("PROBE|" + id + "|expected=" + expected + "|actual=" + actual
                + "|" + (equal ? "MATCH" : "DIFFERENCE"));
    }

    private static void probeNoSession() throws Exception {
        try (Fixture f = new Fixture()) {
            boolean denied = false;
            try { f.transfer("1", f.wh, f.target); }
            catch (TradeAccessDeniedException ex) { denied = true; }
            observation("NO_SESSION_DIRECT_INVENTORY_CREATE_DENIED", true, denied);
        }
    }

    private static void probeSelfApproval() throws Exception {
        try (Fixture f = new Fixture()) {
            long id = f.transfer("1", f.wh, f.target);
            f.t.inventoryOperationService().submitTransfer(id, f.maker, f.key());
            boolean denied = false;
            try { f.t.documentService().approve(id, f.maker, f.key()); }
            catch (RuntimeException ex) { denied = true; }
            observation("GENERIC_INVENTORY_SELF_APPROVAL_DENIED", true, denied);
        }
    }

    private static void probeUnauthorizedEmptyReversal() throws Exception {
        try (Fixture f = new Fixture()) {
            long id = f.approvedTransfer("1", f.wh, f.target);
            long reader = f.t.operators().insert("READ", "Synthetic reader", null);
            f.t.operators().grant(reader, TradeModule.INVENTORY, TradeOperation.BROWSE, true);
            boolean denied = false;
            try { f.t.inventoryOperationService().reverseTransfer(id, reader, "probe", f.key()); }
            catch (TradeAccessDeniedException ex) { denied = true; }
            observation("READ_ONLY_EMPTY_TRANSFER_REVERSE_DENIED", true, denied);
            System.out.println("DETAIL|EMPTY_TRANSFER_STATUS=" + f.t.documents().find(id).orElseThrow().status());
        }
    }

    private static void probeMaterialCost() throws Exception {
        try (Fixture f = new Fixture()) {
            long id = f.t.inventoryOperationService().createMaterialRequest(f.maker, f.wh,
                    DATE, "Synthetic", "P0", "audit", List.of(f.line("2", "0")), f.key());
            f.t.inventoryOperationService().submitMaterial(id, f.maker, f.key());
            f.t.inventoryOperationService().approveMaterial(id, f.reviewer, f.key());
            long line = f.t.documents().lines(id).get(0).id();
            f.t.inventoryOperationService().issue(id, f.maker, f.move(line, "2"), f.key());
            f.t.inventoryOperationService().returnMaterial(id, f.maker, f.move(line, "1"), "unused", f.key());
            var returned = f.t.inventoryOperationService().moves(id).stream()
                    .filter(m -> m.moveType().equals("RETURN")).findFirst().orElseThrow();
            long entry = f.t.costService().entriesForDocument(returned.childDocumentId()).stream()
                    .filter(e -> e.direction().equals("IN")).mapToLong(e -> e.amountMinor()).sum();
            observation("MATERIAL_RETURN_MOVE_COST_EQUALS_ENTRY_MINOR", entry, returned.costMinor());
        }
    }

    private static void probeTransitCost() throws Exception {
        try (Fixture f = new Fixture()) {
            long otherSource = f.warehouse("OTHER-SOURCE");
            long otherTarget = f.warehouse("OTHER-TARGET");
            f.purchase(otherSource, "5", "15.00");
            long first = f.approvedTransfer("5", f.wh, f.target);
            long second = f.approvedTransfer("5", otherSource, otherTarget);
            long firstLine = f.t.documents().lines(first).get(0).id();
            long secondLine = f.t.documents().lines(second).get(0).id();
            f.t.inventoryOperationService().ship(first, f.maker, f.move(firstLine, "5"), f.key());
            f.t.inventoryOperationService().ship(second, f.maker, f.move(secondLine, "5"), f.key());
            f.t.inventoryOperationService().receive(first, f.maker, f.move(firstLine, "5"), f.key());
            f.t.inventoryOperationService().receive(second, f.maker, f.move(secondLine, "5"), f.key());
            long firstCost = f.t.costService().pool(f.sku, f.target).orElseThrow().amountMinor();
            long secondCost = f.t.costService().pool(f.sku, otherTarget).orElseThrow().amountMinor();
            observation("TRANSFER_FIRST_ORIGINAL_COST_MINOR", 2500L, firstCost);
            System.out.println("DETAIL|SECOND_RECEIPT_COST_MINOR=" + secondCost
                    + "|EXPECTED=7500|SECOND_RESIDUAL_TRANSIT_COST="
                    + f.t.inventoryOperationService().progress(secondLine).inTransitCostMinor());
        }
    }

    private static void probeScrapReplay() throws Exception {
        try (Fixture f = new Fixture()) {
            long id = f.scrap(f.wh, "2", null);
            String key = f.key();
            f.t.inventoryOperationService().postScrap(id, f.maker, null, key);
            long before = f.t.stock().balance(f.sku, f.wh);
            boolean acceptedReplay = true;
            try { f.t.inventoryOperationService().postScrap(id, f.maker, null, key); }
            catch (RuntimeException ex) { acceptedReplay = false; }
            observation("SAME_KEY_SCRAP_REPLAY_IDEMPOTENT_SUCCESS", true, acceptedReplay);
            System.out.println("DETAIL|REPLAY_STOCK_BEFORE=" + before + "|AFTER=" + f.t.stock().balance(f.sku, f.wh));
        }
    }

    private static void probeStocktakeNetZeroMovement() throws Exception {
        try (Fixture f = new Fixture()) {
            long id = f.t.stocktakeService().createDraft(f.maker, f.wh, DATE,
                    List.of(new TradeStocktakeService.Count(f.sku, f.unit, Quantity.of("19"), "count")), f.key());
            f.t.documentService().submit(id, f.maker, f.key());
            f.t.inventoryOperationService().approveOperation(id, f.reviewer, f.key());
            f.purchase(f.wh, "1", "15.00");
            long scrap = f.scrap(f.wh, "1", null);
            f.t.inventoryOperationService().postScrap(scrap, f.maker, null, f.key());
            boolean rejected = false;
            try { f.t.documentService().post(id, f.maker, f.key()); }
            catch (RuntimeException ex) { rejected = true; }
            observation("STOCKTAKE_REJECTS_MOVEMENT_WITH_NET_ZERO_QUANTITY", true, rejected);
        }
    }

    private static void probeQualityOverScrap() throws Exception {
        try (Fixture f = new Fixture()) {
            long customer = f.t.masterData().insertParty(new Party(0, "CUSTOMER", "Synthetic customer", null, null, null, null, "ACTIVE"));
            f.t.masterData().addPartyRole(customer, "CUSTOMER");
            long sale = f.document(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, f.wh,
                    customer, "5", "10.00");
            long qualityWh = f.warehouse("DAMAGED");
            long returned = f.t.returnService().createSaleReturn(f.maker, sale, DATE, "damage",
                    TradeReturnService.QualityDisposition.DAMAGED, qualityWh,
                    List.of(new TradeReturnService.ReturnLine(f.t.documents().lines(sale).get(0).id(), Quantity.of("5"))), f.key());
            f.t.returnService().submit(returned, f.maker, f.key());
            f.t.returnService().approve(returned, f.reviewer, f.key());
            f.t.returnService().post(returned, f.maker, f.key());
            long quality = f.t.qualities().findByReturnLine(f.t.documents().lines(returned).get(0).id()).orElseThrow().id();
            f.purchase(qualityWh, "5", "5.00");
            boolean rejected = false;
            try {
                long scrap = f.scrap(qualityWh, "7", quality);
                f.t.inventoryOperationService().postScrap(scrap, f.maker, quality, f.key());
            } catch (RuntimeException ex) { rejected = true; }
            observation("QUALITY_5_CANNOT_LINK_SCRAP_7", true, rejected);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Database db;
        final TradeServices t;
        final long maker, reviewer, wh, target, unit, sku, supplier;
        int sequence;
        Fixture() throws Exception {
            Path temporaryRoot = Files.createTempDirectory("billing-r5-closure-probe-");
            db = TempDb.freshDatabase(temporaryRoot);
            t = TradeServices.create(db);
            maker = t.operators().insert("MAKER", "Synthetic maker", null);
            reviewer = t.operators().insert("REVIEWER", "Synthetic reviewer", null);
            for (long id : List.of(maker, reviewer)) for (var module : TradeModule.values())
                for (var action : TradeOperation.values()) t.operators().grant(id, module, action, true);
            t.periods().upsert(new BusinessPeriod(0, "2026-11", DATE.withDayOfMonth(1), DATE.withDayOfMonth(30), "OPEN"));
            unit = t.masterData().insertUnit(new Unit(0, "PCS", "Synthetic unit", 0, "ACTIVE"));
            wh = warehouse("MAIN");
            target = warehouse("TARGET");
            supplier = t.masterData().insertParty(new Party(0, "SUPPLIER", "Synthetic supplier", null, null, null, null, "ACTIVE"));
            t.masterData().addPartyRole(supplier, "SUPPLIER");
            long goods = t.masterData().insertGoods(new Goods(0, "GOODS", "Synthetic goods", "GOODS", unit, 0, "ACTIVE", null));
            sku = t.masterData().insertSku(new Sku(0, goods, "SKU", null, unit, "ACTIVE"));
            t.masterData().insertSkuUnit(sku, unit, 1, 1, true);
            purchase(wh, "20", "5.00");
            try (var s = db.connections().writeConnection().createStatement(); var r = s.executeQuery("SELECT count(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
                r.next(); System.out.println("DETAIL|SYNTHETIC_SCHEMA_TABLES=" + r.getLong(1));
            }
        }
        long warehouse(String code) { return t.masterData().insertWarehouse(new Warehouse(0, code, "Synthetic " + code, null, null, null, false, "ACTIVE")); }
        String key() { return "P0-probe-" + (++sequence); }
        TradeDocumentCommands.Line line(String qty, String price) { return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty), UnitPrice.of(price), 0, "synthetic", null); }
        List<TradeInventoryOperationService.MoveLine> move(long id, String qty) { return List.of(new TradeInventoryOperationService.MoveLine(id, Quantity.of(qty))); }
        long transfer(String qty, long from, long to) { return t.inventoryOperationService().createTransfer(maker, from, to, DATE, List.of(line(qty, "0")), "audit", key()); }
        long approvedTransfer(String qty, long from, long to) {
            long id = transfer(qty, from, to);
            t.inventoryOperationService().submitTransfer(id, maker, key());
            t.inventoryOperationService().approveTransfer(id, reviewer, key());
            return id;
        }
        long scrap(long warehouse, String qty, Long quality) {
            long id = t.inventoryOperationService().createScrap(maker, warehouse, DATE, List.of(line(qty, "0")), quality, "audit", key());
            t.inventoryOperationService().submitScrap(id, maker, key());
            t.inventoryOperationService().approveScrap(id, reviewer, key());
            return id;
        }
        void purchase(long warehouse, String qty, String price) { document(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, warehouse, supplier, qty, price); }
        long document(TradeDocumentType type, TradeDocumentSubtype subtype, long warehouse, long party, String qty, String price) {
            long id = t.documentService().createDraft(maker, new TradeDocumentCommands.Create(type, subtype, DATE, party, warehouse, null, "synthetic", List.of(line(qty, price))), key());
            t.documentService().submit(id, maker, key());
            t.documentService().approve(id, reviewer, key());
            t.documentService().post(id, maker, key());
            return id;
        }
        public void close() { db.close(); }
    }
}

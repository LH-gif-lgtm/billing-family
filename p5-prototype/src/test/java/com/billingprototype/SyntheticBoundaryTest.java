package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.SyntheticDataProvider.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class SyntheticBoundaryTest {
    private SyntheticSessionProvider session;
    private SyntheticBusinessRepository repo;

    @BeforeEach void setup() {
        session = new SyntheticSessionProvider();
        session.switchTo(Role.ADMIN);
        repo = new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), session);
    }

    @Test void absentDataPermissionOrSessionFailsClosed() {
        var noData = new SyntheticBusinessRepository(null, new SyntheticPermissionProvider(), session);
        var noPermission = new SyntheticBusinessRepository(new SyntheticDataProvider(), null, session);
        var noSession = new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), null);
        for (var missing : List.of(noData, noPermission, noSession)) {
            assertFalse(missing.readable(Center.INVENTORY));
            assertThrows(SecurityException.class, missing::stock);
            assertThrows(SecurityException.class, () -> missing.ship(SKU[0], Warehouse.A, Warehouse.B, 1));
        }
        session.switchTo(null);
        assertThrows(SecurityException.class, repo::funds);
    }

    @Test void noFormalClasspathOrFileAndNetworkAccessInProductionPrototype() throws Exception {
        var loader = getClass().getClassLoader();
        for (String name : List.of("com.billing.app.AppContext", "com.billing.db.Database", "org.sqlite.JDBC")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(name, false, loader));
        }
        try (var paths = Files.walk(Path.of("src/main/java"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String body = Files.readString(path);
                for (String forbidden : List.of("com.billing.", "java.sql", "java.net", "java.nio.file", "ProcessBuilder",
                        "LOCALAPPDATA", "billing.db", "java.io.File", "getenv(")) {
                    assertFalse(body.contains(forbidden), path + ": " + forbidden);
                }
            }
        }
    }

    @Test void singleWarehouseMasksLinksAndRejectsGuessingAndWrites() {
        session.switchTo(Role.A);
        assertEquals(List.of(Warehouse.A), repo.warehouses());
        assertTrue(repo.stock().stream().allMatch(s -> s.unitCost() == null && s.warehouse() == Warehouse.A));
        assertTrue(repo.transfers().isEmpty());
        var move = repo.ledger().stream().filter(m -> m.type().equals("调拨出库")).findFirst().orElseThrow();
        assertEquals("受限业务单据", move.reference());
        assertEquals("—", move.peer());
        assertThrows(SecurityException.class, () -> repo.receive("DEMO-TR-042"));
        assertThrows(SecurityException.class, () -> repo.ship(SKU[0], Warehouse.A, Warehouse.B, 1));
        assertThrows(SecurityException.class, repo::openItems);
        session.switchTo(Role.B);
        assertEquals(List.of(Warehouse.B), repo.warehouses());
        assertTrue(repo.orders(Center.PURCHASE).stream().allMatch(o -> o.warehouse() == Warehouse.B));
        assertThrows(SecurityException.class, () -> repo.order(Center.PURCHASE, "DEMO-PO-108"));
        session.switchTo(Role.NO_COST);
        assertEquals(2, repo.warehouses().size());
        assertTrue(repo.stock().stream().allMatch(s -> s.unitCost() == null));
        assertEquals(1, repo.transfers().size());
    }

    @Test void readOnlyMayInspectButCannotMutate() {
        session.switchTo(Role.READ_ONLY);
        assertFalse(repo.orders(Center.SALES).isEmpty());
        assertFalse(repo.writable(Center.SALES));
        assertThrows(SecurityException.class, () -> repo.changeOrder(Center.PURCHASE, "DEMO-PO-108", Status.APPROVED));
        assertThrows(SecurityException.class, () -> repo.settle("DEMO-AR-106", money(1)));
        assertThrows(SecurityException.class, () -> repo.saveReport("演示方案 1", plan()));
        assertThrows(SecurityException.class, () -> repo.inventoryAdjustment("报损", SKU[0], Warehouse.A, 1));
    }

    @Test void purchaseSupportsMultipleExactLinesWithdrawAndPartialReceipt() {
        var order = repo.createOrder(Center.PURCHASE, SUPPLIERS[0], Warehouse.A,
                List.of(new Line(SKU[0], 5, new BigDecimal("8.21"), 0), new Line(SKU[1], 3, new BigDecimal("4.15"), 0)));
        assertEquals(new BigDecimal("53.50"), order.total());
        assertEquals(Status.DRAFT, order.status());
        assertThrows(IllegalStateException.class, () -> repo.fulfill(Center.PURCHASE, order.id(), 0, 1));
        repo.changeOrder(Center.PURCHASE, order.id(), Status.REVIEW);
        assertEquals(Status.DRAFT, repo.changeOrder(Center.PURCHASE, order.id(), Status.DRAFT).status());
        repo.changeOrder(Center.PURCHASE, order.id(), Status.REVIEW);
        repo.changeOrder(Center.PURCHASE, order.id(), Status.APPROVED);
        int before = onHand(SKU[0], Warehouse.A);
        assertThrows(IllegalArgumentException.class, () -> repo.fulfill(Center.PURCHASE, order.id(), 0, 6));
        assertEquals(before, onHand(SKU[0], Warehouse.A));
        assertEquals(Status.PARTIAL, repo.fulfill(Center.PURCHASE, order.id(), 0, 2).status());
        assertEquals(before + 2, onHand(SKU[0], Warehouse.A));
        assertEquals(new BigDecimal("16.42"), repo.openItems().getFirst().remaining());
    }

    @Test void salesAndSettlementUpdateAllThreeViews() {
        var order = repo.createOrder(Center.SALES, CUSTOMERS[0], Warehouse.A, List.of(new Line(SKU[0], 4, money(50), 0)));
        repo.changeOrder(Center.SALES, order.id(), Status.REVIEW);
        repo.changeOrder(Center.SALES, order.id(), Status.APPROVED);
        int before = onHand(SKU[0], Warehouse.A);
        repo.fulfill(Center.SALES, order.id(), 0, 2);
        assertEquals(before - 2, onHand(SKU[0], Warehouse.A));
        var payable = repo.openItems().getFirst();
        assertTrue(payable.receivable());
        assertEquals(money(100), payable.remaining());
        assertThrows(IllegalArgumentException.class, () -> repo.settle(payable.id(), money(101)));
        BigDecimal balance = repo.accountBalance();
        assertEquals(money(75), repo.settle(payable.id(), money(25)).remaining());
        assertEquals(balance.add(money(25)), repo.accountBalance());
        assertEquals(payable.id(), repo.funds().getFirst().item());
    }

    @Test void transferChangesInTransitAndCannotReceiveTwice() {
        int source = onHand(SKU[0], Warehouse.A), target = onHand(SKU[0], Warehouse.B);
        var shipment = repo.ship(SKU[0], Warehouse.A, Warehouse.B, 6);
        assertEquals(source - 6, onHand(SKU[0], Warehouse.A));
        assertEquals(target, onHand(SKU[0], Warehouse.B));
        assertFalse(shipment.arrived());
        repo.receive(shipment.id());
        assertEquals(target + 6, onHand(SKU[0], Warehouse.B));
        assertThrows(IllegalStateException.class, () -> repo.receive(shipment.id()));
        session.switchTo(Role.B);
        assertTrue(repo.ledger().stream().anyMatch(v -> v.type().equals("调拨入库") && v.reference().equals("受限业务单据")));
    }

    @Test void demoScenariosResetIsolatedStateAndRemainAdminOnly() {
        var scenarios = new SyntheticScenarioProvider();
        var managed = new SyntheticBusinessRepository(new SyntheticDataProvider(),
                new SyntheticPermissionProvider(), session, scenarios);
        assertEquals(DemoScenario.NORMAL, managed.scenario());
        managed.ship(SKU[0], Warehouse.A, Warehouse.B, 5);
        managed.saveReport("演示方案 1", plan());
        session.switchTo(Role.A);
        assertThrows(SecurityException.class, () -> managed.switchScenario(DemoScenario.REORDER));
        session.switchTo(Role.ADMIN);
        managed.switchScenario(DemoScenario.REORDER);
        assertEquals(DemoScenario.REORDER, scenarios.current());
        assertEquals(DemoScenario.REORDER, managed.scenario());
        assertTrue(managed.stock().stream().allMatch(stock -> stock.available() <= 6));
        assertTrue(managed.reports().isEmpty());
        assertTrue(managed.ledger().stream().noneMatch(row -> row.reference().equals("DEMO-TR-042")));
        managed.switchScenario(DemoScenario.NORMAL);
        assertEquals(48, managed.stock().getFirst().available());
        assertEquals("DEMO-TR-042", managed.transfers().getFirst().id());
    }

    @Test void newProcessEquivalentResetsOrdersStockAndReports() {
        repo.ship(SKU[0], Warehouse.A, Warehouse.B, 6);
        repo.saveReport("演示方案 1", plan());
        assertEquals(1, repo.reports().size());
        var restarted = new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), session);
        assertTrue(restarted.reports().isEmpty());
        assertEquals(48, restarted.stock().getFirst().available());
        assertEquals("DEMO-TR-042", restarted.transfers().getFirst().id());
    }

    @Test void combinedRefundChecksEveryAllocationAndReversalRestoresBalances() {
        var source = repo.returns().getFirst();
        repo.changeReturn(source.id(), Status.APPROVED);
        var second = repo.createReturn(source.kind(), source.party(), SKU[0], Warehouse.B, 4);
        repo.changeReturn(second.id(), Status.REVIEW);
        repo.changeReturn(second.id(), Status.APPROVED);
        assertThrows(IllegalArgumentException.class, () -> repo.refund(List.of(
                new Allocation(source.id(), money(20)), new Allocation(second.id(), money(400)))));
        assertEquals(source.amount(), repo.remainingRefund(source.id()));
        var batch = repo.refund(List.of(new Allocation(source.id(), money(20)), new Allocation(second.id(), money(40))));
        assertEquals(money(820), repo.remainingRefund(source.id()));
        assertEquals(money(280), repo.remainingRefund(second.id()));
        session.switchTo(Role.A);
        assertTrue(repo.refundHistory(source.id()).isEmpty());
        assertThrows(SecurityException.class, () -> repo.reverseRefund(batch.id(), source.id()));
        session.switchTo(Role.ADMIN);
        repo.reverseRefund(batch.id(), source.id());
        assertEquals(source.amount(), repo.remainingRefund(source.id()));
        assertEquals(second.amount(), repo.remainingRefund(second.id()));
    }

    @Test void inspectionChangesAvailabilityWithoutCreatingPhysicalStock() {
        var before = repo.stock().stream().filter(s -> s.sku().equals(SKU[1]) && s.warehouse() == Warehouse.A).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> repo.inspectStock(SKU[1], Warehouse.A, before.inspection() + 1, QualityOutcome.SALEABLE));
        repo.inspectStock(SKU[1], Warehouse.A, 1, QualityOutcome.SALEABLE);
        var after = repo.stock().stream().filter(s -> s.sku().equals(SKU[1]) && s.warehouse() == Warehouse.A).findFirst().orElseThrow();
        assertEquals(before.physical(), after.physical());
        assertEquals(before.available() + 1, after.available());
        assertEquals(before.inspection() - 1, after.inspection());
    }

    private int onHand(String sku, Warehouse wh) {
        return repo.stock().stream().filter(s -> s.sku().equals(sku) && s.warehouse() == wh).findFirst().orElseThrow().available();
    }

    private static ReportPlan plan() {
        return new ReportPlan("sales-orders", List.of("id", "amount"), List.of(),
                false, "amount", true, "warehouse", true, true, java.util.Map.of());
    }
}

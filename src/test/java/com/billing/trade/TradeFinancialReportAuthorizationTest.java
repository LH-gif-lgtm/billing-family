package com.billing.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Isolated SQLite and real family authentication; no mocked authorization. */
class TradeFinancialReportAuthorizationTest {
    @TempDir Path temp;
    private Database db;
    private AppServices family;
    private TradeServices trade;
    private final TestClock clock = new TestClock();
    private final Map<String, AccessContext> sessions = new HashMap<>();
    private final Map<String, Long> operators = new HashMap<>();
    private long warehouse1;
    private long warehouse2;

    @BeforeEach void setup() throws Exception {
        db = TempDb.freshDatabase(temp);
        family = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION, clock);
        long adminIdentity = family.authenticationService().identities().get(0).id();
        sessions.put("A", login(adminIdentity));
        family.securitySession().switchTo(sessions.get("A"));
        for (String code : new String[] {"B", "C", "D", "E", "F", "G"}) {
            long identity = family.familyCollaborationService().createMember(sessions.get("A"),
                    "测试" + code, code.equals("G") ? FamilyRole.GUEST : FamilyRole.MEMBER);
            sessions.put(code, login(identity));
        }
        trade = TradeServices.create(db, family);
        for (String code : new String[] {"A", "B", "C", "D", "E", "F", "G"}) {
            long operator = trade.operators().insert("REPORT-" + code, "测试" + code,
                    sessions.get(code).identityId());
            operators.put(code, operator);
            trade.operators().grant(operator, TradeModule.RECEIVABLE_PAYABLE,
                    TradeOperation.BROWSE, true);
        }
        trade.operators().grant(operators.get("A"), TradeModule.SYSTEM, TradeOperation.EDIT, true);
        warehouse1 = trade.masterData().insertWarehouse(new Warehouse(0, "RPT-W1", "仓一",
                null, null, null, false, "ACTIVE"));
        warehouse2 = trade.masterData().insertWarehouse(new Warehouse(0, "RPT-W2", "仓二",
                null, null, null, false, "ACTIVE"));
        long unit = trade.masterData().insertUnit(new Unit(0, "RPT-U", "件", 0, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "RPT-G", "合成商品",
                "GOODS", unit, 0, "ACTIVE", null));
        long sku = trade.masterData().insertSku(new Sku(0, goods, "RPT-SKU", null, unit, "ACTIVE"));
        insertPool(sku, warehouse1, 100_0000L, 100_00L);
        insertPool(sku, warehouse2, 200_0000L, 300_00L);
        grant("A", InventoryAction.OVERVIEW, warehouse1);
        grant("B", InventoryAction.DETAIL, warehouse1);
        grant("C", InventoryAction.DETAIL, warehouse1);
        grant("C", InventoryAction.COST, warehouse1);
        grant("D", InventoryAction.DETAIL, warehouse1);
        grant("D", InventoryAction.DETAIL, warehouse2);
        grant("D", InventoryAction.COST, warehouse1);
        grant("D", InventoryAction.COST, warehouse2);
        grant("E", InventoryAction.DETAIL, warehouse1);
        grant("E", InventoryAction.EXPORT, warehouse1);
        grant("F", InventoryAction.COST, warehouse1);
    }

    @AfterEach void close() { if (db != null) db.close(); }

    @Test void noSessionAndLegacyFactoryCannotReadAnyFinancialReport() {
        long operator = operators.get("C");
        family.securitySession().logout();
        assertAllReportsDenied(trade, operator);
        assertAllReportsDenied(TradeServices.create(db), operator);
    }

    @Test void forgedOperatorAndDifferentSessionCannotReadReportsOrCost() {
        family.securitySession().switchTo(sessions.get("B"));
        assertAllReportsDenied(trade, operators.get("D"));
        family.securitySession().switchTo(sessions.get("C"));
        assertAllReportsDenied(trade, operators.get("B"));
        assertEquals(2, poolCount());
    }

    @Test void sevenRoleMatrixAppliesCostAndWarehouseBeforeResultMaterialization() {
        for (String code : new String[] {"A", "B", "E", "G"}) {
            family.securitySession().switchTo(sessions.get(code));
            assertThrows(TradeAccessDeniedException.class,
                    () -> trade.financialReportService().inventoryValuation(operators.get(code)));
        }
        for (String code : new String[] {"C", "F"}) {
            family.securitySession().switchTo(sessions.get(code));
            var rows = trade.financialReportService().inventoryValuation(operators.get(code));
            assertEquals(1, rows.size());
            assertEquals(warehouse1, rows.get(0).warehouseId());
            assertEquals(100_00L, rows.get(0).amountMinor());
        }
        family.securitySession().switchTo(sessions.get("D"));
        var rows = trade.financialReportService().inventoryValuation(operators.get("D"));
        assertEquals(2, rows.size());
        assertEquals(400_00L, rows.stream().mapToLong(r -> r.amountMinor()).sum());
        assertEquals(2, poolCount());
    }

    @Test void costAndExportRemainIndependent() {
        family.securitySession().switchTo(sessions.get("E"));
        trade.inventoryAccessService().require(operators.get("E"), InventoryAction.EXPORT, warehouse1);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.financialReportService().inventoryValuation(operators.get("E")));
        family.securitySession().switchTo(sessions.get("F"));
        assertEquals(1, trade.financialReportService().inventoryValuation(operators.get("F")).size());
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.inventoryAccessService().require(operators.get("F"), InventoryAction.EXPORT, warehouse1));
    }

    @Test void legacyReportBrowseGrantIsStillRequiredIndependentlyOfCost() {
        long operator = operators.get("C");
        family.securitySession().switchTo(sessions.get("C"));
        assertEquals(1, trade.financialReportService().inventoryValuation(operator).size());
        trade.operators().grant(operator, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE, false);
        assertAllReportsDenied(trade, operator);
        assertEquals(2, poolCount());
    }

    @Test void costAndWarehouseRevocationsTakeEffectWithoutRestartOrCachedRows() {
        long operator = operators.get("C");
        family.securitySession().switchTo(sessions.get("C"));
        assertEquals(1, trade.financialReportService().inventoryValuation(operator).size());
        family.securitySession().switchTo(sessions.get("A"));
        trade.inventoryAccessService().setAction(operators.get("A"), operator, InventoryAction.COST, false);
        family.securitySession().switchTo(sessions.get("C"));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.financialReportService().inventoryValuation(operator));
        family.securitySession().switchTo(sessions.get("A"));
        trade.inventoryAccessService().setAction(operators.get("A"), operator, InventoryAction.COST, true);
        family.securitySession().switchTo(sessions.get("C"));
        assertEquals(1, trade.financialReportService().inventoryValuation(operator).size());
        family.securitySession().switchTo(sessions.get("A"));
        trade.inventoryAccessService().setWarehouse(operators.get("A"), operator, warehouse1,
                InventoryAction.COST, false);
        family.securitySession().switchTo(sessions.get("C"));
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.financialReportService().inventoryValuation(operator));
        assertEquals(2, poolCount());
    }

    @Test void sessionLogoutRevocationExpiryAndDeactivationDenyNextRead() {
        long operator = operators.get("C");
        family.securitySession().switchTo(sessions.get("C"));
        family.securitySession().logout();
        assertAllReportsDenied(trade, operator);
        family.securitySession().switchTo(sessions.get("D"));
        family.authenticationService().logout(sessions.get("D"));
        assertAllReportsDenied(trade, operators.get("D"));
        family.securitySession().switchTo(sessions.get("E"));
        clock.advance(Duration.ofHours(13));
        assertAllReportsDenied(trade, operators.get("E"));
        clock.advance(Duration.ofHours(-13));
        family.securitySession().switchTo(sessions.get("A"));
        family.authenticationService().deactivate(sessions.get("A"), sessions.get("F").identityId());
        assertThrows(com.billing.infra.BusinessException.class,
                () -> family.securitySession().switchTo(sessions.get("F")));
        assertAllReportsDenied(trade, operators.get("F"));
    }

    @Test void memberSwitchInvalidatesOldOperatorAndConcurrentReadsDoNotLeak() {
        family.securitySession().switchTo(sessions.get("C"));
        long operator = operators.get("C");
        var futures = IntStream.range(0, 6)
                .mapToObj(i -> CompletableFuture.supplyAsync(
                        () -> trade.financialReportService().inventoryValuation(operator)))
                .toList();
        for (var future : futures) {
            assertEquals(1, future.join().size());
            assertEquals(warehouse1, future.join().get(0).warehouseId());
        }
        family.securitySession().switchTo(sessions.get("D"));
        assertAllReportsDenied(trade, operator);
        assertEquals(2, trade.financialReportService().inventoryValuation(operators.get("D")).size());
        assertEquals(2, poolCount());
    }

    private void assertAllReportsDenied(TradeServices services, long operator) {
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().trialBalance(operator, "2026-11"));
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().incomeStatement(operator,
                        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)));
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().balanceSheet(operator, LocalDate.of(2026, 11, 30)));
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().cashFlow(operator,
                        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)));
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().inventoryValuation(operator));
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().recentCostEntries(operator, 80));
        assertThrows(TradeAccessDeniedException.class,
                () -> services.financialReportService().costEntriesForDocument(operator, 1));
    }

    private AccessContext login(long identity) {
        char[] password = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", password);
            return family.authenticationService().authenticate(identity, password);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void grant(String code, InventoryAction action, long warehouse) {
        family.securitySession().switchTo(sessions.get("A"));
        trade.inventoryAccessService().setAction(operators.get("A"), operators.get(code), action, true);
        trade.inventoryAccessService().setWarehouse(operators.get("A"), operators.get(code), warehouse, action, true);
    }

    private void insertPool(long sku, long warehouse, long quantity, long amount) throws Exception {
        try (var ps = db.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_cost_pool(sku_id,warehouse_id,quantity_scaled,amount_minor,algorithm,algorithm_version,updated_at) "
                        + "VALUES(?,?,?,?,'MOVING_AVERAGE',1,'2026-11-09 00:00:00')")) {
            ps.setLong(1, sku);
            ps.setLong(2, warehouse);
            ps.setLong(3, quantity);
            ps.setLong(4, amount);
            ps.executeUpdate();
        }
    }

    private long poolCount() {
        try (var ps = db.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_cost_pool"); var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-11-09T04:00:00Z");
        void advance(Duration delta) { now = now.plus(delta); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}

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
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.nio.file.Path;
import java.time.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Real authentication + isolated SQLite. No mocked authorization, fixed clock, no GUI claims. */
class InventoryAccessFoundationTest {
    @TempDir Path temp;
    private Database db;
    private AppServices family;
    private TradeServices trade;
    private final TestClock clock = new TestClock();
    private AccessContext adminSession, memberSession, guestSession;
    private long admin, member, guest, warehouse, secondWarehouse, goods;

    @BeforeEach void setup() {
        db = TempDb.freshDatabase(temp);
        family = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION, clock);
        var auth = family.authenticationService();
        long adminId = auth.identities().get(0).id();
        adminSession = credentialAndLogin(adminId);
        family.securitySession().switchTo(adminSession);
        long memberId = family.familyCollaborationService().createMember(adminSession, "成员B", FamilyRole.MEMBER);
        long guestId = family.familyCollaborationService().createMember(adminSession, "访客D", FamilyRole.GUEST);
        memberSession = credentialAndLogin(memberId);
        guestSession = credentialAndLogin(guestId);
        trade = TradeServices.create(db, family);
        admin = operator("A", adminId);
        member = operator("B", memberId);
        guest = operator("D", guestId);
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "R5-A", "授权仓", null, null, null, false, "ACTIVE"));
        secondWarehouse = trade.masterData().insertWarehouse(new Warehouse(0, "R5-B", "未授权仓", null, null, null, false, "ACTIVE"));
        long unit = trade.masterData().insertUnit(new Unit(0, "R5-U", "件", 0, "ACTIVE"));
        goods = trade.masterData().insertGoods(new Goods(0, "R5-G", "合成商品", "GOODS", unit, 0, "ACTIVE", null));
    }

    @AfterEach void close() { if (db != null) { db.close(); } }

    private AccessContext credentialAndLogin(long id) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(id, "PASSWORD", secret);
            return family.authenticationService().authenticate(id, secret);
        } finally { java.util.Arrays.fill(secret, '\0'); }
    }

    private long operator(String code, long identity) {
        long id = trade.operators().insert(code, "合成" + code, identity);
        for (TradeOperation op : TradeOperation.values()) {
            trade.operators().grant(id, TradeModule.MASTER_DATA, op, true);
        }
        trade.operators().grant(id, TradeModule.SYSTEM, TradeOperation.EDIT, true);
        trade.operators().grant(id, TradeModule.INVENTORY, TradeOperation.BROWSE, true);
        return id;
    }

    private void allow(long operator, InventoryAction action, long wh) {
        family.securitySession().switchTo(adminSession);
        trade.inventoryAccessService().setAction(admin, operator, action, true);
        trade.inventoryAccessService().setWarehouse(admin, operator, wh, action, true);
    }

    @Test void categoryLifecycleKeepsHistoricalGoodsAndHouseholdCategories() throws Exception {
        long householdCount = scalar("SELECT COUNT(*) FROM category");
        long c = trade.goodsCategoryService().create(admin, "PARTS", "配件");
        trade.goodsCategoryService().assign(admin, goods, c);
        family.securitySession().switchTo(memberSession);
        trade.goodsCategoryService().update(member, c, "PARTS-2", "配件二");
        trade.goodsCategoryService().setActive(member, c, false);
        assertEquals(c, scalar("SELECT category_id FROM biz_goods WHERE code='R5-G'"));
        assertEquals("INACTIVE", trade.goodsCategoryService().list(member, 0, 20).get(0).status());
        assertThrows(BusinessException.class, () -> trade.goodsCategoryService().assign(member, goods, c));
        trade.goodsCategoryService().setActive(member, c, true);
        trade.goodsCategoryService().assign(member, goods, null);
        assertEquals(0, scalar("SELECT COUNT(*) FROM biz_goods WHERE category_id IS NOT NULL"));
        assertEquals(householdCount, scalar("SELECT COUNT(*) FROM category"));
        assertEquals(6, trade.audit().history("GOODS_CATEGORY", Long.toString(c)).size()
                + trade.audit().history("GOODS", Long.toString(goods)).size());
    }

    @Test void categoryDuplicatesValidationAndPagination() {
        for (int i = 0; i < 23; i++) { trade.goodsCategoryService().create(admin, "C" + String.format("%02d", i), "类" + i); }
        assertEquals(20, trade.goodsCategoryService().list(admin, 0, 20).size());
        assertEquals(3, trade.goodsCategoryService().list(admin, 20, 20).size());
        assertEquals("C20", trade.goodsCategoryService().list(admin, 20, 20).get(0).code());
        assertThrows(BusinessException.class, () -> trade.goodsCategoryService().create(admin, "c00", "新名称"));
        assertThrows(BusinessException.class, () -> trade.goodsCategoryService().create(admin, "NEW", "类0"));
        assertThrows(BusinessException.class, () -> trade.goodsCategoryService().create(admin, " ", "空码"));
        assertThrows(BusinessException.class, () -> trade.goodsCategoryService().list(admin, 0, 101));
        assertThrows(BusinessException.class, () -> trade.goodsCategoryService().list(admin, -1, 20));
    }

    @Test void guestCategoryWritesDeniedAndNoBusinessMutation() throws Exception {
        long c = trade.goodsCategoryService().create(admin, "C", "分类");
        family.securitySession().switchTo(guestSession);
        String before = categoryFingerprint();
        assertEquals(1, trade.goodsCategoryService().list(guest, 0, 20).size());
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().create(guest, "X", "X"));
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().update(guest, c, "X", "X"));
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().setActive(guest, c, false));
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().assign(guest, goods, c));
        assertEquals(before, categoryFingerprint());
        assertEquals(4, trade.audit().history("TRADE_OPERATOR", Long.toString(guest)).stream()
                .filter(a -> "DENIED".equals(a.result())).count());
    }

    @Test void noFactorySessionNeverGrantsNewEntryPoints() {
        var unbound = TradeServices.create(db);
        assertThrows(TradeAccessDeniedException.class, unbound::goodsCategoryService);
        assertThrows(TradeAccessDeniedException.class, unbound::inventoryAccessService);
        assertThrows(TradeAccessDeniedException.class, () -> trade.authorization().requireCurrentOperator(null, admin));
    }

    @Test void moduleBrowseAndAdminDoNotImplyAnyInventoryAction() {
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(admin, InventoryAction.DETAIL, warehouse));
        trade.inventoryAccessService().setAction(admin, member, InventoryAction.DETAIL, true);
        family.securitySession().switchTo(memberSession);
        assertEquals(List.of(), trade.inventoryAccessService().visibleWarehouseIds(member, InventoryAction.DETAIL));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.DETAIL, warehouse));
    }

    @Test void warehouseScopeAndCostAndExportAreIndependent() {
        allow(member, InventoryAction.DETAIL, warehouse);
        family.securitySession().switchTo(memberSession);
        trade.inventoryAccessService().require(member, InventoryAction.DETAIL, warehouse);
        assertEquals(List.of(warehouse), trade.inventoryAccessService().visibleWarehouseIds(member, InventoryAction.DETAIL));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.DETAIL, secondWarehouse));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.COST, warehouse));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.EXPORT, warehouse));
    }

    @Test void warehouseAloneDoesNotGrantFunctionAndNewWarehouseIsNotOpen() {
        trade.inventoryAccessService().setWarehouse(admin, member, warehouse, InventoryAction.DETAIL, true);
        family.securitySession().switchTo(memberSession);
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.DETAIL, warehouse));
        allow(member, InventoryAction.DETAIL, warehouse);
        long fresh = trade.masterData().insertWarehouse(new Warehouse(0, "NEW-W", "新仓", null, null, null, false, "ACTIVE"));
        family.securitySession().switchTo(memberSession);
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.DETAIL, fresh));
    }

    @Test void revokeIsImmediateAndPublishesPermissionChange() {
        allow(member, InventoryAction.LEDGER, warehouse);
        long before = family.securitySession().permissionGeneration();
        trade.inventoryAccessService().setWarehouse(admin, member, warehouse, InventoryAction.LEDGER, false);
        assertEquals(before + 1, family.securitySession().permissionGeneration());
        family.securitySession().switchTo(memberSession);
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.LEDGER, warehouse));
        allow(member, InventoryAction.LEDGER, warehouse);
        trade.inventoryAccessService().setAction(admin, member, InventoryAction.LEDGER, false);
        family.securitySession().switchTo(memberSession);
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.LEDGER, warehouse));
    }

    @Test void operatorSpoofAndMemberPermissionAdministrationDenied() throws Exception {
        family.securitySession().switchTo(memberSession);
        long before = scalar("SELECT COUNT(*) FROM biz_operator_warehouse_permission");
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().create(admin, "X", "X"));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(admin, InventoryAction.DETAIL, warehouse));
        assertThrows(BusinessException.class, () -> trade.inventoryAccessService().setAction(member, member, InventoryAction.DETAIL, true));
        assertThrows(BusinessException.class, () -> trade.inventoryAccessService().setWarehouse(member, member, warehouse, InventoryAction.DETAIL, true));
        assertEquals(before, scalar("SELECT COUNT(*) FROM biz_operator_warehouse_permission"));
    }

    @ParameterizedTest @EnumSource(value = InventoryAction.class, names = {
        "TRANSFER_CREATE", "TRANSFER_SUBMIT", "TRANSFER_APPROVE", "TRANSFER_EXECUTE", "TRANSFER_REVERSE",
        "STOCKTAKE_CREATE", "STOCKTAKE_APPROVE", "STOCKTAKE_POST", "SCRAP_CREATE", "SCRAP_APPROVE",
        "SCRAP_POST", "SCRAP_REVERSE", "MATERIAL_CREATE", "MATERIAL_APPROVE", "MATERIAL_ISSUE",
        "MATERIAL_RETURN", "QUALITY_SCRAP"})
    void guestCannotWriteEvenWithMistakenGrant(InventoryAction action) {
        allow(guest, action, warehouse);
        family.securitySession().switchTo(guestSession);
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(guest, action, warehouse));
    }

    @Test void guestAuthorizedReadsAndMemberWritesAllowed() {
        allow(guest, InventoryAction.DETAIL, warehouse);
        family.securitySession().switchTo(guestSession);
        trade.inventoryAccessService().require(guest, InventoryAction.DETAIL, warehouse);
        allow(member, InventoryAction.TRANSFER_CREATE, warehouse);
        family.securitySession().switchTo(memberSession);
        trade.inventoryAccessService().require(member, InventoryAction.TRANSFER_CREATE, warehouse);
    }

    @Test void systemTransitCannotBeGrantedDirectly() throws Exception {
        long transit = trade.masterData().findWarehouseByCode("SYS-TRANSIT").orElseThrow().id();
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().setWarehouse(
                admin, member, transit, InventoryAction.DETAIL, true));
        assertEquals(0, scalar("SELECT COUNT(*) FROM biz_operator_warehouse_permission"));
    }

    enum Invalid { NO_LOGIN, LOGOUT, REVOKED, EXPIRED, DISABLED, SWITCHED }

    @ParameterizedTest @EnumSource(Invalid.class)
    void invalidIdentityCannotReadOrWrite(Invalid state) throws Exception {
        allow(member, InventoryAction.DETAIL, warehouse);
        family.securitySession().switchTo(memberSession);
        switch (state) {
            case NO_LOGIN, LOGOUT -> family.securitySession().logout();
            case REVOKED -> family.authenticationService().logout(memberSession);
            case EXPIRED -> clock.advance(Duration.ofHours(13));
            case DISABLED -> family.authenticationService().deactivate(adminSession, memberSession.identityId());
            case SWITCHED -> family.securitySession().switchTo(guestSession);
        }
        String before = categoryFingerprint();
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().create(member, "DENIED", "拒绝"));
        assertThrows(TradeAccessDeniedException.class, () -> trade.goodsCategoryService().list(member, 0, 20));
        assertThrows(TradeAccessDeniedException.class, () -> trade.inventoryAccessService().require(member, InventoryAction.DETAIL, warehouse));
        assertEquals(before, categoryFingerprint());
    }

    @Test void switchingAwayAndBackInvalidatesCapturedOperation() {
        long generation = family.securitySession().generation();
        family.securitySession().switchTo(memberSession);
        family.securitySession().switchTo(adminSession);
        assertThrows(TradeAccessDeniedException.class, () -> trade.authorization().requireUnchangedSession(
                family.securitySession(), admin, adminSession, generation));
    }

    @Test void managementRequiresRecentVerificationWithoutChangingScope() throws Exception {
        clock.advance(Duration.ofMinutes(6));
        assertThrows(BusinessException.class, () -> trade.inventoryAccessService().setWarehouse(admin,
                member, warehouse, InventoryAction.DETAIL, true));
        assertEquals(0, scalar("SELECT COUNT(*) FROM biz_operator_warehouse_permission"));
    }

    private long scalar(String sql) throws Exception {
        try (var ps = db.connections().writeConnection().prepareStatement(sql); var rs = ps.executeQuery()) {
            assertTrue(rs.next()); return rs.getLong(1);
        }
    }

    private String categoryFingerprint() throws Exception {
        StringBuilder result = new StringBuilder();
        try (var ps = db.connections().writeConnection().prepareStatement(
                "SELECT id,code,name,status,created_at,updated_at FROM biz_goods_category ORDER BY id"); var rs = ps.executeQuery()) {
            while (rs.next()) { for (int i = 1; i <= 6; i++) { result.append(rs.getString(i)).append('|'); } }
        }
        try (var ps = db.connections().writeConnection().prepareStatement(
                "SELECT id,category_id,updated_at FROM biz_goods ORDER BY id"); var rs = ps.executeQuery()) {
            while (rs.next()) { for (int i = 1; i <= 3; i++) { result.append(rs.getString(i)).append('|'); } }
        }
        return result.toString();
    }

    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-11-08T04:00:00Z");
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}

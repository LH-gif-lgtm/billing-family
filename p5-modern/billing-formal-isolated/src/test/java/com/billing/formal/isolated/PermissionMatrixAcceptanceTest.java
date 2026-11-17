package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.integration.contract.Contracts.AccessDeniedException;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.9 P3：权限矩阵、会话与数据隔离。
 *
 * <p>关键断言：权限过滤发生在聚合之前——受限用户看到的报表行与汇总只包含其可见仓库，
 * 不是“先算全量再隐藏明细”。
 */
class PermissionMatrixAcceptanceTest {

    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private com.billing.security.AccessContext adminSession;
    private com.billing.security.AccessContext limitedSession;
    private long adminIdentity;
    private long admin;
    private long limited;
    private long sku;
    private long unit;
    private long wh1;
    private long wh2;
    private long supplier;

    @BeforeEach
    void setUp() {
        var paths = AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        long identity = auth.identities().getFirst().id();
        adminIdentity = identity;
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(identity, "PASSWORD", secret);
            adminSession = auth.authenticate(identity, secret);
            family.securitySession().switchTo(adminSession);
        } finally {
            Arrays.fill(secret, '\0');
        }
        long limitedIdentity = family.familyCollaborationService().createMember(
                adminSession, "V49 受限成员", com.billing.domain.FamilyRole.MEMBER);
        limitedSession = login(limitedIdentity);
        trade = TradeServices.create(database, family);

        trade.periods().upsert(new BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        wh1 = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        wh2 = trade.masterData().insertWarehouse(new Warehouse(0, "WH02", "分仓",
                null, null, null, false, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "权限商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        long cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        long equity = trade.masterData().insertFundAccount(new FundAccount(0, "OPEN-EQ", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));

        admin = trade.operators().insert("OP1", "管理员", identity);
        limited = trade.operators().insert("OP2", "受限成员", limitedIdentity);
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(admin, module, op, true);
            }
        }
        var grants = new TradeInventoryPermissionRepository(database.connections());
        for (var action : InventoryAction.values()) {
            grants.setAction(admin, action, true);
        }
        for (var item : List.of(wh1, wh2)) {
            for (var action : InventoryAction.values()) {
                grants.setWarehouse(admin, item, action, true);
            }
        }
        // 受限用户：仅采购浏览 + 库存浏览；无销售、无成本、无导出；仅 WH01 可见
        trade.operators().grant(limited, TradeModule.PURCHASE, TradeOperation.BROWSE, true);
        trade.operators().grant(limited, TradeModule.INVENTORY, TradeOperation.BROWSE, true);
        for (var action : List.of(InventoryAction.OVERVIEW, InventoryAction.DETAIL,
                InventoryAction.LEDGER)) {
            grants.setAction(limited, action, true);
            grants.setWarehouse(limited, wh1, action, true);
        }

        // 期初：WH01 10 件 @10.00；WH02 5 件 @10.00
        trade.openingBalanceService().initialize(admin,
                new TradeOpeningBalanceService.Request(OPENING,
                        List.of(new TradeOpeningBalanceService.InventoryOpening(sku, unit, wh1,
                                        Quantity.of("10").toScaled(), 10_000),
                                new TradeOpeningBalanceService.InventoryOpening(sku, unit, wh2,
                                        Quantity.of("5").toScaled(), 5_000)),
                        List.of(), List.of(),
                        List.of(new TradeOpeningBalanceService.FundOpening(cash, 100_000)),
                        equity, "V49 权限夹具期初"),
                UUID.randomUUID().toString());
        // 两个仓库各一张采购订单
        trade.orderService().create(admin, new TradeOrderService.Create(true, supplier, wh1,
                TODAY, List.of(line("1"))), UUID.randomUUID().toString());
        trade.orderService().create(admin, new TradeOrderService.Create(true, supplier, wh2,
                TODAY, List.of(line("2"))), UUID.randomUUID().toString());
    }

    private TradeDocumentCommands.Line line(String qty) {
        return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                UnitPrice.of("10.00"), 0, "权限夹具订单行", null);
    }

    private com.billing.security.AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    private void asAdmin() {
        family.securitySession().switchTo(adminSession);
    }

    private void asLimited() {
        family.securitySession().switchTo(limitedSession);
    }

    /** logout() 会吊销会话行；重新认证后恢复（隔离账套内重置开发凭据）。 */
    private void reloginAdmin() {
        var auth = family.authenticationService();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            var first = auth.identities().stream()
                    .filter(item -> item.id() == adminIdentity).findFirst().orElseThrow();
            family.familySecurity().deleteCredential(adminIdentity);
            family.familySecurity().updateIdentity(adminIdentity, first.role(), first.status(),
                    true, java.time.LocalDateTime.now());
            auth.initializeCredential(adminIdentity, "PASSWORD", secret);
            adminSession = auth.authenticate(adminIdentity, secret);
            family.securitySession().switchTo(adminSession);
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("P3 无会话/无模块权限/无导出权限均拒绝，授权后立即可用，撤权立即失效")
    void sessionAndModulePermissionMatrix() {
        var adminAdapter = new FormalIsolatedReportAdapter(trade, admin, family.securitySession());
        var limitedAdapter = new FormalIsolatedReportAdapter(trade, limited, family.securitySession());

        // 无会话：拒绝
        asAdmin();
        family.securitySession().logout();
        assertThrows(AccessDeniedException.class,
                () -> adminAdapter.run("purchase-orders", BusinessQuery.all()),
                "无登录会话不得读取数据集");
        reloginAdmin();

        // 受限：无 SALES BROWSE → 拒绝；有 PURCHASE BROWSE → 允许
        asLimited();
        assertThrows(AccessDeniedException.class,
                () -> limitedAdapter.run("sales-orders", BusinessQuery.all()));
        var purchases = limitedAdapter.run("purchase-orders", BusinessQuery.all());
        assertEquals(1, purchases.total(), "受限用户只能看到 WH01 的采购订单（WH02 被过滤）");

        // 无 COST → 库存估值/余额拒绝
        assertThrows(AccessDeniedException.class,
                () -> limitedAdapter.run("inventory-balance", BusinessQuery.all()),
                "无 COST 权限不得读取库存金额");

        // 无 EXPORT → 导出拒绝；授权后成功；撤权后立即再次拒绝
        assertThrows(AccessDeniedException.class,
                () -> limitedAdapter.export("purchase-orders", BusinessQuery.all()));
        trade.operators().grant(limited, TradeModule.PURCHASE, TradeOperation.EXPORT, true);
        String csv = limitedAdapter.export("purchase-orders", BusinessQuery.all());
        assertTrue(csv.contains("PO"), "授权导出应返回采购订单 CSV");
        trade.operators().grant(limited, TradeModule.PURCHASE, TradeOperation.EXPORT, false);
        assertThrows(AccessDeniedException.class,
                () -> limitedAdapter.export("purchase-orders", BusinessQuery.all()),
                "撤权后导出必须立即拒绝");
        asAdmin();
    }

    @Test
    @DisplayName("P3 聚合前过滤：受限用户库存行/成本/ABC 只按可见仓库计算")
    void aggregationHappensAfterPermissionFiltering() {
        var adminAdapter = new FormalIsolatedReportAdapter(trade, admin, family.securitySession());
        var limitedAdapter = new FormalIsolatedReportAdapter(trade, limited, family.securitySession());

        asAdmin();
        var adminRows = adminAdapter.run("inventory-balance", BusinessQuery.all()).rows();
        assertEquals(2, adminRows.size(), "管理员可见两个仓库");
        long adminCost = adminRows.stream().mapToLong(row -> yenToMinor(row.get(5))).sum();
        assertEquals(15_000, adminCost);

        // 授予受限用户 COST（仅 WH01 仓库）
        var grants = new TradeInventoryPermissionRepository(database.connections());
        grants.setAction(limited, InventoryAction.COST, true);
        grants.setWarehouse(limited, wh1, InventoryAction.COST, true);

        asLimited();
        var limitedRows = limitedAdapter.run("inventory-balance", BusinessQuery.all()).rows();
        assertEquals(1, limitedRows.size(), "受限用户只应看到 WH01，不得先聚合再隐藏");
        assertEquals("主仓", limitedRows.getFirst().get(1));
        long limitedCost = limitedRows.stream().mapToLong(row -> yenToMinor(row.get(5))).sum();
        assertEquals(10_000, limitedCost, "汇总只能包含可见仓库的成本");

        // ABC：管理员总成本 150.00；受限用户总成本 100.00，占比 100.00%（分母不含隐藏仓库）
        asAdmin();
        var adminAbc = adminAdapter.run("abc", BusinessQuery.all()).rows();
        assertEquals(1, adminAbc.size(), "同一 SKU 汇总为一行");
        assertEquals("150.00", adminAbc.getFirst().get(1));
        assertEquals("100.00", adminAbc.getFirst().get(2));

        asLimited();
        var limitedAbc = limitedAdapter.run("abc", BusinessQuery.all()).rows();
        assertEquals(1, limitedAbc.size());
        assertEquals("100.00", limitedAbc.getFirst().get(1),
                "ABC 分子只能是可见仓库成本");
        assertEquals("100.00", limitedAbc.getFirst().get(2),
                "ABC 分母不得包含无权限仓库（聚合前过滤）");
        asAdmin();
    }

    @Test
    @DisplayName("P3 会话撤销与恢复后重新验证：旧会话不得继续读取")
    void sessionLogoutAndReverification() {
        var adapter = new FormalIsolatedReportAdapter(trade, admin, family.securitySession());
        asAdmin();
        assertTrue(adapter.run("purchase-orders", BusinessQuery.all()).total() >= 1);

        family.securitySession().logout();
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.orderService().search("PURCHASE", null, null, null, null, null,
                        null, null, 0, 10),
                "退出后单据读取必须拒绝");

        // 重新认证后恢复
        reloginAdmin();
        assertEquals(2, adapter.run("purchase-orders", BusinessQuery.all()).total());
    }

    private static long yenToMinor(String yuan) {
        return new java.math.BigDecimal(yuan).movePointRight(2).longValueExact();
    }
}

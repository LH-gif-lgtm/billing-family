package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.9 P8：性能与短时稳定性实测（少量家庭用户规模）。
 *
 * <p>只记录本机实测值，不宣称长期运行；长时（小时级）验证仍为 NOT_VERIFIED。
 */
class PerformanceStabilityAcceptanceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private FormalIsolatedReportAdapter adapter;
    private DecisionCenterService decisionCenter;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long supplier;

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    private long setUpAndSeed(int orders) {
        long start = System.nanoTime();
        var paths = AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        var first = auth.identities().getFirst();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(first.id(), "PASSWORD", secret);
            family.securitySession().switchTo(auth.authenticate(first.id(), secret));
        } finally {
            Arrays.fill(secret, '\0');
        }
        trade = TradeServices.create(database, family);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "性能商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        operator = trade.operators().insert("OP1", "性能操作员", first.id());
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
        var grants = new TradeInventoryPermissionRepository(database.connections());
        for (var action : InventoryAction.values()) {
            grants.setAction(operator, action, true);
            grants.setWarehouse(operator, warehouse, action, true);
        }
        long loginMillis = (System.nanoTime() - start) / 1_000_000;
        long createStart = System.nanoTime();
        for (int i = 0; i < orders; i++) {
            trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                    warehouse, TODAY, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                    Quantity.of("1"), UnitPrice.of((10 + i % 7) + ".00"), 0,
                    "性能订单 " + i, null))), UUID.randomUUID().toString());
        }
        long createMillis = (System.nanoTime() - createStart) / 1_000_000;
        adapter = new FormalIsolatedReportAdapter(trade, operator, family.securitySession());
        decisionCenter = new DecisionCenterService(trade, operator);
        System.out.println("V49_PERF open_login_ms=" + loginMillis
                + " create_" + orders + "_ms=" + createMillis);
        assertTrue(loginMillis < 15_000, "打开+登录应 <15s，实测 " + loginMillis + "ms");
        assertTrue(createMillis < 60_000, "创建 " + orders + " 单应 <60s，实测 " + createMillis + "ms");
        return createMillis;
    }

    @Test
    @Timeout(14_400)
    @DisplayName("P8 查询/导出/智能计算/备份实测，100 轮后内存与线程无持续增长")
    void measuredWorkloadsAndShortStabilityLoop() throws Exception {
        setUpAndSeed(300);

        long queryStart = System.nanoTime();
        var result = adapter.run("purchase-orders", BusinessQuery.all());
        long queryMillis = (System.nanoTime() - queryStart) / 1_000_000;
        assertEquals(300, result.total());

        long exportStart = System.nanoTime();
        var csv = adapter.export("purchase-orders", BusinessQuery.all());
        long exportMillis = (System.nanoTime() - exportStart) / 1_000_000;
        assertEquals(301, csv.lines().count());

        long computeStart = System.nanoTime();
        var snapshot = decisionCenter.compute();
        long computeMillis = (System.nanoTime() - computeStart) / 1_000_000;
        assertNotNull(snapshot);

        var actor = family.securitySession().requireCurrent();
        long backupStart = System.nanoTime();
        var backup = family.backupService().backup(actor,
                com.billing.domain.BackupType.MANUAL, "V49_PERF", "性能实测");
        long backupMillis = (System.nanoTime() - backupStart) / 1_000_000;
        assertTrue(java.nio.file.Files.exists(Path.of(backup.filePath())));

        System.out.println("V49_PERF query_ms=" + queryMillis + " export_ms=" + exportMillis
                + " decision_ms=" + computeMillis + " backup_ms=" + backupMillis
                + " rows=" + result.total());

        assertTrue(queryMillis < 5_000, "300 行查询应 <5s，实测 " + queryMillis + "ms");
        assertTrue(exportMillis < 5_000, "300 行导出应 <5s，实测 " + exportMillis + "ms");
        assertTrue(computeMillis < 60_000, "智能计算应 <60s，实测 " + computeMillis + "ms");
        assertTrue(backupMillis < 30_000, "备份应 <30s，实测 " + backupMillis + "ms");

        int minutes = Integer.getInteger("billing.perf.minutes", 0);
        if (minutes > 0) {
            runDurationSoak(minutes, actor);
            return;
        }

        // 稳定性：默认 100 轮；可用 -Dbilling.perf.loop=N 做扩展压测（V6.0-F4）
        int loops = Integer.getInteger("billing.perf.loop", 100);
        System.gc();
        long heapBefore = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        int threadsBefore = Thread.activeCount();
        for (int i = 0; i < loops; i++) {
            adapter.run("purchase-orders", BusinessQuery.all());
            adapter.export("purchase-orders", BusinessQuery.all());
        }
        System.gc();
        long heapAfter = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        int threadsAfter = Thread.activeCount();
        long growthMb = Math.max(0, (heapAfter - heapBefore) / (1024 * 1024));
        System.out.println("V49_PERF loop=" + loops + " heap_growth_mb=" + growthMb
                + " threads=" + threadsBefore + "->" + threadsAfter);
        assertTrue(growthMb < 256, loops + " 轮后堆增长应 <256MB，实测 " + growthMb + "MB");
        assertTrue(threadsAfter - threadsBefore < 16,
                "不得泄漏线程：" + threadsBefore + " -> " + threadsAfter);
        // 数据仍完整可读（循环不损坏数据库）
        assertEquals(300, adapter.run("purchase-orders", BusinessQuery.all()).total());
    }

    /** V6.1-P0-07：按真实持续时间混合负载（查询/导出/决策/备份/体检），每 15 分钟记录资源。 */
    private void runDurationSoak(int minutes, com.billing.security.AccessContext actor)
            throws Exception {
        long end = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(minutes);
        long started = System.nanoTime();
        long nextReport = java.util.concurrent.TimeUnit.MINUTES.toNanos(15);
        int loops = 0;
        int lastBackup = 0;
        while (System.nanoTime() < end) {
            adapter.run("purchase-orders", BusinessQuery.all());
            adapter.export("purchase-orders", BusinessQuery.all());
            if (loops % 1000 == 0) {
                decisionCenter.compute();
            }
            if (loops - lastBackup >= 5000) {
                family.backupService().backup(actor, com.billing.domain.BackupType.MANUAL,
                        "V61_SOAK", "持续时间稳定性压测");
                lastBackup = loops;
            }
            loops++;
            long elapsed = System.nanoTime() - started;
            if (elapsed >= nextReport) {
                long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
                System.out.println("V61_SOAK elapsed_min=" + (elapsed / 60_000_000_000L)
                        + " loops=" + loops + " heap_mb=" + (heap / (1024 * 1024))
                        + " threads=" + Thread.activeCount());
                nextReport += java.util.concurrent.TimeUnit.MINUTES.toNanos(15);
            }
            Thread.sleep(50);
        }
        long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        System.out.println("V61_SOAK_DONE minutes=" + minutes + " loops=" + loops
                + " heap_mb=" + (heap / (1024 * 1024)) + " threads=" + Thread.activeCount());
        assertEquals(300, adapter.run("purchase-orders", BusinessQuery.all()).total(),
                "长跑后数据必须完整");
        assertTrue(database.integrity().quickCheck().integrityOk(), "长跑后数据库完整性必须通过");
    }
}

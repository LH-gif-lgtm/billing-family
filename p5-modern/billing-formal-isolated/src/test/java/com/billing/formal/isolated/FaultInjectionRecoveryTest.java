package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.backup.BackupService;
import com.billing.backup.RestoreService;
import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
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
 * V4.9 P6：故障注入与灾难恢复（受控隔离目录）。
 *
 * <p>只破坏测试临时目录中的隔离账本；不触及宿主真实数据。
 * 每项记录注入方式、预期、实际与数据完整性结果。
 */
class FaultInjectionRecoveryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long supplier;
    private Path home;

    private void openLedger() {
        home = temp.resolve("ledger");
        openExisting(home);
    }

    private void openExisting(Path root) {
        var paths = AppPaths.resolve(root.resolve("prog"), root.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        var first = auth.identities().getFirst();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            try {
                auth.initializeCredential(first.id(), "PASSWORD", secret);
            } catch (BusinessException already) {
                family.familySecurity().deleteCredential(first.id());
                family.familySecurity().updateIdentity(first.id(), first.role(), first.status(),
                        true, java.time.LocalDateTime.now());
                auth.initializeCredential(first.id(), "PASSWORD", secret);
            }
            family.securitySession().switchTo(auth.authenticate(first.id(), secret));
        } finally {
            Arrays.fill(secret, '\0');
        }
        trade = TradeServices.create(database, family);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
        boolean seeded = !trade.masterData().listUnits().isEmpty();
        if (seeded) {
            unit = trade.masterData().listUnits().stream()
                    .filter(item -> "PCS".equals(item.code())).findFirst().orElseThrow().id();
            warehouse = trade.masterData().listWarehouses().stream()
                    .filter(item -> "WH01".equals(item.code())).findFirst().orElseThrow().id();
            sku = trade.masterData().listSkus().stream()
                    .filter(item -> "SKU001".equals(item.skuCode())).findFirst().orElseThrow().id();
            supplier = trade.masterData().listParties().stream()
                    .filter(item -> "SUP001".equals(item.code())).findFirst().orElseThrow().id();
            operator = trade.operators().findByCode("OP1").orElseThrow().id();
        } else {
            unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
            warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                    null, null, null, true, "ACTIVE"));
            long goods = trade.masterData().insertGoods(new Goods(0, "G001", "灾备商品", "GOODS",
                    unit, 0, "ACTIVE", null));
            sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
            trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
            supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                    null, null, null, "ACTIVE"));
            trade.masterData().addPartyRole(supplier, "SUPPLIER");
            operator = trade.operators().insert("OP1", "灾备操作员", first.id());
        }
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            try {
                database.close();
            } catch (RuntimeException ignored) {
                // 恢复测试可能已关闭连接；重复关闭无害
            }
        }
    }

    private long createOrder(String qty) {
        return trade.orderService().create(operator, new TradeOrderService.Create(true,
                supplier, warehouse, TODAY, List.of(new TradeDocumentCommands.Line(sku, unit,
                1, 1, Quantity.of(qty), UnitPrice.of("10.00"), 0, "灾备订单行", null))),
                UUID.randomUUID().toString());
    }

    private int orderCount() {
        return trade.orders().listRecent(100).size();
    }

    // ------------------------------------------------------------------

    @Test
    @DisplayName("P6 损坏的数据库文件：打开失败且原文件不被覆盖")
    void corruptDatabaseIsRejectedWithoutOverwrite() throws Exception {
        Path root = temp.resolve("corrupt");
        Path dataDir = root.resolve("prog").resolve("data");
        Files.createDirectories(dataDir);
        Path dbFile = dataDir.resolve(AppVersion.DATABASE_FILE_NAME);
        byte[] garbage = "THIS IS NOT A SQLITE DATABASE — V49 FAULT INJECTION".getBytes();
        Files.write(dbFile, garbage);

        var paths = AppPaths.resolve(root.resolve("prog"), root.resolve("fallback"));
        assertThrows(RuntimeException.class,
                () -> Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION),
                "损坏的账本必须拒绝打开");
        assertTrue(Files.exists(dbFile), "拒绝打开不得删除原文件");
        assertArrayEquals(garbage, Files.readAllBytes(dbFile),
                "拒绝打开不得覆盖损坏文件（保留取证/人工恢复可能）");
    }

    @Test
    @DisplayName("P6 安装目录与回退根均不可用：打开失败关闭，不创建半成品账本")
    void unusableDataRootFailsClosed() throws Exception {
        Path root = temp.resolve("blocked");
        Files.createDirectories(root);
        Path blocker = Files.writeString(root.resolve("blocker"), "not a directory");
        // 安装目录与回退根都指向文件路径：程序目录回退到用户目录的便携设计在此也无法落地
        var paths = AppPaths.resolve(blocker.resolve("prog"), blocker.resolve("fallback"));
        assertThrows(DbException.class,
                () -> Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION));
        assertTrue(Files.isRegularFile(blocker));
        assertFalse(Files.exists(blocker.resolve("fallback").resolve("data")
                .resolve(AppVersion.DATABASE_FILE_NAME)), "不得在无效路径下留下半成品数据库");
    }

    @Test
    @Timeout(30)
    @DisplayName("P6 SQLite busy/locked：明确失败、不写半条数据，释放锁后恢复")
    void busyDatabaseFailsExplicitlyAndRecovers() throws Exception {
        Path root = temp.resolve("busy");
        var paths = AppPaths.resolve(root.resolve("prog"), root.resolve("fallback"));
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            var repository = new TradeMasterDataRepository(db.connections());
            String url = "jdbc:sqlite:" + db.connections().databaseFile().toAbsolutePath();
            try (Connection blocker = DriverManager.getConnection(url)) {
                blocker.setAutoCommit(false);
                try (PreparedStatement ps = blocker.prepareStatement(
                        "INSERT INTO app_setting(key,value,value_type,updated_at) VALUES(?,?,?,?)")) {
                    ps.setString(1, "v49.lock");
                    ps.setString(2, "held");
                    ps.setString(3, "STRING");
                    ps.setString(4, "2026-11-17 10:00:00");
                    ps.executeUpdate();
                }
                DbException failure = assertThrows(DbException.class,
                        () -> repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE")));
                String message = failure.getMessage().toLowerCase(java.util.Locale.ROOT);
                assertTrue(message.contains("locked") || message.contains("busy"),
                        "忙锁必须给出可识别错误：" + failure.getMessage());
                assertEquals(0, repository.listUnits().size(), "失败写入不得留下半条数据");
                blocker.rollback();
            }
            long id = repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
            assertTrue(id > 0, "释放锁后必须恢复写入");
            assertEquals(1, repository.listUnits().size());
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("V5.1 审计：恢复重命名窗口中断后 .replaced_ 保留，需人工/启动守卫恢复")
    void interruptedRestoreWindowPreservesReplacedFileAndNeedsManualRecovery() throws Exception {
        Path root = temp.resolve("interrupted");
        var paths = AppPaths.resolve(root.resolve("prog"), root.resolve("fallback"));
        long unitId;
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            unitId = new TradeMasterDataRepository(db.connections())
                    .insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        }
        Path dbFile = paths.databaseFile();
        Path replaced = dbFile.resolveSibling("billing.db.replaced_audit");
        // 模拟恢复流程在“当前库改名”之后、复制备份之前被强杀
        Files.move(dbFile, replaced);
        Files.deleteIfExists(dbFile.resolveSibling(dbFile.getFileName() + "-wal"));
        Files.deleteIfExists(dbFile.resolveSibling(dbFile.getFileName() + "-shm"));
        assertFalse(Files.exists(dbFile));
        assertTrue(Files.exists(replaced), "旧库必须仍以 .replaced_ 保留");

        // 当前启动行为：原位置缺失数据库时创建新空账本（审计事实，不是期望的产品行为）
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertTrue(new TradeMasterDataRepository(db.connections()).listUnits().isEmpty(),
                    "中断窗口后下一次启动会得到空账本；必须提示人工恢复");
        }

        // 人工恢复路径：关闭程序，把 .replaced_ 改回原位，数据完整回来
        Files.deleteIfExists(dbFile);
        Files.move(replaced, dbFile);
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            var units = new TradeMasterDataRepository(db.connections()).listUnits();
            assertEquals(1, units.size());
            assertEquals(unitId, units.getFirst().id(), "人工改回后原数据必须完整");
        }
    }

    @Test
    @Timeout(120)
    @DisplayName("P6/P11 备份损坏拒绝、错误确认拒绝、有效恢复回到快照且重启后可读")
    void backupCorruptionAndRestoreGuardsProtectLedger() throws Exception {
        openLedger();
        createOrder("1");
        var actor = family.securitySession().requireCurrent();
        BackupService backups = family.backupService();

        // 备份 A 后篡改：恢复前校验必须拒绝，当前账本保持原样
        var backupA = backups.backup(actor, com.billing.domain.BackupType.MANUAL,
                "V49_FAULT", "损坏注入");
        Path fileA = Path.of(backupA.filePath());
        assertTrue(Files.exists(fileA));
        byte[] original = Files.readAllBytes(fileA);
        Files.write(fileA, "CORRUPTED BACKUP — V49".getBytes());
        assertThrows(BusinessException.class,
                () -> family.restoreService().restore(actor, backupA.id(), "恢复"),
                "损坏备份不得进入恢复流程");
        assertEquals(1, orderCount(), "损坏备份失败后当前账本必须不变");

        // 恢复备份 A 的原字节，校验重新通过（证明拒绝原因是内容而非路径）
        Files.write(fileA, original);
        assertEquals(backupA.id(), backups.requireValidRecord(backupA.id()).id());

        // 新备份 B；追加一张订单后，错误确认词必须拒绝且不替换数据库
        var backupB = backups.backup(actor, com.billing.domain.BackupType.MANUAL,
                "V49_FAULT", "有效恢复基线");
        createOrder("2");
        assertEquals(2, orderCount());
        assertThrows(BusinessException.class,
                () -> family.restoreService().restore(actor, backupB.id(), "确认"),
                "错误确认词必须拒绝恢复");
        assertEquals(2, orderCount(), "拒绝恢复后当前数据不得变化");

        // 有效恢复：回到备份 B 的 1 张订单
        var result = family.restoreService().restore(actor, backupB.id(), "恢复");
        assertEquals("恢复", RestoreService.CONFIRM_WORD);
        assertTrue(result.schemaVersion() > 0);
        assertTrue(result.backupFileName().length() > 0);

        // 生产桌面恢复后要求重启：这里模拟重启（连接已关闭 → 重新打开同一目录）
        database = null;
        openExisting(home);
        assertEquals(1, orderCount(), "恢复后重启必须读到备份时点的 1 张订单");
        assertEquals(1, trade.masterData().listUnits().size(), "主数据随备份一致恢复");
        assertEquals("G001", trade.masterData().listGoods().stream()
                .filter(g -> g.id() > 0).findFirst().orElseThrow().code());
    }
}

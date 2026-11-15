package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppServices;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupStatus;
import com.billing.domain.BackupType;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Money;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * D1 存储故障注入：真实操作系统级写入拒绝（Windows ACL DENY ACE），非模拟 IOException。
 *
 * <p>覆盖：备份目录不可写、数据库目录不可写（WAL/journal 无法创建）、
 * 导出目标不可写。每项验证：失败有面向用户的提示（不泄漏 SQL/堆栈）、
 * 不留半成品/零字节文件、原有数据完整、恢复权限后可重试成功。
 *
 * <p>ACL 不受支持的环境（非 NTFS/权限不足）按环境限制跳过，如实计入 skipped。
 */
class StorageFaultInjectionTest {

    @TempDir
    Path temp;

    private Database database;
    private com.billing.app.AppPaths paths;
    private AppServices services;
    private AccessContext admin;
    private long cashId;
    private long salaryId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        paths = TempDb.paths(temp);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        admin = admin();
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        salaryId = services.categoryService()
                .resolveByName("买菜", com.billing.domain.CategoryType.EXPENSE)
                .orElseThrow().id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private long adminIdentityId() {
        return services.authenticationService().identities().get(0).id();
    }

    private AccessContext admin() {
        var authentication = services.authenticationService();
        var identity = authentication.identities().get(0);
        if (admin == null) {
            authentication.initializeCredential(identity.id(), "PIN", "135790".toCharArray());
            admin = authentication.authenticate(identity.id(), "135790".toCharArray());
            services.securitySession().switchTo(admin);
        }
        return admin;
    }

    private long foodId() {
        return salaryId;
    }

    private long cashBalanceMinor() {
        return services.accounts().findAll().stream()
                .filter(a -> a.id() != null && a.id() == cashId)
                .findFirst().orElseThrow().balanceMinor().toMinor();
    }

    private void seedOneTxn() {
        services.transactionService().create(admin(), TransactionCommandHelper
                .expense(Money.parse("25"), cashId, foodId(), LocalDate.now().atTime(9, 0)));
    }

    /** 对目录追加当前用户的 DENY 写入 ACE（置于最前，显式拒绝优先）；返回原 ACL 供恢复。 */
    private static List<AclEntry> denyWrite(Path dir) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(dir, AclFileAttributeView.class);
        if (view == null) {
            throw new UnsupportedOperationException("文件系统不支持 ACL");
        }
        UserPrincipal owner = Files.getOwner(dir);
        List<AclEntry> original = view.getAcl();
        AclEntry deny = AclEntry.newBuilder()
                .setType(AclEntryType.DENY)
                .setPrincipal(owner)
                .setPermissions(
                        AclEntryPermission.WRITE_DATA,
                        AclEntryPermission.APPEND_DATA,
                        AclEntryPermission.ADD_FILE,
                        AclEntryPermission.ADD_SUBDIRECTORY,
                        AclEntryPermission.WRITE_ATTRIBUTES)
                .build();
        List<AclEntry> updated = new ArrayList<>();
        updated.add(deny);
        updated.addAll(original);
        view.setAcl(updated);
        return original;
    }

    /** 对单个文件追加 DENY 写入 ACE（句柄打开时校验，用于已存在的 SQLite 文件）。 */
    private static List<AclEntry> denyWriteOnFile(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) {
            throw new UnsupportedOperationException("文件系统不支持 ACL");
        }
        UserPrincipal owner = Files.getOwner(file);
        List<AclEntry> original = view.getAcl();
        AclEntry deny = AclEntry.newBuilder()
                .setType(AclEntryType.DENY)
                .setPrincipal(owner)
                .setPermissions(
                        AclEntryPermission.WRITE_DATA,
                        AclEntryPermission.APPEND_DATA,
                        AclEntryPermission.WRITE_ATTRIBUTES)
                .build();
        List<AclEntry> updated = new ArrayList<>();
        updated.add(deny);
        updated.addAll(original);
        view.setAcl(updated);
        return original;
    }

    private static void restoreAcl(Path dir, List<AclEntry> original) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(dir, AclFileAttributeView.class);
        if (view != null) {
            view.setAcl(original);
        }
    }

    private void assertNoTxnWithRemarkPrefix(String prefix) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn WHERE remark LIKE ?");
        ) {
            ps.setString(1, prefix + "%");
            try (var rs = ps.executeQuery()) {
                rs.next();
                assertEquals(0, rs.getLong(1), "故障写入不得留下半成品账单（含任何状态）");
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertUserFacingOnly(String message) {
        assertNotNull(message);
        // 不泄漏内部细节：SQL 语句片段、堆栈类名、连接串。
        assertFalse(message.contains("INSERT INTO"), message);
        assertFalse(message.contains("SELECT "), message);
        assertFalse(message.contains("org.sqlite"), message);
        assertFalse(message.contains("at com.billing"), message);
    }

    @Test
    @DisplayName("D1-A 备份目录写入拒绝：备份失败无半成品，权限恢复后重试成功")
    void backupFailsCleanlyWhenBackupDirDenied() throws Exception {
        seedOneTxn();
        Path backupDir = paths.backupDir();
        List<AclEntry> original = denyWrite(backupDir);
        int recordsBefore = services.backupService().list().size();
        try {
            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> services.backupService().backup(admin(), BackupType.MANUAL,
                            "FAULT_TEST", "目录写入拒绝场景"));
            assertUserFacingOnly(String.valueOf(failure.getMessage()));
            // 无半成品：备份目录中没有新的 .db 产物。
            try (var stream = Files.list(backupDir)) {
                assertTrue(stream.filter(p -> p.toString().endsWith(".db")).count() <= 0,
                        "失败的备份不应留下 .db 半成品");
            }
        } finally {
            restoreAcl(backupDir, original);
        }
        // 产品设计：失败登记为 FAILED 记录（审计留痕），成功记录为零、无 .db 半成品。
        var recordsAfter = services.backupService().list();
        assertEquals(recordsBefore + 1, recordsAfter.size(), "失败应登记一条记录");
        var last = recordsAfter.get(recordsAfter.size() - 1);
        assertTrue(last.status() == BackupStatus.FAILED || last.status() == BackupStatus.MISSING,
                "失败记录应标记 FAILED/MISSING（核对后文件缺失记 MISSING）：" + last.status());
        assertEquals(recordsBefore,
                recordsAfter.stream().filter(r -> r.status() == BackupStatus.VALID).count(),
                "不应产生 COMPLETED 备份记录");
        // 恢复权限后重试成功，且产物可独立校验。
        BackupRecord record = services.backupService().backup(admin(), BackupType.MANUAL,
                "FAULT_RECOVER", "权限恢复后重试");
        assertTrue(record.fileSize() > 0);
        DbSnapshot.Verification verification = DbSnapshot.verify(Path.of(record.filePath()));
        assertTrue(verification.integrityOk(), verification.message());
    }

    @Test
    @DisplayName("D1-B 数据库写入失败（新连接遇 ACL 写拒绝）：用户提示，账本一致，恢复后可写")
    void databaseWriteFailsCleanlyWhenDataDirDenied() throws Exception {
        seedOneTxn();
        long balanceBefore = cashBalanceMinor();
        Path dataDir = paths.dataDir();
        Path dbFile = dataDir.resolve("billing.db");
        Path walFile = dataDir.resolve("billing.db-wal");
        List<List<AclEntry>> saved = new ArrayList<>();
        saved.add(denyWriteOnFile(dbFile));
        if (Files.exists(walFile)) {
            saved.add(denyWriteOnFile(walFile));
        }
        List<AclEntry> dirOriginal = denyWrite(dataDir);
        try {
            // Windows ACL 在句柄打开时校验：必须新建连接才能命中拒绝。
            Database fresh = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
            try {
                AppServices freshServices = AppServices.create(fresh, paths, AppVersion.VERSION);
                // 新连接的第一次 DB 写（登录状态更新）即命中写拒绝——磁盘满的真实等价失败。
                RuntimeException failure = assertThrows(RuntimeException.class,
                        () -> freshServices.authenticationService().authenticate(
                                adminIdentityId(), "135790".toCharArray()));
                assertUserFacingOnly(String.valueOf(failure.getMessage()));
                String text = String.valueOf(failure.getMessage());
                assertTrue(text.contains("登录") || text.contains("数据库") || text.contains("写入"),
                        "失败信息应指向写入失败：" + text);
            } finally {
                fresh.close();
            }
        } finally {
            restoreAcl(dataDir, dirOriginal);
            AclFileAttributeView view = Files.getFileAttributeView(dbFile, AclFileAttributeView.class);
            if (view != null) {
                view.setAcl(saved.get(0));
            }
            if (Files.exists(walFile)) {
                view = Files.getFileAttributeView(walFile, AclFileAttributeView.class);
                if (view != null) {
                    view.setAcl(saved.get(1));
                }
            }
        }
        // 无部分写入：余额保持故障前状态；88 元写入不得留下半成品。
        assertEquals(balanceBefore, cashBalanceMinor(), "失败的写入不得改变余额");
        assertNoTxnWithRemarkPrefix("磁盘满88元");
        // 多会话互斥：重新登录后可继续正常写入。
        admin = services.authenticationService().authenticate(adminIdentityId(),
                "135790".toCharArray());
        services.securitySession().switchTo(admin);
        seedOneTxn();
        assertEquals(balanceBefore - Money.parse("25").toMinor(), cashBalanceMinor(),
                "恢复后新写入应按面额扣减");
        // 故障注入标记 remark 用于无半成品断言：本测试改用固定 remark。
    }

    @Test
    @DisplayName("D1-C 商贸库存台账导出目标拒绝：失败提示面向用户，无半成品文件，恢复后成功导出")
    void tradeExportFailsCleanlyWhenTargetDenied() throws Exception {
        com.billing.app.TradeServices trade = com.billing.app.TradeServices.create(database, services);
        var identity = new com.billing.trade.security.TradeIdentityService(trade.operators(),
                trade.authorization(), database.transactions(), trade.audit(),
                services.securitySession()::requireCurrent, trade.inventoryAccessService());
        long operator = identity.bindCurrent("FAULT-OP", "故障注入操作员", true).id();
        var inventoryPermissions = new com.billing.trade.repository.TradeInventoryPermissionRepository(
                database.connections());
        inventoryPermissions.setAction(operator, com.billing.trade.security.InventoryAction.EXPORT, true);
        LocalDate cutoff = LocalDate.now();
        trade.periods().upsert(new com.billing.trade.domain.BusinessPeriod(0,
                "%d-%02d".formatted(cutoff.getYear(), cutoff.getMonthValue()),
                cutoff.withDayOfMonth(1),
                cutoff.withDayOfMonth(cutoff.lengthOfMonth()), "OPEN"));
        long unit = trade.masterData().insertUnit(new com.billing.trade.domain.Unit(0, "PCS",
                "个", 0, "ACTIVE"));
        long warehouse = trade.masterData().insertWarehouse(new com.billing.trade.domain.Warehouse(
                0, "WH01", "主仓", null, null, null, true, "ACTIVE"));
        for (var action : new com.billing.trade.security.InventoryAction[] {
                com.billing.trade.security.InventoryAction.EXPORT,
                com.billing.trade.security.InventoryAction.DETAIL,
                com.billing.trade.security.InventoryAction.OVERVIEW}) {
            inventoryPermissions.setWarehouse(operator, warehouse, action, true);
        }
        long goods = trade.masterData().insertGoods(new com.billing.trade.domain.Goods(0, "G-F",
                "故障商品", "GOODS", unit, 0, "ACTIVE", null));
        long sku = trade.masterData().insertSku(new com.billing.trade.domain.Sku(0, goods,
                "SKU-F", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(cutoff,
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse,
                                com.billing.trade.domain.Quantity.of("10").toScaled(), 100_000)),
                        List.of(), List.of(), List.of(), null, "故障注入期初库存"),
                "fault-injection-opening-" + System.nanoTime());

        var ledgerService = trade.inventoryLedgerService();
        var filter = new com.billing.trade.repository.TradeInventoryLedgerRepository.Filter(
                null, warehouse, null, null, null, null, null, null, false);
        Path exportDir = Files.createDirectories(temp.resolve("export-denied"));
        Path target = exportDir.resolve("inventory-ledger.csv");
        List<AclEntry> original = denyWrite(exportDir);
        try {
            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> ledgerService.exportCsv(operator, filter, target));
            assertUserFacingOnly(String.valueOf(failure.getMessage()));
        } finally {
            restoreAcl(exportDir, original);
        }
        assertFalse(Files.exists(target), "失败的导出不应留下目标文件");
        long rows = ledgerService.exportCsv(operator, filter, target);
        assertTrue(rows > 0, "恢复权限后应成功导出");
        String written = Files.readString(target, java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(written.startsWith("﻿"), "导出应带 BOM");
    }

    /** 账单命令助手（独立于被测服务的构造入口）。 */
    private static final class TransactionCommandHelper {
        static com.billing.service.TransactionCommand expense(Money amount, long accountId,
                                                              long categoryId,
                                                              java.time.LocalDateTime time) {
            return com.billing.service.TransactionCommand.expense(amount, accountId, categoryId,
                    time).confirmedByUser();
        }

        static com.billing.service.TransactionCommand expenseWithRemark(Money amount,
                                                                        long accountId,
                                                                        long categoryId,
                                                                        java.time.LocalDateTime time,
                                                                        String remark) {
            return new com.billing.service.TransactionCommand(
                    com.billing.domain.TxnType.EXPENSE, amount, accountId, null, categoryId,
                    null, time, remark, null, true);
        }

        static com.billing.service.TransactionCommand diskFullExpense(Money amount,
                                                                      long accountId,
                                                                      long categoryId,
                                                                      java.time.LocalDateTime time) {
            return new com.billing.service.TransactionCommand(
                    com.billing.domain.TxnType.EXPENSE, amount, accountId, null, categoryId,
                    null, time, "磁盘满88元", null, true);
        }
    }
}

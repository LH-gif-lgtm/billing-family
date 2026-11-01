package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.infra.BusinessException;
import com.billing.security.AccessContext;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * F-4：整体目录迁移后，历史备份记录的安全重定位。
 *
 * <p>修复前的事实：{@code backup_record.file_path} 是绝对路径；迁移数据目录后
 * {@code requireValidRecord()} 因旧路径不在新备份目录内而拒绝恢复，而同名文件又因
 * {@code fileName} 已登记而不出现在孤儿列表中。
 *
 * <p>本类只使用临时目录、临时数据库和合成备份，不接触真实账本。
 */
class BackupPathMigrationReconciliationTest {

    private static final String ADMIN_PIN = "808080";

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private AccessContext admin;
    private long cashId;
    private long foodId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN",
                ADMIN_PIN.toCharArray());
        admin = services.authenticationService().authenticate(adminIdentity,
                ADMIN_PIN.toCharArray());
        services.securitySession().switchTo(admin);
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        spend("68");
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private void spend(String amount) {
        services.transactionService().create(admin, TransactionCommand.expense(
                Money.parse(amount), cashId, foodId, LocalDate.of(2026, 9, 15).atTime(12, 0))
                .withRemark("migration-fixture").confirmedByUser());
    }

    private BackupRecord backup(BackupType type) {
        return services.backupService().backup(admin, type, "MIGRATION_TEST", "迁移夹具");
    }

    /**
     * 模拟“关闭账本，拷贝整个数据目录与备份目录到新位置，重新打开”的迁移。
     * afterOpen 在 AppServices 装配前修改新库，用于构造 SHA/文件名异常场景。
     */
    private void migrate(BackupRecord record, boolean copyBackup, boolean deleteOldBackup,
                         Consumer<Path> candidateAction, Consumer<Database> afterOpen) {
        try {
            database.close();
            database = null;

            Path movedProg = temp.resolve("moved-prog");
            AppPaths movedPaths = AppPaths.resolve(movedProg, temp.resolve("moved-fallback"));
            copyTree(paths.dataDir(), movedPaths.dataDir());
            if (copyBackup) {
                copyTree(paths.backupDir(), movedPaths.backupDir());
            }
            if (candidateAction != null) {
                candidateAction.accept(movedPaths.backupDir().resolve(record.fileName()));
            }
            if (deleteOldBackup && copyBackup) {
                Files.deleteIfExists(paths.backupDir().resolve(record.fileName()));
            }

            Database movedDatabase = Database.open(movedPaths, AppVersion.SCHEMA_VERSION,
                    AppVersion.VERSION);
            if (afterOpen != null) {
                afterOpen.accept(movedDatabase);
            }
            AppServices movedServices = AppServices.create(movedDatabase, movedPaths, AppVersion.VERSION);
            long adminIdentity = movedServices.authenticationService().identities().get(0).id();
            AccessContext movedAdmin = movedServices.authenticationService().authenticate(
                    adminIdentity, ADMIN_PIN.toCharArray());
            movedServices.securitySession().switchTo(movedAdmin);

            paths = movedPaths;
            database = movedDatabase;
            services = movedServices;
            admin = movedAdmin;
            cashId = movedServices.accounts().findByName("现金").orElseThrow().id();
            foodId = movedServices.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                    .orElseThrow().id();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void copyTree(Path source, Path target) throws IOException {
        try (Stream<Path> stream = Files.walk(source)) {
            stream.forEach(path -> {
                try {
                    Path destination = target.resolve(source.relativize(path));
                    if (Files.isDirectory(path)) {
                        Files.createDirectories(destination);
                    } else {
                        Files.copy(path, destination, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    private long recordCount() {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM backup_record");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void updateFileName(Database db, BackupRecord record, String fileName) {
        try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                "UPDATE backup_record SET file_name = ? WHERE id = ?")) {
            ps.setString(1, fileName);
            ps.setLong(2, record.id());
            assertEquals(1, ps.executeUpdate());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private BackupRecord stored(BackupRecord record) {
        return services.backupService().requireRecord(record.id()).orElseThrow();
    }

    private static void assertMetadataUnchanged(BackupRecord before, BackupRecord after) {
        assertEquals(before.id(), after.id());
        assertEquals(before.fileName(), after.fileName());
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(before.backupType(), after.backupType());
        assertEquals(before.status(), after.status());
    }

    private static void createSymbolicLinkOrSkip(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.assumeTrue(false,
                    "本机无法创建符号链接（Windows 权限/文件系统限制）：" + e);
        }
    }

    private static void copyCandidate(Path source, Path target) {
        try {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ========== 红测核心：迁移后可恢复 ==========

    @Test
    @DisplayName("T01：未迁移时记录保持原路径且可恢复")
    void t01NoMigrationKeepsPath() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord valid = services.backupService().requireValidRecord(record.id());
        assertEquals(record.filePath(), valid.filePath(), "未迁移不应改写路径");
    }

    @Test
    @DisplayName("T02：迁移后旧路径不存在，SHA 匹配后重定位并可恢复")
    void t02RelocatesWhenOldPathMissing() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, true, null, null);

        BackupRecord relocated = assertDoesNotThrow(
                () -> services.backupService().requireValidRecord(record.id()),
                "迁移后 SHA 匹配的备份必须恢复可用");
        assertTrue(relocated.filePath().startsWith(paths.backupDir().toString()),
                "记录路径必须指向当前备份目录：" + relocated.filePath());
        assertEquals(1L, recordCount(), "重定位不得产生重复备份记录");
    }

    @Test
    @DisplayName("T02b：迁移前记录已标 MISSING，重定位后重新校验为可用")
    void t02bMissingStatusIsRepaired() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, true, null, db -> {
            try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                    "UPDATE backup_record SET status = 'MISSING' WHERE id = ?")) {
                ps.setLong(1, record.id());
                ps.executeUpdate();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertDoesNotThrow(() -> services.backupService().requireValidRecord(record.id()));
    }

    @Test
    @DisplayName("T03：迁移后旧路径仍存在，仍识别当前备份目录中的副本")
    void t03RelocatesWhenOldPathStillExists() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, false, null, null);

        BackupRecord relocated = assertDoesNotThrow(
                () -> services.backupService().requireValidRecord(record.id()));
        assertTrue(relocated.filePath().startsWith(paths.backupDir().toString()));
    }

    @Test
    @DisplayName("T04：候选文件不存在时保持原记录且拒绝恢复")
    void t04MissingCandidateKeepsRecord() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        migrate(record, false, false, null, null);
        BackupRecord after = stored(record);

        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "失败时不得改写路径");
        assertMetadataUnchanged(before, after);
        assertEquals(1L, recordCount(), "不得删除或新增记录");
    }

    @Test
    @DisplayName("T05/T13：同名但 SHA 不匹配时拒绝重定位")
    void t05ShaMismatchRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        migrate(record, true, false,
                candidate -> {
                    try {
                        Files.write(candidate, "not-the-same-backup".getBytes(StandardCharsets.UTF_8));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }, null);

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "SHA 不匹配不得改写路径");
        assertMetadataUnchanged(before, after);
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T06：SHA 缺失时拒绝自动重定位")
    void t06MissingShaRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        migrate(record, true, false, null, db -> {
            try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                    "UPDATE backup_record SET sha256 = NULL WHERE id = ?")) {
                ps.setLong(1, record.id());
                ps.executeUpdate();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "SHA 缺失不得改写路径");
        assertEquals(null, after.sha256(), "注入的 NULL SHA 必须保持");
        assertEquals(before.fileName(), after.fileName());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(before.backupType(), after.backupType());
        assertEquals(before.status(), after.status());
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T07：SHA 格式非法时拒绝自动重定位")
    void t07InvalidShaRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        migrate(record, true, false, null, db -> {
            try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                    "UPDATE backup_record SET sha256 = 'not-a-sha' WHERE id = ?")) {
                ps.setLong(1, record.id());
                ps.executeUpdate();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "SHA 非法不得改写路径");
        assertEquals("not-a-sha", after.sha256(), "注入的非法 SHA 必须保持");
        assertEquals(before.fileName(), after.fileName());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(before.backupType(), after.backupType());
        assertEquals(before.status(), after.status());
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T08：sub/../ 路径穿越文件名拒绝，且候选实际存在")
    void t08DotDotSlashRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        Path safe = temp.resolve("moved-prog/backup/valid-backup.db");
        migrate(record, false, false, candidate -> {
            copyCandidate(Path.of(record.filePath()), safe);
            try {
                Files.createDirectories(candidate.getParent().resolve("sub"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, db -> updateFileName(db, record, "sub/../valid-backup.db"));

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "穿越文件名不得改写路径");
        assertEquals("sub/../valid-backup.db", after.fileName(), "注入文件名必须保持");
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(before.backupType(), after.backupType());
        assertEquals(before.status(), after.status());
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T09：sub\\..\\ 路径穿越文件名拒绝，且候选实际存在")
    void t09DotDotBackslashRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        Path safe = temp.resolve("moved-prog/backup/valid-backup.db");
        migrate(record, false, false, candidate -> {
            copyCandidate(Path.of(record.filePath()), safe);
            try {
                Files.createDirectories(candidate.getParent().resolve("sub"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, db -> updateFileName(db, record, "sub\\..\\valid-backup.db"));

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "Windows 穿越文件名不得改写路径");
        assertEquals("sub\\..\\valid-backup.db", after.fileName(), "注入文件名必须保持");
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(before.backupType(), after.backupType());
        assertEquals(before.status(), after.status());
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T10：绝对路径文件名拒绝，且候选实际存在")
    void t10AbsoluteFileNameRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        Path safe = temp.resolve("moved-prog/backup/valid-backup.db");
        String absolute = safe.toAbsolutePath().toString();
        migrate(record, false, false, candidate ->
                copyCandidate(Path.of(record.filePath()), safe),
                db -> updateFileName(db, record, absolute));

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "绝对路径文件名不得改写路径");
        assertEquals(absolute, after.fileName(), "注入的绝对路径文件名必须保持");
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(before.backupType(), after.backupType());
        assertEquals(before.status(), after.status());
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T11：候选文件为目录时拒绝，原记录完全不变")
    void t11DirectoryCandidateRejected() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        migrate(record, false, false, candidate -> {
            try {
                Files.createDirectories(candidate);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, null);

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "目录候选不得改写路径");
        assertMetadataUnchanged(before, after);
        assertEquals(1L, recordCount());
    }

    @Test
    @DisplayName("T12-A：指向备份目录外的符号链接即使 SHA 匹配也拒绝")
    void t12ExternalSymbolicLinkWithMatchingShaIsRejected() throws Exception {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        Path external = temp.resolve("external/original-backup.db");
        Files.createDirectories(external.getParent());
        copyCandidate(Path.of(record.filePath()), external);
        byte[] externalBytes = Files.readAllBytes(external);

        migrate(record, false, false,
                candidate -> createSymbolicLinkOrSkip(candidate, external), null);
        Path candidate = paths.backupDir().resolve(record.fileName());
        assertTrue(Files.isSymbolicLink(candidate), "夹具必须创建真实符号链接");

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "符号链接候选不得改写路径");
        assertMetadataUnchanged(before, after);
        assertEquals(1L, recordCount());
        assertArrayEquals(externalBytes, Files.readAllBytes(external),
                "外部目标内容不得被修改");
        assertTrue(Files.isSymbolicLink(candidate), "符号链接不得被删除");
    }

    @Test
    @DisplayName("T12-B：指向备份目录内部的符号链接即使 SHA 匹配也拒绝")
    void t12InternalSymbolicLinkWithMatchingShaIsRejected() throws Exception {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        byte[] originalBytes = Files.readAllBytes(Path.of(record.filePath()));

        migrate(record, false, false, candidate -> {
            Path actual = candidate.getParent().resolve("actual-backup.db");
            copyCandidate(Path.of(record.filePath()), actual);
            createSymbolicLinkOrSkip(candidate, actual);
        }, null);
        Path candidate = paths.backupDir().resolve(record.fileName());
        Path actual = paths.backupDir().resolve("actual-backup.db");
        assertTrue(Files.isSymbolicLink(candidate), "夹具必须创建真实符号链接");
        assertTrue(Files.isRegularFile(actual), "内部目标必须存在");

        BackupRecord after = stored(record);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
        assertEquals(before.filePath(), after.filePath(), "内部符号链接也不得改写路径");
        assertMetadataUnchanged(before, after);
        assertEquals(1L, recordCount());
        assertArrayEquals(originalBytes, Files.readAllBytes(actual));
        assertTrue(Files.isSymbolicLink(candidate), "符号链接不得被删除");
    }

    @Test
    @DisplayName("T16-A：数据库更新 ABORT 时原记录完整保留")
    void t16DatabaseUpdateAbortPreservesOriginalRecord() {
        BackupRecord record = backup(BackupType.MANUAL);
        BackupRecord before = stored(record);
        migrate(record, true, true, null, db -> {
            try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                    "CREATE TRIGGER fail_backup_path_update BEFORE UPDATE OF file_path ON backup_record BEGIN SELECT RAISE(ABORT, 'injected path update failure'); END")) {
                ps.execute();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        BackupRecord after = stored(record);
        assertEquals(before.filePath(), after.filePath(), "ABORT 后原路径必须保留");
        assertMetadataUnchanged(before, after);
        assertEquals(1L, recordCount());
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(record.id()));
    }

    @Test
    @DisplayName("T16-B：单条记录更新失败不阻断其他记录重定位")
    void t16SingleRecordFailureDoesNotBlockOtherRelocations() {
        BackupRecord first = backup(BackupType.MANUAL);
        BackupRecord second = backup(BackupType.MANUAL);
        assertEquals(1L, first.id());
        assertEquals(2L, second.id());
        BackupRecord firstBefore = stored(first);
        BackupRecord secondBefore = stored(second);

        migrate(first, true, false, null, db -> {
            try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                    "CREATE TRIGGER fail_one_backup_path_update BEFORE UPDATE OF file_path ON backup_record WHEN OLD.id = 1 BEGIN SELECT RAISE(ABORT, 'injected single-record failure'); END")) {
                ps.execute();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        BackupRecord firstAfter = stored(first);
        BackupRecord secondAfter = stored(second);
        assertEquals(firstBefore.filePath(), firstAfter.filePath(), "被阻断记录保持旧路径");
        assertTrue(secondAfter.filePath().startsWith(paths.backupDir().toString()),
                "其他合法记录应成功重定位");
        assertMetadataUnchanged(firstBefore, firstAfter);
        assertEquals(secondBefore.sha256(), secondAfter.sha256());
        assertEquals(2L, recordCount());
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(first.id()));
        assertDoesNotThrow(() -> services.backupService().requireValidRecord(second.id()));
    }

    @Test
    @DisplayName("T14：同名记录歧义时不任意选择，两条记录均保持不变")
    void t14DuplicateFileNamesAreNotArbitrarilyRelocated() {
        BackupRecord first = backup(BackupType.MANUAL);
        BackupRecord second = backup(BackupType.MANUAL);
        BackupRecord firstBefore = stored(first);
        BackupRecord secondBefore = stored(second);
        migrate(first, true, false, null, db -> {
            try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                    "UPDATE backup_record SET file_name = ? WHERE id = ?")) {
                ps.setString(1, first.fileName());
                ps.setLong(2, second.id());
                ps.executeUpdate();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        BackupRecord firstAfter = stored(first);
        BackupRecord secondAfter = stored(second);
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(first.id()));
        assertThrows(BusinessException.class,
                () -> services.backupService().requireValidRecord(second.id()));
        assertEquals(firstBefore.filePath(), firstAfter.filePath());
        assertEquals(secondBefore.filePath(), secondAfter.filePath());
        assertMetadataUnchanged(firstBefore, firstAfter);
        assertEquals(secondBefore.sha256(), secondAfter.sha256());
        assertEquals(secondBefore.createdAt(), secondAfter.createdAt());
        assertEquals(2L, recordCount());
    }

    @Test
    @DisplayName("T15：连续启动幂等，不重复更新")
    void t15ReconciliationIsIdempotent() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, true, null, null);
        BackupRecord first = services.backupService().requireValidRecord(record.id());
        AppServices again = AppServices.create(database, paths, AppVersion.VERSION);
        BackupRecord second = again.backupService().requireValidRecord(record.id());
        assertEquals(first.filePath(), second.filePath(), "第二次启动不得改变已重定位路径");
        assertEquals(1L, recordCount(), "不得重复创建记录");
    }

    @Test
    @DisplayName("T17：重定位后正常恢复成功")
    void t17RestoreAfterRelocation() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, true, null, null);
        services.backupService().requireValidRecord(record.id());
        services.transactionService().create(admin, TransactionCommand.expense(
                Money.parse("12.00"), cashId, foodId, LocalDate.now().atTime(11, 0))
                .withRemark("after-migration").confirmedByUser());
        RestoreService.RestoreResult result = services.restoreService().restore(
                admin, record.id(), RestoreService.CONFIRM_WORD);
        assertEquals(1L, result.txnCount(), "恢复后应回到备份时点的 1 笔账单");
    }

    @Test
    @DisplayName("T18：重定位后手工删除仍受备份目录边界保护")
    void t18DeleteAfterRelocationStaysInBackupDir() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, true, null, null);
        BackupRecord relocated = services.backupService().requireValidRecord(record.id());
        assertTrue(Files.exists(Path.of(relocated.filePath())));
        services.backupService().deleteManually(admin, record.id(), "migration-test");
        assertFalse(Files.exists(Path.of(relocated.filePath())));
        assertEquals(0L, recordCount());
    }

    @Test
    @DisplayName("T19：重定位后自动清理仍遵守保留规则")
    void t19CleanupAfterRelocation() {
        BackupRecord record = backup(BackupType.AUTO_DAILY);
        migrate(record, true, true, null, null);
        services.backupService().requireValidRecord(record.id());
        services.backupService().cleanup(admin);
        assertTrue(Files.exists(Path.of(services.backupService()
                .requireValidRecord(record.id()).filePath())),
                "最近一次成功备份不得被清理");
    }

    @Test
    @DisplayName("T20：PRE_RESTORE 记录迁移后仍可用，元数据不变")
    void t20PreRestoreRecordRelocates() {
        BackupRecord record = backup(BackupType.PRE_RESTORE);
        BackupRecord before = stored(record);
        migrate(record, true, true, null, null);
        BackupRecord after = services.backupService().requireValidRecord(record.id());
        assertTrue(after.filePath().startsWith(paths.backupDir().toString()));
        assertEquals(before.fileName(), after.fileName());
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.createdAt(), after.createdAt());
        assertEquals(BackupType.PRE_RESTORE, after.backupType());
    }

    @Test
    @DisplayName("T21：三次重启重定位不重复登记，ID/文件名不变")
    void t21RepeatedReconciliationDoesNotDuplicateRecords() {
        BackupRecord record = backup(BackupType.MANUAL);
        migrate(record, true, true, null, null);
        BackupRecord first = services.backupService().requireValidRecord(record.id());
        for (int i = 0; i < 2; i++) {
            AppServices next = AppServices.create(database, paths, AppVersion.VERSION);
            BackupRecord current = next.backupService().requireValidRecord(record.id());
            assertEquals(record.id(), current.id());
            assertEquals(first.fileName(), current.fileName());
            assertEquals(first.filePath(), current.filePath());
            assertEquals(1L, recordCount());
        }
    }

    @Test
    @DisplayName("T22：迁移后新备份与重定位旧记录可共存")
    void t22NewBackupCoexistsWithRelocatedRecord() {
        BackupRecord old = backup(BackupType.MANUAL);
        migrate(old, true, true, null, null);
        assertDoesNotThrow(() -> services.backupService().requireValidRecord(old.id()));
        BackupRecord fresh = services.backupService().backup(admin, BackupType.MANUAL,
                "AFTER_MIGRATION", "迁移后新备份");
        assertEquals(2L, recordCount());
        assertTrue(services.backupService().requireValidRecord(old.id()).filePath()
                .startsWith(paths.backupDir().toString()));
        assertTrue(services.backupService().requireValidRecord(fresh.id()).filePath()
                .startsWith(paths.backupDir().toString()));
    }
}

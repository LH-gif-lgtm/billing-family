package com.billing.backup;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.Unit;
import com.billing.trade.repository.TradeMasterDataRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V6.0-A：恢复状态机与启动守卫的故障矩阵。
 *
 * <p>通过“真实 SQLite + 真实文件布局 + 持久化状态文件”模拟每个中断阶段；
 * 不依赖进程强杀，但覆盖强杀后启动时能看到的所有文件事实。
 */
class RestoreRecoveryGuardTest {

    @TempDir Path temp;

    private Path createLedger(String name, int units) throws Exception {
        Path root = temp.resolve(name);
        var paths = TempDb.paths(root);
        try (Database db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            var repository = new TradeMasterDataRepository(db.connections());
            for (int i = 0; i < units; i++) {
                repository.insertUnit(new Unit(0, "U" + i, "单位" + i, 0, "ACTIVE"));
            }
        }
        return paths.databaseFile();
    }

    private int unitCount(Path databaseFile) {
        try (var manager = com.billing.db.ConnectionManager.open(databaseFile)) {
            return new TradeMasterDataRepository(manager).listUnits().size();
        }
    }

    @Test
    @DisplayName("首次运行：无主库、无恢复残留 → 允许启动，不提前创建数据库")
    void firstRunIsAllowedWithoutCreatingDatabase() {
        Path db = temp.resolve("fresh").resolve("prog").resolve("data").resolve("billing.db");
        var result = RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.NORMAL, result.action());
        assertFalse(Files.exists(db), "守卫不得提前创建空账本");
    }

    @Test
    @DisplayName("主库缺失但存在 .replaced_：失败关闭，不创建空账本")
    void missingLiveWithReplacedFailsClosed() throws Exception {
        Path db = createLedger("lost-live", 1);
        Path replaced = db.resolveSibling("billing.db.replaced_20261117_120000");
        Files.move(db, replaced);
        var failure = assertThrows(RestoreRecoveryGuard.RecoveryRequiredException.class,
                () -> RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION));
        assertTrue(failure.getMessage().contains("billing.db.replaced_"));
        assertFalse(Files.exists(db), "不得创建空账本");
        assertTrue(Files.exists(replaced), "旧库必须保留");
    }

    @Test
    @DisplayName("切换中断：主库已改名、staging 有效 → 自动完成切换")
    void stagedDatabaseIsPromotedAfterInterruptedSwitch() throws Exception {
        Path oldDb = createLedger("switch-old", 1);
        Path newDb = createLedger("switch-new", 2);
        Path staging = RestoreState.staging(oldDb);
        Files.copy(newDb, staging, StandardCopyOption.REPLACE_EXISTING);
        Path replaced = oldDb.resolveSibling("billing.db.replaced_20261117_120001");
        Files.move(oldDb, replaced);
        RestoreState.write(oldDb, RestoreState.Phase.SWITCH_PENDING,
                staging.getFileName().toString(), replaced.getFileName().toString(),
                "backup.db", "模拟切换中断");

        var result = RestoreRecoveryGuard.enforce(oldDb, AppVersion.SCHEMA_VERSION);

        assertEquals(RestoreRecoveryGuard.Action.RECOVERED_STAGED, result.action());
        assertTrue(Files.isRegularFile(oldDb), "staging 必须转正");
        assertEquals(2, unitCount(oldDb), "必须使用恢复目标（staging）的数据");
        assertEquals(1, unitCount(replaced), "旧库必须仍保留");
        assertFalse(Files.exists(RestoreState.marker(oldDb)), "状态文件必须清理");
        assertFalse(Files.exists(staging), "staging 已被消费");
    }

    @Test
    @DisplayName("staging 损坏：回退到恢复前保留库，不创建空账本")
    void invalidStagingFallsBackToReplaced() throws Exception {
        Path oldDb = createLedger("fallback-old", 1);
        Path replaced = oldDb.resolveSibling("billing.db.replaced_20261117_120002");
        Files.copy(oldDb, replaced);
        Path staging = RestoreState.staging(oldDb);
        Files.writeString(staging, "not a sqlite database");
        Files.delete(oldDb);
        RestoreState.write(oldDb, RestoreState.Phase.STAGED,
                staging.getFileName().toString(), replaced.getFileName().toString(),
                "backup.db", "模拟 staging 损坏");

        var result = RestoreRecoveryGuard.enforce(oldDb, AppVersion.SCHEMA_VERSION);

        assertEquals(RestoreRecoveryGuard.Action.RECOVERED_REPLACED, result.action());
        assertTrue(Files.isRegularFile(oldDb));
        assertEquals(1, unitCount(oldDb), "必须恢复旧库数据");
        assertFalse(Files.exists(RestoreState.marker(oldDb)));
    }

    @Test
    @DisplayName("提交状态：主库有效 → 接受并清理状态文件")
    void committedMarkerIsAccepted() throws Exception {
        Path db = createLedger("committed", 1);
        RestoreState.write(db, RestoreState.Phase.COMMITTED, "", "billing.db.replaced_x",
                "backup.db", "恢复完成");
        var result = RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.COMMITTED_ACCEPTED, result.action());
        assertEquals(1, unitCount(db));
        assertFalse(Files.exists(RestoreState.marker(db)));
    }

    @Test
    @DisplayName("恢复准备中：主库有效 → 保留主库，清理状态文件")
    void validLiveWithPreparingStateIsKept() throws Exception {
        Path db = createLedger("preparing", 1);
        RestoreState.write(db, RestoreState.Phase.PREPARING, "billing.db.restore-staging",
                "", "backup.db", "准备中");
        var result = RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.KEPT_EXISTING, result.action());
        assertEquals(1, unitCount(db));
        assertFalse(Files.exists(RestoreState.marker(db)));
    }

    @Test
    @DisplayName("状态文件损坏且主库缺失：失败关闭，不创建空账本")
    void corruptMarkerFailsClosed() throws Exception {
        Path dir = temp.resolve("corrupt-marker").resolve("prog").resolve("data");
        Files.createDirectories(dir);
        Path db = dir.resolve("billing.db");
        Files.writeString(RestoreState.marker(db), "phase=NOT_A_PHASE\nversion=1\n");
        assertThrows(RestoreRecoveryGuard.RecoveryRequiredException.class,
                () -> RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION));
        assertFalse(Files.exists(db));
    }

    @Test
    @DisplayName("多个 .replaced_：按状态记录选择最新旧库")
    void multipleReplacedUsesStateReference() throws Exception {
        Path oldDb = createLedger("multi-old", 1);
        Path older = oldDb.resolveSibling("billing.db.replaced_20261117_110000");
        Path newer = oldDb.resolveSibling("billing.db.replaced_20261117_120000");
        Files.copy(oldDb, older);
        Files.copy(createLedger("multi-new", 3), newer);
        Path staging = RestoreState.staging(oldDb);
        Files.writeString(staging, "broken");
        Files.delete(oldDb);
        RestoreState.write(oldDb, RestoreState.Phase.STAGED,
                staging.getFileName().toString(), newer.getFileName().toString(), "b.db", "x");
        var result = RestoreRecoveryGuard.enforce(oldDb, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.RECOVERED_REPLACED, result.action());
        assertEquals(3, unitCount(oldDb), "必须选择状态记录指向的最新旧库");
    }

    @Test
    @DisplayName("SWITCHED 后主库有效：接受新库并保留旧库")
    void switchedWithValidLiveIsAccepted() throws Exception {
        Path oldDb = createLedger("switched-old", 1);
        Path live = createLedger("switched-new", 2);
        Files.copy(live, oldDb, StandardCopyOption.REPLACE_EXISTING); // 新库已转正
        Path replaced = oldDb.resolveSibling("billing.db.replaced_20261117_130000");
        Files.copy(oldDb, replaced);
        RestoreState.write(oldDb, RestoreState.Phase.SWITCHED, "",
                replaced.getFileName().toString(), "b.db", "切换完成未提交");
        var result = RestoreRecoveryGuard.enforce(oldDb, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.COMMITTED_ACCEPTED, result.action());
        assertEquals(2, unitCount(oldDb));
        assertTrue(Files.exists(replaced), "旧库必须保留");
    }

    @Test
    @DisplayName("主库损坏 + staging 有效：隔离损坏库并采用 staging")
    void invalidLiveIsQuarantinedBeforeStagingPromotion() throws Exception {
        Path dir = temp.resolve("invalid-live").resolve("prog").resolve("data");
        Files.createDirectories(dir);
        Path db = dir.resolve("billing.db");
        Files.writeString(db, "not a database");
        Path staging = RestoreState.staging(db);
        Files.copy(createLedger("invalid-live-source", 2), staging);
        RestoreState.write(db, RestoreState.Phase.SWITCH_PENDING,
                staging.getFileName().toString(), "", "b.db", "切换中");
        var result = RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.RECOVERED_STAGED, result.action());
        assertEquals(2, unitCount(db));
        try (var files = Files.list(dir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString()
                    .startsWith("billing.db.unusable_")), "损坏主库必须保留为 unusable 文件");
        }
    }

    @Test
    @DisplayName("ROLLED_BACK 状态 + 主库有效：清理状态并可继续使用")
    void rolledBackMarkerWithValidLiveIsCleared() throws Exception {
        Path db = createLedger("rolled-back", 1);
        RestoreState.write(db, RestoreState.Phase.ROLLED_BACK, "",
                "billing.db.replaced_x", "b.db", "已回滚");
        var result = RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION);
        assertEquals(RestoreRecoveryGuard.Action.COMMITTED_ACCEPTED, result.action());
        assertEquals(1, unitCount(db));
        assertFalse(Files.exists(RestoreState.marker(db)));
    }

    @Test
    @DisplayName("无状态文件但存在 staging：失败关闭，不自动猜测")
    void orphanStagingFailsClosed() throws Exception {
        Path db = temp.resolve("orphan").resolve("prog").resolve("data").resolve("billing.db");
        Files.createDirectories(db.getParent());
        Files.copy(createLedger("orphan-source", 1), RestoreState.staging(db));
        assertThrows(RestoreRecoveryGuard.RecoveryRequiredException.class,
                () -> RestoreRecoveryGuard.enforce(db, AppVersion.SCHEMA_VERSION));
        assertFalse(Files.exists(db));
    }
}

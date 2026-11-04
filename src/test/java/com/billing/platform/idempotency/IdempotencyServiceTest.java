package com.billing.platform.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.platform.idempotency.repository.SqliteIdempotencyStore;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class IdempotencyServiceTest {

    @TempDir
    Path temp;

    private Database database;
    private SqliteIdempotencyStore store;
    private IdempotencyService service;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-04T08:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        store = new SqliteIdempotencyStore(database.connections());
        service = new IdempotencyService(store, database.transactions(), clock);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("首次执行一次，相同请求重放返回同一结果，不重复产生业务后果")
    void duplicateRequestIsReplayedNotRepeated() {
        IdempotencyKey key = IdempotencyKey.of("trade.purchase", "submit-1");
        IdempotencyRequest request = IdempotencyRequest.of(key, "purchase.post", "amount=100");
        AtomicInteger calls = new AtomicInteger();

        IdempotencyResult first = service.execute(request, () -> {
            calls.incrementAndGet();
            return "doc-1";
        });
        IdempotencyResult second = service.execute(request, () -> {
            calls.incrementAndGet();
            return "doc-2";
        });

        assertFalse(first.replayed());
        assertEquals("doc-1", first.resultReference());
        assertTrue(second.replayed());
        assertEquals("doc-1", second.resultReference());
        assertEquals(1, calls.get(), "相同幂等请求只能执行一次");
    }

    @Test
    @DisplayName("同键不同请求内容或操作必须拒绝，不能覆盖已完成记录")
    void sameKeyDifferentRequestIsRejected() {
        IdempotencyKey key = IdempotencyKey.of("trade.purchase", "submit-2");
        service.execute(IdempotencyRequest.of(key, "purchase.post", "amount=100"), () -> "doc-1");

        assertThrows(BusinessException.class, () -> service.execute(
                IdempotencyRequest.of(key, "purchase.post", "amount=101"), () -> "doc-2"));
        assertThrows(BusinessException.class, () -> service.execute(
                IdempotencyRequest.of(key, "purchase.void", "amount=100"), () -> "doc-3"));
        assertEquals("doc-1", store.find(key).orElseThrow().resultReference());
    }

    @Test
    @DisplayName("动作失败：事务回滚，PENDING 不残留，可用同一键重试")
    void failedActionRollsBackAndCanRetry() {
        IdempotencyKey key = IdempotencyKey.of("trade.purchase", "submit-3");
        IdempotencyRequest request = IdempotencyRequest.of(key, "purchase.post", "amount=100");

        assertThrows(IllegalStateException.class, () -> service.execute(request, () -> {
            throw new IllegalStateException("模拟写入过程中失败");
        }));
        assertTrue(store.find(key).isEmpty(), "失败事务不能留下 PENDING 记录");

        AtomicInteger calls = new AtomicInteger();
        IdempotencyResult retry = service.execute(request, () -> {
            calls.incrementAndGet();
            return "doc-3";
        });
        assertFalse(retry.replayed());
        assertEquals("doc-3", retry.resultReference());
        assertEquals(1, calls.get());
    }

    @Test
    @DisplayName("已有 PENDING/FAILED 记录时拒绝，不静默覆盖")
    void pendingAndFailedStatesAreRejected() {
        IdempotencyKey pendingKey = IdempotencyKey.of("trade.purchase", "pending-1");
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 8, 0);
        store.insertPending(new IdempotencyRecord(pendingKey, "purchase.post",
                "a".repeat(64), IdempotencyStatus.PENDING, null, now, now));
        assertThrows(BusinessException.class, () -> service.execute(
                IdempotencyRequest.of(pendingKey, "purchase.post", "x"), () -> "doc"));

        IdempotencyKey failedKey = IdempotencyKey.of("trade.purchase", "failed-1");
        store.insertPending(new IdempotencyRecord(failedKey, "purchase.post",
                "b".repeat(64), IdempotencyStatus.PENDING, null, now, now));
        store.markFailed(failedKey, "模拟失败", now);
        assertThrows(BusinessException.class, () -> service.execute(
                IdempotencyRequest.of(failedKey, "purchase.post", "x"), () -> "doc"));
    }

    @Test
    @DisplayName("程序重启后仍能识别已完成请求，返回原结果")
    void completedRecordSurvivesRestart() {
        var paths = TempDb.paths(temp);
        IdempotencyKey key = IdempotencyKey.of("trade.purchase", "restart-1");
        IdempotencyRequest request = IdempotencyRequest.of(key, "purchase.post", "amount=100");
        try (Database first = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            SqliteIdempotencyStore firstStore = new SqliteIdempotencyStore(first.connections());
            IdempotencyService firstService = new IdempotencyService(firstStore,
                    first.transactions(), clock);
            assertEquals("doc-restart", firstService.execute(request, () -> "doc-restart")
                    .resultReference());
        }
        try (Database second = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            SqliteIdempotencyStore secondStore = new SqliteIdempotencyStore(second.connections());
            IdempotencyService secondService = new IdempotencyService(secondStore,
                    second.transactions(), clock);
            IdempotencyResult replay = secondService.execute(request, () -> {
                throw new AssertionError("重放不应执行动作");
            });
            assertTrue(replay.replayed());
            assertEquals("doc-restart", replay.resultReference());
        }
    }

    @Test
    @DisplayName("并发/交错提交：只有一个执行，另一个重放")
    @Timeout(15)
    void concurrentSubmissionsExecuteOnce() throws Exception {
        IdempotencyKey key = IdempotencyKey.of("trade.purchase", "concurrent-1");
        IdempotencyRequest request = IdempotencyRequest.of(key, "purchase.post", "amount=100");
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<IdempotencyResult> task = () -> {
                start.await(5, TimeUnit.SECONDS);
                return service.execute(request, () -> {
                    calls.incrementAndGet();
                    try {
                        Thread.sleep(150);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("测试线程被中断", interrupted);
                    }
                    return "doc-concurrent";
                });
            };
            Future<IdempotencyResult> first = pool.submit(task);
            Future<IdempotencyResult> second = pool.submit(task);
            start.countDown();
            assertEquals("doc-concurrent", first.get(10, TimeUnit.SECONDS).resultReference());
            assertEquals("doc-concurrent", second.get(10, TimeUnit.SECONDS).resultReference());
            assertEquals(1, calls.get(), "并发重试只能产生一次业务后果");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("存储层重复插入/非法状态更新直接拒绝")
    void storeRejectsDuplicateAndIllegalTransition() {
        IdempotencyKey key = IdempotencyKey.of("trade.purchase", "store-1");
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 8, 0);
        IdempotencyRecord pending = new IdempotencyRecord(key, "purchase.post",
                "c".repeat(64), IdempotencyStatus.PENDING, null, now, now);
        store.insertPending(pending);
        assertThrows(DbException.class, () -> store.insertPending(pending));
        assertThrows(DbException.class, () -> store.markCompleted(
                IdempotencyKey.of("trade.purchase", "missing"), "doc", now));
    }
}

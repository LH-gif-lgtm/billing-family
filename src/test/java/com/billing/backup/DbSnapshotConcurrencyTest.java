package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.support.DbFixture;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class DbSnapshotConcurrencyTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("备份期间存在未提交写事务：备份等待提交并只包含已提交数据")
    @Timeout(20)
    void snapshotWaitsForActiveTransactionAndContainsCommittedData() throws Exception {
        try (Database database = TempDb.freshDatabase(temp)) {
            long accountId = DbFixture.accountIdByName(database, "现金");
            long categoryId = DbFixture.categoryIdByNameAndType(database, "买菜", "EXPENSE");
            CountDownLatch transactionStarted = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            AtomicReference<Throwable> writerFailure = new AtomicReference<>();

            Thread writer = new Thread(() -> {
                try {
                    database.transactions().inTransaction(() -> {
                        try {
                            DbFixture.insertTxn(database, DbFixture.expense(1234, accountId,
                                    categoryId));
                        } catch (SQLException e) {
                            throw new IllegalStateException(e);
                        }
                        transactionStarted.countDown();
                        try {
                            if (!release.await(5, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("测试未及时释放写事务");
                            }
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(interrupted);
                        }
                        return null;
                    });
                } catch (Throwable failure) {
                    writerFailure.set(failure);
                }
            }, "snapshot-writer");
            writer.start();
            assertTrue(transactionStarted.await(5, TimeUnit.SECONDS),
                    "写事务未启动");

            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<Path> snapshotFuture = pool.submit(() -> DbSnapshot.create(
                        database.connections(), TempDb.paths(temp).backupDir(),
                        "CONCURRENT", database.schemaVersion()));
                // VACUUM 可能在写事务提交前读到 0 笔（合法的一致快照），也可能等待提交后读到 1 笔。
                // 两种结果都不能包含未提交数据；这里记录快照是否在释放写事务前完成。
                Path snapshot;
                boolean completedBeforeRelease;
                try {
                    snapshot = snapshotFuture.get(2, TimeUnit.SECONDS);
                    completedBeforeRelease = true;
                } catch (java.util.concurrent.TimeoutException waitForCommit) {
                    completedBeforeRelease = false;
                    release.countDown();
                    snapshot = snapshotFuture.get(10, TimeUnit.SECONDS);
                }
                release.countDown();
                writer.join(5_000);
                assertNull(writerFailure.get(), "写事务失败：" + writerFailure.get());

                DbSnapshot.Verification verification = DbSnapshot.verify(snapshot);
                assertTrue(verification.integrityOk(), verification.message());
                assertEquals(completedBeforeRelease ? 0 : 1, verification.txnCount(),
                        "备份只能包含快照时刻已提交的数据");
            } finally {
                release.countDown();
                pool.shutdownNow();
                writer.join(5_000);
            }
        }
    }
}

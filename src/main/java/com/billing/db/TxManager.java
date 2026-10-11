package com.billing.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 事务模板（implementation of docs/DESIGN.md §13.3）。
 *
 * <p><b>只有 Service 层能开启事务</b>，且一律通过本类，不允许自行 {@code setAutoCommit}。
 * 本类提供三件事：
 * <ol>
 *   <li><b>串行化写操作</b>：所有写事务经公平锁排队。SQLite 只允许一个写者，
 *       串行化把"多线程同时写 → SQLITE_BUSY / 长等待"变成确定性的排队。</li>
 *   <li><b>嵌套复用</b>：内层调用不会开启新事务（SQLite 不支持真正的嵌套事务），
 *       而是复用外层事务——因此"记账 + 写审计"这类组合天然是一个原子单元。</li>
 *   <li><b>统一回滚</b>：异常一律回滚后向上抛；绝不"捕获异常后继续提交"。</li>
 * </ol>
 *
 * <p><b>硬规则</b>：事务内禁止任何可能阻塞的用户交互（弹窗、等待输入）。所有需要用户决策的
 * 事情必须在事务开始之前完成，否则会出现"事务长时间占用 → WAL 膨胀 → 锁等待"的连锁问题。
 *
 * <p>事务模式为 IMMEDIATE（连接层已施加）：写事务一开始就取写锁，避免延迟事务中途升级失败。
 */
public final class TxManager {

    private static final Logger log = LoggerFactory.getLogger(TxManager.class);

    private final ConnectionManager connections;
    private final ReentrantLock writeLock = new ReentrantLock(true);
    private final ThreadLocal<Integer> depth = ThreadLocal.withInitial(() -> 0);

    public TxManager(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 在事务中执行并返回结果。已处于事务中时复用外层事务。 */
    public <T> T inTransaction(Supplier<T> work) {
        Connection connection = connections.writeConnection();
        writeLock.lock();
        try {
            if (depth.get() > 0) {
                return runNested(work);
            }
            return runOuter(connection, work);
        } finally {
            writeLock.unlock();
        }
    }

    /** 无返回值版本。 */
    public void inTransaction(Runnable work) {
        inTransaction(() -> {
            work.run();
            return null;
        });
    }

    /** 当前线程是否处于事务中（供 Repository 判断，不用于改变行为）。 */
    public boolean inTransaction() {
        return depth.get() > 0;
    }

    private <T> T runNested(Supplier<T> work) {
        depth.set(depth.get() + 1);
        try {
            return work.get();
        } finally {
            depth.set(depth.get() - 1);
        }
    }

    private <T> T runOuter(Connection connection, Supplier<T> work) {
        try {
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw new DbException("无法开启事务：" + e.getMessage(), e);
        }
        depth.set(1);
        try {
            T result = work.get();
            connection.commit();
            return result;
        } catch (Throwable failure) {
            rollbackQuietly(connection, failure);
            throw asRuntime(failure);
        } finally {
            depth.set(0);
            restoreAutoCommit(connection);
        }
    }

    private void rollbackQuietly(Connection connection, Throwable failure) {
        try {
            connection.rollback();
            log.warn("事务已回滚，数据未被修改：{}", failure.toString());
        } catch (SQLException rollbackFailure) {
            // 回滚都失败说明连接已不可用；交给上层报错，并保留原始异常作为主因
            log.error("事务回滚失败，连接可能已失效", rollbackFailure);
        }
    }

    private void restoreAutoCommit(Connection connection) {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException e) {
            log.warn("恢复 autocommit 失败：{}", e.getMessage());
        }
    }

    private RuntimeException asRuntime(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new DbException("操作失败，数据没有被修改：" + failure.getMessage(), failure);
    }
}

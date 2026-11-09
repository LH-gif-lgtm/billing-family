package com.billing.db;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 数据库连接管理（implementation of docs/DESIGN.md §13.1 / §13.2）。
 *
 * <p><b>连接模型（刻意不用连接池）</b>：SQLite 的并发瓶颈是"写者唯一"这一物理事实，
 * 连接池无法增加写并发，只会增加多个连接同时想写的概率与 {@code SQLITE_BUSY} 的调试难度。
 * 因此：
 * <ul>
 *   <li><b>唯一写连接</b>：长期持有，由 {@code TxManager} 用公平锁串行化所有写事务；</li>
 *   <li><b>短读连接</b>：每次操作 {@link #newReadConnection()} 打开、用完立即关闭，WAL 下读不阻塞写。</li>
 * </ul>
 *
 * <p><b>PRAGMA 为什么必须每连接施加</b>：{@code journal_mode} 持久化在数据库文件里，但
 * {@code foreign_keys}、{@code busy_timeout}、{@code synchronous} 都是<b>每连接</b>生效的。
 * SQLite 默认关闭外键约束——漏设一次，全部外键约束（含"有账单的账户禁止删除"的兜底）
 * 就形同虚设。因此这里创建连接后逐条施加，并<b>读回校验</b>，把"以为设置了"变成"确实生效了"。
 *
 * <p><b>SQL 写法约束</b>：本类所有 SQL 都是完整字面量，不含任何拼接。PRAGMA 本身不支持参数
 * 绑定（SQLite 的既定限制），而这里的取值全部是编译期常量，因此不可能引入外部输入。
 * 常量与 SQL 字面量的一致性由 {@link #verifyPragmas} 读回比对来保证——改了常量却忘了改 SQL，
 * 启动即报错，不会静默生效。
 */
public final class ConnectionManager implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ConnectionManager.class);

    /** 写锁等待上限（毫秒）。SQL 中对应 {@code PRAGMA busy_timeout = 5000}。 */
    private static final int BUSY_TIMEOUT_MS = 5000;

    /** 页缓存大小（KB，负数表示 KB）。SQL 中对应 {@code PRAGMA cache_size = -8000}。 */
    private static final int CACHE_SIZE_KB = -8000;

    private final Path databaseFile;
    private final String jdbcUrl;
    private Connection writeConnection;

    private ConnectionManager(Path databaseFile, String jdbcUrl) {
        this.databaseFile = databaseFile;
        this.jdbcUrl = jdbcUrl;
    }

    /**
     * 打开数据库并施加全部 PRAGMA。
     *
     * @param databaseFile 数据库文件路径（父目录必须已存在）
     */
    /** 打开重试次数（约 0.75 秒的总等待，对"刚被释放"足够，又不至于让真的坏库拖慢启动）。 */
    private static final int OPEN_ATTEMPTS = 4;

    public static ConnectionManager open(Path databaseFile) {
        Path parent = databaseFile.getParent();
        if (parent == null || !Files.isDirectory(parent)) {
            throw new DbException("数据库所在目录不存在：" + parent);
        }
        ConnectionManager manager = new ConnectionManager(databaseFile, buildUrl(databaseFile));
        SQLException lastFailure = null;
        // 打开阶段也重试：busy_timeout 只管 SQL 级争用，管不了"文件正被别人占着"——
        // 而后者在 Windows 上很常见：杀毒软件正在扫描刚生成的文件、
        // 上一个进程刚被强杀（内存映射句柄的释放比进程退出略滞后）、云盘正在同步。
        for (int attempt = 1; attempt <= OPEN_ATTEMPTS; attempt++) {
            try {
                manager.writeConnection = manager.createConnection();
                manager.verifyPragmas(manager.writeConnection);
                log.info("数据库已打开：{}", databaseFile);
                return manager;
            } catch (SQLException | RuntimeException e) {
                // 两类都要接住：
                //   · SQLException：驱动层失败（文件被占用等）；
                //   · RuntimeException：verifyPragmas 校验不过时抛的是 DbException。
                // 只 catch SQLException 的话，后者会直接穿过整个重试循环——
                // 既不重试、也不关闭那个已经建好的连接（每次失败泄漏一个连接与文件句柄）。
                lastFailure = e instanceof SQLException sql
                        ? sql : new SQLException(e.getMessage(), e);
                // 必须关掉这一次已经建好的连接再重试：
                // createConnection() 成功、而随后的 PRAGMA 校验失败时（例如文件被占用），
                // 连接是活的。不关就重试，4 次尝试最多泄漏 3 个连接与 3 个文件句柄——
                // 在 Windows 上句柄没释放正是"打不开数据库"的常见原因，泄漏会让重试越试越糟。
                manager.closeWriteQuietly();
                if (attempt < OPEN_ATTEMPTS && e instanceof SQLException) {
                    log.debug("打开数据库失败（第 {} 次），稍后重试：{}", attempt, e.getMessage());
                    sleepBriefly();
                } else if (e instanceof RuntimeException) {
                    // PRAGMA 校验不过属于"这台机器上的 SQLite 行为不符合预期"，
                    // 重试不会有不同结果，因此立即失败并保留原因
                    log.error("数据库 PRAGMA 校验未通过，已关闭连接并中止打开：{}", e.getMessage());
                    throw new DbException("数据库打开前的环境校验未通过：" + e.getMessage(), e);
                }
            }
        }
        throw new DbException("无法打开数据库文件：" + databaseFile
                + "。请确认文件未被其他程序占用、所在目录可写。", lastFailure);
    }

    /** 静默关闭当前写连接（重试路径与失败清理共用；关不掉也只记日志，不影响主流程）。 */
    private void closeWriteQuietly() {
        Connection connection = writeConnection;
        writeConnection = null;
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            log.debug("关闭失败连接时出错（忽略）：{}", e.toString());
        }
    }

    /** 打开失败后的短暂等待（给"刚被释放的文件"一点时间）。 */
    private static void sleepBriefly() {
        try {
            Thread.sleep(250);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static String buildUrl(Path databaseFile) {
        return "jdbc:sqlite:" + databaseFile.toAbsolutePath();
    }

    private Connection createConnection() throws SQLException {
        Connection connection = java.sql.DriverManager.getConnection(jdbcUrl);
        try {
            applyPragmas(connection);
            return connection;
        } catch (SQLException | RuntimeException failure) {
            // PRAGMA 施加失败时连接已经建立。不关掉它就往外抛，调用方拿不到这个引用来关闭
            // （open() 里的 closeWriteQuietly 关的是 manager.writeConnection，此时还是 null），
            // 于是每次失败都泄漏一个连接与一个文件句柄——而句柄没释放正是"打不开数据库"的成因之一，
            // 泄漏会让重试越试越糟。
            try {
                connection.close();
            } catch (SQLException ignored) {
                log.debug("关闭初始化失败的连接时出错（忽略）：{}", ignored.toString());
            }
            throw failure;
        }
    }

    /** 施加全部 PRAGMA（全字面量 SQL）。 */
    private void applyPragmas(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = FULL");
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 5000");
            statement.execute("PRAGMA temp_store = MEMORY");
            statement.execute("PRAGMA cache_size = -8000");
        }
    }

    /**
     * 读回校验关键 PRAGMA。
     *
     * <p>没有这一步，"设置失败"会以"外键约束静默失效"的形式在很久以后以数据错误暴露出来。
     * 这里刻意不使用"传参的通用读取方法"（避免 SQL 中出现变量），每条 PRAGMA 用字面量单独读取。
     */
    private void verifyPragmas(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery("PRAGMA journal_mode")) {
                String actual = rs.next() ? String.valueOf(rs.getObject(1)) : "";
                if (!"wal".equalsIgnoreCase(actual)) {
                    throw new DbException("PRAGMA journal_mode 未生效（期望 wal，实际 " + actual + "）");
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA foreign_keys")) {
                String actual = rs.next() ? String.valueOf(rs.getObject(1)) : "";
                if (!"1".equals(actual)) {
                    throw new DbException("PRAGMA foreign_keys 未生效（期望 1，实际 " + actual + "）");
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA synchronous")) {
                String actual = rs.next() ? String.valueOf(rs.getObject(1)) : "";
                // FULL 的数值表示是 2
                if (!"2".equals(actual) && !"full".equalsIgnoreCase(actual)) {
                    throw new DbException("PRAGMA synchronous 未生效（期望 FULL，实际 " + actual + "）");
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA busy_timeout")) {
                int actual = rs.next() ? rs.getInt(1) : -1;
                if (actual != BUSY_TIMEOUT_MS) {
                    throw new DbException("PRAGMA busy_timeout 与预期不一致（期望 "
                            + BUSY_TIMEOUT_MS + "，实际 " + actual + "）");
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA cache_size")) {
                int actual = rs.next() ? rs.getInt(1) : 0;
                if (actual != CACHE_SIZE_KB) {
                    throw new DbException("PRAGMA cache_size 与预期不一致（期望 "
                            + CACHE_SIZE_KB + "，实际 " + actual + "）");
                }
            }
        }
    }

    /** 唯一写连接。只允许 {@code TxManager} 与 Repository 使用。 */
    public Connection writeConnection() {
        if (writeConnection == null) {
            throw new DbException("数据库连接已关闭");
        }
        return writeConnection;
    }

    /**
     * 打开一个短生命周期的读连接（try-with-resources 使用）。
     *
     * <p>注意：这里刻意<b>不</b>设置 SQLite 的只读打开标志。WAL 模式下的只读连接需要能写
     * {@code -shm} 文件，用只读标志打开反而会失败；而且"只读"在 SQLite 中也不阻止写。
     * 因此读连接与其他连接使用完全相同的 PRAGMA，由"SQL 只出现在 repository/ 与 db/"
     * 的代码纪律加架构测试来保证读路径不写库。
     */
    /** Runs a read-only query callback on a short-lived connection; no connection leaks out. */
    public <T> T read(java.util.function.Function<Connection, T> work) {
        try (Connection connection = newReadConnection()) {
            return work.apply(connection);
        } catch (SQLException e) {
            throw new DbException("读取数据库失败：" + e.getMessage(), e);
        }
    }

    public Connection newReadConnection() {
        try {
            return createConnection();
        } catch (SQLException e) {
            throw new DbException("无法打开数据库读连接：" + databaseFile, e);
        }
    }

    /** 把 WAL 内容落回主库并截断（备份前、关闭前调用）。 */
    public void checkpointTruncate() {
        try (Statement statement = writeConnection().createStatement()) {
            statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        } catch (SQLException e) {
            log.warn("wal_checkpoint(TRUNCATE) 失败，忽略：{}", e.getMessage());
        }
    }

    public Path databaseFile() {
        return databaseFile;
    }

    /** 数据库占用空间（主库 + WAL + SHM，字节）；文件不存在时返回 0。 */
    public long databaseSizeBytes() {
        long size = 0;
        Path wal = databaseFile.resolveSibling(databaseFile.getFileName() + "-wal");
        Path shm = databaseFile.resolveSibling(databaseFile.getFileName() + "-shm");
        for (Path path : new Path[] {databaseFile, wal, shm}) {
            try {
                if (Files.exists(path)) {
                    size += Files.size(path);
                }
            } catch (java.io.IOException e) {
                // 取不到就跳过，不影响使用
            }
        }
        return size;
    }

    @Override
    public void close() {
        if (writeConnection != null) {
            checkpointTruncate();
            try {
                writeConnection.close();
            } catch (SQLException e) {
                log.warn("关闭数据库连接失败：{}", e.getMessage());
            }
            writeConnection = null;
        }
    }
}

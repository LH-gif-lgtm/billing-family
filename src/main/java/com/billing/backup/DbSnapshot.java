package com.billing.backup;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.db.LedgerOwnershipStore;
import com.billing.db.SchemaFingerprint;
import com.billing.security.LedgerIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 一致性快照原语（备份能力的地基）。
 *
 * <p>本类只做两件小事，但这两件事是"备份是否可信"的全部：
 * <ol>
 *   <li>{@link #create}：用 SQLite 的 {@code VACUUM INTO} 生成一致性副本。与"直接复制文件"相比，
 *       {@code VACUUM INTO} 不需要长时间持锁，也不会复制到处于 WAL 中间状态的半成品文件，
 *       产物是已整理、可直接打开的完整数据库。</li>
 *   <li>{@link #verify}：以独立连接打开副本做 {@code quick_check} 并读取版本与账单行数。
 *       <b>没有通过校验的备份不允许被标记为可用</b>——"备份文件打不开"是最糟的发现时机。</li>
 * </ol>
 *
 * <p>阶段 13 的 BackupManager 会在本原语之上实现命名规范、保留策略、登记表与恢复流程；
 * 本类保持"无策略、无登记"的纯粹形态，便于在迁移前备份等场景直接复用。
 */
public final class DbSnapshot {

    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");

    private DbSnapshot() {
    }

    /**
     * 生成一致性快照并校验。
     *
     * @param connections     当前数据库连接
     * @param backupDir       备份目录（不存在时创建）
     * @param typeSuffix      文件名中的类型后缀，如 {@code AUTO_DAILY} / {@code PRE_MIGRATION}
     * @param schemaVersion   记录用的 schema 版本
     * @return 快照文件路径
     * @throws DbException 目录不可写、磁盘空间不足、VACUUM 失败或校验失败
     */
    public static Path create(ConnectionManager connections, Path backupDir, String typeSuffix,
                              int schemaVersion) {
        try {
            Files.createDirectories(backupDir);
        } catch (IOException e) {
            throw new DbException("无法创建备份目录：" + backupDir, e);
        }
        requireWritable(backupDir);

        // 文件名必须唯一。同一秒内连做两次备份是真实会发生的（快速连点「立即备份」、
        // 启动备份与操作前快照撞在一起、测试里连续生成多份），因此这里把时间戳顺延到下一秒，
        // 而不是报"文件已存在"让调用方去处理——那会让"备份失败"变成一件很随意的事。
        // 顺延的偏差只有几秒，而 backup_record.created_at 记录的是真实时间。
        Path target = uniqueTarget(backupDir, typeSuffix);

        // 让 WAL 内容先落回主库，便于生成紧凑的单文件副本
        connections.checkpointTruncate();

        // VACUUM INTO 必须在“没有活动事务的连接”上执行。备份可能在后台写入期间被触发；
        // 若复用唯一写连接，另一个线程尚未提交的事务会让 SQLite 直接报
        // “cannot VACUUM from within a transaction”。这里使用独立的短连接：
        // 它只看到已提交状态，不会把未提交数据写进备份；busy_timeout 会在写事务提交后继续。
        String vacuumSql = "VACUUM INTO ?";
        try (Connection vacuumConnection = connections.newReadConnection();
             PreparedStatement ps = vacuumConnection.prepareStatement(vacuumSql)) {
            ps.setString(1, target.toAbsolutePath().toString());
            ps.execute();
        } catch (SQLException e) {
            deleteQuietly(target);
            throw new DbException("生成备份失败，已清理残留文件：" + e.getMessage(), e);
        }

        Verification verification = verify(target);
        if (!verification.integrityOk()) {
            deleteQuietly(target);
            throw new DbException("备份校验未通过，已删除该文件：" + verification.message());
        }
        return target;
    }

    /**
     * 生成一个不冲突的备份文件路径（同一秒内连续备份时把时间戳顺延）。
     *
     * <p>顺延上限 120 秒：超过它说明目录里堆了太多同类型备份，多半是别的地方出了问题，
     * 此时明确报错比继续顺延更有用。
     */
    private static Path uniqueTarget(Path backupDir, String typeSuffix) {
        LocalDateTime stamp = LocalDateTime.now();
        for (int attempt = 0; attempt < 120; attempt++) {
            Path candidate = backupDir.resolve(
                    "backup_" + stamp.format(FILE_STAMP) + "_" + typeSuffix + ".db");
            if (!Files.exists(candidate)) {
                return candidate;
            }
            stamp = stamp.plusSeconds(1);
        }
        throw new DbException("无法为备份生成唯一的文件名（同名文件过多）：" + backupDir);
    }

    /** 目录可写性必须真写一次才可信（属性判断在 Windows 上会给出错误结论）。 */
    private static void requireWritable(Path dir) {
        try {
            Path probe = Files.createTempFile(dir, ".backup-probe-", ".tmp");
            Files.deleteIfExists(probe);
        } catch (IOException e) {
            throw new DbException("备份目录不可写：" + dir, e);
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // 清理失败时保留文件供人工排查
        }
    }

    /**
     * 校验一个数据库文件是否可作为备份使用。
     *
     * <p>用独立连接（不施加应用 PRAGMA）打开，避免"校验动作"本身修改备份文件；
     * 只做只读检查：{@code quick_check}、读取 schema 版本、统计账单行数。
     */
    public static Verification verify(Path databaseFile) {
        if (!Files.isRegularFile(databaseFile)) {
            return Verification.failed("文件不存在：" + databaseFile);
        }
        long size;
        try {
            size = Files.size(databaseFile);
        } catch (IOException e) {
            size = 0;
        }
        String url = "jdbc:sqlite:" + databaseFile.toAbsolutePath();
        try (Connection connection = DriverManager.getConnection(url);
             Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery("PRAGMA quick_check")) {
                while (rs.next()) {
                    String line = rs.getString(1);
                    if (line != null && !"ok".equalsIgnoreCase(line.strip())) {
                        return Verification.failed("完整性检查未通过：" + line);
                    }
                }
            }
            int schemaVersion = 0;
            try (ResultSet rs = statement.executeQuery("SELECT IFNULL(MAX(version), 0) FROM schema_version")) {
                if (rs.next()) {
                    schemaVersion = rs.getInt(1);
                }
            }
            long txnCount = 0;
            try (ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM txn")) {
                if (rs.next()) {
                    txnCount = rs.getLong(1);
                }
            }
            String fingerprint = SchemaFingerprint.compute(connection);
            String ownerSid = null;
            String databaseUuid = null;
            try {
                Optional<LedgerIdentity> identity =
                        LedgerOwnershipStore.readIfTableExists(connection);
                if (identity.isPresent()) {
                    ownerSid = identity.get().ownerSid();
                    databaseUuid = identity.get().databaseUuid();
                }
            } catch (RuntimeException ownershipFailure) {
                return Verification.failed("备份所有权标记非法：" + ownershipFailure.getMessage());
            }
            return new Verification(true, size, schemaVersion, txnCount, fingerprint,
                    ownerSid, databaseUuid, "校验通过");
        } catch (SQLException e) {
            return Verification.failed("无法打开或读取该文件：" + e.getMessage());
        }
    }

    /** 备份校验结果。 */
    public record Verification(boolean integrityOk, long sizeBytes, int schemaVersion,
                               long txnCount, String schemaFingerprint, String ownerSid,
                               String databaseUuid, String message) {

        static Verification failed(String message) {
            return new Verification(false, 0, 0, 0, "", null, null, message);
        }
    }
}

package com.billing.backup;

import com.billing.db.DbException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Properties;

/**
 * 恢复流程的持久化状态（V6.0-A）。
 *
 * <p>恢复涉及“快照 → staging → 切换 → 提交”多个文件步骤，文件系统没有跨文件事务。
 * 因此每次关键步骤先把状态写入数据目录旁的 {@code billing.db.restore-state}，
 * 启动时由 {@link RestoreRecoveryGuard} 依据状态与文件事实决定继续、回滚或失败关闭。
 *
 * <p>状态文件只包含文件名与阶段，不含密码、密钥或业务数据。
 */
public final class RestoreState {

    public static final String FILE_NAME = "billing.db.restore-state";
    public static final String STAGING_FILE_NAME = "billing.db.restore-staging";
    public static final int VERSION = 1;

    public enum Phase {
        /** 已取得确认并开始恢复，尚未生成 staging。 */
        PREPARING,
        /** staging 已复制并通过完整性/余额校验，尚未切换。 */
        STAGED,
        /** 即将切换（原库改名、staging 转正）。 */
        SWITCH_PENDING,
        /** 新库已转正，尚未提交。 */
        SWITCHED,
        /** 恢复成功并已写入恢复记录。 */
        COMMITTED,
        /** 失败后已回滚到原库。 */
        ROLLED_BACK,
        /** 无法自动判断，必须人工处置。 */
        RECOVERY_REQUIRED
    }

    public record Snapshot(int version, Phase phase, String stagedFileName,
                           String replacedFileName, String backupFileName,
                           String startedAt, String message) {
    }

    private RestoreState() {
    }

    public static Path marker(Path databaseFile) {
        return databaseFile.resolveSibling(FILE_NAME);
    }

    public static Path staging(Path databaseFile) {
        return databaseFile.resolveSibling(STAGING_FILE_NAME);
    }

    public static Snapshot read(Path databaseFile) {
        Path marker = marker(databaseFile);
        if (!Files.isRegularFile(marker)) {
            return null;
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(marker)) {
            properties.load(in);
        } catch (IOException e) {
            throw new DbException("恢复状态文件无法读取：" + marker + "（" + e.getMessage() + "）", e);
        }
        Phase phase;
        try {
            phase = Phase.valueOf(properties.getProperty("phase", ""));
        } catch (IllegalArgumentException invalid) {
            throw new DbException("恢复状态文件内容无效：" + marker);
        }
        int version;
        try {
            version = Integer.parseInt(properties.getProperty("version", "0"));
        } catch (NumberFormatException invalid) {
            version = 0;
        }
        return new Snapshot(version, phase,
                properties.getProperty("staged"),
                properties.getProperty("replaced"),
                properties.getProperty("backup"),
                properties.getProperty("startedAt"),
                properties.getProperty("message"));
    }

    public static void write(Path databaseFile, Phase phase, String stagedFileName,
                             String replacedFileName, String backupFileName, String message) {
        Snapshot previous = readOrNull(databaseFile);
        String startedAt = previous == null || previous.startedAt() == null
                ? LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                : previous.startedAt();
        Properties properties = new Properties();
        properties.setProperty("version", Integer.toString(VERSION));
        properties.setProperty("phase", phase.name());
        properties.setProperty("staged", nullToEmpty(stagedFileName));
        properties.setProperty("replaced", nullToEmpty(replacedFileName));
        properties.setProperty("backup", nullToEmpty(backupFileName));
        properties.setProperty("startedAt", startedAt);
        properties.setProperty("message", nullToEmpty(message));
        Path marker = marker(databaseFile);
        Path temp = marker.resolveSibling(marker.getFileName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(temp)) {
            properties.store(out, "Billing restore state (no secrets)");
        } catch (IOException e) {
            throw new DbException("恢复状态文件写入失败：" + e.getMessage(), e);
        }
        try {
            try {
                Files.move(temp, marker, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicUnsupported) {
                Files.move(temp, marker, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new DbException("恢复状态文件提交失败：" + e.getMessage(), e);
        }
    }

    public static void clear(Path databaseFile) {
        try {
            Files.deleteIfExists(marker(databaseFile));
            Files.deleteIfExists(marker(databaseFile).resolveSibling(FILE_NAME + ".tmp"));
        } catch (IOException e) {
            throw new DbException("恢复状态文件清理失败：" + e.getMessage(), e);
        }
    }

    private static Snapshot readOrNull(Path databaseFile) {
        try {
            return read(databaseFile);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}

package com.billing.backup;

import com.billing.db.DbException;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 启动恢复守卫（V6.0-A）。
 *
 * <p>在打开数据库<b>之前</b>检查恢复状态文件与文件事实：
 * <ul>
 *   <li>恢复已提交：确认新库有效后清理状态文件；</li>
 *   <li>切换中断：优先采用已通过校验的 staging；否则回退到 {@code .replaced_} 旧库；</li>
 *   <li>没有状态文件但主库缺失且存在 {@code .replaced_}/staging：<b>失败关闭</b>，
 *       绝不创建空账本（修复 V5.1 F-V51-01）；</li>
 *   <li>无法判断：抛出 {@link RecoveryRequiredException}，由启动界面阻断并给出处置建议。</li>
 * </ul>
 *
 * <p>本类不删除 {@code .replaced_} 文件，不覆盖有效主库，不触碰备份目录。
 */
public final class RestoreRecoveryGuard {

    private static final Logger log = LoggerFactory.getLogger(RestoreRecoveryGuard.class);
    private static final String REPLACED_PREFIX = "billing.db.replaced_";

    public enum Action {
        NORMAL,
        COMMITTED_ACCEPTED,
        KEPT_EXISTING,
        RECOVERED_STAGED,
        RECOVERED_REPLACED
    }

    public record Result(Action action, String message) {
    }

    public static class RecoveryRequiredException extends DbException {
        private static final long serialVersionUID = 1L;

        RecoveryRequiredException(String message) {
            super(message, null, false);
        }
    }

    private RestoreRecoveryGuard() {
    }

    /**
     * 执行启动守卫。正常首次运行（无任何历史文件）返回 NORMAL；检测到恢复残留时
     * 完成可安全自动恢复的动作，或抛出 {@link RecoveryRequiredException}。
     */
    public static Result enforce(Path databaseFile, int supportedSchemaVersion) {
        Path marker = RestoreState.marker(databaseFile);
        boolean markerExists = Files.isRegularFile(marker);
        boolean liveExists = Files.isRegularFile(databaseFile);
        Path staging = RestoreState.staging(databaseFile);
        Optional<Path> replaced = latestReplaced(databaseFile);

        if (!markerExists) {
            if (liveExists) {
                return new Result(Action.NORMAL, "恢复守卫：主库存在，无未完成恢复");
            }
            if (replaced.isPresent() || Files.isRegularFile(staging)) {
                throw new RecoveryRequiredException(
                        "检测到未完成的数据恢复：主库缺失，但存在恢复保留文件（"
                                + replaced.map(path -> path.getFileName().toString())
                                .orElse(staging.getFileName().toString())
                                + "）。为避免误建空账本，程序已停止启动。"
                                + "请先备份这些文件，再联系维护者恢复主库；不要删除 billing.db.replaced_*。");
            }
            return new Result(Action.NORMAL, "恢复守卫：首次运行（无主库、无恢复残留）");
        }

        RestoreState.Snapshot state;
        try {
            state = RestoreState.read(databaseFile);
        } catch (RuntimeException invalid) {
            throw new RecoveryRequiredException(
                    "恢复状态文件损坏（" + invalid.getMessage() + "）。为避免误用不完整账本，"
                            + "程序已停止启动；请保留数据目录并联系维护者。");
        }
        if (state == null || state.version() != RestoreState.VERSION) {
            throw new RecoveryRequiredException(
                    "恢复状态文件版本不受支持。为避免误建空账本，程序已停止启动；"
                            + "请保留数据目录并联系维护者。");
        }

        Path replacedFromState = resolveSibling(databaseFile, state.replacedFileName());
        Optional<Path> replacedCandidate = replacedFromState != null && Files.isRegularFile(replacedFromState)
                ? Optional.of(replacedFromState) : replaced;

        // 主库有效：恢复已经落地或仍可继续使用；优先保留主库，清理状态文件。
        if (liveExists && valid(databaseFile, supportedSchemaVersion).isPresent()) {
            boolean committed = state.phase() == RestoreState.Phase.COMMITTED
                    || state.phase() == RestoreState.Phase.SWITCHED
                    || state.phase() == RestoreState.Phase.ROLLED_BACK;
            RestoreState.clear(databaseFile);
            deleteQuietly(staging);
            deleteQuietly(walOf(databaseFile));
            deleteQuietly(shmOf(databaseFile));
            String message = committed
                    ? "恢复状态 " + state.phase() + "：主库有效，已清理状态文件"
                    : "恢复中断（" + state.phase() + "）：主库有效，保留主库并清理状态文件";
            log.info("{}（保留文件 {}）", message,
                    replacedCandidate.map(path -> path.getFileName().toString()).orElse("无"));
            return new Result(committed ? Action.COMMITTED_ACCEPTED : Action.KEPT_EXISTING, message);
        }

        // 主库缺失或无效：优先使用通过校验的 staging（恢复目标），否则回退旧库。
        if (valid(staging, supportedSchemaVersion).isPresent()
                && (state.phase() == RestoreState.Phase.STAGED
                || state.phase() == RestoreState.Phase.SWITCH_PENDING
                || state.phase() == RestoreState.Phase.SWITCHED)) {
            quarantineUnusableLive(databaseFile);
            promote(staging, databaseFile);
            RestoreState.clear(databaseFile);
            log.warn("恢复中断（{}）：已使用通过校验的 staging 完成切换", state.phase());
            return new Result(Action.RECOVERED_STAGED,
                    "恢复中断（" + state.phase() + "）：已使用已校验的恢复暂存库完成启动");
        }
        if (replacedCandidate.isPresent()
                && valid(replacedCandidate.get(), supportedSchemaVersion).isPresent()) {
            quarantineUnusableLive(databaseFile);
            promote(replacedCandidate.get(), databaseFile);
            RestoreState.clear(databaseFile);
            deleteQuietly(staging);
            log.warn("恢复中断（{}）：已回退到恢复前保留库 {}", state.phase(),
                    replacedCandidate.get().getFileName());
            return new Result(Action.RECOVERED_REPLACED,
                    "恢复中断（" + state.phase() + "）：已回退到恢复前保留库");
        }

        throw new RecoveryRequiredException(
                "检测到未完成的数据恢复（阶段 " + state.phase() + "），且没有可安全自动恢复的完整数据库。"
                        + "程序已停止启动，未创建空账本。请保留数据目录中的 billing.db* 文件"
                        + "（尤其是 billing.db.replaced_* 与 billing.db.restore-staging），联系维护者处理。");
    }

    private static Optional<Path> latestReplaced(Path databaseFile) {
        Path dir = databaseFile.toAbsolutePath().getParent();
        if (dir == null || !Files.isDirectory(dir)) {
            return Optional.empty();
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, REPLACED_PREFIX + "*")) {
            return java.util.stream.StreamSupport.stream(stream.spliterator(), false)
                    .filter(Files::isRegularFile)
                    .max(Comparator.comparingLong(RestoreRecoveryGuard::lastModified));
        } catch (IOException e) {
            log.warn("扫描恢复保留文件失败：{}", e.toString());
            return Optional.empty();
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static Optional<DbSnapshot.Verification> valid(Path file, int supportedSchemaVersion) {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            DbSnapshot.Verification verification = DbSnapshot.verify(file);
            if (!verification.integrityOk()) {
                return Optional.empty();
            }
            int schema = verification.schemaVersion();
            if (schema <= 0 || schema > supportedSchemaVersion) {
                return Optional.empty();
            }
            return Optional.of(verification);
        } catch (RuntimeException failure) {
            log.warn("校验恢复候选失败 {}：{}", file, failure.toString());
            return Optional.empty();
        }
    }

    private static void quarantineUnusableLive(Path databaseFile) {
        if (!Files.isRegularFile(databaseFile)) {
            deleteQuietly(walOf(databaseFile));
            deleteQuietly(shmOf(databaseFile));
            return;
        }
        Path quarantine = databaseFile.resolveSibling("billing.db.unusable_"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        try {
            deleteQuietly(walOf(databaseFile));
            deleteQuietly(shmOf(databaseFile));
            Files.move(databaseFile, quarantine, StandardCopyOption.REPLACE_EXISTING);
            log.warn("已将无法通过校验的主库保留为 {}", quarantine.getFileName());
        } catch (IOException e) {
            throw new RecoveryRequiredException("无法隔离无效主库：" + e.getMessage()
                    + "。程序已停止启动，请保留数据目录并联系维护者。");
        }
    }

    private static void promote(Path source, Path databaseFile) {
        try {
            deleteQuietly(walOf(databaseFile));
            deleteQuietly(shmOf(databaseFile));
            try {
                Files.move(source, databaseFile, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicUnsupported) {
                Files.move(source, databaseFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new RecoveryRequiredException("恢复文件切换失败：" + e.getMessage()
                    + "。程序已停止启动，请保留数据目录并联系维护者。");
        }
    }

    private static Path resolveSibling(Path databaseFile, String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        Path name = Path.of(fileName).getFileName();
        return name == null ? null : databaseFile.resolveSibling(name.toString());
    }

    private static Path walOf(Path databaseFile) {
        return databaseFile.resolveSibling(databaseFile.getFileName() + "-wal");
    }

    private static Path shmOf(Path databaseFile) {
        return databaseFile.resolveSibling(databaseFile.getFileName() + "-shm");
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // WAL/SHM 清理失败不阻断；SQLite 会在打开时自行恢复/重建
        }
    }
}

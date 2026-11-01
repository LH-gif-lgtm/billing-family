package com.billing.backup;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupStatus;
import com.billing.domain.BackupType;
import com.billing.infra.Formatters;
import com.billing.repository.BackupRecordRepository;
import com.billing.service.AuditService;
import com.billing.service.SettingService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.billing.security.AccessContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 备份管理（SAFETY_RULES §4.1/§4.2/§4.4）。
 *
 * <h2>这一层比 {@link DbSnapshot} 多了什么</h2>
 * {@code DbSnapshot} 只管"生成一致性副本并校验"；本类管的是<b>备份这件事的账</b>：
 * 命名规范、类型、登记、保留策略、文件是否还在。
 * 分开的理由是：迁移前的备份不需要登记表（那时登记表可能还不存在），
 * 而用户可见的备份必须有完整台账。
 *
 * <h2>清理是本类最危险的动作</h2>
 * 删掉的备份不可能找回来，因此清理遵守 §4.4 的<b>六个条件</b>，且任一条不满足就不删：
 * 类型可清理、不在最近 N 份内、文件名符合规范、canonical 父目录就是备份目录、
 * 不是当前数据库文件、不是最近一次成功备份。宁可留下垃圾文件，也不冒删错的风险。
 */
public final class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);

    /** 备份文件名的规范（SAFETY_RULES §4.4 第 3 条）。 */
    private static final Pattern FILE_PATTERN = Pattern.compile(
            "^backup_\\d{4}-\\d{2}-\\d{2}_\\d{6}_([A-Za-z_]+)\\.db$");

    /** 数据库里保存的 SHA-256 指纹格式（存量记录均为小写十六进制）。 */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");

    /** 自动备份的最小间隔（SAFETY_RULES §4.1：用"距上次备份时长"判断，而不是日期字符串相等）。 */
    private static final Duration AUTO_INTERVAL = Duration.ofHours(24);

    /** 每日自动备份的开关设置键。 */
    private static final String KEY_DAILY_ENABLED = "backup.daily.enabled";

    /** 磁盘空间要求：备份文件通常与原库相近，留三倍余量（§4.2 第 1 步）。 */
    private static final int SPACE_FACTOR = 3;

    private final ConnectionManager connections;
    private final BackupRecordRepository records;
    private final AuditService audit;
    private final SettingService settings;
    private final Path backupDir;
    private final int schemaVersion;
    private final String appVersion;

    public BackupService(ConnectionManager connections, BackupRecordRepository records,
                         AuditService audit, SettingService settings, Path backupDir,
                         int schemaVersion, String appVersion) {
        this.connections = connections;
        this.records = records;
        this.audit = audit;
        this.settings = settings;
        this.backupDir = backupDir;
        this.schemaVersion = schemaVersion;
        this.appVersion = appVersion;
    }

    public Path backupDir() {
        return backupDir;
    }

    /** 当前应用版本（写入备份登记与恢复审计行）。回滚恢复构造来源元数据时使用。 */
    public String appVersion() {
        return appVersion;
    }

    /** 当前数据库文件（清理时要确保不删它）。 */
    public Path databaseFile() {
        return connections.databaseFile();
    }

    /**
     * 启动时的迁移兼容修复：把旧绝对路径重定位到当前备份目录中的同名文件。
     *
     * <p>只有“文件名是单一安全段 + 候选文件在当前备份目录内 + SHA-256 与登记值一致”
     * 同时成立时才更新 {@code file_path}。它不读取/恢复账本，不修改备份文件，不新增记录，
     * 不改变文件名、指纹、类型或创建时间；旧状态为 MISSING 时额外重新校验以恢复可用状态。
     * 只在 AppServices 装配阶段执行一次，正常启动零工作；异常按记录吞掉并记日志，
     * 绝不影响应用启动。
     */
    public void reconcileMigratedBackupPaths() {
        List<BackupRecord> all;
        try {
            all = records.findAll();
        } catch (RuntimeException failure) {
            log.warn("备份路径迁移检查无法读取记录（不影响启动）：{}", failure.toString());
            return;
        }
        if (all.isEmpty()) {
            return;
        }
        Map<String, Integer> counts = new HashMap<>();
        for (BackupRecord record : all) {
            counts.merge(record.fileName(), 1, Integer::sum);
        }
        Path canonicalDir = canonical(backupDir);
        int relocated = 0;
        for (BackupRecord record : all) {
            try {
                if (!needsRelocation(record, canonicalDir)) {
                    continue;
                }
                if (counts.getOrDefault(record.fileName(), 0) != 1) {
                    log.warn("备份路径迁移检查跳过（文件名不唯一）：{}", record.fileName());
                    continue;
                }
                if (!isSafeFileName(record.fileName())) {
                    log.warn("备份路径迁移检查跳过（文件名不安全）：{}", record.fileName());
                    continue;
                }
                String storedSha = record.sha256();
                if (storedSha == null || !SHA256_PATTERN.matcher(storedSha).matches()) {
                    log.warn("备份路径迁移检查跳过（SHA-256 缺失或格式非法）：{}", record.fileName());
                    continue;
                }
                Path candidate = backupDir.resolve(record.fileName());
                if (Files.isSymbolicLink(candidate)
                        || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
                    log.warn("备份路径迁移检查跳过（候选不是普通文件）：{}", candidate);
                    continue;
                }
                Path canonicalCandidate = canonical(candidate);
                if (!canonicalCandidate.startsWith(canonicalDir)
                        || canonicalCandidate.getParent() == null
                        || !canonicalDir.equals(canonical(canonicalCandidate.getParent()))) {
                    log.warn("备份路径迁移检查跳过（候选路径越界）：{}", candidate);
                    continue;
                }
                String actualSha = sha256Of(candidate);
                if (actualSha == null || !actualSha.equalsIgnoreCase(storedSha)) {
                    log.warn("备份路径迁移检查跳过（SHA-256 不匹配）：{}", candidate);
                    continue;
                }
                String newPath = candidate.toAbsolutePath().normalize().toString();
                if (records.updateFilePath(record.id(), record.filePath(), newPath)) {
                    relocated++;
                    // 旧路径缺失时记录可能已被历史 list() 标为 MISSING；路径修复后重新校验，
                    // 使其无需再等下一次列表刷新即可恢复为可用状态。
                    if (record.status() == BackupStatus.MISSING) {
                        reverify(null, record.withFilePath(newPath));
                    }
                    log.info("备份记录已重定位到当前备份目录：{} → {}", record.filePath(), newPath);
                } else {
                    log.warn("备份路径迁移检查未更新（记录可能已被并发修改）：{}", record.fileName());
                }
            } catch (RuntimeException failure) {
                log.warn("备份路径迁移检查失败（保留原记录）：{}", failure.toString());
            }
        }
        if (relocated > 0) {
            log.info("备份路径迁移检查完成：重定位 {} 条记录", relocated);
        }
    }

    private boolean needsRelocation(BackupRecord record, Path canonicalDir) {
        try {
            Path old = Path.of(record.filePath());
            return !canonical(old).startsWith(canonicalDir);
        } catch (RuntimeException failure) {
            log.warn("备份路径迁移检查跳过（旧路径不可解析）：{}", record.filePath());
            return false;
        }
    }

    private static boolean isSafeFileName(String fileName) {
        if (fileName == null || fileName.isBlank()
                || fileName.equals(".") || fileName.equals("..")) {
            return false;
        }
        if (fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0) {
            return false;
        }
        try {
            Path path = Path.of(fileName);
            return path.getNameCount() == 1
                    && !path.isAbsolute()
                    && path.getRoot() == null
                    && fileName.equals(path.getFileName().toString());
        } catch (InvalidPathException failure) {
            return false;
        }
    }

    // =====================================================================
    // 生成备份（§4.2 的八步）
    // =====================================================================

    /**
     * 生成一次备份并登记。
     *
     * <p>失败时<b>登记一条 FAILED 记录</b>再抛出异常：备份失败是必须留痕的事故——
     * "我明明设了自动备份，出事时才发现一次都没成功"是最糟的情况。
     */
    public BackupRecord backup(AccessContext actor, BackupType type, String triggerAction, String note) {
        Path file = null;
        try {
            requireSpace();
            // 快照原语内部已完成第 2~4 步：checkpoint → VACUUM INTO → 只读校验
            file = DbSnapshot.create(connections, backupDir, type.dbValue(), schemaVersion);
            DbSnapshot.Verification verification = DbSnapshot.verify(file);
            BackupRecord record = BackupRecord.valid(file.getFileName().toString(),
                    file.toAbsolutePath().toString(), verification.sizeBytes(), sha256Of(file), type,
                    triggerAction, verification.schemaVersion(), appVersion, verification.txnCount(),
                    countAccounts(), Formatters.now(), note);
            long id = records.insert(record);
            audit.success(actor, AuditAction.BACKUP_CREATE, AuditLog.TargetType.DB, id,
                    Map.of("type", type.dbValue(), "trigger", triggerAction == null ? "" : triggerAction,
                            "file", record.fileName()),
                    Map.of("size", record.fileSize(), "txnCount", record.txnCount(),
                            "schemaVersion", record.schemaVersion()));
            log.info("已生成备份（{}）：{}（{} 笔账单，{}）", type.label(), record.fileName(),
                    record.txnCount(), record.fileSizeText());
            // 第 8 步：清理失败只告警，绝不影响备份本身
            try {
                cleanup(actor);
            } catch (RuntimeException cleanupFailure) {
                log.warn("备份清理失败（备份本身已成功，不影响可用性）：{}", cleanupFailure.toString());
            }
            return record.withId(id);
        } catch (RuntimeException failure) {
            registerFailure(actor, type, triggerAction, file, failure);
            throw failure;
        }
    }

    private void registerFailure(AccessContext actor, BackupType type, String triggerAction, Path file,
                                 RuntimeException failure) {
        try {
            String fileName = file == null ? "（未生成文件）" : file.getFileName().toString();
            String path = file == null ? backupDir.toString() : file.toAbsolutePath().toString();
            long id = records.insert(BackupRecord.failed(fileName, path, type, triggerAction,
                    failure.getMessage()).withId(0));
            audit.failure(actor, AuditAction.BACKUP_CREATE, AuditLog.TargetType.DB, id,
                    null, "备份失败（已登记）：" + failure.getMessage());
            log.warn("备份失败（已登记为 FAILED）：{}", failure.getMessage());
        } catch (RuntimeException registerFailure) {
            log.error("登记备份失败记录时又出错（原始失败：{}）", failure.getMessage(), registerFailure);
        }
    }

    /** 磁盘空间检查：至少要有原库大小的三倍可用（§4.2 第 1 步）。 */
    private void requireSpace() {
        try {
            Files.createDirectories(backupDir);
        } catch (IOException e) {
            throw new DbException("无法创建备份目录：" + backupDir, e);
        }
        long dbSize = connections.databaseSizeBytes();
        long required = Math.max(dbSize * SPACE_FACTOR, 1024 * 1024);
        long usable = backupDir.toFile().getUsableSpace();
        if (usable > 0 && usable < required) {
            throw new DbException(String.format(
                    "备份目录可用空间不足（需要约 %d MB，当前可用 %d MB）。操作已取消，请清理磁盘后重试。",
                    required / (1024 * 1024), usable / (1024 * 1024)));
        }
    }

    // =====================================================================
    // 自动备份与时间异常（G-14）
    // =====================================================================

    /**
     * 启动时的自动备份检查。
     *
     * <p>判断依据是<b>距上次成功备份的时长</b>而不是"今天是否备份过"：用户可以改系统时间，
     * 日期字符串相等会误判成"今天已备份"。
     *
     * @param now 当前时间（由调用方传入，便于测试固定）
     * @return 本次生成的备份；不需要备份时为空
     */
    public Optional<BackupRecord> runStartupBackupIfNeeded(LocalDateTime now) {
        if (!settings.getBoolean(KEY_DAILY_ENABLED, true)) {
            return Optional.empty();
        }
        Optional<LocalDateTime> last = records.findLatestSuccessTime();
        if (last.isPresent() && Duration.between(last.get(), now).compareTo(AUTO_INTERVAL) < 0) {
            log.debug("距上次备份不足 24 小时，跳过启动备份（上次：{}）", last.get());
            return Optional.empty();
        }
        log.info("距上次备份已超过 24 小时（上次：{}），开始自动备份", last.map(Object::toString).orElse("从未"));
        return Optional.of(backup(null, BackupType.AUTO_DAILY, "STARTUP", "启动时自动备份"));
    }

    /**
     * 时间异常检测（G-14）。
     *
     * <p>当前时间早于"上次备份时间"或"上次审计时间"时，说明系统时间很可能被调整过。
     * 这只告警、不改行为：把自动备份按时间差处理（见 {@link #runStartupBackupIfNeeded}），
     * 而不是因为时间异常就拒绝备份——拒绝备份的后果比时间异常严重得多。
     */
    public Optional<String> detectClockSkew(LocalDateTime now) {
        LocalDateTime latest = records.findLatestSuccessTime().orElse(null);
        if (latest == null) {
            return Optional.empty();
        }
        if (now.isBefore(latest)) {
            return Optional.of(String.format(
                    "检测到系统时间可能被调整：当前时间（%s）早于上次备份时间（%s）。"
                            + "自动备份策略已按时间差处理，本次仍会正常备份。",
                    Formatters.toDisplay(now), Formatters.toDisplay(latest)));
        }
        return Optional.empty();
    }

    // =====================================================================
    // 列表与体检
    // =====================================================================

    /**
     * 备份列表：<b>每次读取都现场核对文件是否还在</b>。
     *
     * <p>不信任库里的 status 是刻意的：用户可能在资源管理器里删掉文件、也可能把备份目录
     * 换到了别的盘。列表显示"可用"而恢复时发现文件没了，比直接显示"文件缺失"糟糕得多。
     * 因此文件不存在时会把状态更新为 {@link BackupStatus#MISSING} 并写回。
     */
    public List<BackupRecord> list() {
        List<BackupRecord> all = records.findAll();
        List<BackupRecord> refreshed = new ArrayList<>(all.size());
        for (BackupRecord record : all) {
            Path file = Path.of(record.filePath());
            boolean exists = Files.isRegularFile(file);
            if (!exists && record.status() != BackupStatus.MISSING) {
                BackupRecord missing = record.withStatus(BackupStatus.MISSING);
                records.update(missing);
                refreshed.add(missing);
            } else if (exists && record.status() == BackupStatus.MISSING) {
                // 文件又回来了（换回了 U 盘之类）：重新校验一次再标回可用
                refreshed.add(reverify(null, record));
            } else {
                refreshed.add(record);
            }
        }
        return refreshed;
    }

    /** 重新校验一条备份（"立即体检"按钮与发现文件回归时使用）。 */
    public BackupRecord reverify(AccessContext actor, BackupRecord record) {
        Path file = Path.of(record.filePath());
        if (!Files.isRegularFile(file)) {
            BackupRecord missing = record.withStatus(BackupStatus.MISSING);
            records.update(missing);
            return missing;
        }
        DbSnapshot.Verification verification = DbSnapshot.verify(file);
        BackupRecord updated = record.withVerification(verification.integrityOk(),
                verification.sizeBytes(), verification.schemaVersion(), verification.txnCount(),
                countAccounts(), Formatters.now());
        records.update(updated);
        if (!verification.integrityOk()) {
            log.warn("备份 {} 校验未通过：{}", record.fileName(), verification.message());
            audit.failure(actor, AuditAction.BACKUP_VERIFY, AuditLog.TargetType.DB, record.id(), null,
                    String.format("备份 %s 校验未通过：%s", record.fileName(), verification.message()));
        }
        return updated;
    }

    /** 全部体检一遍，返回校验通过的份数。 */
    public int verifyAll(AccessContext actor) {
        int valid = 0;
        for (BackupRecord record : records.findAll()) {
            BackupRecord checked = reverify(actor, record);
            if (checked.canRestore()) {
                valid++;
            }
        }
        return valid;
    }

    public Optional<BackupRecord> requireRecord(long recordId) {
        return records.findById(recordId);
    }

    /**
     * 取出一个"可以用于恢复"的备份。
     *
     * <p>三种失败都是<b>业务判断</b>而不是内部故障（用户选了不可用的东西），
     * 因此抛 {@link com.billing.infra.BusinessException} 并带上出路，让界面直接显示给用户。
     */
    public BackupRecord requireValidRecord(long recordId) {
        BackupRecord record = records.findById(recordId)
                .orElseThrow(() -> new com.billing.infra.BusinessException(
                        "找不到这条备份记录。", "请刷新列表后重试。"));
        if (!record.canRestore()) {
            throw new com.billing.infra.BusinessException(
                    String.format("「%s」当前状态是「%s」，不能用于恢复。",
                            record.fileName(), record.status().label()),
                    record.status() == BackupStatus.MISSING
                            ? "备份文件可能被移动或删除了；如果它还在，把它放回备份目录后点「重新体检」。"
                            : "损坏的备份救不了数据，请另选一份，或现在手工备份一次。");
        }
        // R-P2-5：来源必须在授权的备份目录内（真实路径比较）——记录可被篡改，
        // 数据库内容完整性与余额一致性不能代替来源路径合法性（与 deleteManually 同款防线）。
        Path canonicalSource = canonical(Path.of(record.filePath()));
        if (!canonicalSource.startsWith(canonical(backupDir))) {
            throw new com.billing.infra.BusinessException(
                    String.format("这条记录的路径不在备份目录内（%s），拒绝恢复。", record.filePath()),
                    "请刷新备份列表后重试；如反复出现，请重新做一次手工备份。");
        }
        if (!Files.isRegularFile(Path.of(record.filePath()))) {
            throw new com.billing.infra.BusinessException(
                    String.format("备份文件不存在：%s", record.filePath()),
                    "请确认备份目录没有被移动，或把文件放回原位后重新体检。");
        }
        return record;
    }

    // =====================================================================
    // 保留策略与清理（G-34 六条件）
    // =====================================================================

    /** 清理结果。 */
    public record CleanupResult(List<String> deleted, List<String> skipped, long freedBytes) {

        public String describe() {
            if (deleted.isEmpty()) {
                return String.format("没有需要清理的备份（跳过 %d 份：不在可清理范围）", skipped.size());
            }
            return String.format("已清理 %d 份旧备份，释放 %.1f MB%s", deleted.size(),
                    freedBytes / (1024.0 * 1024.0),
                    skipped.isEmpty() ? "" : String.format("；%d 份不在可清理范围", skipped.size()));
        }
    }

    /**
     * 按保留策略清理（§4.4）。
     *
     * <p>六个条件逐条判断，全满足才删。这里刻意写得"啰嗦"：把每条条件拆开并各自留下日志，
     * 是为了让"为什么这份备份没被删"可以被回答——下次怀疑清理逻辑时，日志里就有答案。
     */
    public CleanupResult cleanup(AccessContext actor) {
        Map<BackupType, Set<Long>> keepIds = new LinkedHashMap<>();
        for (BackupType type : BackupType.cleanableTypes()) {
            int keep = settings.getInt(type.keepSettingKey(), defaultKeep(type));
            Set<Long> ids = new HashSet<>();
            records.findRecentByType(type, keep).forEach(record -> ids.add(record.id()));
            keepIds.put(type, ids);
        }
        Path canonicalDir = canonical(backupDir);
        Set<Path> protectedPaths = new HashSet<>();
        protectedPaths.add(canonical(databaseFile()));
        // 条件 6：**最近一次成功备份永不删除**。
        // 这里原来只写了 `records.findLatestSuccessTime();` 把返回值丢掉，
        // 也就是"读了一下时间"——条件本身从来没实现。后果是当某类备份的保留份数被调小到 0 时，
        // 连最新那份成功备份也会被删掉，而它正是"出事时唯一能回去的地方"。
        // 现在把它的 id 算出来并在下面显式跳过。
        Optional<Long> latestSuccessId = records.findAll().stream()
                .filter(record -> record.status() == BackupStatus.VALID)
                .filter(record -> record.verifiedAt() != null)
                .max(java.util.Comparator.comparing(BackupRecord::verifiedAt))
                .map(BackupRecord::id);

        List<String> deleted = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        long freed = 0;
        for (BackupRecord record : records.findAll()) {
            String fileName = record.fileName();
            // 条件 1：类型可清理
            if (!record.backupType().isCleanable()) {
                skipped.add(fileName);
                continue;
            }
            // 条件 2：不在最近 N 份之内
            if (keepIds.getOrDefault(record.backupType(), Set.of()).contains(record.id())) {
                skipped.add(fileName);
                continue;
            }
            // 条件 6：最近一次成功备份永不删除（见上面的说明）
            if (latestSuccessId.isPresent() && latestSuccessId.get().equals(record.id())) {
                log.info("保留最近一次成功备份，不清理：{}", fileName);
                skipped.add(fileName);
                continue;
            }
            // 条件 3：文件名符合规范
            Matcher matcher = FILE_PATTERN.matcher(fileName);
            if (!matcher.matches()) {
                skipped.add(fileName);
                continue;
            }
            Path file = Path.of(record.filePath());
            if (!Files.isRegularFile(file)) {
                // 文件已经不在了：记录本身可以清掉（没有可删的东西）
                records.deleteById(record.id());
                deleted.add(fileName + "（记录）");
                continue;
            }
            // 条件 4：canonical 父目录就是备份目录（防 .. 与符号链接跳出）
            if (!canonical(file.getParent()).equals(canonicalDir)) {
                log.warn("跳过备份清理（路径不在备份目录内）：{}", file);
                skipped.add(fileName);
                continue;
            }
            // 条件 5：不是当前正在使用的数据库文件
            if (protectedPaths.contains(canonical(file))) {
                log.warn("跳过备份清理（它是当前数据库文件）：{}", file);
                skipped.add(fileName);
                continue;
            }
            long size = sizeOf(file);
            try {
                Files.delete(file);
                records.deleteById(record.id());
                deleted.add(fileName);
                freed += size;
                audit.success(actor, AuditAction.BACKUP_DELETE, AuditLog.TargetType.DB, record.id(),
                        Map.of("file", fileName, "type", record.backupType().dbValue()),
                        Map.of("reason", "按保留策略自动清理", "size", size));
            } catch (IOException e) {
                log.warn("删除备份文件失败（保留记录供下次重试）：{} → {}", file, e.toString());
                skipped.add(fileName);
            }
        }
        if (!deleted.isEmpty()) {
            log.info("备份清理完成：删除 {} 份，释放 {} 字节", deleted.size(), freed);
        }
        return new CleanupResult(deleted, skipped, freed);
    }

    /** 手动删除一份备份（用户在数据安全页主动删；仍需六条件里的路径与类型保护）。 */
    public void deleteManually(AccessContext actor, long recordId, String reason) {
        BackupRecord record = records.findById(recordId)
                .orElseThrow(() -> new DbException("找不到这条备份记录。"));
        Path file = Path.of(record.filePath());
        // 两道保护，与"按策略清理"保持同一套判断（这里的注释早就这么写了，但代码只做了第一道）：
        //   ① 不能是当前正在使用的数据库文件——删了等于把账本删了；
        //   ② 必须真的在备份目录内——记录里的路径是可以被改的（数据库文件本身也可能被编辑），
        //      不做这道检查，一条被篡改的记录就能让"删除备份"删掉磁盘上任意一个文件。
        Path canonicalFile = canonical(file);
        if (canonicalFile.equals(canonical(databaseFile()))) {
            throw new DbException("这份备份就是当前正在使用的数据库文件，不能删除。");
        }
        Path canonicalDir = canonical(backupDir);
        if (!canonicalFile.startsWith(canonicalDir)) {
            throw new DbException(String.format(
                    "这条记录的路径不在备份目录内（%s），拒绝删除。", record.filePath()));
        }
        // 说明：手动删除**允许**删除任何类型（含手工备份与升级前备份）——
        // 那是用户在「数据安全」页明确点的，与"自动清理"是两件事，不共用类型白名单。
        if (Files.isRegularFile(file)) {
            try {
                Files.delete(file);
            } catch (IOException e) {
                throw new DbException("删除备份文件失败：" + e.getMessage(),
                        e);
            }
        }
        records.deleteById(recordId);
        audit.success(actor, AuditAction.BACKUP_DELETE, AuditLog.TargetType.DB, recordId,
                Map.of("file", record.fileName(), "type", record.backupType().dbValue()),
                Map.of("reason", reason == null || reason.isBlank() ? "用户手动删除" : reason.strip()));
        log.info("已手动删除备份：{}（原因：{}）", record.fileName(), reason);
    }

    /**
     * 备份目录里"没有登记记录"的文件。
     *
     * <p>只展示、不自动删除（§4.4）：孤儿文件可能是用户手工拷进来的备份，
     * 自动删掉就是删用户的命根子。界面把它们列出来，让用户自己决定。
     */
    public List<Path> orphanFiles() {
        if (!Files.isDirectory(backupDir)) {
            return List.of();
        }
        Set<String> known = new HashSet<>();
        records.findAll().forEach(record -> known.add(record.fileName()));
        try (java.util.stream.Stream<Path> stream = Files.list(backupDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".db"))
                    .filter(path -> !known.contains(path.getFileName().toString()))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            log.debug("读取备份目录失败：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 把孤儿文件登记成一条记录（用户主动"纳入管理"时）。
     *
     * <p><b>没通过校验的文件不允许被登记为可用</b>——这是 {@link DbSnapshot} 定下的底线：
     * "备份文件打不开"是最糟的发现时机。原实现虽然做了校验、日志里也写了"校验未通过"，
     * 但记录是用硬编码 {@code integrityOk=true} 的工厂造出来的，
     * 于是坏文件会以"可用"的身份出现在备份列表里，还会把"最近一次成功备份"的时间顶掉
     * （启动自动备份因此可能被跳过）。现在校验不过就直接拒绝并说明原因。
     */
    public BackupRecord adoptOrphan(Path file, BackupType type) {
        // R-P2-3：只认领真实路径位于备份目录内的孤儿文件——绝对路径、".." 穿越、
        // junction/symlink 逃逸在内容校验之前即被拒绝（与 deleteManually 同款真实路径比较）。
        Path canonicalFile = canonical(file);
        if (!canonicalFile.startsWith(canonical(backupDir))) {
            throw new com.billing.infra.BusinessException(
                    String.format("「%s」不在备份目录内，不能纳入管理。", file.getFileName()),
                    "请把文件放回备份目录后再试；备份目录外的文件不纳入备份台账。");
        }
        DbSnapshot.Verification verification = DbSnapshot.verify(file);
        if (!verification.integrityOk()) {
            throw new com.billing.infra.BusinessException(
                    String.format("「%s」不是一个可用的账本备份，无法纳入管理。",
                            file.getFileName()),
                    "原因：" + verification.message() + "。请确认这个文件是 Billing 生成的数据库副本。");
        }
        BackupRecord record = BackupRecord.valid(file.getFileName().toString(),
                file.toAbsolutePath().toString(), verification.sizeBytes(), sha256Of(file), type,
                "ADOPT", verification.schemaVersion(), appVersion, verification.txnCount(),
                countAccounts(), Formatters.now(), "由用户在数据安全页纳入管理");
        long id = records.insert(record);
        log.info("已把孤儿备份纳入管理：{}（校验通过）", file.getFileName());
        return record.withId(id);
    }

    // =====================================================================
    // 内部
    // =====================================================================

    private static int defaultKeep(BackupType type) {
        return switch (type) {
            case PRE_RESTORE -> 10;
            case PRE_OPERATION -> 20;
            default -> 30;
        };
    }

    private long countAccounts() {
        String countSql = "SELECT COUNT(*) FROM account";
        try (java.sql.PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             java.sql.ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (java.sql.SQLException e) {
            log.debug("读取账户数失败：{}", e.toString());
            return 0;
        }
    }

    private long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    /** 规范化路径：解析符号链接与 {@code ..}，让"是不是同一个文件"的判断可靠。 */
    private static Path canonical(Path path) {
        if (path == null) {
            return Path.of("");
        }
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    /** 文件指纹：用于判断"备份有没有被换过"；算不出来不影响备份可用性。 */
    private static String sha256Of(Path file) {
        try (java.io.InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder();
            for (byte value : digest.digest()) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (Exception e) {
            log.debug("计算备份指纹失败（不影响备份可用性）：{}", e.toString());
            return null;
        }
    }
}

package com.billing.backup;

import com.billing.app.AppVersion;
import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.BackupRecord;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.security.LedgerIdentity;
import com.billing.security.windows.IsolationException;
import com.billing.security.windows.WindowsSecurity;
import com.billing.security.windows.WindowsSecurityException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.billing.security.AccessContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 恢复数据库（SAFETY_RULES §4.3 的十步流程 + G-33 三重保护）。
 *
 * <h2>为什么恢复是"最后才敢做"的功能</h2>
 * 恢复会<b>整体替换</b>当前账本：操作前的一切（哪怕用户其实想保留）都会被覆盖。
 * 因此这里有全项目最严的三重保护：
 * <ol>
 *   <li><b>先快照</b>：把当前库复制成 {@code PRE_RESTORE} 备份——它失败则整个恢复中止；</li>
 *   <li><b>强确认</b>：界面要求用户手输「恢复」二字（见 {@link #CONFIRM_WORD}），
 *       不是点一下"确定"就过去；</li>
 *   <li><b>失败自动回滚</b>：任何一步失败，把改名后的旧库改回来，恢复操作前的状态。</li>
 * </ol>
 *
 * <h2>旧库是改名而不是删除</h2>
 * 当前库被改名为 {@code billing.db.replaced_<时间戳>}（{@code .replaced_} 前缀是刻意选的：
 * 它不会是 {@code .db} 结尾，因此<b>不会被备份清理逻辑扫到</b>，也不会被误当成一个可用备份）。
 * 恢复成功后它继续留在数据目录里，用户可以在数据安全页选择"回滚到操作前"（E-32）。
 *
 * <h2>恢复完成后需要重启程序</h2>
 * Windows 不允许替换（改名/删除）一个仍被打开的文件，而 SQLite 一直持有数据库句柄。
 * 因此恢复必须<b>先关闭连接</b>；关闭之后本进程就没有可用的数据库了。
 * 与其在运行期做一次高风险的"重建整套服务装配"，不如让用户重启一次——
 * 数据安全优先于少点一次鼠标。界面会在成功后弹出"请重新打开程序"。
 */
public final class RestoreService {

    private static final Logger log = LoggerFactory.getLogger(RestoreService.class);

    /** 强确认需要用户手动输入的词（G-33）。 */
    public static final String CONFIRM_WORD = "恢复";

    /** 被替换下来的旧库文件名前缀。 */
    public static final String REPLACED_PREFIX = "billing.db.replaced_";

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final BackupService backups;
    private final RestoreTarget target;
    private final WindowsSecurity security;
    private final String currentSid;
    private final LedgerIdentity currentIdentity;

    /** 兼容测试/旧装配：使用当前 Windows 用户，跳过 UUID 比对（仍做 owner SID 校验）。 */
    public RestoreService(BackupService backups, RestoreTarget target) {
        this(backups, target, WindowsSecurity.system(), null);
    }

    /** 生产装配：额外拿到当前账本 identity，用于拒绝“同用户但不同账本”的备份。 */
    public RestoreService(BackupService backups, RestoreTarget target, WindowsSecurity security,
                          LedgerIdentity currentIdentity) {
        this.backups = backups;
        this.target = target;
        this.security = security;
        this.currentSid = security.currentUserSid();
        this.currentIdentity = currentIdentity;
    }

    /**
     * 恢复时需要的"运行时配合"：关闭与重开数据库连接。
     *
     * <p>做成接口而不是直接依赖 {@code Database}，是为了让恢复流程可以在测试里完整跑一遍
     * （测试提供自己的实现），而不用去构造整个应用上下文。
     */
    public interface RestoreTarget {

        /** 当前使用的数据库文件。 */
        Path databaseFile();

        /** 关闭所有连接（恢复要独占文件）。 */
        void closeConnections();

        /**
         * 恢复完成后重新打开连接。
         *
         * <p>实现可以选择"什么都不做，让用户重启"——本项目的桌面端就是这么做的，
         * 因为运行期热替换整套服务装配的风险远大于让用户点一次重启。
         */
        void reopenConnections();
    }

    /** 恢复结果。 */
    public record RestoreResult(String backupFileName, String replacedFileName, long txnCount,
                                int schemaVersion, Path preRestoreSnapshot, List<String> steps) {

        public String describe() {
            return String.format("已从「%s」恢复：%d 笔账单、schema v%d。操作前的数据库已保留为 %s。",
                    backupFileName, txnCount, schemaVersion, replacedFileName);
        }
    }

    /** 恢复失败（已自动回滚）时抛出的异常携带的细节。 */
    public static class RestoreFailedException extends BusinessException {

        private static final long serialVersionUID = 1L;

        private final String failedStep;

        RestoreFailedException(String failedStep, String message, String suggestion) {
            super(message, suggestion);
            this.failedStep = failedStep;
        }

        /** 失败发生在哪一步（诊断用）。 */
        public String failedStep() {
            return failedStep;
        }
    }

    /**
     * 执行恢复。
     *
     * @param recordId     要恢复的备份记录
     * @param confirmation 用户输入的确认词，必须是「恢复」
     */
    public RestoreResult restore(AccessContext actor, long recordId, String confirmation) {
        // ① 强确认与来源校验（R-P2-5：requireValidRecord 含备份目录真实路径校验）
        requireConfirmed(confirmation);
        BackupRecord record = backups.requireValidRecord(recordId);
        return restoreFromFile(actor, Path.of(record.filePath()), record, record.appVersion());
    }

    /** 强确认词（G-33）：恢复与回滚共用。 */
    private void requireConfirmed(String confirmation) {
        if (confirmation == null || !CONFIRM_WORD.equals(confirmation.strip())) {
            throw new BusinessException(
                    String.format("恢复会替换当前账本，请输入「%s」两个字以确认。", CONFIRM_WORD),
                    "如果只是想看看现在有哪些备份，不需要确认。");
        }
    }

    /**
     * 备份必须属于当前 Windows 用户和当前账本。
     *
     * <p>仅校验路径/完整性不足以阻止“B 复制 A 的备份后恢复”：还要校验 NTFS owner、备份内部
     * 的 owner_sid 与 database_uuid。没有所有权标记的旧备份一律拒绝，要求走受控迁移。
     */
    private void requireOwnedBackup(Path backupFile) {
        try {
            DbSnapshot.Verification verification = DbSnapshot.verify(backupFile);
            if (!verification.integrityOk()) {
                throw new BusinessException("备份文件校验未通过：" + verification.message(),
                        "请换一份通过校验的备份。");
            }
            // requireIdentity 内部会校验文件 NTFS owner == 当前 SID；
            // 目录级 ACL 由启动守卫对生产用户根整树校验，此处不重复扫描。
            requireIdentity(backupFile, verification, "备份");
        } catch (IsolationException | WindowsSecurityException e) {
            throw new BusinessException("备份路径/ACL 不安全，拒绝恢复：" + e.getMessage(),
                    "请把备份放在当前用户 %LOCALAPPDATA%\\Billing\\backup 内，并确认 ACL 只允许当前用户。");
        }
    }

    /** 恢复前保留库（.replaced_）也必须属于当前用户/当前账本。 */
    private void requireOwnedReplaced(Path replacedFile, DbSnapshot.Verification verification) {
        try {
            requireIdentity(replacedFile, verification, "恢复前保留库");
        } catch (IsolationException | WindowsSecurityException e) {
            throw new BusinessException("恢复前保留库路径/ACL 不安全，拒绝回滚：" + e.getMessage(),
                    "请检查数据目录是否被替换为 junction/共享目录。");
        }
    }

    private void requireIdentity(Path file, DbSnapshot.Verification verification, String label) {
        if (verification.ownerSid() == null || verification.ownerSid().isBlank()
                || verification.databaseUuid() == null || verification.databaseUuid().isBlank()) {
            throw new BusinessException(label + "缺少账本所有权标记，拒绝使用。",
                    "旧版本备份需要先通过受控迁移流程绑定到当前 Windows 用户。");
        }
        if (!currentSid.equalsIgnoreCase(verification.ownerSid())) {
            throw new BusinessException(label + "属于另一个 Windows 用户（owner SID "
                    + verification.ownerSid() + "），拒绝使用。",
                    "请由该账本的 Windows 用户恢复，或使用受控迁移流程。");
        }
        if (currentIdentity != null
                && !currentIdentity.databaseUuid().equalsIgnoreCase(verification.databaseUuid())) {
            throw new BusinessException(label + "属于另一个 Billing 账本（UUID 不匹配），拒绝使用。",
                    "恢复只能使用当前账本的备份；跨账本导入需要独立的受控迁移流程。");
        }
        String fileOwner = security.inspect(file).ownerSid();
        if (fileOwner == null || !currentSid.equalsIgnoreCase(fileOwner)) {
            throw new BusinessException(label + "的文件 owner 不是当前 Windows 用户，拒绝使用。",
                    "请把文件复制到当前用户数据目录，或由当前用户重新生成备份。");
        }
    }

    /**
     * 恢复流程本体（R-P2-3 内聚化）：源文件由调用方完成各自的服务层路径验证后传入——
     * 普通恢复来自备份目录内的登记记录（requireValidRecord 校验），回滚来自数据目录的
     * {@code .replaced_} 残留（rollbackToReplaced 校验）。十步流程、PRE_RESTORE 快照、
     * 余额核对与失败自动回滚的语义保持不变。
     */
    private RestoreResult restoreFromFile(AccessContext actor, Path backupFile, BackupRecord record,
                                          String sourceAppVersion) {
        Path databaseFile = target.databaseFile();
        Path staging = RestoreState.staging(databaseFile);
        List<String> steps = new ArrayList<>();
        Path replaced = null;
        String replacedName = "";
        Path preRestoreFile = null;
        boolean closed = false;
        boolean replacedDone = false;

        // V6.0-A：先落状态再动文件。状态文件只含文件名与阶段，不含业务数据/凭据。
        RestoreState.write(databaseFile, RestoreState.Phase.PREPARING,
                staging.getFileName().toString(), "", record.fileName(), "开始恢复");

        try {
            // ②.5 所有权校验：备份必须属于当前 Windows 用户/当前账本；先校验再生成任何快照
            requireOwnedBackup(backupFile);

            // ③ PRE_RESTORE 快照：失败则中止（G-33 第 1 条）
            BackupRecord preRestore = backups.backup(actor,
                    com.billing.domain.BackupType.PRE_RESTORE, "RESTORE", "恢复前自动快照");
            steps.add("已生成恢复前快照 " + preRestore.fileName());
            preRestoreFile = Path.of(preRestore.filePath());

            // ④ staging：先复制到独立文件并在 staging 上完成全部校验，绝不先动主库。
            Files.deleteIfExists(staging);
            Files.copy(backupFile, staging, StandardCopyOption.REPLACE_EXISTING);
            DbSnapshot.Verification stagedVerification = DbSnapshot.verify(staging);
            requireUsableSchema(stagedVerification);
            BalanceCheck stagedBalance = checkBalances(staging);
            if (!stagedBalance.ok()) {
                throw new DbException("恢复暂存库的余额与流水不一致（差异 "
                        + stagedBalance.differenceCount() + " 个账户），可能不是一份完整的备份。");
            }
            RestoreState.write(databaseFile, RestoreState.Phase.STAGED,
                    staging.getFileName().toString(), "", record.fileName(), "staging 已校验");

            // 保留文件名必须唯一。同一秒内连续两次恢复会算出同一个名字，而回滚源可能正是
            // 上一次留下的 .replaced_，撞名会真丢数据，因此逐秒顺延。
            replaced = uniqueReplacedPath(databaseFile);
            replacedName = replaced.getFileName().toString();
            RestoreState.write(databaseFile, RestoreState.Phase.SWITCH_PENDING,
                    staging.getFileName().toString(), replacedName, record.fileName(), "准备切换");

            // ⑤ 关闭连接；⑥ 原库改名保留；⑦ staging 原子转正。
            target.closeConnections();
            closed = true;
            steps.add("已关闭数据库连接");

            Files.move(databaseFile, replaced, StandardCopyOption.REPLACE_EXISTING);
            replacedDone = true;
            deleteQuietly(walOf(databaseFile));
            deleteQuietly(shmOf(databaseFile));
            steps.add("当前数据库已保留为 " + replacedName);

            moveReplacing(staging, databaseFile);
            RestoreState.write(databaseFile, RestoreState.Phase.SWITCHED,
                    "", replacedName, record.fileName(), "新库已转正");
            steps.add("已切换为恢复暂存库");

            // ⑧ 在正式位置复核完整性、schema 与余额
            DbSnapshot.Verification verification = DbSnapshot.verify(databaseFile);
            requireUsableSchema(verification);
            BalanceCheck balance = checkBalances(databaseFile);
            if (!balance.ok()) {
                throw new DbException("恢复后的余额与流水不一致（差异 " + balance.differenceCount()
                        + " 个账户），可能不是一份完整的备份。");
            }
            steps.add(String.format("完整性检查通过（%d 笔账单、schema v%d）",
                    verification.txnCount(), verification.schemaVersion()));
            steps.add("余额一致性核对通过（" + balance.accountCount() + " 个账户）");

            // ⑩ 记录成功（写进恢复后的库，证明它可写）
            writeRestoreAudit(actor, databaseFile, record, sourceAppVersion, replacedName,
                    verification.txnCount());
            steps.add("已写入恢复记录");
            RestoreState.write(databaseFile, RestoreState.Phase.COMMITTED,
                    "", replacedName, record.fileName(), "恢复完成");

            // 交回控制权：实现方可以选择重开连接或让用户重启
            target.reopenConnections();
            RestoreState.clear(databaseFile);
            log.info("恢复完成：来自 {}，操作前数据库保留为 {}", record.fileName(), replacedName);
            return new RestoreResult(record.fileName(), replacedName, verification.txnCount(),
                    verification.schemaVersion(), preRestoreFile, steps);
        } catch (IOException | RuntimeException failure) {
            boolean rolledBack = rollbackToPrevious(databaseFile, replaced, replacedDone, closed,
                    steps, failure);
            deleteQuietly(staging);
            if (rolledBack) {
                RestoreState.clear(databaseFile);
            } else {
                RestoreState.write(databaseFile, RestoreState.Phase.RECOVERY_REQUIRED,
                        staging.getFileName().toString(), replacedName, record.fileName(),
                        "自动回滚失败：" + failure.getMessage());
            }
            throw new RestoreFailedException(steps.size() + "",
                    String.format("恢复失败，%s：%s",
                            rolledBack ? "已自动回到操作前的状态" : "自动回滚未完成，请勿继续使用",
                            failure.getMessage()),
                    rolledBack
                            ? String.format("操作前的数据库仍是可用的；恢复前快照为 %s。",
                                    preRestoreFile == null ? "（未生成）" : preRestoreFile.getFileName())
                            : "请保留数据目录，重启后按恢复指引处理或联系维护者。");
        }
    }

    /** staging 与正式库都必须通过完整性/可支持 schema 校验。 */
    private static void requireUsableSchema(DbSnapshot.Verification verification) {
        if (!verification.integrityOk()) {
            throw new DbException("恢复候选没有通过完整性检查：" + verification.message());
        }
        int schema = verification.schemaVersion();
        if (schema <= 0 || schema > AppVersion.SCHEMA_VERSION) {
            throw new DbException("恢复候选 schema v" + schema + " 不受当前程序支持（支持 ≤ v"
                    + AppVersion.SCHEMA_VERSION + "）。");
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException atomicUnsupported) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 失败回滚（③ 的第 3 条保护）。
     *
     * <p>顺序是"先删掉复制进来的半成品，再把旧库改回来"，然后重开连接——
     * 因此即使回滚本身也失败，用户手上的旧库文件始终还在（它是被改名，不是被覆盖）。
     */
    private boolean rollbackToPrevious(Path databaseFile, Path replaced, boolean replacedDone,
                                       boolean closed, List<String> steps, Throwable failure) {
        // 用 WARN 而不是 ERROR：恢复失败后自动回滚是<b>设计承诺的行为</b>，不是程序故障。
        // ERROR 级日志是给"我们没能处理的问题"留的——把它用在预期路径上，
        // 会让 error.log 失去"打开它一定有真问题"这个价值。
        log.warn("恢复失败，已开始自动回滚：{}", failure.toString(), failure);
        boolean rolledBack = true;
        try {
            if (replacedDone) {
                Files.deleteIfExists(databaseFile);
                deleteQuietly(walOf(databaseFile));
                deleteQuietly(shmOf(databaseFile));
                Files.move(replaced, databaseFile, StandardCopyOption.REPLACE_EXISTING);
                steps.add("已把操作前的数据库改回原位");
            }
        } catch (IOException rollbackFailure) {
            rolledBack = false;
            log.error("回滚时移动文件失败（旧库仍在 {}）：{}", replaced, rollbackFailure.toString(),
                    rollbackFailure);
            steps.add("回滚移动文件失败，旧库仍在 " + replaced);
        }
        if (closed) {
            try {
                target.reopenConnections();
            } catch (RuntimeException reopenFailure) {
                log.error("回滚后重新打开数据库失败：{}", reopenFailure.toString());
            }
        }
        if (rolledBack && replacedDone && !Files.isRegularFile(databaseFile)) {
            rolledBack = false;
            log.error("回滚后主库仍不存在，需要人工恢复");
        }
        try {
            backups.requireRecord(-1L);
        } catch (RuntimeException ignored) {
            // 仅用于确认服务仍可用；失败无影响
        }
        return rolledBack;
    }

    /**
     * 生成一个不冲突的"保留文件"路径（{@code billing.db.replaced_<时间戳>}）。
     *
     * <p>时间戳精确到秒，而"恢复完立刻回滚"是完全正常的用户操作——两者在同一秒内发生时
     * 会算出同一个文件名。这里逐秒顺延直到找到空位，与备份文件名的处理同一原则。
     */
    private static Path uniqueReplacedPath(Path databaseFile) {
        LocalDateTime stamp = LocalDateTime.now();
        for (int attempt = 0; attempt < 120; attempt++) {
            Path candidate = databaseFile.resolveSibling(REPLACED_PREFIX + stamp.format(STAMP));
            if (!Files.exists(candidate)) {
                return candidate;
            }
            stamp = stamp.plusSeconds(1);
        }
        throw new DbException("无法为「恢复前保留」的数据库生成唯一文件名，请先清理数据目录里的 .replaced_ 文件。");
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // WAL/SHM 删不掉不影响正确性（它们会随新库重新生成）
        }
    }

    /** 规范化路径：解析符号链接与 {@code ..}，让"是不是同一个目录"的判断可靠。 */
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

    private static Path walOf(Path databaseFile) {
        return databaseFile.resolveSibling(databaseFile.getFileName() + "-wal");
    }

    private static Path shmOf(Path databaseFile) {
        return databaseFile.resolveSibling(databaseFile.getFileName() + "-shm");
    }

    // =====================================================================
    // 恢复后的核对
    // =====================================================================

    /** 余额一致性核对结果。 */
    public record BalanceCheck(boolean ok, int accountCount, int differenceCount, String message) {
    }

    /**
     * 在恢复后的库上核对"缓存余额 == 流水重算余额"。
     *
     * <p>用独立连接（不经过应用的服务装配）：恢复刚完成时本进程的装配还没有指向新库，
     * 而且这个检查必须能独立跑——它的价值恰恰在于不信任任何既有状态。
     */
    private BalanceCheck checkBalances(Path databaseFile) {
        String querySql = "SELECT COUNT(*) FROM v_account_ledger_balance WHERE discrepancy_minor <> 0";
        String countSql = "SELECT COUNT(*) FROM account";
        try (ConnectionManager temp = ConnectionManager.open(databaseFile)) {
            int accounts;
            try (java.sql.PreparedStatement ps = temp.writeConnection().prepareStatement(countSql);
                 java.sql.ResultSet rs = ps.executeQuery()) {
                accounts = rs.next() ? rs.getInt(1) : 0;
            }
            int differences;
            try (java.sql.PreparedStatement ps = temp.writeConnection().prepareStatement(querySql);
                 java.sql.ResultSet rs = ps.executeQuery()) {
                differences = rs.next() ? rs.getInt(1) : 0;
            }
            return new BalanceCheck(differences == 0, accounts, differences,
                    differences == 0 ? "余额一致" : "有 " + differences + " 个账户的余额与流水不一致");
        } catch (java.sql.SQLException e) {
            throw new DbException("核对恢复后的余额失败：" + e.getMessage(), e);
        }
    }

    /**
     * 把"这次恢复"写进恢复后的库（同时验证新库可写）。
     *
     * <p>审计使用入口授权的同一个 {@code actor}（R-P1-2）：即使恢复后的库里该身份记录
     * 处于别的时间点状态，operator 也只保留实际执行操作的 identityId，不从恢复后的库
     * 重新推断，也不读当前 SecuritySession。app_version 按来源取值：登记备份用备份时的
     * 版本，回滚来源用当前应用版本——与内聚化之前的行为逐字段一致。
     */
    private void writeRestoreAudit(AccessContext actor, Path databaseFile, BackupRecord record,
                                   String sourceAppVersion, String replacedName, long txnCount) {
        try (ConnectionManager temp = ConnectionManager.open(databaseFile)) {
            com.billing.service.AuditService tempAudit = new com.billing.service.AuditService(
                    new com.billing.repository.AuditLogRepository(temp),
                    new com.billing.db.TxManager(temp),
                    sourceAppVersion == null ? "unknown" : sourceAppVersion);
            tempAudit.success(actor, AuditAction.RESTORE, AuditLog.TargetType.DB, null,
                    Map.of("source", record.fileName(), "replaced", replacedName),
                    Map.of("txnCount", txnCount, "restoredAt", Formatters.toDb(Formatters.now())));
        }
    }

    // =====================================================================
    // 残留检测与"回滚到操作前"（E-32）
    // =====================================================================

    /**
     * 找出数据目录里被替换下来的旧库。
     *
     * <p>正常情况下一份就够（最近一次恢复留下的）；存在多份说明恢复做过多次，
     * 界面按时间倒序列出来让用户选一次要回滚到哪一份。
     */
    public List<Path> findReplacedResidue() {
        Path dir = target.databaseFile().getParent();
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of();
        }
        try (java.util.stream.Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(REPLACED_PREFIX))
                    .sorted(Comparator.comparing((Path path) -> path.getFileName().toString())
                            .reversed())
                    .toList();
        } catch (IOException e) {
            log.debug("读取数据目录失败：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 启动时的残留检测（E-32）。
     *
     * <p>有残留只提示、不自动处理：它可能是用户唯一还能用的那份数据，
     * 自动删掉或自动回滚都是替用户做重大决定。
     */
    public Optional<String> detectResidueNotice() {
        List<Path> residue = findReplacedResidue();
        if (residue.isEmpty()) {
            return Optional.empty();
        }
        Path newest = residue.get(0);
        return Optional.of(String.format(
                "数据目录里存在 %d 份「恢复前保留」的数据库（最近一份：%s）。%n"
                        + "如果你对上一次恢复的结果不满意，可以在「数据安全」页把程序回滚到恢复之前的样子。",
                residue.size(), newest.getFileName()));
    }

    /**
     * 回滚到"恢复之前"：把最近一份 {@code .replaced_} 文件换回数据库位置。
     *
     * <p>它本身也是一次替换操作，因此同样先快照、同样失败自动回滚——回滚流程用的就是
     * 恢复流程，没有第二套实现。R-P2-3 内聚化后：来源不再借道 {@code adoptOrphan} 登记
     * 临时备份记录，而是在此独立验证（数据目录 + 前缀匹配 + 内容预校验）后直接进入恢复
     * 流程；原 finally 的临时登记清理随借道机制一并移除（不再产生临时记录行，也不再有
     * 配套的"临时登记"BACKUP_DELETE 审计行；回滚本体的审计 = PRE_RESTORE 行 + RESTORE 行）。
     */
    public RestoreResult rollbackToReplaced(AccessContext actor, String replacedFileName, String confirmation) {
        List<Path> residue = findReplacedResidue();
        Path source = residue.stream()
                .filter(path -> path.getFileName().toString().equals(replacedFileName))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        String.format("找不到「%s」这份保留的数据库。", replacedFileName),
                        "请刷新列表后重试。"));
        // R-P2-3 复核补充：残留来源的真实路径必须位于授权数据目录内——前缀与精确名匹配
        // 不能代替真实路径校验（数据目录内的符号链接/junction 在有特权的机器上可指向目录外；
        // 拒绝分支在本测试环境不可构造，转人工实机验收）。
        Path canonicalSource = canonical(source);
        if (!canonicalSource.getParent().equals(canonical(target.databaseFile().getParent()))) {
            throw new BusinessException(
                    String.format("「%s」的真实路径不在数据目录内，拒绝回滚。", source.getFileName()),
                    "请检查数据目录中是否存在指向外部的链接文件。");
        }
        // 来源独立验证：内容预校验，保持"坏残留先拒绝"的现行行为（先于强确认检查）
        DbSnapshot.Verification sourceVerification = DbSnapshot.verify(source);
        if (!sourceVerification.integrityOk()) {
            throw new BusinessException(
                    String.format("「%s」不是一个可用的账本数据库，无法用于回滚。", source.getFileName()),
                    "原因：" + sourceVerification.message() + "。");
        }
        requireOwnedReplaced(source, sourceVerification);
        requireConfirmed(confirmation);
        // 来源元数据仅在内存中构造（不登记），供流程的审计与结果文案使用；app_version 取
        // 当前应用版本——与内聚化之前 adoptOrphan 构造的临时记录逐字段一致。
        BackupRecord sourceRecord = BackupRecord.valid(source.getFileName().toString(),
                source.toAbsolutePath().toString(), sourceVerification.sizeBytes(), null,
                com.billing.domain.BackupType.PRE_RESTORE, "ROLLBACK",
                sourceVerification.schemaVersion(), backups.appVersion(),
                sourceVerification.txnCount(), 0, Formatters.now(), "回滚到操作前的来源（不登记）");
        return restoreFromFile(actor, source, sourceRecord, backups.appVersion());
    }
}

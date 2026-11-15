package com.billing.ui.viewmodel;

import com.billing.backup.BackupService;
import com.billing.backup.RestoreService;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupStatus;
import com.billing.domain.BackupType;
import com.billing.infra.Formatters;
import com.billing.service.AccountService;
import com.billing.service.SettingService;
import com.billing.service.PrivilegedOperationsService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.AccessContext;
import com.billing.security.SecuritySession;
import java.nio.file.Path;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 数据安全页视图模型（P-20）。
 *
 * <p>页面上的每件事都围绕一个问题："万一数据没了，我能回到什么时候？"
 * 因此这里暴露的是：备份清单（含是否还可用的<b>现场核对</b>结果）、孤儿文件、
 * 恢复前的强确认、以及恢复失败后的残留回滚。
 *
 * <p>两个刻意的界面规则放在视图模型里（可以被测试守住）：
 * <ul>
 *   <li>只有 {@code VALID} 的备份能恢复，其余置灰并给出原因；</li>
 *   <li>清理与恢复这类不可逆动作必须带上"要删/要恢复的是哪一份"的具体描述，
 *       而不是一句"确定吗"。</li>
 * </ul>
 */
public final class DataSafetyViewModel {

    /** 备份列表的一行。 */
    public record BackupRow(long id, String fileName, String typeLabel, String createdText,
                            String sizeText, int schemaVersion, long txnCount, String statusLabel,
                            boolean canRestore, String note, boolean manual) {
    }

    /** 数据状态概览。 */
    public record StatusSummary(String dataLocation, String databaseText, String backupText,
                               String orphanText, String residueText) {
    }

    private final BackupService backupService;
    private final RestoreService restoreService;
    private final AccountService accountService;
    private final SettingService settings;
    private final Path dataDir;
    private final Path backupDir;
    private final PrivilegedOperationsService privilegedOperations;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<BackupRow> backups = FXCollections.observableArrayList();
    private final ObservableList<String> orphans = FXCollections.observableArrayList();
    private final ObservableList<String> residues = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper statusText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper backupSummary = new ReadOnlyStringWrapper("");

    public DataSafetyViewModel(BackupService backupService, RestoreService restoreService,
                               AccountService accountService, SettingService settings,
                               Path dataDir, Path backupDir) {
        this.backupService = backupService;
        this.restoreService = restoreService;
        this.accountService = accountService;
        this.settings = settings;
        this.dataDir = dataDir;
        this.backupDir = backupDir;
        this.privilegedOperations = null;
        this.familyFinance = null;
        this.session = null;
    }

    public DataSafetyViewModel(BackupService backupService, RestoreService restoreService,
            AccountService accountService, SettingService settings, Path dataDir, Path backupDir,
            PrivilegedOperationsService privilegedOperations, FamilyFinanceService familyFinance,
            SecuritySession session) {
        this.backupService = backupService;
        this.restoreService = restoreService;
        this.accountService = accountService;
        this.settings = settings;
        this.dataDir = dataDir;
        this.backupDir = backupDir;
        this.privilegedOperations = privilegedOperations;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<BackupRow> backups() {
        return backups;
    }

    public ObservableList<String> orphans() {
        return orphans;
    }

    public ObservableList<String> residues() {
        return residues;
    }

    public ReadOnlyStringProperty statusTextProperty() {
        return statusText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty backupSummaryProperty() {
        return backupSummary.getReadOnlyProperty();
    }

    public Path backupDir() {
        return backupDir;
    }

    public Path dataDir() {
        return dataDir;
    }

    /** 刷新：列表、孤儿、残留、状态文案一次取齐。 */
    public void reload() {
        // 可在后台任务线程调用（备份/体检完成后的联动刷新）：数据库查询留在当前线程，
        // JavaFX 可观察集合与属性的全部变更调度回 FX 线程（D1：修复后台线程改 UI 崩溃）。
        List<BackupRecord> records = backupService.list();
        List<BackupRow> rows = records.stream().map(DataSafetyViewModel::toRow).toList();
        List<String> orphanNames = backupService.orphanFiles().stream()
                .map(path -> path.getFileName().toString()).toList();
        List<String> residueNames = restoreService.findReplacedResidue().stream()
                .map(path -> path.getFileName().toString()).toList();
        String status = String.format("数据库位置：%s", dataDir.resolve("billing.db"));
        long valid = records.stream().filter(BackupRecord::canRestore).count();
        long missing = records.stream().filter(record -> record.status() == BackupStatus.MISSING)
                .count();
        long broken = records.stream().filter(record -> record.status() == BackupStatus.CORRUPT)
                .count();
        String summary = String.format("共 %d 份备份，可用 %d 份%s%s",
                records.size(), valid,
                missing == 0 ? "" : String.format("，%d 份文件缺失", missing),
                broken == 0 ? "" : String.format("，%d 份已损坏", broken));
        javafx.application.Platform.runLater(() -> {
            backups.setAll(rows);
            orphans.setAll(orphanNames);
            residues.setAll(residueNames);
            statusText.set(status);
            backupSummary.set(summary);
        });
    }

    /** 身份切换或无权访问时，立即清除上一身份留在页面上的备份信息。 */
    public void clearSensitiveData() {
        backups.clear();
        orphans.clear();
        residues.clear();
        statusText.set("");
        backupSummary.set("仅家庭管理员可查看备份与恢复信息。");
    }

    /** 立即备份。 */
    public String backupNow(AccessContext actor, String note) {
        String cleanNote = note == null || note.isBlank() ? "手动备份" : note.strip();
        BackupRecord record = privilegedOperations == null
                ? backupService.backup(null, BackupType.MANUAL, "MANUAL", cleanNote)
                : privilegedOperations.createBackup(actor, cleanNote);
        reload();
        return String.format("已生成备份 %s（%s，%d 笔账单）", record.fileName(),
                record.fileSizeText(), record.txnCount());
    }

    /** 全部体检一遍。 */
    public String verifyAll(AccessContext actor) {
        int valid = privilegedOperations == null ? backupService.verifyAll(null)
                : privilegedOperations.verifyBackups(actor);
        reload();
        return String.format("体检完成：%d 份备份可用", valid);
    }

    /** 按保留策略清理。 */
    public String cleanup(AccessContext actor) {
        BackupService.CleanupResult result = privilegedOperations == null ? backupService.cleanup(null)
                : privilegedOperations.cleanupBackups(actor);
        reload();
        return result.describe();
    }

    /** 手动删除一份备份（界面会先做强确认）。 */
    public String deleteBackup(AccessContext actor, long recordId, String reason) {
        BackupRecord record = backupService.requireRecord(recordId)
                .orElseThrow(() -> new com.billing.infra.BusinessException(
                        "找不到这条备份记录。", "请刷新列表后重试。"));
        if (privilegedOperations == null) backupService.deleteManually(null, recordId, reason);
        else privilegedOperations.deleteBackup(actor, recordId, reason);
        reload();
        return String.format("已删除备份 %s", record.fileName());
    }

    /** 把孤儿文件纳入管理。 */
    public String adoptOrphan(AccessContext actor, String fileName, BackupType type) {
        Path file = backupDir.resolve(fileName);
        BackupRecord record = privilegedOperations == null ? backupService.adoptOrphan(file, type)
                : privilegedOperations.adoptBackup(actor, file, type);
        reload();
        return String.format("已把 %s 纳入管理（%s）", record.fileName(),
                record.canRestore() ? "校验通过" : "校验未通过");
    }

    /**
     * 恢复前的"影响说明"（强确认对话框里显示）。
     *
     * <p>必须写清"回到哪个时间点、会少掉多少笔账"，而不是"确定要恢复吗"——
     * 用户需要在动手前知道代价。
     */
    public String describeRestoreImpact(long recordId) {
        BackupRecord record = backupService.requireRecord(recordId)
                .orElseThrow(() -> new com.billing.infra.BusinessException(
                        "找不到这条备份记录。", "请刷新列表后重试。"));
        long current = familyFinance == null ? accountService.list().size()
                : familyFinance.accounts(session.requireCurrent(), false).size();
        return String.format("""
                即将用这份备份替换当前账本：

                · 备份时间：%s
                · 备份内容：%d 笔账单、%d 个账户、schema v%d
                · 当前账本：%d 个账户
                · 当前账本会被保留为 %s（可回滚）

                恢复之后需要重新打开程序。""",
                Formatters.toDisplay(record.createdAt()), record.txnCount(), record.accountCount(),
                record.schemaVersion(), current, RestoreService.REPLACED_PREFIX + "<时间戳>");
    }

    /**
     * 执行恢复。
     *
     * @param confirmation 用户手输的确认词，必须是「恢复」
     */
    public RestoreService.RestoreResult restore(AccessContext actor, long recordId, String confirmation) {
        RestoreService.RestoreResult result = privilegedOperations == null
                ? restoreService.restore(null, recordId, confirmation)
                : privilegedOperations.restore(actor, recordId, confirmation);
        // 恢复会关闭当前数据库连接（Windows 无法在持有句柄时替换文件），
        // 这里不能再 reload：否则用户会在恢复成功后看到“数据库连接已关闭”的假失败。
        return result;
    }

    /** 回滚到"上一次恢复之前"（E-32）。 */
    public RestoreService.RestoreResult rollbackToReplaced(AccessContext actor,
                                                           String replacedFileName,
                                                           String confirmation) {
        return privilegedOperations == null
                ? restoreService.rollbackToReplaced(null, replacedFileName, confirmation)
                : privilegedOperations.rollbackRestore(actor, replacedFileName,
                        confirmation);
    }

    /** 保留策略的当前配置文案。 */
    public String retentionSummary() {
        return String.format("自动清理策略：每日/启动备份保留 %d 份，操作前快照 %d 份，恢复前快照 %d 份；"
                        + "手工备份与升级前备份永不自动清理。",
                settings.getInt("backup.keep.auto", 30),
                settings.getInt("backup.keep.preop", 20),
                settings.getInt("backup.keep.prerestore", 10));
    }

    /** 是否开启了每日自动备份。 */
    public boolean dailyBackupEnabled() {
        return settings.getBoolean("backup.daily.enabled", true);
    }

    public void setDailyBackupEnabled(AccessContext actor, boolean enabled) {
        // AUDIT-BACKUP-SETTING-P2（发现 B）+ R-P2-6 D2：家庭模式必须走特权入口
        // （admin + 二次验证 + 审计归属），actor 由调用方在发起时捕获并显式传入，
        // 不得在后台出队时重新获取当前身份；遗留无服务分支仅测试可达，审计归 local。
        if (privilegedOperations == null) {
            settings.setBoolean(null, "backup.daily.enabled", enabled);
        } else {
            privilegedOperations.setDailyBackupEnabled(actor, enabled);
        }
    }

    private static BackupRow toRow(BackupRecord record) {
        return new BackupRow(record.id(), record.fileName(), record.backupType().label(),
                Formatters.toDisplay(record.createdAt()), record.fileSizeText(),
                record.schemaVersion(), record.txnCount(), record.status().label(),
                record.canRestore(), record.note() == null ? "" : record.note(),
                record.backupType() == BackupType.MANUAL);
    }
}

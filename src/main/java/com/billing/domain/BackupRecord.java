package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 备份记录（对应表 {@code backup_record}）。
 *
 * <p>记录与文件是一对可能失配的东西：文件可能被用户在资源管理器里删掉，也可能被拷到别处。
 * 因此 {@link #fileExists} 之类的判断必须<b>每次读列表时重新做</b>，而不是信任数据库里的
 * {@code status}——"备份列表里显示可用、真去恢复时发现文件没了"是最伤信任的一种体验。
 *
 * <p>{@code txnCount} 与 {@code schemaVersion} 是恢复前最重要的两条信息：
 * 前者告诉用户"回到那个时间点会少掉多少笔账"，后者决定恢复后要不要跑迁移。
 */
public record BackupRecord(
        Long id,
        String fileName,
        String filePath,
        long fileSize,
        String sha256,
        BackupType backupType,
        String triggerAction,
        int schemaVersion,
        String appVersion,
        long txnCount,
        long accountCount,
        boolean integrityOk,
        LocalDateTime verifiedAt,
        BackupStatus status,
        String note,
        LocalDateTime createdAt) {

    public BackupRecord {
        Objects.requireNonNull(fileName, "备份文件名不能为空");
        Objects.requireNonNull(backupType, "备份类型不能为空");
        Objects.requireNonNull(status, "备份状态不能为空");
    }

    /** 新建一条"刚生成、已校验通过"的记录。 */
    public static BackupRecord valid(String fileName, String filePath, long fileSize, String sha256,
                                     BackupType type, String triggerAction, int schemaVersion,
                                     String appVersion, long txnCount, long accountCount,
                                     LocalDateTime verifiedAt, String note) {
        return new BackupRecord(null, fileName, filePath, fileSize, sha256, type, triggerAction,
                schemaVersion, appVersion, txnCount, accountCount, true, verifiedAt,
                BackupStatus.VALID, note, null);
    }

    public static BackupRecord failed(String fileName, String filePath, BackupType type,
                                      String triggerAction, String note) {
        return new BackupRecord(null, fileName, filePath, 0, null, type, triggerAction, 0, null,
                0, 0, false, null, BackupStatus.FAILED, note, null);
    }

    public boolean canRestore() {
        return status.canRestore();
    }

    /** 文件大小的人类可读形式（界面显示）。 */
    public String fileSizeText() {
        if (fileSize <= 0) {
            return "—";
        }
        if (fileSize < 1024) {
            return fileSize + " B";
        }
        if (fileSize < 1024 * 1024) {
            return String.format("%.1f KB", fileSize / 1024.0);
        }
        return String.format("%.1f MB", fileSize / (1024.0 * 1024.0));
    }

    /** 恢复这条备份意味着什么（强确认对话框里显示）。 */
    public String describeRestoreImpact() {
        return String.format("备份时间：%s；包含 %d 笔账单、%d 个账户；schema v%d",
                com.billing.infra.Formatters.toDisplay(createdAt), txnCount, accountCount,
                schemaVersion);
    }

    public BackupRecord withStatus(BackupStatus newStatus) {
        return new BackupRecord(id, fileName, filePath, fileSize, sha256, backupType, triggerAction,
                schemaVersion, appVersion, txnCount, accountCount, integrityOk, verifiedAt,
                newStatus, note, createdAt);
    }

    public BackupRecord withVerification(boolean ok, long size, int schema, long txns, long accounts,
                                         LocalDateTime verifiedAt) {
        return new BackupRecord(id, fileName, filePath, size, sha256, backupType, triggerAction,
                schema, appVersion, txns, accounts, ok, verifiedAt,
                ok ? BackupStatus.VALID : BackupStatus.CORRUPT, note, createdAt);
    }

    /** 迁移后只替换绝对路径；文件名、指纹与其它元数据保持不变。 */
    public BackupRecord withFilePath(String newFilePath) {
        return new BackupRecord(id, fileName, newFilePath, fileSize, sha256, backupType,
                triggerAction, schemaVersion, appVersion, txnCount, accountCount, integrityOk,
                verifiedAt, status, note, createdAt);
    }

    public BackupRecord withId(long newId) {
        return new BackupRecord(newId, fileName, filePath, fileSize, sha256, backupType,
                triggerAction, schemaVersion, appVersion, txnCount, accountCount, integrityOk,
                verifiedAt, status, note, createdAt);
    }
}

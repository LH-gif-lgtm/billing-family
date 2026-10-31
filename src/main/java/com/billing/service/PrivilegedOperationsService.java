package com.billing.service;

import com.billing.backup.BackupService;
import com.billing.backup.RestoreService;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.domain.ImportPreview;
import com.billing.domain.AuditLog;
import com.billing.domain.PageResult;
import com.billing.security.AccessContext;
import com.billing.security.AuthenticationService;
import java.nio.file.Path;

/** High-risk operations boundary: admin role and recent credential verification are mandatory. */
public final class PrivilegedOperationsService {
    private final AuthenticationService authentication;
    private final BackupService backups;
    private final RestoreService restore;
    private final ImportService imports;
    private final SettingService settings;
    private final AuditService audit;

    public PrivilegedOperationsService(AuthenticationService authentication, BackupService backups,
            RestoreService restore, ImportService imports, SettingService settings,
            AuditService audit) {
        this.authentication = authentication;
        this.backups = backups;
        this.restore = restore;
        this.imports = imports;
        this.settings = settings;
        this.audit = audit;
    }

    public BackupRecord createBackup(AccessContext actor, String note) {
        authorize(actor);
        return backups.backup(actor, BackupType.MANUAL, "FAMILY_ADMIN", note);
    }

    public RestoreService.RestoreResult restore(AccessContext actor, long recordId,
            String confirmation) {
        authorize(actor);
        return restore.restore(actor, recordId, confirmation);
    }

    public RestoreService.RestoreResult rollbackRestore(AccessContext actor,
            String replacedFileName, String confirmation) {
        authorize(actor);
        return restore.rollbackToReplaced(actor, replacedFileName, confirmation);
    }

    public int verifyBackups(AccessContext actor) {
        authorize(actor);
        return backups.verifyAll(actor);
    }

    public BackupService.CleanupResult cleanupBackups(AccessContext actor) {
        authorize(actor);
        return backups.cleanup(actor);
    }

    public void deleteBackup(AccessContext actor, long recordId, String reason) {
        authorize(actor);
        backups.deleteManually(actor, recordId, reason);
    }

    public BackupRecord adoptBackup(AccessContext actor, Path file, BackupType type) {
        authorize(actor);
        return backups.adoptOrphan(file, type);
    }

    public ImportService.ImportResult executeImport(AccessContext actor, ImportPreview preview,
            Long profileId) {
        authorize(actor);
        return imports.execute(actor, preview, profileId);
    }

    public ImportService.RevertResult undoImport(AccessContext actor, long batchId, String reason) {
        authorize(actor);
        return imports.undoBatch(actor, batchId, reason);
    }

    public void setDailyBackupEnabled(AccessContext actor, boolean enabled) {
        authorize(actor);
        // R-P2-4：把已通过 authorize() 的同一个 actor 传入 SettingService——
        // SETTING_UPDATE 行归属实际管理员，不从当前会话重新推断。
        settings.setBoolean(actor, "backup.daily.enabled", enabled);
    }

    public PageResult<AuditLog> auditLogs(AccessContext actor, int page, int pageSize) {
        authentication.requireActiveSession(actor);
        authentication.requireAdmin(actor);
        return audit.query(null, null, null, null, null, page, pageSize);
    }

    private void authorize(AccessContext actor) {
        authentication.requireActiveSession(actor);
        authentication.requireAdmin(actor);
        authentication.requireRecentVerification(actor);
    }
}

package com.billing.service;

import com.billing.backup.BackupService;
import com.billing.backup.RestoreService;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.domain.ImportPreview;
import com.billing.security.AccessContext;
import com.billing.security.AuthenticationService;

/** High-risk operations boundary: admin role and recent credential verification are mandatory. */
public final class PrivilegedOperationsService {
    private final AuthenticationService authentication;
    private final BackupService backups;
    private final RestoreService restore;
    private final ImportService imports;

    public PrivilegedOperationsService(AuthenticationService authentication, BackupService backups,
            RestoreService restore, ImportService imports) {
        this.authentication = authentication;
        this.backups = backups;
        this.restore = restore;
        this.imports = imports;
    }

    public BackupRecord createBackup(AccessContext actor, String note) {
        authorize(actor);
        return backups.backup(BackupType.MANUAL, "FAMILY_ADMIN", note);
    }

    public RestoreService.RestoreResult restore(AccessContext actor, long recordId,
            String confirmation) {
        authorize(actor);
        return restore.restore(recordId, confirmation);
    }

    public ImportService.ImportResult executeImport(AccessContext actor, ImportPreview preview,
            Long profileId) {
        authorize(actor);
        return imports.execute(preview, profileId);
    }

    public ImportService.RevertResult undoImport(AccessContext actor, long batchId, String reason) {
        authorize(actor);
        return imports.undoBatch(batchId, reason);
    }

    private void authorize(AccessContext actor) {
        authentication.requireActiveSession(actor);
        authentication.requireAdmin(actor);
        authentication.requireRecentVerification(actor);
    }
}

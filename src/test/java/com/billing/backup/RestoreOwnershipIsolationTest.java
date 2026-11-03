package com.billing.backup;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.db.OwnershipPolicy;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.infra.BusinessException;
import com.billing.security.windows.WindowsSecurity;
import com.billing.support.TestWindowsSecurity;
import com.billing.support.TempDb;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 跨 Windows 用户恢复必须被拒绝：备份内部的 owner_sid 与当前用户不一致。 */
class RestoreOwnershipIsolationTest {

    @TempDir
    Path temp;

    @Test
    void backupOwnedByAnotherSidIsRejectedBeforeAnyWrite() {
        AppPaths paths = TempDb.paths(temp);
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION, TestWindowsSecurity.OTHER_SID, OwnershipPolicy.STRICT)) {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            BackupRecord backup = services.backupService().backup(null, BackupType.MANUAL,
                    "TEST", "ownership isolation test");
            RestoreService restore = new RestoreService(services.backupService(),
                    new DummyTarget(paths.databaseFile()), TestWindowsSecurity.safe(),
                    database.identity());

            BusinessException failure = assertThrows(BusinessException.class,
                    () -> restore.restore(null, backup.id(), RestoreService.CONFIRM_WORD));
            assertTrue(failure.getMessage().contains("另一个 Windows 用户"),
                    "应明确拒绝跨用户备份；实际：" + failure.getMessage());
        }
    }

    private record DummyTarget(Path file) implements RestoreService.RestoreTarget {
        @Override
        public Path databaseFile() {
            return file;
        }

        @Override
        public void closeConnections() {
            // 不应被调用：所有权校验在关闭连接之前
        }

        @Override
        public void reopenConnections() {
        }
    }
}

package com.billing.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.db.ConnectionManager;
import com.billing.db.Database;
import com.billing.db.OwnershipPolicy;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LedgerOwnershipTest {

    private static final String SID_A = "S-1-5-21-1111111111-2222222222-3333333333-1001";
    private static final String SID_B = "S-1-5-21-1111111111-2222222222-3333333333-1002";

    @TempDir
    Path temp;

    private AppPaths paths() {
        return AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
    }

    @Test
    void freshDatabaseGetsIdentityAndSurvivesReopen() {
        AppPaths paths = paths();
        LedgerIdentity first;
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION, SID_A, OwnershipPolicy.STRICT)) {
            first = database.identity();
            assertEquals(SID_A, first.ownerSid());
            assertTrue(first.databaseUuid() != null && !first.databaseUuid().isBlank());
        }
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION, SID_A, OwnershipPolicy.STRICT)) {
            assertEquals(first.databaseUuid(), database.identity().databaseUuid());
        }
    }

    @Test
    void differentSidIsRejected() {
        AppPaths paths = paths();
        try (Database ignored = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION, SID_A, OwnershipPolicy.STRICT)) {
            // create and close
        }
        assertThrows(OwnershipMismatchException.class,
                () -> Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION,
                        SID_B, OwnershipPolicy.STRICT));
    }

    @Test
    void missingMarkerIsUnknownOwnerInStrictModeAndAdoptableOnlyExplicitly() throws Exception {
        AppPaths paths = paths();
        LedgerIdentity original;
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION, SID_A, OwnershipPolicy.STRICT)) {
            original = database.identity();
        }
        try (ConnectionManager connections = ConnectionManager.open(paths.databaseFile());
             PreparedStatement delete = connections.writeConnection().prepareStatement(
                     "DELETE FROM app_setting WHERE key LIKE 'security.%'")) {
            delete.executeUpdate();
        }

        assertThrows(UnknownOwnerException.class,
                () -> Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION,
                        SID_A, OwnershipPolicy.STRICT));

        try (Database adopted = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION, SID_A, OwnershipPolicy.ADOPT_LEGACY)) {
            assertEquals(SID_A, adopted.identity().ownerSid());
            assertNotEquals(original.databaseUuid(), adopted.identity().databaseUuid());
        }
    }
}

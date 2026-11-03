package com.billing.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 生产布局（每用户 LocalAppData）与 data.dir 边界。 */
class AppPathsProductionTest {

    @TempDir
    Path temp;

    @Test
    void productionLayoutIsUnderLocalAppDataBillingAndNotInstallDir() {
        Path local = temp.resolve("local");
        Path install = temp.resolve("install");
        AppPaths paths = AppPaths.resolveForUser(local, install);

        Path root = local.resolve("Billing");
        assertEquals(root, paths.userRoot());
        assertEquals(root.resolve("data"), paths.dataDir());
        assertEquals(root.resolve("backup"), paths.backupDir());
        assertEquals(root.resolve("export"), paths.exportDir());
        assertEquals(root.resolve("logs"), paths.logDir());
        assertEquals(root.resolve("temp"), paths.tempDir());
        assertEquals(root.resolve("metadata"), paths.metadataDir());
        assertEquals(root.resolve("config"), paths.configDir());
        assertTrue(paths.enforcedUserRoot());
        assertFalse(paths.fallbackUsed());
        assertFalse(Files.exists(install.resolve("data").resolve("billing.db")));
    }

    @Test
    void dataDirOutsideUserRootIsRejected() throws Exception {
        Path local = temp.resolve("local");
        Path install = temp.resolve("install");
        AppPaths paths = AppPaths.resolveForUser(local, install);
        Files.writeString(paths.configFile(),
                "data.dir = " + temp.resolve("outside").toAbsolutePath() + System.lineSeparator());

        AppPathsException failure = assertThrows(AppPathsException.class,
                () -> AppPaths.resolveForUser(local, install));
        assertTrue(failure.getMessage().contains("必须位于当前用户数据根内"));
    }

    @Test
    void reservedSiblingCannotBeUsedAsDataDir() throws Exception {
        Path local = temp.resolve("local");
        Path install = temp.resolve("install");
        AppPaths paths = AppPaths.resolveForUser(local, install);
        Files.writeString(paths.configFile(),
                "data.dir = " + paths.userRoot().resolve("backup").toAbsolutePath()
                        + System.lineSeparator());

        assertThrows(AppPathsException.class,
                () -> AppPaths.resolveForUser(local, install));
    }

    @Test
    void legacyInstallDatabaseIsDetectedButNotUsed() throws Exception {
        Path local = temp.resolve("local");
        Path install = temp.resolve("install");
        Path legacyDir = Files.createDirectories(install.resolve("data"));
        Files.write(legacyDir.resolve("billing.db"), new byte[]{1, 2, 3});

        AppPaths paths = AppPaths.resolveForUser(local, install);
        assertTrue(paths.legacyDatabase().isPresent());
        assertEquals(legacyDir.resolve("billing.db"), paths.legacyDatabase().orElseThrow());
        assertFalse(Files.exists(paths.databaseFile()));
    }
}

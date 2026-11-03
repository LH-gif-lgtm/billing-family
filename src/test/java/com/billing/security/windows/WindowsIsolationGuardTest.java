package com.billing.security.windows;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.support.TestWindowsSecurity;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WindowsIsolationGuardTest {

    @TempDir
    Path temp;

    private AppPaths paths() {
        return AppPaths.resolveForUser(temp.resolve("local"), temp.resolve("install"));
    }

    @Test
    void safeAclPasses() {
        AppPaths paths = paths();
        WindowsIsolationGuard.enforce(paths, TestWindowsSecurity.safe());
        assertTrue(Files.isDirectory(paths.userRoot()));
        assertEquals(paths.userRoot().resolve("data"), paths.dataDir());
    }

    @Test
    void broadUsersAceIsRejected() {
        AppPaths paths = paths();
        IsolationException failure = assertThrows(IsolationException.class,
                () -> WindowsIsolationGuard.enforce(paths,
                        TestWindowsSecurity.safe().broadUsersAce()));
        assertTrue(failure.getMessage().contains(TestWindowsSecurity.USERS_SID));
    }

    @Test
    void nullDaclIsRejected() {
        AppPaths paths = paths();
        assertThrows(IsolationException.class,
                () -> WindowsIsolationGuard.enforce(paths, TestWindowsSecurity.safe().nullDacl()));
    }

    @Test
    void foreignOwnerIsRejected() {
        AppPaths paths = paths();
        assertThrows(IsolationException.class,
                () -> WindowsIsolationGuard.enforce(paths,
                        TestWindowsSecurity.safe().owner(TestWindowsSecurity.OTHER_SID)));
    }

    @Test
    void reparsePointIsRejected() {
        AppPaths paths = paths();
        assertThrows(IsolationException.class,
                () -> WindowsIsolationGuard.enforce(paths,
                        TestWindowsSecurity.safe().reparse(true)));
    }

    @Test
    void currentUserMustHaveFullControl() {
        AppPaths paths = paths();
        assertThrows(IsolationException.class,
                () -> WindowsIsolationGuard.enforce(paths,
                        TestWindowsSecurity.safe().removeCurrentFullControl()));
    }

    @Test
    void dataDirOutsideRootIsRejectedByAppPaths() throws Exception {
        AppPaths paths = paths();
        Files.writeString(paths.configFile(),
                "data.dir = " + temp.resolve("outside").toAbsolutePath() + System.lineSeparator());
        assertThrows(com.billing.app.AppPathsException.class,
                () -> AppPaths.resolveForUser(temp.resolve("local"), temp.resolve("install")));
    }

    @Test
    void dataDirInsideRootIsAccepted() throws Exception {
        AppPaths paths = paths();
        Path custom = paths.userRoot().resolve("custom-data");
        Files.writeString(paths.configFile(),
                "data.dir = " + custom.toAbsolutePath() + System.lineSeparator());
        AppPaths reloaded = AppPaths.resolveForUser(temp.resolve("local"), temp.resolve("install"));
        assertEquals(custom, reloaded.dataDir());
        assertEquals(paths.userRoot().resolve("backup"), reloaded.backupDir());
    }

    @Test
    void installDirIsNotUsedForData() {
        AppPaths paths = paths();
        assertTrue(paths.dataDir().startsWith(paths.userRoot()));
        assertTrue(!paths.dataDir().startsWith(paths.installDir()));
        assertTrue(!Files.exists(paths.installDir().resolve("data").resolve("billing.db")));
    }
}

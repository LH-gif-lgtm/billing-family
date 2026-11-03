package com.billing.security.windows;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** 真实 JNA/NTFS 集成检查；使用当前用户 LocalAppData 下的唯一测试根，不触碰真实 Billing 账本。 */
class WindowsSecurityIntegrationTest {

    private Path privateRoot;

    @AfterEach
    void cleanup() throws IOException {
        if (privateRoot != null && Files.exists(privateRoot)) {
            try (var walk = Files.walk(privateRoot)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 测试清理尽力而为；不删除真实用户账本
                    }
                });
            }
        }
    }

    @Test
    void currentSidAndPrivateLocalAppDataPassRealGuard() throws IOException {
        JnaWindowsSecurity security = JnaWindowsSecurity.instance();
        String sid = security.currentUserSid();
        assertTrue(sid.startsWith("S-1-5-"), "应取得真实 Windows SID：" + sid);

        privateRoot = Path.of(System.getenv("LOCALAPPDATA"))
                .resolve("Billing-Acceptance-Tests")
                .resolve("security-" + UUID.randomUUID());
        Files.createDirectories(privateRoot);

        AppPaths paths = AppPaths.resolveForUser(privateRoot, privateRoot.resolve("install"));
        WindowsIsolationGuard.enforce(paths, security);

        WindowsSecurity.FileSecurity fileSecurity = security.inspect(paths.userRoot());
        assertEquals(sid, fileSecurity.ownerSid());
        assertTrue(fileSecurity.daclPresent());
        assertTrue(fileSecurity.aces().stream().anyMatch(ace -> ace.allow()
                && ace.sid().equalsIgnoreCase(sid)));
    }

    @Test
    void broadTempAclIsRejectedWhenPresent() throws IOException {
        JnaWindowsSecurity security = JnaWindowsSecurity.instance();
        Path tempRoot = Files.createTempDirectory("billing-acl-");
        try {
            AppPaths paths = AppPaths.resolveForUser(tempRoot.resolve("local"),
                    tempRoot.resolve("install"));
            WindowsSecurity.FileSecurity acl = security.inspect(paths.userRoot());
            String sid = security.currentUserSid();
            boolean broad = acl.aces().stream().anyMatch(ace -> ace.allow()
                    && !ace.sid().equalsIgnoreCase(sid)
                    && !ace.sid().equalsIgnoreCase(WindowsIsolationGuard.SYSTEM_SID)
                    && !ace.sid().equalsIgnoreCase(WindowsIsolationGuard.ADMINISTRATORS_SID));
            Assumptions.assumeTrue(broad,
                    "当前 TEMP ACL 没有其他标准用户 ACE，无法构造真实负例；不伪造 PASS");

            assertThrows(IsolationException.class,
                    () -> WindowsIsolationGuard.enforce(paths, security));
        } finally {
            try (var walk = Files.walk(tempRoot)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 临时目录清理
                    }
                });
            }
        }
    }

    @Test
    void junctionIsDetectedAsReparsePoint() throws Exception {
        JnaWindowsSecurity security = JnaWindowsSecurity.instance();
        Path tempRoot = Files.createTempDirectory("billing-junction-");
        Path target = Files.createDirectories(tempRoot.resolve("target"));
        Path junction = tempRoot.resolve("junction");
        Process process = new ProcessBuilder("cmd.exe", "/c", "mklink", "/J",
                junction.toAbsolutePath().toString(), target.toAbsolutePath().toString())
                .redirectErrorStream(true).start();
        boolean created = process.waitFor() == 0 && Files.exists(junction, LinkOption.NOFOLLOW_LINKS);
        try {
            Assumptions.assumeTrue(created,
                    "当前环境不能创建 junction（Windows 权限限制），不伪造 PASS");
            assertTrue(security.isReparsePoint(junction));
            assertThrows(IsolationException.class, () -> WindowsIsolationGuard.validatePath(
                    junction, security));
        } finally {
            Files.deleteIfExists(junction);
            try (var walk = Files.walk(tempRoot)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 清理
                    }
                });
            }
        }
    }
}

package com.billing.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.SingleInstanceLock;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** CLI 写命令必须与 GUI 共用同一把单实例锁；只读 check 不应被阻塞。 */
class BillingCliIsolationTest {

    private Path localRoot;

    @AfterEach
    void cleanup() throws IOException {
        if (localRoot != null && Files.exists(localRoot)) {
            try (var walk = Files.walk(localRoot)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 测试清理
                    }
                });
            }
        }
    }

    @Test
    void backupIsBlockedWhileGuiLockIsHeldAndCheckIsNot() throws Exception {
        localRoot = Path.of(System.getenv("LOCALAPPDATA"))
                .resolve("Billing-Acceptance-Tests")
                .resolve("cli-" + UUID.randomUUID());
        Path install = Files.createDirectories(localRoot.resolve("install"));
        AppPaths paths = AppPaths.resolveForUser(localRoot, install);

        try (SingleInstanceLock lock = SingleInstanceLock.tryAcquire(paths.lockFile())
                .orElseThrow(() -> new AssertionError("测试未能取得锁"))) {
            Result backup = runCli(localRoot, install, "backup");
            assertEquals(3, backup.exitCode(), "GUI 持锁时 CLI backup 必须拒绝：\n" + backup.output());
            assertTrue(backup.output().contains(".billing.lock"), backup.output());

            Result check = runCli(localRoot, install, "check");
            assertEquals(0, check.exitCode(), "只读 check 不应被单实例锁阻塞：\n" + check.output());
        }
    }

    private record Result(int exitCode, String output) {
    }

    private Result runCli(Path localAppData, Path install, String command)
            throws IOException, InterruptedException {
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder builder = new ProcessBuilder();
        builder.redirectErrorStream(true);
        builder.environment().put("LOCALAPPDATA", localAppData.toAbsolutePath().toString());
        builder.command(List.of(javaExecutable,
                "-Duser.dir=" + install.toAbsolutePath(),
                "-Dfile.encoding=UTF-8",
                "-cp", System.getProperty("java.class.path"),
                "com.billing.cli.BillingCli", command));
        Process process = builder.start();
        String output;
        try (var input = process.getInputStream()) {
            output = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "CLI 未在 60 秒内退出");
        return new Result(process.exitValue(), output);
    }
}

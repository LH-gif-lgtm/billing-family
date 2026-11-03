package com.billing.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.db.ConnectionManager;
import com.billing.db.Database;
import com.billing.security.LedgerIdentity;
import com.billing.security.windows.WindowsSecurity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 受控迁移：旧库无标记 → 复制到当前用户根 → 写标记 → 源文件保留。 */
class LegacyMigrationCliTest {

    private Path root;

    @AfterEach
    void cleanup() throws IOException {
        if (root != null && Files.exists(root)) {
            try (var walk = Files.walk(root)) {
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
    void unknownOwnerDatabaseIsMigratedByExplicitCommandAndSourceIsKept() throws Exception {
        root = Path.of(System.getenv("LOCALAPPDATA"))
                .resolve("Billing-Acceptance-Tests")
                .resolve("migrate-" + UUID.randomUUID());
        Path install = Files.createDirectories(root.resolve("install"));
        Path sourceRoot = Files.createDirectories(root.resolve("source"));
        AppPaths sourcePaths = AppPaths.resolve(sourceRoot.resolve("prog"),
                sourceRoot.resolve("fallback"));
        Path sourceDb;
        try (Database source = Database.open(sourcePaths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            sourceDb = sourcePaths.databaseFile();
        }
        try (ConnectionManager connections = ConnectionManager.open(sourceDb);
             PreparedStatement delete = connections.writeConnection().prepareStatement(
                     "DELETE FROM app_setting WHERE key LIKE 'security.%'")) {
            delete.executeUpdate();
        }
        assertTrue(Files.isRegularFile(sourceDb));

        Result result = runCli(root, install, "migrate-legacy",
                sourceDb.toAbsolutePath().toString(), "迁移");
        assertEquals(0, result.exitCode(), "迁移应成功：\n" + result.output());
        assertTrue(Files.isRegularFile(sourceDb), "源文件必须保留");

        AppPaths targetPaths = AppPaths.resolveForUser(root, install);
        assertTrue(Files.isRegularFile(targetPaths.databaseFile()));
        try (Database migrated = Database.open(targetPaths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            LedgerIdentity identity = migrated.identity();
            assertEquals(WindowsSecurity.system().currentUserSid(), identity.ownerSid());
            assertTrue(identity.databaseUuid() != null && !identity.databaseUuid().isBlank());
        }
    }

    private record Result(int exitCode, String output) {
    }

    private Result runCli(Path localAppData, Path install, String... args)
            throws IOException, InterruptedException {
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder builder = new ProcessBuilder();
        builder.redirectErrorStream(true);
        builder.environment().put("LOCALAPPDATA", localAppData.toAbsolutePath().toString());
        List<String> command = new java.util.ArrayList<>(List.of(javaExecutable,
                "-Duser.dir=" + install.toAbsolutePath(),
                "-Dfile.encoding=UTF-8",
                "-cp", System.getProperty("java.class.path"),
                "com.billing.cli.BillingCli"));
        command.addAll(List.of(args));
        builder.command(command);
        Process process = builder.start();
        String output;
        try (var input = process.getInputStream()) {
            output = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "CLI 未在 60 秒内退出");
        return new Result(process.exitValue(), output);
    }
}

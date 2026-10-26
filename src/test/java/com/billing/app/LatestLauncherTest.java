package com.billing.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Execute the real launcher against fake tools in a disposable project, never a user ledger. */
@EnabledOnOs(OS.WINDOWS)
class LatestLauncherTest {
    @TempDir Path temp;
    private Path root;

    private void fixture() throws Exception {
        root = temp.resolve("项目 with spaces");
        Files.createDirectories(root.resolve("tools/launch"));
        Files.copy(Path.of("tools/launch/Start-Billing.ps1"), root.resolve("tools/launch/Start-Billing.ps1"));
        Files.writeString(root.resolve("pom.xml"), "<project/>");
        Files.createDirectories(root.resolve("dist/Billing/app"));
        Files.writeString(root.resolve("dist/Billing/Billing.exe"), "never execute");
        Files.writeString(root.resolve("dist/Billing/app/billing.jar"), "old portable jar");
        Files.createDirectories(root.resolve("fake/bin"));
        Files.writeString(root.resolve("fake/bin/java.exe"), "never execute");
        Files.writeString(root.resolve("fake/mvn.cmd"),
                "@echo off\r\npowershell.exe -NoProfile -File \"%~dp0build.ps1\" %*\r\nexit /b %ERRORLEVEL%\r\n");
        Files.writeString(root.resolve("fake/build.ps1"), """
                $ErrorActionPreference = 'Stop'
                [IO.File]::WriteAllText((Join-Path (Get-Location) 'build.called'), 'called')
                if ($env:BILLING_TEST_FAIL -eq '1') { exit 7 }
                New-Item -ItemType Directory -Path target -Force | Out-Null
                [IO.File]::WriteAllText((Join-Path (Get-Location) 'target/billing.jar'), 'new app')
                $outputArg = $args | Where-Object { $_ -like '-Dmdep.outputFile=*' }
                $output = $outputArg.Substring('-Dmdep.outputFile='.Length)
                $dep = Join-Path (Get-Location) 'fake/new-dependency.jar'
                if ($env:BILLING_TEST_INVALID -ne '1') { [IO.File]::WriteAllText($dep, 'new dependency') }
                [IO.File]::WriteAllText($output, $dep)
                """);
    }

    private String run(int expected, Map<String, String> env, String... modes) throws Exception {
        var command = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-File", root.resolve("tools/launch/Start-Billing.ps1").toString()));
        command.addAll(List.of(modes));
        Path output = temp.resolve("process-output.txt");
        var builder = new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true)
                .redirectOutput(output.toFile());
        builder.environment().put("PATH", root.resolve("fake") + ";" + System.getenv("PATH"));
        builder.environment().put("JAVA_HOME", root.resolve("fake").toString());
        builder.environment().putAll(env);
        var process = builder.start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) process.destroyForcibly();
        assertTrue(finished, "launcher must not wait for an application/ledger");
        String text = Files.readString(output);
        assertEquals(expected, process.exitValue(), text);
        assertEquals("old portable jar", Files.readString(root.resolve("dist/Billing/app/billing.jar")));
        assertFalse(Files.exists(root.resolve("dist/Billing/data")));
        assertFalse(Files.exists(root.resolve("data")));
        return text;
    }

    private String preparedArgs() throws Exception {
        try (var paths = Files.walk(root.resolve("target/launch"))) {
            Path args = paths.filter(p -> p.getFileName().toString().equals("java.args")).findFirst().orElseThrow();
            assertEquals("new app", Files.readString(args.resolveSibling("billing.jar")));
            return Files.readString(args);
        }
    }

    @Test void checkDoesNotBuildOrOpenLedger() throws Exception {
        fixture();
        run(0, Map.of(), "--check");
        assertFalse(Files.exists(root.resolve("build.called")));
        assertFalse(Files.exists(root.resolve("target")));
    }

    @Test void doubleClickEntryPointsWorkWithChineseAndSpacePaths() throws Exception {
        fixture();
        for (String entry : List.of("打开记账.bat", "启动Billing.bat")) {
            Files.copy(Path.of(entry), root.resolve(entry));
            Path output = temp.resolve("batch-output.txt");
            var builder = new ProcessBuilder("cmd.exe", "/c", root.resolve(entry).toString(), "--check")
                    .directory(root.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
            builder.environment().put("PATH", root.resolve("fake") + ";" + System.getenv("PATH"));
            builder.environment().put("JAVA_HOME", root.resolve("fake").toString());
            var process = builder.start();
            process.getOutputStream().close();
            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();
            assertTrue(finished);
            String text = Files.readString(output);
            assertEquals(0, process.exitValue(), text);
            assertTrue(text.contains("Using portable configuration/data anchor"), text);
            assertFalse(text.contains("not recognized"), text);
            assertFalse(text.contains("[ERROR]"), text);
        }
        assertFalse(Files.exists(root.resolve("build.called")));
        assertFalse(Files.exists(root.resolve("dist/Billing/data")));
    }

    @Test void prepareUsesCurrentDependenciesAndPreservesPortableAnchor() throws Exception {
        fixture();
        run(0, Map.of(), "--prepare-only");
        String args = preparedArgs();
        assertTrue(args.contains("-Djpackage.app-path="));
        assertTrue(args.contains("new-dependency.jar"));
        assertFalse(args.contains("app\\\\billing.jar"));
        assertFalse(args.contains("*"));
        assertTrue(args.contains("com.billing.Launcher"));
    }

    @Test void sourceModeExplicitlyUsesDifferentDataAnchor() throws Exception {
        fixture();
        String output = run(0, Map.of(), "--source", "--prepare-only");
        assertTrue(output.contains("NOT the portable ledger"));
        assertFalse(preparedArgs().contains("-Djpackage.app-path="));
    }

    @Test void failedBuildCannotLaunchStaleArtifacts() throws Exception {
        fixture();
        Files.createDirectories(root.resolve("target"));
        Files.writeString(root.resolve("target/billing.jar"), "stale build");
        run(1, Map.of("BILLING_TEST_FAIL", "1"), "--prepare-only");
        try (var paths = Files.walk(root.resolve("target/launch"))) {
            assertFalse(paths.anyMatch(p -> p.getFileName().toString().equals("java.args")));
        }
    }

    @Test void missingDependencyFailsClosed() throws Exception {
        fixture();
        String output = run(1, Map.of("BILLING_TEST_INVALID", "1"), "--prepare-only");
        assertTrue(output.contains("Invalid runtime dependency"));
    }
}

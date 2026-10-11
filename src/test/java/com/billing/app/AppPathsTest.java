package com.billing.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 目录布局解析测试（G-39 / V1_FROZEN_SPEC §2.4）。
 *
 * <p>用"把程序目录位置放一个同名普通文件"来可靠地制造"不可写"场景：此时在其下
 * 创建 {@code data} 子目录必然失败，从而触达回退分支——不需要依赖真实的只读目录或权限设置。
 */
class AppPathsTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("默认布局：数据/备份/导出/日志都在程序目录下，不发生回退")
    void defaultLayoutUsesInstallDir() {
        Path install = temp.resolve("prog");
        Files.exists(install);

        AppPaths paths = AppPaths.resolve(install, temp.resolve("fallback"));

        assertFalse(paths.fallbackUsed(), "程序目录可写时不应回退");
        assertEquals(install.resolve("data"), paths.dataDir());
        assertEquals(install.resolve("backup"), paths.backupDir());
        assertEquals(install.resolve("export"), paths.exportDir());
        assertEquals(install.resolve("logs"), paths.logDir());
        assertEquals(paths.dataDir().resolve(AppVersion.DATABASE_FILE_NAME), paths.databaseFile());
        assertEquals(paths.dataDir().resolve(AppVersion.LOCK_FILE_NAME), paths.lockFile());
    }

    @Test
    @DisplayName("所有目录在解析后都被真实创建（含真实写测试）")
    void createsAllDirectories() {
        Path install = temp.resolve("prog");

        AppPaths paths = AppPaths.resolve(install, temp.resolve("fallback"));

        assertTrue(Files.isDirectory(paths.dataDir()));
        assertTrue(Files.isDirectory(paths.backupDir()));
        assertTrue(Files.isDirectory(paths.exportDir()));
        assertTrue(Files.isDirectory(paths.logDir()));
        assertTrue(Files.isDirectory(paths.configDir()));
    }

    @Test
    @DisplayName("程序目录不可写：回退到用户目录，且 fallbackUsed 为 true（界面据此提示）")
    void fallsBackWhenInstallDirNotWritable() throws IOException {
        Path installAsFile = temp.resolve("not-a-dir");
        Files.writeString(installAsFile, "占位文件：使其无法作为目录使用", StandardCharsets.UTF_8);
        Path fallback = temp.resolve("localappdata").resolve("Billing");

        AppPaths paths = AppPaths.resolve(installAsFile, fallback);

        assertTrue(paths.fallbackUsed(), "程序目录不可写时必须标记回退，否则界面不会提示用户");
        assertTrue(paths.dataDir().startsWith(fallback), "数据目录应位于回退基准目录下");
        assertTrue(paths.configDir().startsWith(fallback), "配置目录同样需要可写");
        assertFalse(paths.warnings().isEmpty(), "回退必须产生一条可展示给用户的说明");
    }

    @Test
    @DisplayName("配置中指定数据目录时生效，且备份/导出/日志收拢在该目录内")
    void honorsConfiguredDataDir() throws IOException {
        Path install = temp.resolve("prog");
        Path custom = temp.resolve("my-billing-data");
        Path configDir = install.resolve("config");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("app.properties"),
                "data.dir = " + custom + System.lineSeparator(),
                StandardCharsets.UTF_8);

        AppPaths paths = AppPaths.resolve(install, temp.resolve("fallback"));

        assertEquals(custom, paths.dataDir());
        assertEquals(custom.resolve("backup"), paths.backupDir());
        assertEquals(custom.resolve("export"), paths.exportDir());
        assertEquals(custom.resolve("logs"), paths.logDir());
    }

    @Test
    @DisplayName("配置的数据目录不可写时：回退并给出明确说明（不静默忽略用户配置）")
    void fallsBackWhenConfiguredDataDirNotWritable() throws IOException {
        Path install = temp.resolve("prog");
        Path badDataDir = temp.resolve("blocked");
        Files.writeString(badDataDir, "占位文件", StandardCharsets.UTF_8);
        Path configDir = install.resolve("config");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("app.properties"),
                "data.dir = " + badDataDir + System.lineSeparator(),
                StandardCharsets.UTF_8);
        Path fallback = temp.resolve("localappdata").resolve("Billing");

        AppPaths paths = AppPaths.resolve(install, fallback);

        assertTrue(paths.fallbackUsed());
        assertTrue(paths.dataDir().startsWith(fallback));
        assertTrue(paths.warnings().stream().anyMatch(w -> w.contains("不可写")),
                "必须说明是配置的数据目录不可写");
    }

    @Test
    @DisplayName("首次运行会生成 config/app.properties 模板，但不覆盖已有配置")
    void writesTemplateOnlyWhenAbsent() throws IOException {
        Path install = temp.resolve("prog");
        AppPaths first = AppPaths.resolve(install, temp.resolve("fallback"));
        assertTrue(Files.exists(first.configFile()), "首次运行应生成配置模板");

        String customContent = "# 用户自己的配置" + System.lineSeparator()
                + "log.level = DEBUG" + System.lineSeparator();
        Files.writeString(first.configFile(), customContent, StandardCharsets.UTF_8);

        AppPaths second = AppPaths.resolve(install, temp.resolve("fallback"));
        assertEquals(customContent, Files.readString(second.configFile(), StandardCharsets.UTF_8),
                "已有配置绝不覆盖");
    }

    @Test
    @DisplayName("云同步目录检测：OneDrive 等关键字目录会被识别为风险")
    void detectsCloudSyncDirectory() throws IOException {
        Path oneDrive = temp.resolve("OneDrive").resolve("Billing");
        Files.createDirectories(oneDrive);

        assertTrue(AppPaths.detectSyncRisk(oneDrive).isPresent());
        assertTrue(AppPaths.detectSyncRisk(oneDrive).orElseThrow().contains("云同步"));
    }

    @Test
    @DisplayName("普通本地目录不会被误判为风险")
    void ordinaryLocalDirectoryIsNotFlagged() throws IOException {
        Path plain = temp.resolve("BillingLocal");
        Files.createDirectories(plain);

        assertTrue(AppPaths.detectSyncRisk(plain).isEmpty(),
                "本地普通目录不应给出警告，避免出现「狼来了」式的提示");
    }

    @Test
    @DisplayName("网络共享路径（UNC）会被识别为风险")
    void detectsUncPath() {
        Path unc = Path.of("\\\\nas\\share\\billing");

        assertTrue(AppPaths.detectSyncRisk(unc).isPresent());
        assertTrue(AppPaths.detectSyncRisk(unc).orElseThrow().contains("网络共享"));
    }

    @Test
    @DisplayName("ensureWritableDir 用真实写测试判定，而不是看属性")
    void writableCheckActuallyWrites() throws IOException {
        Path dir = temp.resolve("writable");
        assertTrue(AppPaths.ensureWritableDir(dir));
        assertTrue(Files.isDirectory(dir));
        try (var entries = Files.list(dir)) {
            assertEquals(0, entries.count(), "写测试的临时文件必须被清理掉");
        }
    }
}

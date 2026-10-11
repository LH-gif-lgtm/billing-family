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
 * 启动配置读取测试。
 *
 * <p>核心原则：配置读取失败绝不能阻止程序启动（否则用户改坏一行配置就打不开账本）。
 */
class AppConfigTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("空配置：无数据目录覆盖，日志级别默认 INFO")
    void emptyConfigUsesDefaults() {
        AppConfig config = AppConfig.empty();

        assertTrue(config.dataDirOverride().isEmpty());
        assertEquals("INFO", config.logLevel());
    }

    @Test
    @DisplayName("读取 data.dir 与 log.level")
    void readsConfiguredValues() {
        Path custom = temp.resolve("我的账本");
        AppConfig config = AppConfig.load(write("data.dir = " + custom
                + System.lineSeparator() + "log.level = debug" + System.lineSeparator()));

        assertEquals(custom, config.dataDirOverride().orElseThrow());
        assertEquals("DEBUG", config.logLevel(), "级别应被规范化为大写");
    }

    @Test
    @DisplayName("空的 data.dir 视为未配置（模板里默认就是空值）")
    void blankDataDirMeansUnset() {
        AppConfig config = AppConfig.load(write("data.dir =" + System.lineSeparator()));

        assertTrue(config.dataDirOverride().isEmpty());
    }

    @Test
    @DisplayName("非法日志级别回退到 INFO，而不是让程序启动失败")
    void invalidLogLevelFallsBack() {
        AppConfig config = AppConfig.load(write("log.level = 超级详细" + System.lineSeparator()));

        assertEquals("INFO", config.logLevel());
    }

    @Test
    @DisplayName("配置文件不存在时返回空配置，不创建文件")
    void missingFileDoesNotCreateAnything() {
        Path missing = temp.resolve("nope").resolve("app.properties");

        AppConfig config = AppConfig.load(missing);

        assertTrue(config.dataDirOverride().isEmpty());
        assertFalse(Files.exists(missing));
    }

    @Test
    @DisplayName("文件内容损坏时不抛异常，退化为默认值")
    void brokenFileDegradesGracefully() throws IOException {
        Path broken = temp.resolve("broken.properties");
        Files.write(broken, new byte[] {(byte) 0xFF, (byte) 0xFE, 0x00, 0x01});

        AppConfig config = AppConfig.load(broken);

        assertEquals("INFO", config.logLevel());
    }

    @Test
    @DisplayName("模板只生成一次，且包含说明注释与两个键")
    void templateIsWrittenOnce() throws IOException {
        Path configFile = temp.resolve("config").resolve("app.properties");

        assertTrue(AppConfig.writeTemplateIfAbsent(configFile));
        String content = Files.readString(configFile, StandardCharsets.UTF_8);
        assertTrue(content.contains(AppConfig.KEY_DATA_DIR));
        assertTrue(content.contains(AppConfig.KEY_LOG_LEVEL));
        assertFalse(AppConfig.writeTemplateIfAbsent(configFile), "第二次调用不应重写");
    }

    @Test
    @DisplayName("BUG-002 回归：Windows 路径里的反斜杠不能被当作转义符（否则配置写了却不生效）")
    void windowsPathIsNotEscapeInterpreted() {
        AppConfig config = AppConfig.load(write(
                "data.dir = D:\\BillingData" + System.lineSeparator()));

        assertEquals(Path.of("D:\\BillingData"), config.dataDirOverride().orElseThrow(),
                "D:\\BillingData 必须原样解析，而不是变成 D:BillingData");
    }

    @Test
    @DisplayName("值可以带引号（用户习惯性加引号时不应把引号当成路径的一部分）")
    void quotedValueIsAccepted() {
        AppConfig config = AppConfig.load(write(
                "data.dir = \"D:\\Billing Data\"" + System.lineSeparator()));

        assertEquals(Path.of("D:\\Billing Data"), config.dataDirOverride().orElseThrow());
    }

    @Test
    @DisplayName("注释与空行被忽略；缺失 = 的行被忽略")
    void ignoresCommentsAndMalformedLines() {
        AppConfig config = AppConfig.load(write(String.join(System.lineSeparator(),
                "# 注释行",
                "! 另一种注释",
                "",
                "这一行没有等号",
                "log.level = WARN") + System.lineSeparator()));

        assertEquals("WARN", config.logLevel());
    }

    private Path write(String content) {
        try {
            Path file = temp.resolve("app.properties");
            Files.writeString(file, content, StandardCharsets.UTF_8);
            return file;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

package com.billing.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code config/app.properties} 的读取与模板生成。
 *
 * <p><b>职责边界（重要）</b>：本文件只承载"必须早于数据库打开"的启动参数。所有用户可见的
 * 业务设置（主题、备份保留份数、提醒阈值等）一律存放在数据库 {@code app_setting} 表中，
 * 以便随备份一起迁移（见 docs/DESIGN.md §17.3 与 docs/DATABASE_DESIGN.md §5.5）。
 * 因此这里的键只有两个：数据目录覆盖与日志级别。
 *
 * <p><b>为什么不使用 {@code java.util.Properties#load}</b>：它会把反斜杠当作转义字符，
 * 于是用户在 Windows 上写下的 {@code data.dir = D:\BillingData} 会被解析成
 * {@code D:BillingData}（"\"B" 被当成转义），配置看起来写了却不生效——这是极难自查的坑，
 * 而本文件存在的唯一目的恰恰是保存一个 Windows 路径。因此这里用最直白的逐行解析：
 * 只做"去掉注释、按第一个 = 切分、去空白"，<b>不解释任何转义序列</b>。
 */
public final class AppConfig {

    /** 数据目录覆盖。为空表示使用默认布局（{@code <程序目录>/data}）。 */
    public static final String KEY_DATA_DIR = "data.dir";

    /** 日志级别：TRACE / DEBUG / INFO / WARN / ERROR。默认 INFO。 */
    public static final String KEY_LOG_LEVEL = "log.level";

    /** 生成模板时的注释头，说明每个键的含义与后果。 */
    private static final String TEMPLATE = """
            # Billing 启动配置
            #
            # 本文件只包含「必须在数据库打开之前读取」的启动参数。
            # 业务设置（主题、备份策略、提醒阈值等）保存在数据库内，可在程序的「设置」页修改。
            #
            # 路径可以直接使用 Windows 写法，反斜杠不需要写成两个。
            # 修改本文件后需重启 Billing 生效。
            # 若本文件被删除，下次启动会自动重新生成（使用默认值，不会影响数据）。

            # 数据目录。留空表示使用默认布局：<程序目录>/data
            # 填写自定义目录时请注意：备份、导出与日志将收拢在该目录内，便于整体迁移。
            # 示例：data.dir = D:\\BillingData
            data.dir =

            # 日志级别：TRACE / DEBUG / INFO / WARN / ERROR
            log.level = INFO
            """;

    private final Map<String, String> entries;

    private AppConfig(Map<String, String> entries) {
        this.entries = entries;
    }

    /** 空配置（全部使用默认值）。 */
    public static AppConfig empty() {
        return new AppConfig(new LinkedHashMap<>());
    }

    /**
     * 从指定文件加载；文件不存在时返回空配置（不创建文件）。
     *
     * <p>读取失败（文件被破坏、编码异常）时同样退化为默认值而不抛异常——配置问题不应该
     * 阻止程序启动，否则用户"改坏一行配置就打不开账本"。
     */
    public static AppConfig load(Path configFile) {
        if (configFile == null || !Files.isReadable(configFile)) {
            return empty();
        }
        try {
            List<String> lines = Files.readAllLines(configFile, StandardCharsets.UTF_8);
            return new AppConfig(parse(lines));
        } catch (IOException | RuntimeException e) {
            return empty();
        }
    }

    /** 逐行解析：跳过空行与注释，按第一个 {@code =} 切分，去空白，去成对引号。 */
    private static Map<String, String> parse(List<String> lines) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String rawLine : lines) {
            String line = rawLine.strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            int separator = line.indexOf('=');
            if (separator < 0) {
                continue;
            }
            String key = line.substring(0, separator).strip();
            String value = unquote(line.substring(separator + 1).strip());
            if (!key.isEmpty() && !value.isEmpty()) {
                map.put(key, value);
            }
        }
        return map;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1).strip();
            }
        }
        return value;
    }

    /** 若模板文件不存在则生成一份带注释的模板；已存在则不动（绝不覆盖用户配置）。 */
    public static boolean writeTemplateIfAbsent(Path configFile) {
        if (configFile == null || Files.exists(configFile)) {
            return false;
        }
        try {
            Path parent = configFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(configFile, TEMPLATE, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** 数据目录覆盖值；未配置或为空时返回 empty。 */
    public Optional<Path> dataDirOverride() {
        return read(KEY_DATA_DIR).map(Path::of);
    }

    /** 日志级别；未配置或非法时返回 INFO。 */
    public String logLevel() {
        return read(KEY_LOG_LEVEL)
                .map(String::toUpperCase)
                .filter(level -> level.equals("TRACE") || level.equals("DEBUG")
                        || level.equals("INFO") || level.equals("WARN") || level.equals("ERROR"))
                .orElse("INFO");
    }

    private Optional<String> read(String key) {
        String value = entries.get(key);
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }
}

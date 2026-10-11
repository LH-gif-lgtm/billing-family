package com.billing.app;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 目录布局解析（implementation of docs/DESIGN.md §17.3 与 docs/V1_FROZEN_SPEC.md §2.4）。
 *
 * <p><b>解析顺序（不可更改）</b>：
 * <ol>
 *   <li>{@code config/app.properties} 中的 {@code data.dir}（用户/支持人员显式指定）；</li>
 *   <li>{@code <程序目录>/data} —— 通过<b>真实写测试</b>证明可写后才采用；</li>
 *   <li>回退 {@code %LOCALAPPDATA%\\Billing\\data}。</li>
 * </ol>
 *
 * <p><b>回退必须显式提示用户（G-39）</b>：静默切换会让用户以后找不到数据库、误以为数据丢失。
 * 因此发生了回退时 {@link #fallbackUsed()} 为 true，界面必须弹出提示并长期在状态栏显示数据位置。
 *
 * <p><b>配置目录同样适用可写规则</b>：程序放在 {@code C:\Program Files} 等只读位置时，
 * 配置也要能写到用户目录，否则用户改了设置却保存不了。
 */
public final class AppPaths {

    /** 回退基准目录名（位于 %LOCALAPPDATA% 下）。 */
    private static final String FALLBACK_DIR_NAME = "Billing";

    /** 数据目录名。 */
    private static final String DATA_DIR = "data";

    /** 磁盘剩余空间低于该值（字节）时给出警告：备份与 WAL 都需要空间。 */
    private static final long LOW_DISK_SPACE_BYTES = 200L * 1024 * 1024;

    /** 已知云同步目录/网络盘关键字（小写比较）。SQLite 与云同步组合是文件损坏的高风险来源。 */
    private static final List<String> SYNC_KEYWORDS = List.of(
            "onedrive", "dropbox", "google drive", "googledrive", "icloud",
            "nutstore", "坚果云", "baidunetdisk", "百度网盘", "微云", "box sync", "pcloud");

    private final Path installDir;
    private final Path fallbackBase;
    private final Path configDir;
    private final Path configFile;
    private final Path dataDir;
    private final Path backupDir;
    private final Path exportDir;
    private final Path logDir;
    private final Path databaseFile;
    private final Path lockFile;
    private final boolean fallbackUsed;
    private final List<String> warnings;

    private AppPaths(Path installDir, Path fallbackBase, Path configDir, Path configFile,
                     Path dataDir, Path backupDir, Path exportDir, Path logDir,
                     boolean fallbackUsed, List<String> warnings) {
        this.installDir = installDir;
        this.fallbackBase = fallbackBase;
        this.configDir = configDir;
        this.configFile = configFile;
        this.dataDir = dataDir;
        this.backupDir = backupDir;
        this.exportDir = exportDir;
        this.logDir = logDir;
        this.databaseFile = dataDir.resolve(AppVersion.DATABASE_FILE_NAME);
        this.lockFile = dataDir.resolve(AppVersion.LOCK_FILE_NAME);
        this.fallbackUsed = fallbackUsed;
        this.warnings = List.copyOf(warnings);
    }

    /** 生产环境解析（程序目录自动探测 + 用户目录回退）。 */
    public static AppPaths resolve() {
        return resolve(detectInstallDir(), defaultFallbackBase());
    }

    /**
     * 可注入版本的解析入口（供测试使用，避免测试依赖真实安装位置）。
     *
     * @param installDir  程序目录（可写性会被真实探测）
     * @param fallbackBase 回退基准目录（不存在时会被创建）
     */
    public static AppPaths resolve(Path installDir, Path fallbackBase) {
        List<String> warnings = new ArrayList<>();
        boolean fallbackUsed = false;

        // ① 配置目录：程序目录优先，不可写则回退
        Path primaryConfigDir = installDir.resolve("config");
        Path configDir;
        if (ensureWritableDir(primaryConfigDir)) {
            configDir = primaryConfigDir;
        } else {
            configDir = fallbackBase.resolve("config");
            ensureWritableDir(configDir);
            fallbackUsed = true;
            warnings.add("程序目录不可写，配置已改存到：" + configDir.toAbsolutePath());
        }

        Path configFile = configDir.resolve("app.properties");
        AppConfig.writeTemplateIfAbsent(configFile);
        AppConfig config = AppConfig.load(configFile);

        // ② 数据目录
        Optional<Path> override = config.dataDirOverride();
        Path dataDir;
        Path anchor;                       // 备份/导出/日志的锚点
        if (override.isPresent()) {
            dataDir = override.get().toAbsolutePath().normalize();
            if (!ensureWritableDir(dataDir)) {
                // 配置的数据目录不可写：不能静默忽略用户配置，也不能直接崩——回退并明确告知
                dataDir = fallbackBase.resolve(DATA_DIR);
                ensureWritableDir(dataDir);
                fallbackUsed = true;
                warnings.add("配置中指定的数据目录不可写（" + override.get() + "），已临时改存到："
                        + dataDir.toAbsolutePath());
                anchor = fallbackBase;
            } else {
                // 自定义数据目录：备份/导出/日志收拢在该目录内，避免散落到磁盘根目录，且便于整体迁移
                anchor = dataDir;
            }
        } else if (ensureWritableDir(installDir.resolve(DATA_DIR))) {
            dataDir = installDir.resolve(DATA_DIR);
            anchor = installDir;
        } else {
            dataDir = fallbackBase.resolve(DATA_DIR);
            ensureWritableDir(dataDir);
            fallbackUsed = true;
            warnings.add("程序目录不可写，数据已改存到：" + dataDir.toAbsolutePath());
            anchor = fallbackBase;
        }

        Path backupDir = anchor.resolve("backup");
        Path exportDir = anchor.resolve("export");
        Path logDir = anchor.resolve("logs");
        ensureWritableDir(backupDir);
        ensureWritableDir(exportDir);
        ensureWritableDir(logDir);

        collectEnvironmentWarnings(dataDir, warnings);

        return new AppPaths(installDir, fallbackBase, configDir, configFile, dataDir,
                backupDir, exportDir, logDir, fallbackUsed, warnings);
    }

    /** 程序目录探测：jpackage 打包后由 {@code jpackage.app-path} 提供 exe 路径；开发期用工作目录。 */
    public static Path detectInstallDir() {
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null && !appPath.isBlank()) {
            Path exe = Path.of(appPath).toAbsolutePath().normalize();
            Path parent = exe.getParent();
            if (parent != null) {
                return parent;
            }
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    /** 回退基准：{@code %LOCALAPPDATA%\Billing}，取不到时退到用户主目录。 */
    public static Path defaultFallbackBase() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData == null || localAppData.isBlank())
                ? Path.of(System.getProperty("user.home", "."))
                : Path.of(localAppData);
        return base.resolve(FALLBACK_DIR_NAME).toAbsolutePath().normalize();
    }

    /**
     * 真实写测试：创建目录并实际写入一个临时文件再删除。
     *
     * <p>只判断文件属性会给出错误的结论（例如 Program Files 目录、只读共享、被安全软件拦截的目录），
     * 因此必须"写一次试试"。
     */
    public static boolean ensureWritableDir(Path dir) {
        try {
            Files.createDirectories(dir);
            Path probe = Files.createTempFile(dir, ".write-probe-", ".tmp");
            Files.deleteIfExists(probe);
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    private static void collectEnvironmentWarnings(Path dataDir, List<String> warnings) {
        detectSyncRisk(dataDir).ifPresent(warnings::add);
        try {
            FileStore store = Files.getFileStore(dataDir);
            long usable = store.getUsableSpace();
            if (usable > 0 && usable < LOW_DISK_SPACE_BYTES) {
                warnings.add("所在磁盘剩余空间不足 200 MB（当前 "
                        + (usable / 1024 / 1024) + " MB），可能影响备份与数据写入。");
            }
        } catch (IOException e) {
            // 取不到空间信息不影响使用，忽略
        }
    }

    /**
     * 检测数据目录是否位于云同步目录或网络盘。
     *
     * <p>SQLite 的 WAL 文件与云同步/网络文件系统组合会导致数据库损坏，因此必须提醒用户。
     */
    public static Optional<String> detectSyncRisk(Path dir) {
        String normalized = dir.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("\\\\")) {
            return Optional.of("数据目录位于网络共享路径（" + dir + "）。网络盘与数据库文件冲突"
                    + "可能导致损坏，建议改用本地磁盘。");
        }
        for (String keyword : SYNC_KEYWORDS) {
            if (normalized.contains(keyword)) {
                return Optional.of("数据目录位于云同步目录（" + dir + "）。云同步与数据库文件冲突"
                        + "可能导致损坏，建议改用本地非同步目录。");
            }
        }
        try {
            String type = Files.getFileStore(dir).type().toLowerCase(Locale.ROOT);
            if (type.contains("network") || type.contains("smb") || type.contains("nfs")
                    || type.contains("cifs")) {
                return Optional.of("数据目录位于网络驱动器（" + dir + "，文件系统类型 " + type
                        + "）。建议改用本地磁盘。");
            }
        } catch (IOException e) {
            // 忽略
        }
        return Optional.empty();
    }

    // ---- 访问器 ----

    public Path installDir() {
        return installDir;
    }

    public Path fallbackBase() {
        return fallbackBase;
    }

    public Path configDir() {
        return configDir;
    }

    public Path configFile() {
        return configFile;
    }

    public Path dataDir() {
        return dataDir;
    }

    public Path backupDir() {
        return backupDir;
    }

    public Path exportDir() {
        return exportDir;
    }

    public Path logDir() {
        return logDir;
    }

    public Path databaseFile() {
        return databaseFile;
    }

    public Path lockFile() {
        return lockFile;
    }

    /** 是否发生过目录回退——界面据此决定是否弹出 G-39 提示。 */
    public boolean fallbackUsed() {
        return fallbackUsed;
    }

    /** 环境警告（云同步目录、磁盘空间不足等），启动时需展示给用户。 */
    public List<String> warnings() {
        return warnings;
    }
}

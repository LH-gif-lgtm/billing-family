package com.billing.app;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 目录布局解析。
 *
 * <p><b>生产布局（不可由程序目录决定）</b>：
 * <pre>
 * %LOCALAPPDATA%\Billing\
 *   data\       SQLite 主库、WAL/SHM、lock
 *   backup\
 *   export\
 *   logs\
 *   temp\
 *   config\     app.properties
 *   metadata\   迁移/所有权辅助文件
 * </pre>
 *
 * <p>程序目录只用于定位运行时资源，不再存放数据、备份、导出、日志或配置。这样同一台电脑上的
 * 不同 Windows 用户会解析到不同的 {@code %LOCALAPPDATA%}，从路径层面先完成隔离。
 *
 * <p>{@code data.dir} 仍保留，但只允许指向当前用户数据根内部；任何越界、公共目录、网络盘、
 * reparse point 都会在启动守卫中失败关闭，不会静默回退到程序目录。
 *
 * <p>两参数 {@link #resolve(Path, Path)} 仅保留给测试/旧夹具构造隔离目录，生产入口只使用
 * {@link #resolve()}。生产入口不读取程序目录下的 config/app.properties。
 */
public final class AppPaths {

    /** 用户数据根目录名（位于 %LOCALAPPDATA% 下）。 */
    private static final String USER_ROOT_DIR_NAME = "Billing";

    /** 数据目录名。 */
    private static final String DATA_DIR = "data";

    /** 用户数据根下由 Billing 管理的保留目录名。 */
    private static final Set<String> RESERVED_DIRS = Set.of(
            "data", "backup", "export", "logs", "temp", "config", "metadata");

    /** 磁盘剩余空间低于该值（字节）时给出警告：备份与 WAL 都需要空间。 */
    private static final long LOW_DISK_SPACE_BYTES = 200L * 1024 * 1024;

    /** 已知云同步目录/网络盘关键字（小写比较）。SQLite 与云同步组合是文件损坏的高风险来源。 */
    private static final List<String> SYNC_KEYWORDS = List.of(
            "onedrive", "dropbox", "google drive", "googledrive", "icloud",
            "nutstore", "坚果云", "baidunetdisk", "百度网盘", "微云", "box sync", "pcloud");

    private final Path installDir;
    private final Path userRoot;
    private final Path configDir;
    private final Path configFile;
    private final Path dataDir;
    private final Path backupDir;
    private final Path exportDir;
    private final Path logDir;
    private final Path tempDir;
    private final Path metadataDir;
    private final Path databaseFile;
    private final Path lockFile;
    private final boolean fallbackUsed;
    private final boolean enforcedUserRoot;
    private final Optional<Path> legacyDatabase;
    private final List<String> warnings;

    private AppPaths(Path installDir, Path userRoot, Path configDir, Path configFile,
                     Path dataDir, Path backupDir, Path exportDir, Path logDir,
                     Path tempDir, Path metadataDir, boolean fallbackUsed,
                     boolean enforcedUserRoot, Optional<Path> legacyDatabase,
                     List<String> warnings) {
        this.installDir = installDir;
        this.userRoot = userRoot;
        this.configDir = configDir;
        this.configFile = configFile;
        this.dataDir = dataDir;
        this.backupDir = backupDir;
        this.exportDir = exportDir;
        this.logDir = logDir;
        this.tempDir = tempDir;
        this.metadataDir = metadataDir;
        this.databaseFile = dataDir.resolve(AppVersion.DATABASE_FILE_NAME);
        this.lockFile = dataDir.resolve(AppVersion.LOCK_FILE_NAME);
        this.fallbackUsed = fallbackUsed;
        this.enforcedUserRoot = enforcedUserRoot;
        this.legacyDatabase = legacyDatabase;
        this.warnings = List.copyOf(warnings);
    }

    /**
     * 生产环境解析：固定使用当前 Windows 用户的 {@code %LOCALAPPDATA%\Billing}。
     *
     * @throws AppPathsException 无法确定 LOCALAPPDATA、无法创建用户数据根，或 data.dir 越界
     */
    public static AppPaths resolve() {
        return resolveForUser(localAppDataOrThrow(), detectInstallDir());
    }

    /**
     * 可注入用户根的生产解析入口（供测试与迁移工具使用）。
     *
     * <p>该入口仍然执行完整的“data.dir 必须位于用户根内”校验；测试应传入临时 LOCALAPPDATA。
     */
    public static AppPaths resolveForUser(Path localAppData, Path installDir) {
        if (localAppData == null) {
            throw new AppPathsException("无法确定 %LOCALAPPDATA%，拒绝使用程序目录作为数据目录");
        }
        Path local = localAppData.toAbsolutePath().normalize();
        Path userRoot = local.resolve(USER_ROOT_DIR_NAME).toAbsolutePath().normalize();
        if (!ensureWritableDir(userRoot)) {
            throw new AppPathsException("无法创建或写入当前用户数据根：" + userRoot
                    + "。请检查目录权限，程序不会回退到程序目录。");
        }

        Path configDir = userRoot.resolve("config");
        if (!ensureWritableDir(configDir)) {
            throw new AppPathsException("无法创建或写入配置目录：" + configDir);
        }
        Path configFile = configDir.resolve("app.properties");
        AppConfig.writeTemplateIfAbsent(configFile);
        AppConfig config = AppConfig.load(configFile);

        Path defaultDataDir = userRoot.resolve(DATA_DIR).toAbsolutePath().normalize();
        Path dataDir = defaultDataDir;
        Optional<Path> override = config.dataDirOverride();
        if (override.isPresent()) {
            Path requested = override.get();
            if (!requested.isAbsolute()) {
                requested = userRoot.resolve(requested);
            }
            Path normalized = requested.toAbsolutePath().normalize();
            if (!normalized.startsWith(userRoot) || normalized.equals(userRoot)) {
                throw new AppPathsException("data.dir 必须位于当前用户数据根内：" + userRoot
                        + "，实际为：" + override.get());
            }
            Path relative = userRoot.relativize(normalized);
            if (relative.getNameCount() > 0 && RESERVED_DIRS.contains(relative.getName(0).toString())
                    && !normalized.startsWith(defaultDataDir)) {
                throw new AppPathsException("data.dir 不能指向 Billing 的保留目录：" + normalized);
            }
            dataDir = normalized;
        }
        if (!ensureWritableDir(dataDir)) {
            throw new AppPathsException("无法创建或写入数据目录：" + dataDir);
        }

        Path backupDir = userRoot.resolve("backup");
        Path exportDir = userRoot.resolve("export");
        Path logDir = userRoot.resolve("logs");
        Path tempDir = userRoot.resolve("temp");
        Path metadataDir = userRoot.resolve("metadata");
        for (Path dir : List.of(backupDir, exportDir, logDir, tempDir, metadataDir)) {
            if (!ensureWritableDir(dir)) {
                throw new AppPathsException("无法创建或写入 Billing 数据子目录：" + dir);
            }
        }

        List<String> warnings = new ArrayList<>();
        collectEnvironmentWarnings(dataDir, warnings);
        Optional<Path> legacy = detectLegacyDatabase(installDir, dataDir);

        return new AppPaths(installDir, userRoot, configDir, configFile, dataDir,
                backupDir, exportDir, logDir, tempDir, metadataDir, false, true,
                legacy, warnings);
    }

    /**
     * 旧测试/夹具入口：保留原来的“程序目录优先 + 回退”语义。
     *
     * <p>生产代码不得调用本方法。它存在的唯一目的，是让大量已有测试可以在临时目录中构造
     * 一个与真实安装无关的布局；安全启动守卫只对 {@link #enforcedUserRoot()} 为 true 的
     * 生产布局生效。
     */
    public static AppPaths resolve(Path installDir, Path fallbackBase) {
        List<String> warnings = new ArrayList<>();
        boolean fallbackUsed = false;

        Path primaryConfigDir = installDir.resolve("config");
        Path configDir;
        if (ensureWritableDir(primaryConfigDir)) {
            configDir = primaryConfigDir;
        } else {
            configDir = fallbackBase.resolve("config");
            ensureWritableDir(configDir);
            fallbackUsed = true;
            warnings.add("测试布局：程序目录不可写，配置已改存到：" + configDir.toAbsolutePath());
        }

        Path configFile = configDir.resolve("app.properties");
        AppConfig.writeTemplateIfAbsent(configFile);
        AppConfig config = AppConfig.load(configFile);

        Optional<Path> override = config.dataDirOverride();
        Path dataDir;
        Path anchor;
        if (override.isPresent()) {
            dataDir = override.get().toAbsolutePath().normalize();
            if (!ensureWritableDir(dataDir)) {
                dataDir = fallbackBase.resolve(DATA_DIR);
                ensureWritableDir(dataDir);
                fallbackUsed = true;
                warnings.add("测试布局：配置的数据目录不可写（" + override.get() + "），已改存到："
                        + dataDir.toAbsolutePath());
                anchor = fallbackBase;
            } else {
                anchor = dataDir;
            }
        } else if (ensureWritableDir(installDir.resolve(DATA_DIR))) {
            dataDir = installDir.resolve(DATA_DIR);
            anchor = installDir;
        } else {
            dataDir = fallbackBase.resolve(DATA_DIR);
            ensureWritableDir(dataDir);
            fallbackUsed = true;
            warnings.add("测试布局：程序目录不可写，数据已改存到：" + dataDir.toAbsolutePath());
            anchor = fallbackBase;
        }

        Path backupDir = anchor.resolve("backup");
        Path exportDir = anchor.resolve("export");
        Path logDir = anchor.resolve("logs");
        Path tempDir = anchor.resolve("temp");
        Path metadataDir = anchor.resolve("metadata");
        ensureWritableDir(backupDir);
        ensureWritableDir(exportDir);
        ensureWritableDir(logDir);
        ensureWritableDir(tempDir);
        ensureWritableDir(metadataDir);

        collectEnvironmentWarnings(dataDir, warnings);
        return new AppPaths(installDir, fallbackBase, configDir, configFile, dataDir,
                backupDir, exportDir, logDir, tempDir, metadataDir, fallbackUsed, false,
                Optional.empty(), warnings);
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

    /** 当前 Windows 用户的 LOCALAPPDATA；缺失时失败关闭，不退回 user.home/程序目录。 */
    public static Path localAppDataOrThrow() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData == null || localAppData.isBlank()) {
            throw new AppPathsException("无法读取 %LOCALAPPDATA%，拒绝选择数据目录。"
                    + "请在正常 Windows 用户会话中启动 Billing。");
        }
        Path path = Path.of(localAppData).toAbsolutePath().normalize();
        if (!path.isAbsolute()) {
            throw new AppPathsException("%LOCALAPPDATA% 不是绝对路径：" + localAppData);
        }
        return path;
    }

    /** 旧接口：返回 {@code %LOCALAPPDATA%\Billing}（测试/兼容用）。 */
    public static Path defaultFallbackBase() {
        return localAppDataOrThrow().resolve(USER_ROOT_DIR_NAME).toAbsolutePath().normalize();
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
     * 检测旧布局数据库。只作为“发现旧数据、阻止新建空库”的提示，不在生产启动流程中自动迁移。
     */
    private static Optional<Path> detectLegacyDatabase(Path installDir, Path newDataDir) {
        if (installDir == null) {
            return Optional.empty();
        }
        Path old = installDir.resolve(DATA_DIR).resolve(AppVersion.DATABASE_FILE_NAME)
                .toAbsolutePath().normalize();
        if (!old.equals(newDataDir.resolve(AppVersion.DATABASE_FILE_NAME))
                && Files.isRegularFile(old)) {
            return Optional.of(old);
        }
        return Optional.empty();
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

    /** 用户数据根（生产环境为 {@code %LOCALAPPDATA%\Billing}）。 */
    public Path userRoot() {
        return userRoot;
    }

    /** 兼容旧代码：回退基准等同于用户数据根。 */
    public Path fallbackBase() {
        return userRoot;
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

    public Path tempDir() {
        return tempDir;
    }

    public Path metadataDir() {
        return metadataDir;
    }

    public Path databaseFile() {
        return databaseFile;
    }

    public Path lockFile() {
        return lockFile;
    }

    /** 是否发生过目录回退——仅旧测试布局可能为 true；生产布局恒为 false。 */
    public boolean fallbackUsed() {
        return fallbackUsed;
    }

    /** 是否执行“每用户强制布局”与安全守卫。生产入口为 true。 */
    public boolean enforcedUserRoot() {
        return enforcedUserRoot;
    }

    /** 旧布局数据库（程序目录 data/billing.db）；生产启动会据此阻止新建空库。 */
    public Optional<Path> legacyDatabase() {
        return legacyDatabase;
    }

    /** 环境警告（云同步目录、磁盘空间不足等），启动时需展示给用户。 */
    public List<String> warnings() {
        return warnings;
    }
}

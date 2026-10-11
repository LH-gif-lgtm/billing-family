package com.billing.app;

import com.billing.db.Database;

/**
 * 应用级依赖装配点（唯一装配点，见 docs/DESIGN.md §3.2）。
 *
 * <p>不使用任何 DI 框架：启动时按固定顺序手工装配，调用链在 IDE 中可全程跳转、启动时间可忽略。
 *
 * <p>装配顺序（也是启动顺序，见 docs/DESIGN.md §6.9）：
 * {@code Config → Paths → Logging → SingleInstanceLock → Database（连接/迁移/首次初始化）
 * → Repository* → Service*}。阶段 3 已装配到 Database。
 */
public final class AppContext {

    private static AppContext current;

    private final AppPaths paths;
    private final AppConfig config;
    private final SingleInstanceLock instanceLock;
    private final Database database;
    private final AppServices services;
    private final StartupState startupState;
    private final Throwable startupError;

    private AppContext(AppPaths paths, AppConfig config, SingleInstanceLock instanceLock,
                       Database database, AppServices services, StartupState startupState,
                       Throwable startupError) {
        this.paths = paths;
        this.config = config;
        this.instanceLock = instanceLock;
        this.database = database;
        this.services = services;
        this.startupState = startupState;
        this.startupError = startupError;
    }

    /** 正常启动（已持有单实例锁且数据库可用）。 */
    public static AppContext normal(AppPaths paths, AppConfig config, SingleInstanceLock lock,
                                   Database database, AppServices services) {
        return new AppContext(paths, config, lock, database, services, StartupState.NORMAL, null);
    }

    /** 已有实例在运行（未持有锁），界面只提示并退出。 */
    public static AppContext alreadyRunning(AppPaths paths, AppConfig config) {
        return new AppContext(paths, config, null, null, null, StartupState.ALREADY_RUNNING, null);
    }

    /**
     * 数据库不可用：界面必须阻断式提示（G-36），绝不静默继续。
     *
     * <p>注意此时仍未持有锁——数据库打不开时不应占用单实例锁，好让用户能立刻再试一次。
     */
    public static AppContext databaseFailure(AppPaths paths, AppConfig config, Throwable failure) {
        return new AppContext(paths, config, null, null, null, StartupState.DATABASE_ERROR, failure);
    }

    /** 启动时由 {@code Launcher} 装配并注册。 */
    public static void install(AppContext context) {
        current = context;
    }

    /** 取当前上下文；尚未装配时抛异常（属于编程错误，不是用户可见错误）。 */
    public static AppContext current() {
        if (current == null) {
            throw new IllegalStateException("AppContext 尚未装配：启动流程未正确执行");
        }
        return current;
    }

    public AppPaths paths() {
        return paths;
    }

    public AppConfig config() {
        return config;
    }

    /** 单实例锁；{@link StartupState#ALREADY_RUNNING} 与数据库失败时为 null。 */
    public SingleInstanceLock instanceLock() {
        return instanceLock;
    }

    /** 数据库门面；仅在 {@link StartupState#NORMAL} 时非 null。 */
    public Database database() {
        if (database == null) {
            throw new IllegalStateException("数据库尚未就绪（启动状态：" + startupState + "）");
        }
        return database;
    }

    /** 仓储与服务；仅在 {@link StartupState#NORMAL} 时非 null。 */
    public AppServices services() {
        if (services == null) {
            throw new IllegalStateException("服务尚未就绪（启动状态：" + startupState + "）");
        }
        return services;
    }

    public boolean hasDatabase() {
        return database != null;
    }

    public StartupState startupState() {
        return startupState;
    }

    /** 启动期错误（{@link StartupState#DATABASE_ERROR} 时非 null）。 */
    public Throwable startupError() {
        return startupError;
    }
}

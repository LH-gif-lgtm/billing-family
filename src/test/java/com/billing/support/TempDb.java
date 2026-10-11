package com.billing.support;

import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import java.nio.file.Path;

/**
 * 测试辅助：在临时目录里准备一个真实的、已迁移完成的数据库。
 *
 * <p>刻意使用<b>真实文件数据库</b>而不是内存库：本项目的关键行为（WAL、事务回滚、
 * 外键、{@code VACUUM INTO} 快照、文件锁）都依赖真实文件语义，用内存库测试会得到
 * "通过但不可信"的结果。
 */
public final class TempDb {

    private TempDb() {
    }

    /** 目录布局（程序目录与回退目录都落在临时目录内，绝不触碰真实用户数据）。 */
    public static AppPaths paths(Path tempDir) {
        return AppPaths.resolve(tempDir.resolve("prog"), tempDir.resolve("fallback"));
    }

    /** 打开一个结构已迁移、已含首次运行初始化数据的数据库。 */
    public static Database freshDatabase(Path tempDir) {
        return Database.open(paths(tempDir), AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
    }
}

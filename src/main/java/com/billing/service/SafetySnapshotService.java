package com.billing.service;

import com.billing.backup.DbSnapshot;
import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 危险操作前的安全快照（G-32）。
 *
 * <p>契约只有一条，但它决定了整个防护是否有效：<b>快照失败时调用方必须中止操作</b>。
 * "备份失败也继续"等于没有备份——用户在误操作后才发现"当时那个快照其实没生成"。
 * 因此 {@link #beforeOperation} 失败时抛异常，调用方不得吞掉。
 *
 * <p>阶段 13 的 BackupManager 会在保留策略与登记表之上接替这个角色（含「数据安全中心」的列表）；
 * 本类在那之前提供"能立刻用起来"的最小完整能力（生成 + 校验），而不是留一个 TODO。
 */
public final class SafetySnapshotService {

    private static final Logger log = LoggerFactory.getLogger(SafetySnapshotService.class);

    private final ConnectionManager connections;
    private final Path backupDir;
    private final int schemaVersion;

    public SafetySnapshotService(ConnectionManager connections, Path backupDir, int schemaVersion) {
        this.connections = connections;
        this.backupDir = backupDir;
        this.schemaVersion = schemaVersion;
    }

    /**
     * 生成一次危险操作前的快照。
     *
     * @param trigger 触发来源（写入文件名，便于事后辨认，如 {@code BATCH}、{@code RECALC}、{@code IMPORT}）
     * @return 快照文件路径
     * @throws DbException 快照失败——调用方必须据此中止主操作
     */
    public Path beforeOperation(String trigger) {
        Path snapshot = DbSnapshot.create(connections, backupDir, "PRE_" + trigger, schemaVersion);
        log.info("危险操作前已生成快照（{}）：{}", trigger, snapshot);
        return snapshot;
    }

    /** 备份目录（供界面"打开备份目录"使用）。 */
    public Path backupDir() {
        return backupDir;
    }
}

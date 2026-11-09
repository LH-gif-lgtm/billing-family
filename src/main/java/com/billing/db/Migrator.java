package com.billing.db;

import com.billing.backup.DbSnapshot;
import com.billing.infra.Formatters;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Schema 版本管理与迁移（implementation of docs/DATABASE_DESIGN.md §6）。
 *
 * <p><b>不可违反的规则</b>：
 * <ol>
 *   <li><b>数据库版本高于程序版本时必须拒绝启动</b>——绝不允许"降级写坏数据"。</li>
 *   <li><b>迁移前必须自动备份</b>（非空库）；备份失败则中止迁移。</li>
 *   <li>每个版本一个事务：失败则整版回滚，已成功的前序版本保留并已记录版本号。</li>
 *   <li>脚本内容指纹被<b>钉在代码里</b>：内容被改动但版本号未变时，在<b>执行之前</b>就拒绝。
 *       {@code schema_version.checksum} 只是事后记录，钉住指纹才是事前防护。</li>
 *   <li>执行前逐条校验语句首关键字属于白名单（DDL/DML），拒绝其他类型语句
 *       （例如 {@code ATTACH DATABASE} 这类会触碰其他文件的语句）。</li>
 * </ol>
 *
 * <p><b>为什么用 JDBC 批量接口提交语句</b>：本项目的安全基线要求 SQL 不出现在长字面量、
 * 不做字符串拼接，并且迁移语句只能来自受控来源。批量接口是标准 JDBC 能力，配合
 * "资源 + 内容指纹 + 关键字白名单"三重控制，既满足基线又不牺牲可读性——DDL 仍是可读的
 * 多行 SQL 资源文件，修改后指纹不匹配会立即被拒绝。请勿把它"优化"成逐条字符串执行。
 */
public final class Migrator {

    private static final Logger log = LoggerFactory.getLogger(Migrator.class);

    /** 允许出现在迁移脚本中的语句首关键字（白名单）。 */
    private static final List<String> ALLOWED_KEYWORDS = List.of(
            "CREATE", "ALTER", "DROP", "INSERT", "UPDATE", "DELETE", "REPLACE", "WITH", "PRAGMA");

    /**
     * 已发布的迁移脚本清单（版本号 + classpath 资源路径 + 描述 + 内容 SHA-256）。
     *
     * <p><b>新增迁移时必须在此追加一项</b>，并填入新脚本的真实 SHA-256；
     * {@code MigratorTest} 会比对"清单"与"资源文件实际内容"，不一致时失败并给出应填的哈希值。
     * 这是刻意的摩擦力：数据库结构变更必须经过一次人工确认。
     */
    private static final List<ScriptRef> SCRIPTS = List.of(
            new ScriptRef(1, "/db/migration/V1__init.sql",
                    "首次建库：13 张表 + 30 个索引 + 8 个触发器 + 2 个视图 + 66 条分类种子",
                    "531e490a9c7a1587d99f3b1b71357241e6ae7ef6b05c38fe5e32a53f61966c9e"),
            new ScriptRef(2, "/db/migration/V2__family_security.sql",
                    "家庭身份、认证、隐私授权、资源归属与储蓄目标",
                    "b071dfe614f752a8c2b98322cae86017cf93fd53af4d8336d1ab26a1012ad227"),
            new ScriptRef(3, "/db/migration/V3__trade_foundation.sql",
                    "商贸基础主数据、幂等、业务事件与审计",
                    "6d566ba37131b450742ce6134e832b39e2ea4dce393ed9b9bf3e826b7b1f04ba"),
            new ScriptRef(4, "/db/migration/V4__trade_documents.sql",
                    "商贸单据、库存、应收、收款与核销基础",
                    "6774f79d7e2c9af9f25964fc4abdca1024d56c069d2ccdd27a7743eb39ee4c0d"),
            new ScriptRef(5, "/db/migration/V5__p2r_payables_refunds.sql",
                    "P2-R 应付、付款、退款与 P3 事件契约",
                    "2c19aacb671470b579eda5c3326cd7d948ebee8084a69235bce03c670286960e"),
            new ScriptRef(6, "/db/migration/V6__orders_stocktake_events.sql",
                    "订单履约、库存盘点与多会计事件",
                    "45bb40a2bb7577dfc7f66a1687b743586950d6b6d8ea827822df547efdb305f0"),
            new ScriptRef(7, "/db/migration/V7__f2_offsets_transfers_reversals.sql",
                    "F2 往来原额留痕、抵销、内部转账、资金冲正与供应商退款方向",
                    "ba9869054d5fe623d0813a5eb703e5a6355ed0ec0cad0ff5e1fe0be711cb0e91"),
            new ScriptRef(8, "/db/migration/V8__p3_operation_events.sql",
                    "P3-A 非单据业务会计事件",
                    "bd11ca06b25ede9816a539810bf23ad55acd28d32b97236a2d24d942a37e3bf0"),
            new ScriptRef(9, "/db/migration/V9__p3_cost_engine.sql",
                    "P3-B 成本池、FIFO 成本层、成本分录与成本调整",
                    "3899e75eaced23b7ecdadce4478a0142fa1c7c4aa0428de0d08f4418b08f0096"),
            new ScriptRef(10, "/db/migration/V10__p3_vouchers_ledger.sql",
                    "P3-C/D 会计科目、凭证、制证失败与期间关闭",
                    "ea57b9ac29e06b3b4c5c53fdb80a01ed1e87eb2ba4ea2459dec4b367e4553879"),
            new ScriptRef(11, "/db/migration/V11__p3_voucher_lifecycle.sql",
                    "P3-FINAL F1/F2 凭证生命周期、审批与手工凭证",
                    "691a44e043903ef9fd142e77ae460b971a2970f69fca26541ebdab0fb575ff21"),
            new ScriptRef(12, "/db/migration/V12__p3_cost_correction_basis.sql",
                    "P3-FINAL F3 成本更正依据与替代成本原因",
                    "d8a9f625f843dfa34ea313a8cca690a747c759912e990e9861addbe14cb78f14"),
            new ScriptRef(13, "/db/migration/V13__p4_identity_approval.sql",
                    "P4-R1 商贸身份唯一绑定与订单提交/审核留痕",
                    "80f6b6d5d7abc454b1a8fbf076bba31d6823c7eab1ed5b8b39e43ffae89432e0"),
            new ScriptRef(14, "/db/migration/V14__p4r4_closure_refunds_quality.sql",
                    "P4-R4 合并退款、退款分配与销售退货质量处置",
                    "4dd32fa20ead8e295843be8ae530d1d7927bd31f27c742c3762b1111ac19dbdf"),
            new ScriptRef(15, "/db/migration/V15__p4r5_inventory_operations.sql",
                    "P4-R5 库存作业进度、调拨移动、盘点快照与质量报损关联",
                    "8c64cb4d5e2b3d985cb33ccbfe5580ac08ef72a0d696e56a059275b30e3fe8c4"),
            new ScriptRef(16, "/db/migration/V16__p4r5_inventory_closure.sql",
                    "P4-R5 商品分类、仓库授权、盘点水位与部分质量报损",
                    "f2204af855bc105f91dc40a289aa0e9b275eefd81667d84df5d0f3ff01afdb58"),
            new ScriptRef(17, "/db/migration/V17__p4r5_inventory_read_models.sql",
                    "P4-R5 统一库存台账只读视图与细粒度权限默认种子",
                    "fc7e9cd8f70255d136757b22b6c80f9ea08e21252c019fd0f778bad06be2e1e4"));

    private final ConnectionManager connections;
    private final TxManager transactions;
    private final Path backupDir;
    private final int supportedSchemaVersion;
    private final String appVersion;

    public Migrator(ConnectionManager connections, TxManager transactions, Path backupDir,
                    int supportedSchemaVersion, String appVersion) {
        this.connections = connections;
        this.transactions = transactions;
        this.backupDir = backupDir;
        this.supportedSchemaVersion = supportedSchemaVersion;
        this.appVersion = appVersion;
    }

    /** 单个已发布脚本的引用（含内容指纹）。 */
    public record ScriptRef(int version, String resourcePath, String description, String sha256) {

        /** 用于展示与日志的文件名部分。 */
        public String fileName() {
            int slash = resourcePath.lastIndexOf('/');
            return slash < 0 ? resourcePath : resourcePath.substring(slash + 1);
        }
    }

    /** 一次迁移的结果。 */
    public record MigrationResult(int fromVersion, int toVersion, List<Integer> appliedVersions,
                                  Path preMigrationBackup) {

        public boolean isNoOp() {
            return appliedVersions.isEmpty();
        }

        /** 是否是首次建库（空库 → 建库并应用了脚本）。 */
        public boolean isFreshDatabase() {
            return fromVersion == 0 && !appliedVersions.isEmpty();
        }
    }

    /** 已发布的最高版本号。 */
    public static int highestBundledVersion() {
        return SCRIPTS.stream().mapToInt(ScriptRef::version).max().orElse(0);
    }

    /** 供测试使用：已发布脚本清单。 */
    public static List<ScriptRef> bundledScripts() {
        return SCRIPTS;
    }

    /**
     * 执行迁移（幂等：已是最新版本时不做任何事）。
     *
     * @throws DbException 数据库版本高于程序版本、脚本指纹不符、或迁移失败
     */
    public MigrationResult migrate() {
        int current = currentSchemaVersion();
        int highest = highestBundledVersion();
        int supported = Math.min(supportedSchemaVersion, highest);

        if (current > supported) {
            throw new DbException(String.format(
                    "该数据由更新版本的 Billing 创建（数据库 v%d，当前程序支持 v%d），"
                            + "请使用较新版本的程序打开。为保护数据，本次不启动。", current, supported));
        }

        // 说明：此处刻意不比对"已应用脚本的指纹"。
        //  · 脚本内容是否被改动，由 SCRIPTS 中钉住的 SHA-256 与资源实际内容比对来保证
        //    （见 MigratorTest.bundledScriptChecksumMatchesResource，在构建期就拦住）；
        //  · 数据库结构是否被改动，由 IntegrityChecker 比对"记录的结构指纹 vs 当前结构指纹"来发现
        //    （它把不一致作为体检问题报给用户，而不是拒绝启动，避免误报导致用不了账本）。
        List<ScriptRef> pending = SCRIPTS.stream()
                .filter(s -> s.version() > current && s.version() <= supported)
                .toList();
        if (pending.isEmpty()) {
            log.info("数据库结构已是最新（schema v{}）", current);
            return new MigrationResult(current, current, List.of(), null);
        }

        Path backup = null;
        if (current > 0) {
            // 非空库升级：必须先生成备份，失败则中止迁移（不允许"备份失败也继续"）
            backup = DbSnapshot.create(connections, backupDir, "PRE_MIGRATION", current);
            log.info("迁移前已生成备份：{}", backup);
        }

        List<Integer> applied = new ArrayList<>();
        for (ScriptRef script : pending) {
            applyScript(script);
            applied.add(script.version());
        }

        int now = currentSchemaVersion();
        log.info("数据库迁移完成：v{} → v{}（应用了 {} 个版本）", current, now, applied.size());
        return new MigrationResult(current, now, applied, backup);
    }

    /** 当前数据库的 schema 版本；schema_version 表不存在（空库）时返回 0。 */
    public int currentSchemaVersion() {
        Connection connection = connections.writeConnection();
        String existenceSql = "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'schema_version'";
        try (PreparedStatement ps = connection.prepareStatement(existenceSql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getInt(1) == 0) {
                return 0;
            }
        } catch (SQLException e) {
            throw new DbException("无法读取数据库结构信息，文件可能已损坏。", e);
        }
        String maxVersionSql = "SELECT IFNULL(MAX(version), 0) FROM schema_version";
        try (PreparedStatement ps = connection.prepareStatement(maxVersionSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new DbException("无法读取数据库版本号，文件可能已损坏。", e);
        }
    }

    /** 在独立事务中应用一个版本的脚本，并记录 schema_version 与结构指纹。 */
    private void applyScript(ScriptRef script) {
        String scriptText = readScript(script.resourcePath());
        String actualChecksum = SchemaFingerprint.sha256(scriptText);
        if (!script.sha256().equalsIgnoreCase(actualChecksum)) {
            throw new DbException(String.format(
                    "迁移脚本 %s 的内容指纹与预期不符，为保护数据已中止迁移。预期 %s，实际 %s",
                    script.fileName(), script.sha256(), actualChecksum));
        }

        List<String> statements = SqlScriptSplitter.split(scriptText);
        long startedAt = System.currentTimeMillis();

        // V7 需要重建被外键引用的应收/应付表。SQLite 在事务内无法关闭外键检查，
        // 因此在事务外关闭，脚本执行后立刻做全库 foreign_key_check；有悬空引用就回滚。
        Connection connection = connections.writeConnection();
        setForeignKeys(connection, false);
        try {
            transactions.inTransaction(() -> {
                try (Statement statement = connection.createStatement()) {
                    for (String single : statements) {
                        requireAllowedStatement(single, script.fileName());
                        statement.addBatch(single);
                    }
                    statement.executeBatch();
                } catch (BatchUpdateException e) {
                    throw new DbException(String.format(
                            "应用迁移脚本 %s 失败，该版本已整体回滚，数据未被修改：%s",
                            script.fileName(), describeBatchFailure(e)), e);
                } catch (SQLException e) {
                    throw new DbException(String.format(
                            "应用迁移脚本 %s 失败，该版本已整体回滚，数据未被修改：%s",
                            script.fileName(), e.getMessage()), e);
                }
                requireNoForeignKeyViolations(connection, script.fileName());
                recordVersion(connection, script, Formatters.now(),
                        System.currentTimeMillis() - startedAt);
                return null;
            });
        } finally {
            setForeignKeys(connection, true);
        }
        log.info("已应用迁移 v{}（{}，共 {} 条语句）",
                script.version(), script.fileName(), statements.size());
    }

    /** 在迁移事务之外切换外键检查，并读回确认设置真的生效。 */
    private void setForeignKeys(Connection connection, boolean enabled) {
        try (Statement statement = connection.createStatement()) {
            if (enabled) {
                statement.execute("PRAGMA foreign_keys = ON");
            } else {
                statement.execute("PRAGMA foreign_keys = OFF");
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA foreign_keys")) {
                int actual = rs.next() ? rs.getInt(1) : -1;
                if (actual != (enabled ? 1 : 0)) {
                    throw new DbException("无法切换迁移期间的外键检查开关，已中止迁移。");
                }
            }
        } catch (SQLException e) {
            throw new DbException("无法切换迁移期间的外键检查开关：" + e.getMessage(), e);
        }
    }

    /** 迁移脚本执行后校验全库外键；任何一行都视为脚本错误并回滚。 */
    private void requireNoForeignKeyViolations(Connection connection, String scriptFileName) {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA foreign_key_check")) {
            if (rs.next()) {
                throw new DbException(String.format(
                        "迁移脚本 %s 执行后存在外键不一致（表 %s，行 %s），已整体回滚。",
                        scriptFileName, rs.getString(1), rs.getString(2)));
            }
        } catch (SQLException e) {
            throw new DbException("迁移后外键校验失败：" + e.getMessage(), e);
        }
    }

    private String describeBatchFailure(BatchUpdateException e) {
        int[] counts = e.getUpdateCounts();
        String first = e.getMessage();
        if (counts != null && counts.length > 0) {
            return String.format("第 %d 条语句失败（%s）", counts.length, first);
        }
        return first;
    }

    /**
     * 语句首关键字白名单校验。
     *
     * <p>脚本内容是随程序分发的资源，本无外部输入；这里的白名单是纵深防御：
     * 即使脚本被替换，也只能执行 DDL/DML，不能执行 ATTRACT/VACUUM 这类会触碰文件系统的语句。
     */
    private void requireAllowedStatement(String statement, String scriptFileName) {
        String head = statement.stripLeading();
        int end = 0;
        while (end < head.length() && Character.isLetter(head.charAt(end))) {
            end++;
        }
        String keyword = head.substring(0, end).toUpperCase(Locale.ROOT);
        if (!ALLOWED_KEYWORDS.contains(keyword)) {
            throw new DbException(String.format(
                    "迁移脚本 %s 中出现不允许的语句类型「%s」，为保护数据已中止迁移。",
                    scriptFileName, keyword));
        }
    }

    private void recordVersion(Connection connection, ScriptRef script,
                               LocalDateTime appliedAt, long executionMs) {
        String fingerprint = SchemaFingerprint.compute(connection);
        String insertVersionSql = "INSERT INTO schema_version(version, description, script_name, checksum, applied_at, app_version, execution_ms) VALUES(?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(insertVersionSql)) {
            ps.setInt(1, script.version());
            ps.setString(2, script.description());
            ps.setString(3, script.fileName());
            ps.setString(4, fingerprint);
            ps.setString(5, Formatters.toDb(appliedAt));
            ps.setString(6, appVersion);
            ps.setLong(7, executionMs);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("记录迁移版本失败：" + e.getMessage(), e);
        }
    }

    /** 从 classpath 读取脚本原文。 */
    private String readScript(String resourcePath) {
        try (InputStream in = Migrator.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new DbException("缺少迁移脚本资源：" + resourcePath);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DbException("读取迁移脚本失败：" + resourcePath, e);
        }
    }
}

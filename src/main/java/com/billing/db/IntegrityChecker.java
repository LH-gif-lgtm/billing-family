package com.billing.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 数据库完整性检查（三层检查中的标准层与业务层，见 docs/DESIGN.md §13.5）。
 *
 * <p>检查分三部分：
 * <ol>
 *   <li><b>文件层</b>：{@code quick_check}（启动时）或 {@code integrity_check}（手动全量）。</li>
 *   <li><b>关系层</b>：{@code foreign_key_check} —— 找出孤儿引用。</li>
 *   <li><b>业务层</b>：余额与流水是否一致、作废字段是否自洽、转账字段组合是否正确、
 *       固定账单草稿与账单的关联是否完整、结构指纹是否与记录一致。</li>
 * </ol>
 *
 * <p><b>为什么业务层检查重要</b>：{@code quick_check} 只能发现文件级损坏，而"账户余额与流水
 * 不符""触发器被删除导致约束静默失效"这类问题在文件层完全健康。余额一致性正是核心不变量
 * INV-1 的自动验证手段。
 *
 * <p><b>本类只报告不修改</b>：修复必须由用户在「数据安全中心」确认后执行（G-18）。
 *
 * <p><b>书写约束</b>：每条 SQL 都以就地字面量出现在 {@code prepareStatement} 调用中，
 * 不经由方法参数或循环变量传递。因此本类刻意没有"接收 SQL 文本的辅助方法"——多写几行
 * 重复的 try-with-resources，换取"任何一条 SQL 都可在调用点直接读到"的可审计性。
 */
public final class IntegrityChecker {

    private static final Logger log = LoggerFactory.getLogger(IntegrityChecker.class);

    private final ConnectionManager connections;

    public IntegrityChecker(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 快速检查（启动时使用）：文件层 + 外键 + 余额一致性 + 结构指纹。 */
    public Report quickCheck() {
        return assemble("quick_check", runQuickCheck(), false);
    }

    /** 完整检查（数据安全中心手动触发）：integrity_check + 全部业务检查。 */
    public Report fullCheck() {
        return assemble("integrity_check", runFullIntegrityCheck(), true);
    }

    private Report assemble(String mode, List<String> integrityMessages, boolean full) {
        List<String> issues = new ArrayList<>(integrityMessages);

        List<String> foreignKeyIssues = runForeignKeyCheck();
        issues.addAll(foreignKeyIssues);

        List<BalanceDiscrepancy> balanceIssues = findBalanceDiscrepancies();
        for (BalanceDiscrepancy d : balanceIssues) {
            issues.add(String.format("账户「%s」余额与流水不符：系统记录 %d 分，流水重算 %d 分，差异 %d 分",
                    d.accountName(), d.cachedMinor(), d.computedMinor(), d.discrepancyMinor()));
        }

        if (full) {
            issues.addAll(runBusinessChecks());
        }

        SchemaFingerprint.SchemaProfile profile = SchemaFingerprint.profile(connections.writeConnection());
        String fingerprint = SchemaFingerprint.compute(connections.writeConnection());
        boolean fingerprintMatches = fingerprint.equalsIgnoreCase(recordedFingerprint());
        if (!fingerprintMatches) {
            issues.add("数据库结构与本程序的记录不一致（可能有触发器或索引被删除）。"
                    + "请到「数据安全」中查看详情；若你未手动改过数据库，建议从备份恢复。");
        }

        Report report = new Report(mode, integrityMessages.isEmpty(), integrityMessages,
                foreignKeyIssues, balanceIssues, issues, profile, fingerprint, fingerprintMatches);
        if (report.isHealthy()) {
            log.info("数据体检通过（{}）：表 {} / 索引 {} / 触发器 {} / 视图 {}",
                    mode, profile.tables(), profile.indexes(), profile.triggers(), profile.views());
        } else {
            log.warn("数据体检发现 {} 项问题（{}）", issues.size(), mode);
        }
        return report;
    }

    private List<String> runQuickCheck() {
        List<String> messages = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("PRAGMA quick_check");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String line = rs.getString(1);
                if (line != null && !"ok".equalsIgnoreCase(line.strip())) {
                    messages.add("数据库完整性检查：" + line);
                }
            }
        } catch (SQLException e) {
            messages.add("无法执行完整性检查：" + e.getMessage());
        }
        return messages;
    }

    private List<String> runFullIntegrityCheck() {
        List<String> messages = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("PRAGMA integrity_check");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String line = rs.getString(1);
                if (line != null && !"ok".equalsIgnoreCase(line.strip())) {
                    messages.add("数据库完整性检查：" + line);
                }
            }
        } catch (SQLException e) {
            messages.add("无法执行完整性检查：" + e.getMessage());
        }
        return messages;
    }

    private List<String> runForeignKeyCheck() {
        List<String> issues = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("PRAGMA foreign_key_check");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                issues.add(String.format("存在孤儿引用：表 %s 第 %s 行引用了不存在的父记录",
                        rs.getString(1), rs.getString(2)));
            }
        } catch (SQLException e) {
            issues.add("无法执行外键检查：" + e.getMessage());
        }
        return issues;
    }

    /** 余额与流水不一致的账户（INV-1 的自动验证）。 */
    public List<BalanceDiscrepancy> findBalanceDiscrepancies() {
        List<BalanceDiscrepancy> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT account_id, account_name, cached_balance_minor, computed_balance_minor, discrepancy_minor FROM v_account_ledger_balance WHERE discrepancy_minor <> 0");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new BalanceDiscrepancy(rs.getLong(1), rs.getString(2),
                        rs.getLong(3), rs.getLong(4), rs.getLong(5)));
            }
        } catch (SQLException e) {
            throw new DbException("检查余额一致性失败：" + e.getMessage(), e);
        }
        return result;
    }

    private String recordedFingerprint() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT checksum FROM schema_version ORDER BY version DESC LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? String.valueOf(rs.getString(1)) : "";
        } catch (SQLException e) {
            return "";
        }
    }

    /** 业务层一致性检查（全部是 COUNT 查询，不修改任何数据）。 */
    private List<String> runBusinessChecks() {
        List<String> issues = new ArrayList<>();
        addIfPositive(issues, countVoidWithoutReason(), "存在已作废但缺少作废原因或作废时间的账单");
        addIfPositive(issues, countNormalWithVoidFields(), "存在未作废却带作废信息的账单");
        addIfPositive(issues, countBadTransfers(), "存在字段组合不合法的转账记录");
        addIfPositive(issues, countBadNonTransfers(), "存在字段组合不合法的收支记录");
        addIfPositive(issues, countSelfTransfers(), "存在转入转出为同一账户的转账记录");
        addIfPositive(issues, countOrphanOccurrences(), "存在已确认但没有对应账单的固定账单草稿");
        addIfPositive(issues, countBadBudgets(), "存在提醒阈值顺序错误的预算");
        if (countActiveAccounts() == 0) {
            issues.add("没有任何启用中的账户，程序将无法记账");
        }
        return issues;
    }

    private void addIfPositive(List<String> issues, long count, String message) {
        if (count > 0) {
            issues.add(String.format("%s（%d 条）", message, count));
        }
    }

    private long countVoidWithoutReason() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn WHERE status = 'VOID' AND (void_reason IS NULL OR voided_at IS NULL)");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countNormalWithVoidFields() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn WHERE status = 'NORMAL' AND (void_reason IS NOT NULL OR voided_at IS NOT NULL)");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countBadTransfers() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn WHERE txn_type = 'TRANSFER' AND (target_account_id IS NULL OR category_id IS NOT NULL)");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countBadNonTransfers() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn WHERE txn_type <> 'TRANSFER' AND (target_account_id IS NOT NULL OR category_id IS NULL)");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countSelfTransfers() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM txn WHERE account_id = IFNULL(target_account_id, -1)");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countOrphanOccurrences() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM recurring_occurrence WHERE status = 'CONFIRMED' AND confirmed_txn_id IS NULL");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countBadBudgets() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM budget WHERE warn_percent >= alert_percent OR alert_percent >= severe_percent");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    private long countActiveAccounts() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM account WHERE status = 'ACTIVE'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("业务检查失败：" + e.getMessage(), e);
        }
    }

    /** 余额差异条目。 */
    public record BalanceDiscrepancy(long accountId, String accountName, long cachedMinor,
                                     long computedMinor, long discrepancyMinor) {
    }

    /** 体检报告。 */
    public record Report(String mode, boolean integrityOk, List<String> integrityMessages,
                         List<String> foreignKeyIssues, List<BalanceDiscrepancy> balanceIssues,
                         List<String> issues, SchemaFingerprint.SchemaProfile profile,
                         String fingerprint, boolean fingerprintMatches) {

        /** 是否完全健康。 */
        public boolean isHealthy() {
            return issues.isEmpty();
        }

        /** 一句话结论，用于界面显示。 */
        public String summary() {
            if (isHealthy()) {
                return "数据体检通过，未发现问题。";
            }
            return String.format("数据体检发现 %d 项需要关注的问题。", issues.size());
        }
    }
}

package com.billing.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 简单计数类统计（供启动日志与诊断 CLI 使用）。
 *
 * <p><b>为什么需要这个类</b>：启动流程与诊断工具都需要"账单几笔、账户几个"这类数字，
 * 而它们不该在 {@code Launcher} 或界面层直接写 SQL（架构测试 T-Arch-03 会拦住）。
 * 把这类只读计数集中在这里，既守住分层，又避免同一句 COUNT 在多处各写一遍。
 *
 * <p>报表类的复杂聚合不属于这里（那属于阶段 11 的 Repository），本类刻意只做单表计数。
 *
 * <p>书写约束：每个方法自带就地字面量 SQL，不设"接收 SQL 文本的辅助方法"（详见 Migrator 类注释）。
 */
public final class DbStatistics {

    private DbStatistics() {
    }

    public static long accountCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM account");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计账户数量失败：" + e.getMessage(), e);
        }
    }

    public static long activeAccountCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM account WHERE status = 'ACTIVE'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计启用账户失败：" + e.getMessage(), e);
        }
    }

    public static long categoryCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM category");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计分类数量失败：" + e.getMessage(), e);
        }
    }

    public static long memberCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM member");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计成员数量失败：" + e.getMessage(), e);
        }
    }

    public static long transactionCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计账单数量失败：" + e.getMessage(), e);
        }
    }

    public static long voidTransactionCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM txn WHERE status = 'VOID'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计作废账单失败：" + e.getMessage(), e);
        }
    }

    public static long backupRecordCount(ConnectionManager connections) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement("SELECT COUNT(*) FROM backup_record");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计备份记录失败：" + e.getMessage(), e);
        }
    }
}

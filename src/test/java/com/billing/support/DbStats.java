package com.billing.support;

import com.billing.db.Database;
import com.billing.db.DbException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 测试用统计查询：每个统计各有一个自带就地字面量 SQL 的方法。
 *
 * <p>刻意不提供"传入 SQL 的通用计数方法"——那会让测试代码出现 SQL 变量传递，
 * 与主代码的安全基线不一致（详见 {@code Migrator} 类注释）。因此这里多写几行重复的
 * try-with-resources，换取每条 SQL 都能在调用点被直接读到。
 */
public final class DbStats {

    private DbStats() {
    }

    public static long accountCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM account");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计账户数量失败：" + e.getMessage(), e);
        }
    }

    public static long activeAccountCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM account WHERE status = 'ACTIVE'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计启用账户失败：" + e.getMessage(), e);
        }
    }

    public static long accountCountByName(Database database, String name) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM account WHERE name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new DbException("按名称统计账户失败：" + e.getMessage(), e);
        }
    }

    public static long memberCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM member");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计成员数量失败：" + e.getMessage(), e);
        }
    }

    public static long defaultMemberCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM member WHERE is_default = 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计默认成员失败：" + e.getMessage(), e);
        }
    }

    public static long categoryCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM category");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计分类数量失败：" + e.getMessage(), e);
        }
    }

    public static long systemCategoryCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM category WHERE is_system = 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计系统分类失败：" + e.getMessage(), e);
        }
    }

    /** 不计入统计的分类数量（必须为 2：收入侧与支出侧的「余额调整」）。 */
    public static long excludedFromStatsCategoryCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM category WHERE exclude_from_stats = 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计不计入统计的分类失败：" + e.getMessage(), e);
        }
    }

    public static long hiddenCategoryCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM category WHERE is_hidden = 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计隐藏分类失败：" + e.getMessage(), e);
        }
    }

    public static long categoryCountByNameAndType(Database database, String name, String txnType) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM category WHERE name = ? AND txn_type = ?")) {
            ps.setString(1, name);
            ps.setString(2, txnType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new DbException("按名称与类型统计分类失败：" + e.getMessage(), e);
        }
    }

    /** 「其他」等名字在两级分类里都可能出现（如「购物 → 其他」），因此统计顶级分类必须限定 parent_id IS NULL。 */
    public static long topLevelCategoryCountByNameAndType(Database database, String name, String txnType) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM category WHERE name = ? AND txn_type = ? AND parent_id IS NULL")) {
            ps.setString(1, name);
            ps.setString(2, txnType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new DbException("按名称与类型统计顶级分类失败：" + e.getMessage(), e);
        }
    }

    public static long settingCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM app_setting");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计设置项失败：" + e.getMessage(), e);
        }
    }

    public static long txnCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM txn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计账单数量失败：" + e.getMessage(), e);
        }
    }

    public static long voidTxnCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM txn WHERE status = 'VOID'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计作废账单失败：" + e.getMessage(), e);
        }
    }

    public static long schemaObjectCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM sqlite_master WHERE name NOT LIKE 'sqlite_%'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计结构对象失败：" + e.getMessage(), e);
        }
    }

    /** 余额与流水不符的账户数（INV-1 的判据，健康值必须为 0）。 */
    public static long balanceDiscrepancyCount(Database database) {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement("SELECT COUNT(*) FROM v_account_ledger_balance WHERE discrepancy_minor <> 0");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (SQLException e) {
            throw new DbException("统计余额差异失败：" + e.getMessage(), e);
        }
    }
}

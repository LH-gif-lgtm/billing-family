package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 预算数据访问。
 *
 * <p>两个要点：
 * <ol>
 *   <li><b>总预算用 {@code category_id IS NULL} 表达</b>。SQLite 中 NULL 互不相等，所以"同一周期
 *       只能有一条总预算"靠的是数据库的部分唯一索引 {@code ux_budget_total}，而不是普通唯一索引。
 *       查询某条预算时用 {@code IFNULL(category_id, -1) = ?} 把 NULL 归一成一个普通值参与比较
 *       （这条写法与 TxnRepository 的筛选条件同一套路，见 BUG-021）。</li>
 *   <li><b>删除是真的删除</b>：预算不是财务记录，删掉不会让历史账目失去解释——它只表达"以后不打算
 *       这么花了"。这与账户/分类/账单"只能停用、不许物理删除"是不同性质的规则，因此不冲突。</li>
 * </ol>
 */
public final class BudgetRepository {

    /** 总预算在查询参数中的占位值（NULL 在 SQL 里无法用等号比较）。 */
    private static final long NO_CATEGORY = -1L;

    private final ConnectionManager connections;

    public BudgetRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 新增预算，返回其 id。 */
    public long insert(Budget budget) {
        String insertSql = "INSERT INTO budget(period_type, period_key, category_id, amount_minor, warn_percent, alert_percent, severe_percent, status, remark, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, budget.periodType().dbValue());
            ps.setString(2, budget.periodKey());
            JdbcSupport.setNullableLong(ps, 3, budget.categoryId());
            ps.setLong(4, budget.amount().toMinor());
            ps.setInt(5, budget.warnPercent());
            ps.setInt(6, budget.alertPercent());
            ps.setInt(7, budget.severePercent());
            ps.setString(8, budget.status().dbValue());
            JdbcSupport.setNullableString(ps, 9, budget.remark());
            ps.setString(10, now);
            ps.setString(11, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "新增预算"), e);
        }
        return lastInsertId();
    }

    /**
     * 更新预算的金额、提醒线、状态与备注。
     *
     * <p><b>不更新周期与分类</b>：它们是这条预算的"身份"，改身份应当走"删除后另建"，
     * 否则两次"覆盖保存"之间会静默产生一条指向另一个分类的预算。
     */
    public void update(Budget budget) {
        String updateSql = "UPDATE budget SET amount_minor = ?, warn_percent = ?, alert_percent = ?, severe_percent = ?, status = ?, remark = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, budget.amount().toMinor());
            ps.setInt(2, budget.warnPercent());
            ps.setInt(3, budget.alertPercent());
            ps.setInt(4, budget.severePercent());
            ps.setString(5, budget.status().dbValue());
            JdbcSupport.setNullableString(ps, 6, budget.remark());
            ps.setString(7, Formatters.toDb(Formatters.now()));
            ps.setLong(8, requireId(budget.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改预算"), e);
        }
    }

    public void updateStatus(long budgetId, ActiveStatus status) {
        String updateSql = "UPDATE budget SET status = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, status.dbValue());
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, budgetId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改预算状态"), e);
        }
    }

    public void deleteById(long budgetId) {
        String deleteSql = "DELETE FROM budget WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(deleteSql)) {
            ps.setLong(1, budgetId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "删除预算"), e);
        }
    }

    public Optional<Budget> findById(long budgetId) {
        String querySql = "SELECT * FROM budget WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, budgetId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toBudget(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取预算"), e);
        }
    }

    /**
     * 定位"某周期 + 某分类（可为总预算）"的那条预算。
     *
     * <p>写入前的查重与"复制上月预算"都用它。{@code categoryId} 为 null 时按总预算查找。
     */
    public Optional<Budget> findOne(BudgetPeriod periodType, String periodKey, Long categoryId) {
        String querySql = "SELECT * FROM budget WHERE period_type = ? AND period_key = ? AND IFNULL(category_id, -1) = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, periodType.dbValue());
            ps.setString(2, periodKey);
            ps.setLong(3, categoryId == null ? NO_CATEGORY : categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toBudget(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取预算"), e);
        }
    }

    /** 某个周期的全部预算，总预算排在最前（P-13 的固定顺序）。 */
    public List<Budget> findByPeriod(BudgetPeriod periodType, String periodKey) {
        String querySql = "SELECT * FROM budget WHERE period_type = ? AND period_key = ? ORDER BY CASE WHEN category_id IS NULL THEN 0 ELSE 1 END, id";
        List<Budget> budgets = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, periodType.dbValue());
            ps.setString(2, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    budgets.add(RowMappers.toBudget(rs));
                }
            }
            return budgets;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取预算列表"), e);
        }
    }

    /** 某个周期启用中的预算（P-13 的进度条只显示启用项）。 */
    public List<Budget> findActiveByPeriod(BudgetPeriod periodType, String periodKey) {
        String querySql = "SELECT * FROM budget WHERE period_type = ? AND period_key = ? AND status = 'ACTIVE' ORDER BY CASE WHEN category_id IS NULL THEN 0 ELSE 1 END, id";
        List<Budget> budgets = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, periodType.dbValue());
            ps.setString(2, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    budgets.add(RowMappers.toBudget(rs));
                }
            }
            return budgets;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取启用预算"), e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM budget";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计预算"), e);
        }
    }

    /** 某分类被多少条预算引用（分类停用/删除前的影响面提示）。 */
    public long countByCategory(long categoryId) {
        String countSql = "SELECT COUNT(*) FROM budget WHERE category_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类预算"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("新增预算后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回新增预算编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("预算尚未保存，无法修改");
        }
        return id;
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("ux_budget_total") || message.contains("ux_budget_cat")
                || message.contains("budget.period_key")) {
            return action + "失败：该周期（该分类）已经有预算了。数据没有被修改。"
                    + "请刷新后重试——系统会把新数值合并到已有预算上。";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：预算关联的分类不存在。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：预算数值不符合规定"
                    + "（金额需大于 0、提醒线需依次增大 提醒<超支<严重超支）。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 收支分类数据访问（两级树）。
 *
 * <p><b>没有 delete 方法</b>：分类只能停用（G-22）。已存在历史账单的分类一旦被物理删除，
 * 历史统计就会失去解释，因此删除入口在这里根本不存在——不是"被校验拦住"，
 * 而是"没有这个能力"。数据库外键（RESTRICT）与触发器是第二层兜底。
 *
 * <p>层级与类型一致性（最多两级、子分类类型必须与父分类一致）由数据库触发器守住；
 * 本层的 {@link #insert} 会把这些约束错误翻译成用户能看懂的话。
 */
public final class CategoryRepository {

    private final ConnectionManager connections;

    public CategoryRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 新增分类，返回其 id。 */
    public long insert(Category category) {
        String insertSql = "INSERT INTO category(name, txn_type, parent_id, level, status, exclude_from_stats, is_system, is_hidden, sort_order, icon, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, category.name());
            ps.setString(2, category.type().dbValue());
            JdbcSupport.setNullableLong(ps, 3, category.parentId());
            ps.setInt(4, category.level());
            ps.setString(5, category.status().dbValue());
            ps.setInt(6, category.excludeFromStats() ? 1 : 0);
            ps.setInt(7, category.isSystem() ? 1 : 0);
            ps.setInt(8, category.isHidden() ? 1 : 0);
            ps.setInt(9, category.sortOrder());
            JdbcSupport.setNullableString(ps, 10, category.icon());
            ps.setString(11, now);
            ps.setString(12, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "新增分类"), e);
        }
        return lastInsertId();
    }

    /** 更新分类的名称、状态、排序与图标（父级与类型不可改，避免历史账单错位）。 */
    public void update(Category category) {
        String updateSql = "UPDATE category SET name = ?, status = ?, sort_order = ?, icon = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, category.name());
            ps.setString(2, category.status().dbValue());
            ps.setInt(3, category.sortOrder());
            JdbcSupport.setNullableString(ps, 4, category.icon());
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, requireId(category.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改分类"), e);
        }
    }

    /** 批量调整排序（拖动排序后由 Service 调用，需在事务内）。 */
    public void updateSortOrder(long categoryId, int sortOrder) {
        String updateSql = "UPDATE category SET sort_order = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setInt(1, sortOrder);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, categoryId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "调整分类顺序"), e);
        }
    }

    public Optional<Category> findById(long id) {
        String querySql = "SELECT * FROM category WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toCategory(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取分类"), e);
        }
    }

    /**
     * 全部分类，按"类型 → 一级排序 → 二级排序"输出，便于界面直接渲染两级树。
     *
     * <p>排序表达式让同一父下的子分类紧跟其父：先按类型、再按父级排序值、最后按层级与自身排序值。
     */
    public List<Category> findAll() {
        String querySql = "SELECT * FROM category ORDER BY txn_type, IFNULL(parent_id, id), level, sort_order, id";
        List<Category> categories = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                categories.add(RowMappers.toCategory(rs));
            }
            return categories;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取分类列表"), e);
        }
    }

    /** 指定类型的分类（含停用项，界面可标注）。 */
    public List<Category> findByType(CategoryType type) {
        String querySql = "SELECT * FROM category WHERE txn_type = ? ORDER BY IFNULL(parent_id, id), level, sort_order, id";
        List<Category> categories = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, type.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    categories.add(RowMappers.toCategory(rs));
                }
            }
            return categories;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取分类列表"), e);
        }
    }

    /**
     * 记账时可选的分类：启用中且未被隐藏（「余额调整」不出现，BR-508）。
     */
    public List<Category> findSelectable(CategoryType type) {
        String querySql = "SELECT * FROM category WHERE txn_type = ? AND status = 'ACTIVE' AND is_hidden = 0 ORDER BY IFNULL(parent_id, id), level, sort_order, id";
        List<Category> categories = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, type.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    categories.add(RowMappers.toCategory(rs));
                }
            }
            return categories;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取可选分类"), e);
        }
    }

    /** 系统分类（「其他」×2、「余额调整」×2），用于界面标注与保护判断。 */
    public List<Category> findSystemCategories() {
        String querySql = "SELECT * FROM category WHERE is_system = 1 ORDER BY txn_type, sort_order, id";
        List<Category> categories = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                categories.add(RowMappers.toCategory(rs));
            }
            return categories;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取系统分类"), e);
        }
    }

    /**
     * 按"同名同父同类型"精确查找（唯一索引的键）。
     *
     * <p>用于创建分类前的友好提示："该分类已存在（已停用），是否恢复使用？"（BR-503）。
     */
    public Optional<Category> findByNameAndParent(String name, CategoryType type, Long parentId) {
        String querySql = "SELECT * FROM category WHERE name = ? AND txn_type = ? AND IFNULL(parent_id, 0) = IFNULL(?, 0)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, name);
            ps.setString(2, type.dbValue());
            JdbcSupport.setNullableLong(ps, 3, parentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toCategory(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "查找同名分类"), e);
        }
    }

    /** 某个一级分类下的子分类（含停用项）。 */
    public List<Category> findChildren(long parentId) {
        String querySql = "SELECT * FROM category WHERE parent_id = ? ORDER BY sort_order, id";
        List<Category> categories = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, parentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    categories.add(RowMappers.toCategory(rs));
                }
            }
            return categories;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取子分类"), e);
        }
    }

    /** 子分类数量（停用一级分类前的影响面提示）。 */
    public long countChildren(long parentId) {
        String countSql = "SELECT COUNT(*) FROM category WHERE parent_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, parentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计子分类"), e);
        }
    }

    /** 分类总数。 */
    public long count() {
        String countSql = "SELECT COUNT(*) FROM category";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计分类"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("新增分类后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回新增分类编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("分类尚未保存，无法修改");
        }
        return id;
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("ux_category_name")) {
            return action + "失败：同一层级下已有同名分类。若该分类已停用，可直接恢复使用。数据没有被修改。";
        }
        if (message.contains("分类最多两级")) {
            return action + "失败：分类最多两级，不能挂在二级分类下。数据没有被修改。";
        }
        if (message.contains("子分类的收支类型必须与父分类一致")) {
            return action + "失败：子分类的收支类型必须与父分类一致。数据没有被修改。";
        }
        if (message.contains("顶级分类的层级必须为 1")) {
            return action + "失败：一级分类的层级必须为 1。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：分类信息不符合规定（名称长度或层级）。数据没有被修改。";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：该分类已被账单引用，无法这样操作。可改为停用。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

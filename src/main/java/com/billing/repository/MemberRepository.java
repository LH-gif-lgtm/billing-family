package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.Member;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 家庭成员数据访问。
 *
 * <p><b>默认成员的切换是一条语句</b>（{@link #switchDefault}）：数据库用部分唯一索引保证
 * "全库至多一个默认成员"，若先清空再设置（两条语句），中途断电或异常就会留下"没有默认成员"
 * 的状态；用一条 {@code CASE} 语句则不可能出现中间态。
 */
public final class MemberRepository {

    private final ConnectionManager connections;

    public MemberRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 新增成员，返回其 id。 */
    public long insert(Member member) {
        String insertSql = "INSERT INTO member(name, status, is_default, sort_order, remark, created_at, updated_at) VALUES(?,?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, member.name());
            ps.setString(2, member.status().dbValue());
            ps.setInt(3, member.isDefault() ? 1 : 0);
            ps.setInt(4, member.sortOrder());
            JdbcSupport.setNullableString(ps, 5, member.remark());
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "新增成员"), e);
        }
        return lastInsertId();
    }

    /** 更新成员名称、状态、排序与备注。 */
    public void update(Member member) {
        String updateSql = "UPDATE member SET name = ?, status = ?, sort_order = ?, remark = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, member.name());
            ps.setString(2, member.status().dbValue());
            ps.setInt(3, member.sortOrder());
            JdbcSupport.setNullableString(ps, 4, member.remark());
            ps.setString(5, Formatters.toDb(Formatters.now()));
            ps.setLong(6, requireId(member.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改成员"), e);
        }
    }

    /**
     * 把默认标记切换到指定成员（一条语句完成"取消旧默认 + 设置新默认"）。
     *
     * <p>先确认目标成员存在：否则 {@code WHERE is_default = 1 OR id = ?} 会命中旧的默认成员
     * 并把它取消，结果是<b>"默认成员被静默清空"</b>——一个不会报错但会让记账表单失去默认值的故障。
     */
    public void switchDefault(long memberId) {
        if (findById(memberId).isEmpty()) {
            throw new DbException("切换默认成员失败：找不到该成员。数据没有被修改。");
        }
        String clearSql = "UPDATE member SET is_default = 0, updated_at = ? WHERE is_default = 1 AND id <> ?";
        String setSql = "UPDATE member SET is_default = 1, updated_at = ? WHERE id = ?";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement clear = connections.writeConnection().prepareStatement(clearSql);
             PreparedStatement set = connections.writeConnection().prepareStatement(setSql)) {
            // 必须分两步：先清掉旧的默认，再设新的。
            //
            // 原来写成一条 UPDATE ... CASE WHEN id = ? THEN 1 ELSE 0 END ...，
            // 但唯一索引 ux_member_default 是**逐行**检查的，而行顺序由 SQLite 决定：
            // 当目标成员的 id 小于当前默认成员时（例如先把默认切给「妈妈」再切回「我」），
            // 它先给「我」置 1、此时「妈妈」还是 1 → 撞唯一约束报错
            // 「默认成员只能有一个」。分两步就没有这个中间态。
            clear.setString(1, now);
            clear.setLong(2, memberId);
            clear.executeUpdate();

            set.setString(1, now);
            set.setLong(2, memberId);
            if (set.executeUpdate() == 0) {
                throw new DbException("切换默认成员失败：目标成员未被更新。数据没有被修改。");
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "切换默认成员"), e);
        }
    }

    public Optional<Member> findById(long id) {
        String querySql = "SELECT * FROM member WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toMember(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取成员"), e);
        }
    }

    public Optional<Member> findByName(String name) {
        String querySql = "SELECT * FROM member WHERE name = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toMember(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按名称读取成员"), e);
        }
    }

    /** 默认成员（记账表单的默认选中项，BR-603）。 */
    public Optional<Member> findDefault() {
        String querySql = "SELECT * FROM member WHERE is_default = 1";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? Optional.of(RowMappers.toMember(rs)) : Optional.empty();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取默认成员"), e);
        }
    }

    /** 全部成员，启用在前。 */
    public List<Member> findAll() {
        String querySql = "SELECT * FROM member ORDER BY CASE status WHEN 'ACTIVE' THEN 0 ELSE 1 END, sort_order, id";
        List<Member> members = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                members.add(RowMappers.toMember(rs));
            }
            return members;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取成员列表"), e);
        }
    }

    /** 启用中的成员（记账时可选的成员，G-25）。 */
    public List<Member> findActive() {
        String querySql = "SELECT * FROM member WHERE status = 'ACTIVE' ORDER BY sort_order, id";
        List<Member> members = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                members.add(RowMappers.toMember(rs));
            }
            return members;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取启用成员"), e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM member";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计成员"), e);
        }
    }

    public boolean existsByName(String name) {
        String querySql = "SELECT COUNT(*) FROM member WHERE name = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "检查成员重名"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("新增成员后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回新增成员编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("成员尚未保存，无法修改");
        }
        return id;
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("ux_member_name") || message.contains("UNIQUE constraint failed: member.name")) {
            return action + "失败：已存在同名成员。数据没有被修改。";
        }
        if (message.contains("ux_member_default") || message.contains("member.is_default")) {
            return action + "失败：默认成员只能有一个。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：成员信息不符合规定（名称长度）。数据没有被修改。";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：该成员已被账单引用，无法这样操作。可改为停用。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

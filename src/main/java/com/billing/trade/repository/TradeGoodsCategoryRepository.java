package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Flat trade-goods categories; unrelated to household income/expense categories. */
public final class TradeGoodsCategoryRepository {
    public record Category(long id, String code, String name, String status) { }
    private final ConnectionManager connections;

    public TradeGoodsCategoryRepository(ConnectionManager connections) { this.connections = connections; }

    public List<Category> list(int offset, int limit) {
        List<Category> result = new ArrayList<>();
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,status FROM biz_goods_category ORDER BY code,id LIMIT ? OFFSET ?")) {
            ps.setInt(1, limit);
            ps.setInt(2, offset);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) { result.add(new Category(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4))); }
            }
            return List.copyOf(result);
        } catch (SQLException e) { throw new DbException("读取商品分类失败", e); }
    }

    public Optional<Category> find(long id) {
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT id,code,name,status FROM biz_goods_category WHERE id=?")) {
            ps.setLong(1, id);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Category(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4))) : Optional.empty();
            }
        } catch (SQLException e) { throw new DbException("读取商品分类失败", e); }
    }

    public boolean duplicate(String code, String name, long except) {
        try (var ps = connections.writeConnection().prepareStatement(
                "SELECT 1 FROM biz_goods_category WHERE id<>? AND (code=? COLLATE NOCASE OR name=? COLLATE NOCASE) LIMIT 1")) {
            ps.setLong(1, except);
            ps.setString(2, code);
            ps.setString(3, name);
            try (var rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException e) { throw new DbException("检查商品分类重名失败", e); }
    }

    public long insert(String code, String name) {
        try (var ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_goods_category(code,name,status,created_at,updated_at) VALUES(?,?,'ACTIVE',?,?) RETURNING id")) {
            ps.setString(1, code);
            ps.setString(2, name);
            String now = Formatters.toDb(Formatters.now());
            ps.setString(3, now);
            ps.setString(4, now);
            try (var rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0; }
        } catch (SQLException e) { throw new DbException("新增商品分类失败", e); }
    }

    public void update(long id, String code, String name, String status) {
        try (var ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_goods_category SET code=?,name=?,status=?,updated_at=? WHERE id=?")) {
            ps.setString(1, code);
            ps.setString(2, name);
            ps.setString(3, status);
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, id);
            if (ps.executeUpdate() != 1) { throw new DbException("商品分类不存在"); }
        } catch (SQLException e) { throw new DbException("更新商品分类失败", e); }
    }

    public void assign(long goodsId, Long categoryId) {
        try (var ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_goods SET category_id=?,updated_at=? WHERE id=?")) {
            if (categoryId == null) { ps.setNull(1, java.sql.Types.INTEGER); } else { ps.setLong(1, categoryId); }
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setLong(3, goodsId);
            if (ps.executeUpdate() != 1) { throw new DbException("商品不存在"); }
        } catch (SQLException e) { throw new DbException("设置商品分类失败", e); }
    }
}

package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.ImportProfile;
import com.billing.domain.SourceFormat;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 导入档案数据访问（BR-913：列映射可保存复用）。
 *
 * <p>档案可以真正删除：它是配置而不是财务事实，"删除一个映射"不会让任何一笔账失去解释。
 * 这与账户/分类/账单"只能停用、不许物理删除"是不同性质的规则。
 */
public final class ImportProfileRepository {

    private final ConnectionManager connections;

    public ImportProfileRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(ImportProfile profile) {
        String insertSql = "INSERT INTO import_profile(name, source_format, mapping_json, options_json, created_at, updated_at) VALUES(?,?,?,?,?,?)";
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, profile.name());
            ps.setString(2, profile.sourceFormat().dbValue());
            ps.setString(3, profile.mappingJson());
            JdbcSupport.setNullableString(ps, 4, profile.optionsJson());
            ps.setString(5, now);
            ps.setString(6, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "保存导入档案"), e);
        }
        return lastInsertId();
    }

    public void update(ImportProfile profile) {
        String updateSql = "UPDATE import_profile SET name = ?, mapping_json = ?, options_json = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, profile.name());
            ps.setString(2, profile.mappingJson());
            JdbcSupport.setNullableString(ps, 3, profile.optionsJson());
            ps.setString(4, Formatters.toDb(Formatters.now()));
            ps.setLong(5, requireId(profile.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "修改导入档案"), e);
        }
    }

    public void deleteById(long profileId) {
        String deleteSql = "DELETE FROM import_profile WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(deleteSql)) {
            ps.setLong(1, profileId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "删除导入档案"), e);
        }
    }

    public Optional<ImportProfile> findById(long profileId) {
        String querySql = "SELECT * FROM import_profile WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, profileId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toImportProfile(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取导入档案"), e);
        }
    }

    public Optional<ImportProfile> findByName(String name) {
        String querySql = "SELECT * FROM import_profile WHERE name = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toImportProfile(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按名称读取导入档案"), e);
        }
    }

    /** 全部档案，最近更新的在前。 */
    public List<ImportProfile> findAll() {
        String querySql = "SELECT * FROM import_profile ORDER BY updated_at DESC, id DESC";
        List<ImportProfile> profiles = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                profiles.add(RowMappers.toImportProfile(rs));
            }
            return profiles;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取导入档案列表"), e);
        }
    }

    /** 某个格式下的档案（跨格式复用没有意义：列结构完全不同）。 */
    public List<ImportProfile> findByFormat(SourceFormat format) {
        String querySql = "SELECT * FROM import_profile WHERE source_format = ? ORDER BY updated_at DESC, id DESC";
        List<ImportProfile> profiles = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, format.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    profiles.add(RowMappers.toImportProfile(rs));
                }
            }
            return profiles;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按格式读取导入档案"), e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM import_profile";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计导入档案"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("保存导入档案后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回导入档案编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("导入档案尚未保存，无法修改");
        }
        return id;
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("ux_import_profile_name") || message.contains("import_profile.name")) {
            return action + "失败：已经有同名的导入档案了。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：档案内容不符合规定（名称 1~60 字、格式取值非法）。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

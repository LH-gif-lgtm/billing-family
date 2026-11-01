package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupStatus;
import com.billing.domain.BackupType;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 备份记录数据访问。
 *
 * <p>记录表在数据库里，而备份文件在文件系统上——两者天然可能失配（用户手工删文件、
 * 换机器、U 盘没插）。因此本类只负责"记录"这一半，另一半（文件在不在、还完不完整）
 * 由 {@code BackupService} 在读列表时现场核对。
 */
public final class BackupRecordRepository {

    private final ConnectionManager connections;

    public BackupRecordRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(BackupRecord record) {
        String insertSql = "INSERT INTO backup_record(file_name, file_path, file_size, sha256, backup_type, trigger_action, schema_version, app_version, txn_count, account_count, integrity_ok, verified_at, status, note, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, record.fileName());
            ps.setString(2, record.filePath());
            ps.setLong(3, record.fileSize());
            JdbcSupport.setNullableString(ps, 4, record.sha256());
            ps.setString(5, record.backupType().dbValue());
            JdbcSupport.setNullableString(ps, 6, record.triggerAction());
            ps.setInt(7, record.schemaVersion());
            JdbcSupport.setNullableString(ps, 8, record.appVersion());
            ps.setLong(9, record.txnCount());
            ps.setLong(10, record.accountCount());
            ps.setInt(11, record.integrityOk() ? 1 : 0);
            JdbcSupport.setDateTime(ps, 12, record.verifiedAt());
            ps.setString(13, record.status().dbValue());
            JdbcSupport.setNullableString(ps, 14, record.note());
            ps.setString(15, Formatters.toDb(record.createdAt() == null
                    ? Formatters.now() : record.createdAt()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "登记备份记录"), e);
        }
        return lastInsertId();
    }

    /** 更新校验结果与状态（重新体检、发现文件缺失时使用）。 */
    public void update(BackupRecord record) {
        String updateSql = "UPDATE backup_record SET file_size = ?, sha256 = ?, schema_version = ?, txn_count = ?, account_count = ?, integrity_ok = ?, verified_at = ?, status = ?, note = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, record.fileSize());
            JdbcSupport.setNullableString(ps, 2, record.sha256());
            ps.setInt(3, record.schemaVersion());
            ps.setLong(4, record.txnCount());
            ps.setLong(5, record.accountCount());
            ps.setInt(6, record.integrityOk() ? 1 : 0);
            JdbcSupport.setDateTime(ps, 7, record.verifiedAt());
            ps.setString(8, record.status().dbValue());
            JdbcSupport.setNullableString(ps, 9, record.note());
            ps.setLong(10, requireId(record.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "更新备份记录"), e);
        }
    }

    /**
     * 迁移后安全重定位一条记录的绝对路径。
     *
     * <p>带旧路径条件，避免并发下覆盖另一个操作已经写入的新路径；只改 file_path。
     *
     * @return 是否恰好更新一行
     */
    public boolean updateFilePath(long recordId, String expectedOldPath, String newPath) {
        String updateSql = "UPDATE backup_record SET file_path = ? WHERE id = ? AND file_path = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, newPath);
            ps.setLong(2, recordId);
            ps.setString(3, expectedOldPath);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "重定位备份记录路径"), e);
        }
    }

    public void deleteById(long recordId) {
        String deleteSql = "DELETE FROM backup_record WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(deleteSql)) {
            ps.setLong(1, recordId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "删除备份记录"), e);
        }
    }

    public Optional<BackupRecord> findById(long recordId) {
        String querySql = "SELECT * FROM backup_record WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, recordId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toBackupRecord(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取备份记录"), e);
        }
    }

    public Optional<BackupRecord> findByFileName(String fileName) {
        String querySql = "SELECT * FROM backup_record WHERE file_name = ? ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, fileName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toBackupRecord(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按文件名读取备份记录"), e);
        }
    }

    /** 全部记录，最近的在前。 */
    public List<BackupRecord> findAll() {
        String querySql = "SELECT * FROM backup_record ORDER BY created_at DESC, id DESC";
        List<BackupRecord> records = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                records.add(RowMappers.toBackupRecord(rs));
            }
            return records;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取备份列表"), e);
        }
    }

    /** 某类型下最近的 N 条（保留策略用：新一轮在保留名额之内）。 */
    public List<BackupRecord> findRecentByType(BackupType type, int limit) {
        String querySql = "SELECT * FROM backup_record WHERE backup_type = ? ORDER BY created_at DESC, id DESC LIMIT ?";
        List<BackupRecord> records = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, type.dbValue());
            ps.setInt(2, Math.max(0, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    records.add(RowMappers.toBackupRecord(rs));
                }
            }
            return records;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取近期备份"), e);
        }
    }

    /** 最近一次成功备份的时间（自动备份的"距上次多久"判断依据）。 */
    public Optional<LocalDateTime> findLatestSuccessTime() {
        String querySql = "SELECT created_at FROM backup_record WHERE integrity_ok = 1 AND status = 'VALID' ORDER BY created_at DESC LIMIT 1";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? Formatters.parseDateTime(rs.getString(1)) : Optional.empty();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取最近备份时间"), e);
        }
    }

    public long countByType(BackupType type) {
        String countSql = "SELECT COUNT(*) FROM backup_record WHERE backup_type = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setString(1, type.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计备份数量"), e);
        }
    }

    public long countByStatus(BackupStatus status) {
        String countSql = "SELECT COUNT(*) FROM backup_record WHERE status = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setString(1, status.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计备份状态"), e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM backup_record";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计备份记录"), e);
        }
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("登记备份记录后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回备份记录编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("备份记录尚未保存，无法更新");
        }
        return id;
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：备份类型或状态取值非法。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

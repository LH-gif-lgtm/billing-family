package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.ImportBatch;
import com.billing.domain.ImportBatchStatus;
import com.billing.domain.SourceFormat;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 导入批次数据访问。
 *
 * <p>批次记录<b>连失败也要写</b>（BR：失败要留痕）：先以 {@code RUNNING} 落库，导入结束后更新状态。
 * 这样即使导入过程中程序被强杀，留下的也是一条"进行中"的批次记录可查，
 * 而不是"什么都没有发生过"——后者会让用户对着一堆来路不明的账单发问。
 */
public final class ImportBatchRepository {

    private final ConnectionManager connections;

    public ImportBatchRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(ImportBatch batch) {
        String insertSql = "INSERT INTO import_batch(file_name, file_path, file_sha256, source_format, profile_id, total_rows, imported_rows, warning_rows, error_rows, status, backup_file, message, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, batch.fileName());
            JdbcSupport.setNullableString(ps, 2, batch.filePath());
            JdbcSupport.setNullableString(ps, 3, batch.fileSha256());
            ps.setString(4, batch.sourceFormat().dbValue());
            JdbcSupport.setNullableLong(ps, 5, batch.profileId());
            ps.setInt(6, batch.totalRows());
            ps.setInt(7, batch.importedRows());
            ps.setInt(8, batch.warningRows());
            ps.setInt(9, batch.errorRows());
            ps.setString(10, batch.status().dbValue());
            JdbcSupport.setNullableString(ps, 11, batch.backupFile());
            JdbcSupport.setNullableString(ps, 12, batch.message());
            ps.setString(13, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "记录导入批次"), e);
        }
        return lastInsertId();
    }

    /** 更新批次的结果（成功 / 失败 / 撤销）。 */
    public void update(ImportBatch batch) {
        String updateSql = "UPDATE import_batch SET imported_rows = ?, warning_rows = ?, error_rows = ?, status = ?, backup_file = ?, message = ?, finished_at = ?, reverted_at = ?, revert_reason = ? WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(updateSql)) {
            ps.setInt(1, batch.importedRows());
            ps.setInt(2, batch.warningRows());
            ps.setInt(3, batch.errorRows());
            ps.setString(4, batch.status().dbValue());
            JdbcSupport.setNullableString(ps, 5, batch.backupFile());
            JdbcSupport.setNullableString(ps, 6, batch.message());
            JdbcSupport.setDateTime(ps, 7, batch.finishedAt());
            JdbcSupport.setDateTime(ps, 8, batch.revertedAt());
            JdbcSupport.setNullableString(ps, 9, batch.revertReason());
            ps.setLong(10, requireId(batch.id()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException(friendly(e, "更新导入批次"), e);
        }
    }

    public Optional<ImportBatch> findById(long batchId) {
        String querySql = "SELECT * FROM import_batch WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toImportBatch(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取导入批次"), e);
        }
    }

    /** 全部批次，最近的在前。 */
    public List<ImportBatch> findAll() {
        String querySql = "SELECT * FROM import_batch ORDER BY id DESC";
        List<ImportBatch> batches = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                batches.add(RowMappers.toImportBatch(rs));
            }
            return batches;
        } catch (SQLException e) {
            throw new DbException(friendly(e, "读取导入批次列表"), e);
        }
    }

    /** 某个文件（按内容指纹）成功导入过的最近一次批次——用于提示"这个文件导过了"。 */
    public Optional<ImportBatch> findLatestBySha256(String sha256) {
        String querySql = "SELECT * FROM import_batch WHERE file_sha256 = ? AND status = 'SUCCESS' ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, sha256);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toImportBatch(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "按指纹读取导入批次"), e);
        }
    }

    public long countByStatus(ImportBatchStatus status) {
        String countSql = "SELECT COUNT(*) FROM import_batch WHERE status = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setString(1, status.dbValue());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计导入批次"), e);
        }
    }

    /** 某批次关联的账单笔数（撤销前的核对，也用于"批次是否真的写进去了"）。 */
    public long countTxns(long batchId) {
        String countSql = "SELECT COUNT(*) FROM txn WHERE import_batch_id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计批次账单"), e);
        }
    }

    /** 某批次里仍然"正常"（未作废）的账单笔数——撤销后应当为 0。 */
    public long countNormalTxns(long batchId) {
        String countSql = "SELECT COUNT(*) FROM txn WHERE import_batch_id = ? AND status = 'NORMAL'";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            ps.setLong(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException(friendly(e, "统计批次正常账单"), e);
        }
    }

    /** 供"读取批次状态"等场景复用（避免各处重复写 fromDb）。 */
    public static SourceFormat formatOf(String dbValue) {
        return SourceFormat.fromDb(dbValue);
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("记录导入批次后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException(friendly(e, "取回导入批次编号"), e);
        }
    }

    private static long requireId(Long id) {
        if (id == null) {
            throw new DbException("导入批次尚未保存，无法更新");
        }
        return id;
    }

    /** 供界面显示的"批次完成时间"（未完成时为创建时间）。 */
    public static LocalDateTime finishedOrCreated(ImportBatch batch) {
        return batch.finishedAt() == null ? batch.createdAt() : batch.finishedAt();
    }

    private static String friendly(SQLException e, String action) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("FOREIGN KEY constraint failed")) {
            return action + "失败：关联的导入档案不存在。数据没有被修改。";
        }
        if (message.contains("CHECK constraint failed")) {
            return action + "失败：批次内容不符合规定（格式或状态取值非法）。数据没有被修改。";
        }
        return action + "失败：" + message + "。数据没有被修改。";
    }
}

package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.PageResult;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 操作日志数据访问。
 *
 * <p><b>没有 update 与 delete</b>：审计记录只允许追加。要清理超期日志必须走
 * {@code DbMaintenanceService} 的显式维护路径（需确认 + 预快照 + 留痕），
 * 因此这里不提供常规的修改/删除能力——能力不存在，就不会被误用。
 *
 * <p>查询条件同样采用"固定 SQL + 参数为 NULL 即忽略"的写法（见 {@link TxnRepository} 类注释），
 * 运行期没有动态 SQL。
 */
public final class AuditLogRepository {

    /** 查询参数个数：时间起 1 + 时间止 1 + 动作 1 + 目标类型 1 + 目标 id 1。 */
    static final int FILTER_PARAM_COUNT = 5;

    private final ConnectionManager connections;

    public AuditLogRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    /** 追加一条审计记录，返回其 id。 */
    public long insert(AuditLog entry) {
        String insertSql = "INSERT INTO audit_log(event_time, action, target_type, target_id, before_json, after_json, result, error_code, message, operator, app_version, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(insertSql)) {
            JdbcSupport.setDateTime(ps, 1, entry.eventTime());
            ps.setString(2, entry.action().dbValue());
            JdbcSupport.setNullableString(ps, 3, entry.targetType());
            JdbcSupport.setNullableLong(ps, 4, entry.targetId());
            JdbcSupport.setNullableString(ps, 5, entry.beforeJson());
            JdbcSupport.setNullableString(ps, 6, entry.afterJson());
            ps.setString(7, entry.result().dbValue());
            JdbcSupport.setNullableString(ps, 8, entry.errorCode());
            JdbcSupport.setNullableString(ps, 9, entry.message());
            ps.setString(10, entry.operator() == null ? AuditLog.OPERATOR_LOCAL : entry.operator());
            JdbcSupport.setNullableString(ps, 11, entry.appVersion());
            JdbcSupport.setDateTime(ps, 12,
                    entry.createdAt() == null ? Formatters.now() : entry.createdAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入操作日志失败：" + e.getMessage() + "。数据没有被修改。", e);
        }
        return lastInsertId();
    }

    public Optional<AuditLog> findById(long id) {
        String querySql = "SELECT * FROM audit_log WHERE id = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(RowMappers.toAuditLog(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取操作日志失败：" + e.getMessage(), e);
        }
    }

    /** 分页查询：时间范围、动作、目标对象都可选（null 表示不筛选）。 */
    public PageResult<AuditLog> search(LocalDate dateFrom, LocalDate dateTo, AuditAction action,
                                       String targetType, Long targetId, int page, int pageSize) {
        String countSql = "SELECT COUNT(*) FROM audit_log WHERE IFNULL(event_time >= ?, 1) AND IFNULL(event_time < ?, 1) AND IFNULL(action = ?, 1) AND IFNULL(target_type = ?, 1) AND IFNULL(target_id = ?, 1)";
        long total;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql)) {
            bindFilters(ps, dateFrom, dateTo, action, targetType, targetId);
            try (ResultSet rs = ps.executeQuery()) {
                total = rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new DbException("统计操作日志失败：" + e.getMessage(), e);
        }
        if (total == 0) {
            return PageResult.empty(page, pageSize);
        }

        String searchSql = "SELECT * FROM audit_log WHERE IFNULL(event_time >= ?, 1) AND IFNULL(event_time < ?, 1) AND IFNULL(action = ?, 1) AND IFNULL(target_type = ?, 1) AND IFNULL(target_id = ?, 1) ORDER BY event_time DESC, id DESC LIMIT ? OFFSET ?";
        List<AuditLog> entries = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(searchSql)) {
            int index = bindFilters(ps, dateFrom, dateTo, action, targetType, targetId);
            ps.setInt(index++, pageSize);
            // 用 long 先算再夹回 int：page 可以被外部（脚本、分页控件）设得很大，
            // int 溢出会变成负数、被下面这句吃掉成 0，于是"翻到很后面"静默变成"回到第一页"。
            // 与 TxnQuery.offset() 同一处理方式。
            long offset = (long) (page - 1) * pageSize;
            ps.setInt(index, offset > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    entries.add(RowMappers.toAuditLog(rs));
                }
            }
        } catch (SQLException e) {
            throw new DbException("查询操作日志失败：" + e.getMessage(), e);
        }
        return new PageResult<>(entries, page, pageSize, total);
    }

    /** 某个目标对象的操作历史（账单详情页的"修改轨迹"用它）。 */
    public List<AuditLog> findByTarget(String targetType, long targetId) {
        String querySql = "SELECT * FROM audit_log WHERE target_type = ? AND target_id = ? ORDER BY event_time DESC, id DESC LIMIT 200";
        List<AuditLog> entries = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql)) {
            ps.setString(1, targetType);
            ps.setLong(2, targetId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    entries.add(RowMappers.toAuditLog(rs));
                }
            }
            return entries;
        } catch (SQLException e) {
            throw new DbException("读取对象操作历史失败：" + e.getMessage(), e);
        }
    }

    public long count() {
        String countSql = "SELECT COUNT(*) FROM audit_log";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            throw new DbException("统计操作日志失败：" + e.getMessage(), e);
        }
    }

    /**
     * 绑定 5 个筛选参数，返回下一个可用占位符序号。
     *
     * <p>时间范围同样是左闭右开：{@code event_time >= 起始日零点} 且 {@code < 结束日次日零点}。
     * 传 null 表示该条件不参与筛选（对应 SQL 里的 {@code IFNULL(..., 1)}）。
     */
    private int bindFilters(PreparedStatement ps, LocalDate dateFrom, LocalDate dateTo,
                            AuditAction action, String targetType, Long targetId) throws SQLException {
        int index = 1;
        JdbcSupport.setDateTime(ps, index++, dateFrom == null ? null : dateFrom.atStartOfDay());
        JdbcSupport.setDateTime(ps, index++, dateTo == null ? null : dateTo.plusDays(1).atStartOfDay());
        JdbcSupport.setNullableString(ps, index++, action == null ? null : action.dbValue());
        JdbcSupport.setNullableString(ps, index++, targetType);
        JdbcSupport.setNullableLong(ps, index++, targetId);
        return index;
    }

    private long lastInsertId() {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new DbException("写入操作日志后无法取回其编号");
            }
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new DbException("取回操作日志编号失败：" + e.getMessage(), e);
        }
    }
}

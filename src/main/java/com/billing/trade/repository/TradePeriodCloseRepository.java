package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/** 会计期间关闭状态与结账前缺口统计。 */
public final class TradePeriodCloseRepository {

    private final ConnectionManager connections;

    public TradePeriodCloseRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public Optional<CloseRecord> find(String periodKey) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT period_key,status,closed_at,closed_by,reopened_at,reopened_by,reason FROM biz_period_close WHERE period_key=?")) {
            ps.setString(1, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new CloseRecord(rs.getString(1), rs.getString(2),
                        rs.getString(3), nullableLong(rs, "closed_by"), rs.getString(5),
                        nullableLong(rs, "reopened_by"), rs.getString(7)));
            }
        } catch (SQLException e) {
            throw new DbException("读取期间关闭状态失败：" + e.getMessage(), e);
        }
    }

    public void markClosed(String periodKey, long operatorId) {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_period_close(period_key,status,closed_at,closed_by,reopened_at,reopened_by,reason,updated_at) VALUES(?, 'CLOSED', ?,?,NULL,NULL,NULL,?) ON CONFLICT(period_key) DO UPDATE SET status='CLOSED',closed_at=excluded.closed_at,closed_by=excluded.closed_by,reopened_at=NULL,reopened_by=NULL,reason=NULL,updated_at=excluded.updated_at")) {
            ps.setString(1, periodKey);
            ps.setString(2, now);
            ps.setLong(3, operatorId);
            ps.setString(4, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入期间关闭状态失败：" + e.getMessage(), e);
        }
    }

    public void markReopened(String periodKey, long operatorId, String reason) {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_period_close(period_key,status,closed_at,closed_by,reopened_at,reopened_by,reason,updated_at) VALUES(?, 'REOPENED', NULL,NULL,?,?,?,?) ON CONFLICT(period_key) DO UPDATE SET status='REOPENED',reopened_at=excluded.reopened_at,reopened_by=excluded.reopened_by,reason=excluded.reason,updated_at=excluded.updated_at")) {
            ps.setString(1, periodKey);
            ps.setString(2, now);
            ps.setLong(3, operatorId);
            ps.setString(4, reason);
            ps.setString(5, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入期间反结账状态失败：" + e.getMessage(), e);
        }
    }

    public boolean hasLaterClosed(String periodKey) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_period_close WHERE status='CLOSED' AND period_key>?")) {
            ps.setString(1, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        } catch (SQLException e) {
            throw new DbException("检查后续期间失败：" + e.getMessage(), e);
        }
    }

    public long pendingDocumentEvents() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_accounting_event WHERE journal_status='PENDING'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("统计待制证单据事件失败：" + e.getMessage(), e);
        }
    }

    public long pendingOperationEvents() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_accounting_operation_event WHERE journal_status='PENDING'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("统计待制证业务事件失败：" + e.getMessage(), e);
        }
    }

    public long pendingCosts() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_cost_pending WHERE status='PENDING'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("统计待成本记录失败：" + e.getMessage(), e);
        }
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    public record CloseRecord(String periodKey, String status, String closedAt,
                              Long closedBy, String reopenedAt, Long reopenedBy,
                              String reason) {
    }
}

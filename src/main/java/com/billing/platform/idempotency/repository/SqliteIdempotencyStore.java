package com.billing.platform.idempotency.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRecord;
import com.billing.platform.idempotency.IdempotencyStatus;
import com.billing.platform.idempotency.IdempotencyStore;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * SQLite 幂等存储。
 *
 * <p>所有 SQL 都直接写在 JDBC 调用点，外部值全部参数绑定。写操作只使用当前写连接，
 * 由调用方的 {@code TxManager} 事务包住；本类不 commit。
 */
public final class SqliteIdempotencyStore implements IdempotencyStore {

    private final ConnectionManager connections;

    public SqliteIdempotencyStore(ConnectionManager connections) {
        this.connections = connections;
    }

    @Override
    public Optional<IdempotencyRecord> find(IdempotencyKey key) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT scope,idempotency_key,operation,request_fingerprint,status,result_reference,created_at,updated_at FROM platform_idempotency WHERE scope=? AND idempotency_key=?")) {
            ps.setString(1, key.scope());
            ps.setString(2, key.value());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new IdempotencyRecord(
                        new IdempotencyKey(rs.getString("scope"), rs.getString("idempotency_key")),
                        rs.getString("operation"),
                        rs.getString("request_fingerprint"),
                        IdempotencyStatus.valueOf(rs.getString("status")),
                        rs.getString("result_reference"),
                        parseTime(rs.getString("created_at")),
                        parseTime(rs.getString("updated_at"))));
            }
        } catch (SQLException e) {
            throw new DbException("读取幂等记录失败：" + e.getMessage(), e);
        }
    }

    @Override
    public void insertPending(IdempotencyRecord record) {
        if (record.status() != IdempotencyStatus.PENDING) {
            throw new IllegalArgumentException("只能插入 PENDING 幂等记录");
        }
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO platform_idempotency(scope,idempotency_key,operation,request_fingerprint,status,result_reference,failure_reason,created_at,updated_at) VALUES(?,?,?,?, 'PENDING', NULL, NULL, ?, ?)")) {
            ps.setString(1, record.key().scope());
            ps.setString(2, record.key().value());
            ps.setString(3, record.operation());
            ps.setString(4, record.requestFingerprint());
            ps.setString(5, Formatters.toDb(record.createdAt()));
            ps.setString(6, Formatters.toDb(record.updatedAt()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("登记幂等请求失败（可能已存在同一作用域和键）：" + e.getMessage(), e);
        }
    }

    @Override
    public void markCompleted(IdempotencyKey key, String resultReference, LocalDateTime updatedAt) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE platform_idempotency SET status='COMPLETED', result_reference=?, failure_reason=NULL, updated_at=? WHERE scope=? AND idempotency_key=? AND status='PENDING'")) {
            ps.setString(1, resultReference);
            ps.setString(2, Formatters.toDb(updatedAt));
            ps.setString(3, key.scope());
            ps.setString(4, key.value());
            if (ps.executeUpdate() != 1) {
                throw new DbException("幂等记录不在 PENDING 状态，无法标记完成。");
            }
        } catch (SQLException e) {
            throw new DbException("标记幂等完成失败：" + e.getMessage(), e);
        }
    }

    @Override
    public void markFailed(IdempotencyKey key, String failureReason, LocalDateTime updatedAt) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE platform_idempotency SET status='FAILED', failure_reason=?, updated_at=? WHERE scope=? AND idempotency_key=? AND status='PENDING'")) {
            ps.setString(1, failureReason);
            ps.setString(2, Formatters.toDb(updatedAt));
            ps.setString(3, key.scope());
            ps.setString(4, key.value());
            if (ps.executeUpdate() != 1) {
                throw new DbException("幂等记录不在 PENDING 状态，无法标记失败。");
            }
        } catch (SQLException e) {
            throw new DbException("标记幂等失败：" + e.getMessage(), e);
        }
    }

    private static LocalDateTime parseTime(String text) {
        return Formatters.parseDateTime(text)
                .orElseThrow(() -> new DbException("幂等记录时间格式非法：" + text));
    }
}

package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** 自动制证失败记录：可发现、可重试、可关闭。 */
public final class TradeVoucherFailureRepository {

    private final ConnectionManager connections;

    public TradeVoucherFailureRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public void recordFailure(String sourceType, long sourceId, String eventType,
                              String ruleCode, int ruleVersion, String error) {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_voucher_failure(source_type,source_id,event_type,rule_code,rule_version,error_message,status,attempts,created_at,updated_at) VALUES(?,?,?,?,?,?, 'OPEN', 1, ?,?) ON CONFLICT(source_type,source_id,event_type,rule_code,rule_version) DO UPDATE SET error_message=excluded.error_message,status='OPEN',attempts=biz_voucher_failure.attempts+1,updated_at=excluded.updated_at")) {
            ps.setString(1, sourceType);
            ps.setLong(2, sourceId);
            ps.setString(3, eventType);
            ps.setString(4, ruleCode);
            ps.setInt(5, ruleVersion);
            ps.setString(6, error);
            ps.setString(7, now);
            ps.setString(8, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入制证失败记录失败：" + e.getMessage(), e);
        }
    }

    public void resolve(String sourceType, long sourceId, String eventType,
                        String ruleCode, int ruleVersion) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_voucher_failure SET status='RESOLVED',updated_at=? WHERE source_type=? AND source_id=? AND event_type=? AND rule_code=? AND rule_version=? AND status='OPEN'")) {
            ps.setString(1, Formatters.toDb(Formatters.now()));
            ps.setString(2, sourceType);
            ps.setLong(3, sourceId);
            ps.setString(4, eventType);
            ps.setString(5, ruleCode);
            ps.setInt(6, ruleVersion);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("关闭制证失败记录失败：" + e.getMessage(), e);
        }
    }

    public long countOpen() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_voucher_failure WHERE status='OPEN'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("统计制证失败失败：" + e.getMessage(), e);
        }
    }

    public List<Failure> listOpen() {
        List<Failure> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,source_type,source_id,event_type,rule_code,rule_version,error_message,attempts FROM biz_voucher_failure WHERE status='OPEN' ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new Failure(rs.getLong(1), rs.getString(2), rs.getLong(3),
                        rs.getString(4), rs.getString(5), rs.getInt(6), rs.getString(7),
                        rs.getInt(8)));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取制证失败失败：" + e.getMessage(), e);
        }
    }

    public record Failure(long id, String sourceType, long sourceId, String eventType,
                          String ruleCode, int ruleVersion, String error, int attempts) {
    }
}

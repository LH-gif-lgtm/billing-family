package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** P3-A 非单据业务会计事件访问；写操作由服务事务包裹。 */
public final class TradeAccountingOperationEventRepository {

    private final ConnectionManager connections;

    public TradeAccountingOperationEventRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(String parentEventId, String sourceType, long sourceId,
                       String eventType, int payloadVersion, Long partyId,
                       Long fundAccountId, long amountMinor, String direction,
                       String costStatus, String journalStatus, Long reversalOfEventId,
                       String payload) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_accounting_operation_event(parent_event_id,source_type,source_id,event_type,payload_version,party_id,fund_account_id,amount_minor,direction,cost_status,journal_status,reversal_of_event_id,payload,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, parentEventId);
            ps.setString(2, sourceType);
            ps.setLong(3, sourceId);
            ps.setString(4, eventType);
            ps.setInt(5, payloadVersion);
            setNullableLong(ps, 6, partyId);
            setNullableLong(ps, 7, fundAccountId);
            ps.setLong(8, amountMinor);
            ps.setString(9, direction);
            ps.setString(10, costStatus);
            ps.setString(11, journalStatus);
            setNullableLong(ps, 12, reversalOfEventId);
            ps.setString(13, payload);
            ps.setString(14, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入非单据会计事件失败：" + e.getMessage(), e);
        }
    }

    public Optional<Long> findId(String sourceType, long sourceId, String eventType) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_accounting_operation_event WHERE source_type=? AND source_id=? AND event_type=? AND payload_version=1")) {
            ps.setString(1, sourceType);
            ps.setLong(2, sourceId);
            ps.setString(3, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取非单据会计事件失败：" + e.getMessage(), e);
        }
    }

    public List<OperationEvent> findBySource(String sourceType, long sourceId) {
        List<OperationEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,parent_event_id,source_type,source_id,event_type,payload_version,party_id,fund_account_id,amount_minor,direction,cost_status,journal_status,reversal_of_event_id,payload,created_at FROM biz_accounting_operation_event WHERE source_type=? AND source_id=? ORDER BY id")) {
            ps.setString(1, sourceType);
            ps.setLong(2, sourceId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取非单据会计事件失败：" + e.getMessage(), e);
        }
    }

    /** 按主键读取单条非单据会计事件（凭证溯源用）。 */
    public Optional<OperationEvent> findById(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,parent_event_id,source_type,source_id,event_type,payload_version,party_id,fund_account_id,amount_minor,direction,cost_status,journal_status,reversal_of_event_id,payload,created_at FROM biz_accounting_operation_event WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取非单据会计事件失败：" + e.getMessage(), e);
        }
    }

    public List<OperationEvent> findAll() {
        List<OperationEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,parent_event_id,source_type,source_id,event_type,payload_version,party_id,fund_account_id,amount_minor,direction,cost_status,journal_status,reversal_of_event_id,payload,created_at FROM biz_accounting_operation_event ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(map(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取非单据会计事件失败：" + e.getMessage(), e);
        }
    }

    public List<OperationEvent> pending(int limit) {
        List<OperationEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,parent_event_id,source_type,source_id,event_type,payload_version,party_id,fund_account_id,amount_minor,direction,cost_status,journal_status,reversal_of_event_id,payload,created_at FROM biz_accounting_operation_event WHERE journal_status='PENDING' ORDER BY id LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取待制证业务事件失败：" + e.getMessage(), e);
        }
    }

    public void markJournalReady(long eventId) {
        setJournalStatus(eventId, "READY");
    }

    public void markJournalFailed(long eventId) {
        setJournalStatus(eventId, "FAILED");
    }

    private void setJournalStatus(long eventId, String status) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_accounting_operation_event SET journal_status=? WHERE id=? AND journal_status='PENDING'")) {
            ps.setString(1, status);
            ps.setLong(2, eventId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("更新业务事件制证状态失败：" + e.getMessage(), e);
        }
    }

    private OperationEvent map(ResultSet rs) throws SQLException {
        return new OperationEvent(
                rs.getLong("id"),
                rs.getString("parent_event_id"),
                rs.getString("source_type"),
                rs.getLong("source_id"),
                rs.getString("event_type"),
                rs.getInt("payload_version"),
                nullableLong(rs, "party_id"),
                nullableLong(rs, "fund_account_id"),
                rs.getLong("amount_minor"),
                rs.getString("direction"),
                rs.getString("cost_status"),
                rs.getString("journal_status"),
                nullableLong(rs, "reversal_of_event_id"),
                rs.getString("payload"),
                Formatters.parseDateTime(rs.getString("created_at")).orElseThrow());
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public record OperationEvent(long id, String parentEventId, String sourceType,
                                 long sourceId, String eventType, int payloadVersion,
                                 Long partyId, Long fundAccountId, long amountMinor,
                                 String direction, String costStatus, String journalStatus,
                                 Long reversalOfEventId, String payload,
                                 LocalDateTime createdAt) {
    }
}

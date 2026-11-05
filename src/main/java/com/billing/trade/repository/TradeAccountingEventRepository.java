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

/** P3 会计事件（每个单据行一条），只落契约，不生成凭证。 */
public final class TradeAccountingEventRepository {

    private final ConnectionManager connections;

    public TradeAccountingEventRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public long insert(String parentEventId, long documentId, long documentLineId,
                       String eventType, int payloadVersion, Long quantityScaled,
                       Long amountMinor, Long sourceDocumentId, Long sourceLineId,
                       String costStatus, String journalStatus, String reversalOfEventId,
                       String payload) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_accounting_event(parent_event_id,document_id,document_line_id,event_type,payload_version,quantity_scaled,amount_minor,source_document_id,source_line_id,cost_status,journal_status,reversal_of_event_id,payload,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, parentEventId);
            ps.setLong(2, documentId);
            ps.setLong(3, documentLineId);
            ps.setString(4, eventType);
            ps.setInt(5, payloadVersion);
            setNullableLong(ps, 6, quantityScaled);
            setNullableLong(ps, 7, amountMinor);
            setNullableLong(ps, 8, sourceDocumentId);
            setNullableLong(ps, 9, sourceLineId);
            ps.setString(10, costStatus);
            ps.setString(11, journalStatus);
            ps.setString(12, reversalOfEventId);
            ps.setString(13, payload);
            ps.setString(14, Formatters.toDb(Formatters.now()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入会计事件失败：" + e.getMessage(), e);
        }
    }

    public void markCostReady(long documentId, long documentLineId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_accounting_event SET cost_status='READY' WHERE document_id=? AND document_line_id=? AND cost_status='PENDING'")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("更新会计事件成本状态失败：" + e.getMessage(), e);
        }
    }

    public List<Long> pendingDocumentIds(int limit) {
        List<Long> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT DISTINCT document_id FROM biz_accounting_event WHERE journal_status='PENDING' ORDER BY document_id LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getLong(1));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取待制证单据失败：" + e.getMessage(), e);
        }
    }

    public void markJournalReady(long documentId) {
        setJournalStatus(documentId, "READY");
    }

    public void markJournalFailed(long documentId) {
        setJournalStatus(documentId, "FAILED");
    }

    private void setJournalStatus(long documentId, String status) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_accounting_event SET journal_status=? WHERE document_id=? AND journal_status='PENDING'")) {
            ps.setString(1, status);
            ps.setLong(2, documentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("更新事件制证状态失败：" + e.getMessage(), e);
        }
    }

    public Optional<Long> findOriginalEventId(long documentId, long documentLineId,
                                              String eventType) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id FROM biz_accounting_event WHERE document_id=? AND document_line_id=? AND event_type=? AND payload_version=1")) {
            ps.setLong(1, documentId);
            ps.setLong(2, documentLineId);
            ps.setString(3, eventType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取原会计事件失败：" + e.getMessage(), e);
        }
    }

    public List<AccountingEvent> findByDocument(long documentId) {
        List<AccountingEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,parent_event_id,document_id,document_line_id,event_type,payload_version,quantity_scaled,amount_minor,source_document_id,source_line_id,cost_status,journal_status,reversal_of_event_id,payload,created_at FROM biz_accounting_event WHERE document_id=? ORDER BY id")) {
            ps.setLong(1, documentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取会计事件失败：" + e.getMessage(), e);
        }
    }

    private AccountingEvent map(ResultSet rs) throws SQLException {
        return new AccountingEvent(
                rs.getLong("id"),
                rs.getString("parent_event_id"),
                rs.getLong("document_id"),
                rs.getLong("document_line_id"),
                rs.getString("event_type"),
                rs.getInt("payload_version"),
                nullableLong(rs, "quantity_scaled"),
                nullableLong(rs, "amount_minor"),
                nullableLong(rs, "source_document_id"),
                nullableLong(rs, "source_line_id"),
                rs.getString("cost_status"),
                rs.getString("journal_status"),
                rs.getString("reversal_of_event_id"),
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

    public record AccountingEvent(long id, String parentEventId, long documentId,
                                  long documentLineId, String eventType, int payloadVersion,
                                  Long quantityScaled, Long amountMinor,
                                  Long sourceDocumentId, Long sourceLineId,
                                  String costStatus, String journalStatus,
                                  String reversalOfEventId, String payload,
                                  LocalDateTime createdAt) {
    }
}

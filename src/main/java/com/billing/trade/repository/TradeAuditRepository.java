package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.audit.BusinessEvent;
import com.billing.trade.audit.TradeAuditEvent;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 商贸业务事件与审计记录访问。写操作由 Service 事务包裹；本类不 commit。
 */
public final class TradeAuditRepository {

    private final ConnectionManager connections;

    public TradeAuditRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public void insertEvent(BusinessEvent event) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_business_event(event_id,event_type,aggregate_type,aggregate_id,actor,request_id,trace_id,occurred_at,status,summary) VALUES(?,?,?,?,?,?,?,?,?,?)")) {            ps.setString(1, event.eventId().value());
            ps.setString(2, event.eventType());
            ps.setString(3, event.aggregateType());
            setNullable(ps, 4, event.aggregateId());
            ps.setString(5, event.actor());
            setNullable(ps, 6, event.requestId());
            setNullable(ps, 7, event.traceId());
            ps.setString(8, Formatters.toDb(event.occurredAt()));
            ps.setString(9, event.status());
            setNullable(ps, 10, event.summary());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入业务事件失败：" + e.getMessage(), e);
        }
    }

    /** P3 事件契约：绑定来源单据/行与版本化负载；成本/制证状态保持 PENDING。 */
    public void attachContract(BusinessEventId eventId, Long sourceDocumentId, Long sourceLineId,
                               String eventPayload) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_business_event SET source_document_id=?,source_line_id=?,event_payload=?,payload_version=1 WHERE event_id=?")) {
            if (sourceDocumentId == null) {
                ps.setNull(1, java.sql.Types.INTEGER);
            } else {
                ps.setLong(1, sourceDocumentId);
            }
            if (sourceLineId == null) {
                ps.setNull(2, java.sql.Types.INTEGER);
            } else {
                ps.setLong(2, sourceLineId);
            }
            setNullable(ps, 3, eventPayload);
            ps.setString(4, eventId.value());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("写入事件契约失败：" + e.getMessage(), e);
        }
    }

    public Optional<BusinessEvent> findEvent(BusinessEventId eventId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT event_id,event_type,aggregate_type,aggregate_id,actor,request_id,trace_id,occurred_at,status,summary FROM biz_business_event WHERE event_id=?")) {
            ps.setString(1, eventId.value());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new BusinessEvent(
                        new BusinessEventId(rs.getString("event_id")),
                        rs.getString("event_type"),
                        rs.getString("aggregate_type"),
                        rs.getString("aggregate_id"),
                        rs.getString("actor"),
                        rs.getString("request_id"),
                        rs.getString("trace_id"),
                        parseTime(rs.getString("occurred_at")),
                        rs.getString("status"),
                        rs.getString("summary")));
            }
        } catch (SQLException e) {
            throw new DbException("读取业务事件失败：" + e.getMessage(), e);
        }
    }

    public long insertAudit(TradeAuditEvent event) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_audit_event(business_event_id,actor,action,domain,object_type,object_id,result,reason,request_id,trace_id,change_summary,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")) {
            if (event.businessEventId() == null) {
                ps.setNull(1, java.sql.Types.VARCHAR);
            } else {
                ps.setString(1, event.businessEventId().value());
            }
            ps.setString(2, event.actor());
            ps.setString(3, event.action());
            ps.setString(4, event.domain());
            setNullable(ps, 5, event.objectType());
            setNullable(ps, 6, event.objectId());
            ps.setString(7, event.result());
            setNullable(ps, 8, event.reason());
            setNullable(ps, 9, event.requestId());
            setNullable(ps, 10, event.traceId());
            setNullable(ps, 11, event.changeSummary());
            ps.setString(12, Formatters.toDb(event.createdAt()));
            ps.executeUpdate();
            return lastInsertId();
        } catch (SQLException e) {
            throw new DbException("写入商贸审计失败：" + e.getMessage(), e);
        }
    }

    public Optional<TradeAuditEvent> findAudit(long id) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,business_event_id,actor,action,domain,object_type,object_id,result,reason,request_id,trace_id,change_summary,created_at FROM biz_audit_event WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAudit(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DbException("读取商贸审计失败：" + e.getMessage(), e);
        }
    }

    public List<TradeAuditEvent> findAuditsForEvent(BusinessEventId eventId) {
        List<TradeAuditEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,business_event_id,actor,action,domain,object_type,object_id,result,reason,request_id,trace_id,change_summary,created_at FROM biz_audit_event WHERE business_event_id=? ORDER BY id")) {
            ps.setString(1, eventId.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapAudit(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询商贸审计失败：" + e.getMessage(), e);
        }
    }

    public List<TradeAuditEvent> findAuditsForObject(String objectType, String objectId) {
        List<TradeAuditEvent> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,business_event_id,actor,action,domain,object_type,object_id,result,reason,request_id,trace_id,change_summary,created_at FROM biz_audit_event WHERE object_type=? AND object_id=? ORDER BY id")) {
            ps.setString(1, objectType);
            ps.setString(2, objectId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapAudit(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("查询对象审计历史失败：" + e.getMessage(), e);
        }
    }

    public long countAudit() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_audit_event");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("统计商贸审计失败：" + e.getMessage(), e);
        }
    }

    public long countEvents() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_business_event");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DbException("统计业务事件失败：" + e.getMessage(), e);
        }
    }

    private TradeAuditEvent mapAudit(ResultSet rs) throws SQLException {
        String eventId = rs.getString("business_event_id");
        return new TradeAuditEvent(rs.getLong("id"),
                eventId == null ? null : new BusinessEventId(eventId),
                rs.getString("actor"), rs.getString("action"), rs.getString("domain"),
                rs.getString("object_type"), rs.getString("object_id"), rs.getString("result"),
                rs.getString("reason"), rs.getString("request_id"), rs.getString("trace_id"),
                rs.getString("change_summary"), parseTime(rs.getString("created_at")));
    }

    private long lastInsertId() throws SQLException {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static void setNullable(PreparedStatement ps, int index, String value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static LocalDateTime parseTime(String text) {
        return Formatters.parseDateTime(text)
                .orElseThrow(() -> new DbException("商贸事件时间格式非法：" + text));
    }
}

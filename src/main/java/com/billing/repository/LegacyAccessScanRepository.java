package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.domain.DataVisibility;
import com.billing.domain.SecuredResourceType;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 旧版资源授权缺口的读取与补写。
 *
 * <p>SQL 集中在本仓储，服务层只做分类与事务编排，符合项目的分层约束。
 */
public final class LegacyAccessScanRepository {

    /** 一行缺失授权的资源；{@code memberId} 为行内 owner 证据（可能为空）。 */
    public record MissingResource(SecuredResourceType type, long id, String label,
                                  Long memberId, boolean imported) {
    }

    private final ConnectionManager connections;

    public LegacyAccessScanRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public List<MissingResource> missingAccounts() {
        String sql = "SELECT a.id, a.name FROM account a WHERE NOT EXISTS (SELECT 1 FROM resource_access ra WHERE ra.resource_type='ACCOUNT' AND ra.resource_id=a.id) ORDER BY a.id";
        List<MissingResource> rows = new ArrayList<>();
        try (Connection connection = connections.newReadConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new MissingResource(SecuredResourceType.ACCOUNT, rs.getLong(1),
                        rs.getString(2), null, false));
            }
            return rows;
        } catch (SQLException e) {
            throw scanFailure(e);
        }
    }

    public List<MissingResource> missingTxns() {
        String sql = "SELECT t.id, t.remark, t.member_id, t.import_batch_id FROM txn t WHERE NOT EXISTS (SELECT 1 FROM resource_access ra WHERE ra.resource_type='TXN' AND ra.resource_id=t.id) ORDER BY t.id";
        List<MissingResource> rows = new ArrayList<>();
        try (Connection connection = connections.newReadConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long memberId = rs.getLong(3);
                Long owner = rs.wasNull() ? null : memberId;
                long batchId = rs.getLong(4);
                boolean imported = !rs.wasNull();
                rows.add(new MissingResource(SecuredResourceType.TXN, rs.getLong(1),
                        rs.getString(2), owner, imported));
            }
            return rows;
        } catch (SQLException e) {
            throw scanFailure(e);
        }
    }

    public List<MissingResource> missingBudgets() {
        String sql = "SELECT b.id, IFNULL(b.remark, '预算') FROM budget b WHERE NOT EXISTS (SELECT 1 FROM resource_access ra WHERE ra.resource_type='BUDGET' AND ra.resource_id=b.id) ORDER BY b.id";
        List<MissingResource> rows = new ArrayList<>();
        try (Connection connection = connections.newReadConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new MissingResource(SecuredResourceType.BUDGET, rs.getLong(1),
                        rs.getString(2), null, false));
            }
            return rows;
        } catch (SQLException e) {
            throw scanFailure(e);
        }
    }

    public List<MissingResource> missingRecurringRules() {
        String sql = "SELECT r.id, r.name, r.member_id FROM recurring_rule r WHERE NOT EXISTS (SELECT 1 FROM resource_access ra WHERE ra.resource_type='RECURRING_RULE' AND ra.resource_id=r.id) ORDER BY r.id";
        List<MissingResource> rows = new ArrayList<>();
        try (Connection connection = connections.newReadConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long memberId = rs.getLong(3);
                Long owner = rs.wasNull() ? null : memberId;
                rows.add(new MissingResource(SecuredResourceType.RECURRING_RULE, rs.getLong(1),
                        rs.getString(2), owner, false));
            }
            return rows;
        } catch (SQLException e) {
            throw scanFailure(e);
        }
    }

    private static BusinessException scanFailure(SQLException e) {
        return new BusinessException("无法扫描旧版资源授权缺口。",
                "请确认数据库文件可读后重试：" + e.getMessage());
    }

    /** 只补缺失行；已存在的 access 不会被覆盖。返回实际插入行数。 */
    public int insertIfMissing(SecuredResourceType type, long resourceId, long ownerMemberId,
            DataVisibility visibility, LocalDateTime now) {
        String sql = "INSERT OR IGNORE INTO resource_access(resource_type,resource_id,household_id,owner_member_id,visibility,created_at,updated_at) VALUES(?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, type.name());
            ps.setLong(2, resourceId);
            ps.setLong(3, 1L);
            ps.setLong(4, ownerMemberId);
            ps.setString(5, visibility.name());
            ps.setString(6, Formatters.toDb(now));
            ps.setString(7, Formatters.toDb(now));
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new BusinessException("补写旧版授权失败。",
                    "事务将回滚，数据没有被修改：" + e.getMessage());
        }
    }
}

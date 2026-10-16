package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.IdentityStatus;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.UserIdentity;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class FamilySecurityRepository {
    private final ConnectionManager connections;

    public FamilySecurityRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public List<UserIdentity> findIdentities() {
        String sql = "SELECT * FROM user_identity ORDER BY role, id";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            List<UserIdentity> result = new ArrayList<>();
            while (rs.next()) result.add(mapIdentity(rs));
            return result;
        } catch (SQLException e) {
            throw failure("读取家庭成员身份失败", e);
        }
    }

    public Optional<UserIdentity> findIdentity(long identityId) {
        return findIdentityBy("id", identityId);
    }

    public Optional<UserIdentity> findIdentityByMember(long memberId) {
        return findIdentityBy("member_id", memberId);
    }

    private Optional<UserIdentity> findIdentityBy(String column, long value) {
        String sql = "SELECT * FROM user_identity WHERE " + column + " = ?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapIdentity(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw failure("读取成员身份失败", e);
        }
    }

    public long insertIdentity(long memberId, FamilyRole role, LocalDateTime now) {
        String sql = "INSERT INTO user_identity(household_id,member_id,role,status,requires_setup,created_at,updated_at) VALUES(1,?,?, 'PENDING',1,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql,
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, memberId);
            ps.setString(2, role.name());
            ps.setString(3, Formatters.toDb(now));
            ps.setString(4, Formatters.toDb(now));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getLong(1);
            }
            throw new DbException("创建成员身份失败：未返回编号");
        } catch (SQLException e) {
            throw failure("创建成员身份失败", e);
        }
    }

    public void updateIdentity(long id, FamilyRole role, IdentityStatus status,
            boolean requiresSetup, LocalDateTime now) {
        String sql = "UPDATE user_identity SET role=?,status=?,requires_setup=?,updated_at=? WHERE id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, role.name());
            ps.setString(2, status.name());
            ps.setInt(3, requiresSetup ? 1 : 0);
            ps.setString(4, Formatters.toDb(now));
            ps.setLong(5, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw failure("更新成员身份失败", e);
        }
    }

    public Optional<CredentialRow> credential(long identityId) {
        String sql = "SELECT * FROM credential WHERE identity_id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, identityId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                return Optional.of(new CredentialRow(identityId, rs.getString("kind"),
                        rs.getInt("iterations"), rs.getBytes("salt"), rs.getBytes("password_hash"),
                        rs.getInt("failed_attempts"), Formatters.parseDateTime(rs.getString("locked_until")).orElse(null)));
            }
        } catch (SQLException e) {
            throw failure("读取登录凭据失败", e);
        }
    }

    public void saveCredential(long identityId, String kind, int iterations, byte[] salt,
            byte[] hash, LocalDateTime now) {
        String sql = "INSERT INTO credential(identity_id,kind,algorithm,iterations,salt,password_hash,failed_attempts,locked_until,updated_at) VALUES(?,?,'PBKDF2WithHmacSHA256',?,?,?,0,NULL,?) ON CONFLICT(identity_id) DO UPDATE SET kind=excluded.kind,algorithm=excluded.algorithm,iterations=excluded.iterations,salt=excluded.salt,password_hash=excluded.password_hash,failed_attempts=0,locked_until=NULL,updated_at=excluded.updated_at";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, identityId); ps.setString(2, kind); ps.setInt(3, iterations);
            ps.setBytes(4, salt); ps.setBytes(5, hash); ps.setString(6, Formatters.toDb(now));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw failure("保存登录凭据失败", e);
        }
    }

    public void deleteCredential(long identityId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "DELETE FROM credential WHERE identity_id=?")) {
            ps.setLong(1, identityId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw failure("重置登录凭据失败", e);
        }
    }

    public void recordAuthFailure(long identityId, int attempts, LocalDateTime lockedUntil) {
        String sql = "UPDATE credential SET failed_attempts=?,locked_until=? WHERE identity_id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setInt(1, attempts); JdbcSupport.setDateTime(ps, 2, lockedUntil); ps.setLong(3, identityId);
            ps.executeUpdate();
        } catch (SQLException e) { throw failure("更新登录限制失败", e); }
    }

    public void clearAuthFailures(long identityId) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE credential SET failed_attempts=0,locked_until=NULL WHERE identity_id=?")) {
            ps.setLong(1, identityId); ps.executeUpdate();
        } catch (SQLException e) { throw failure("更新登录状态失败", e); }
    }

    public void insertSession(String id, long identityId, LocalDateTime now, LocalDateTime expires) {
        String sql = "INSERT INTO auth_session(id,identity_id,created_at,last_verified_at,expires_at) VALUES(?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, id); ps.setLong(2, identityId); ps.setString(3, Formatters.toDb(now));
            ps.setString(4, Formatters.toDb(now)); ps.setString(5, Formatters.toDb(expires)); ps.executeUpdate();
        } catch (SQLException e) { throw failure("创建登录会话失败", e); }
    }

    public void revokeSessions(long identityId, LocalDateTime now) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE auth_session SET revoked_at=? WHERE identity_id=? AND revoked_at IS NULL")) {
            ps.setString(1, Formatters.toDb(now)); ps.setLong(2, identityId); ps.executeUpdate();
        } catch (SQLException e) { throw failure("撤销登录会话失败", e); }
    }

    public void revokeOtherSessions(long identityId, String retainedSessionId, LocalDateTime now) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE auth_session SET revoked_at=? WHERE identity_id=? AND id<>? AND revoked_at IS NULL")) {
            ps.setString(1, Formatters.toDb(now));
            ps.setLong(2, identityId);
            ps.setString(3, retainedSessionId);
            ps.executeUpdate();
        } catch (SQLException e) { throw failure("撤销其他登录会话失败", e); }
    }

    public boolean isSessionActive(String sessionId, long identityId, LocalDateTime now) {
        String sql = "SELECT 1 FROM auth_session s JOIN user_identity i ON i.id=s.identity_id "
                + "WHERE s.id=? AND s.identity_id=? AND s.revoked_at IS NULL AND s.expires_at>? "
                + "AND i.status='ACTIVE' LIMIT 1";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, sessionId);
            ps.setLong(2, identityId);
            ps.setString(3, Formatters.toDb(now));
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException e) { throw failure("验证登录会话失败", e); }
    }

    public void revokeSession(String sessionId, LocalDateTime now) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE auth_session SET revoked_at=? WHERE id=? AND revoked_at IS NULL")) {
            ps.setString(1, Formatters.toDb(now));
            ps.setString(2, sessionId);
            ps.executeUpdate();
        } catch (SQLException e) { throw failure("退出登录失败", e); }
    }

    public Optional<ResourceAccess> access(SecuredResourceType type, long id) {
        String sql = "SELECT * FROM resource_access WHERE resource_type=? AND resource_id=?";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, type.name()); ps.setLong(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                return Optional.of(new ResourceAccess(type, id, rs.getLong("household_id"),
                        rs.getLong("owner_member_id"), DataVisibility.valueOf(rs.getString("visibility"))));
            }
        } catch (SQLException e) { throw failure("读取数据权限失败", e); }
    }

    public void saveAccess(SecuredResourceType type, long id, long householdId, long ownerMemberId,
            DataVisibility visibility, LocalDateTime now) {
        String sql = "INSERT INTO resource_access(resource_type,resource_id,household_id,owner_member_id,visibility,created_at,updated_at) VALUES(?,?,?,?,?,?,?) ON CONFLICT(resource_type,resource_id) DO UPDATE SET owner_member_id=excluded.owner_member_id,visibility=excluded.visibility,updated_at=excluded.updated_at";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setString(1, type.name()); ps.setLong(2, id); ps.setLong(3, householdId);
            ps.setLong(4, ownerMemberId); ps.setString(5, visibility.name());
            ps.setString(6, Formatters.toDb(now)); ps.setString(7, Formatters.toDb(now)); ps.executeUpdate();
        } catch (SQLException e) { throw failure("保存数据权限失败", e); }
    }

    public boolean hasGrant(long ownerMemberId, long granteeIdentityId, SecuredResourceType type,
            long resourceId, LocalDateTime now) {
        String sql = "SELECT 1 FROM privacy_grant WHERE owner_member_id=? AND grantee_identity_id=? AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at>?) AND ((resource_type IS NULL AND resource_id IS NULL) OR (resource_type=? AND resource_id=?)) LIMIT 1";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, ownerMemberId); ps.setLong(2, granteeIdentityId); ps.setString(3, Formatters.toDb(now));
            ps.setString(4, type.name()); ps.setLong(5, resourceId);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException e) { throw failure("读取隐私授权失败", e); }
    }

    public long grant(long ownerMemberId, long granteeIdentityId, SecuredResourceType type,
            Long resourceId, LocalDateTime now) {
        String sql = "INSERT INTO privacy_grant(owner_member_id,grantee_identity_id,resource_type,resource_id,granted_at) VALUES(?,?,?,?,?)";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql,
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, ownerMemberId); ps.setLong(2, granteeIdentityId);
            JdbcSupport.setNullableString(ps, 3, type == null ? null : type.name());
            JdbcSupport.setNullableLong(ps, 4, resourceId); ps.setString(5, Formatters.toDb(now));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) { if (keys.next()) return keys.getLong(1); }
            throw new DbException("创建隐私授权失败：未返回编号");
        } catch (SQLException e) { throw failure("创建隐私授权失败", e); }
    }

    public void revokeGrant(long grantId, long ownerMemberId, LocalDateTime now) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE privacy_grant SET revoked_at=? WHERE id=? AND owner_member_id=? AND revoked_at IS NULL")) {
            ps.setString(1, Formatters.toDb(now)); ps.setLong(2, grantId);
            ps.setLong(3, ownerMemberId); ps.executeUpdate();
        } catch (SQLException e) { throw failure("撤销隐私授权失败", e); }
    }

    public List<PrivacyGrantRow> activeGrantsOwnedBy(long ownerMemberId, LocalDateTime now) {
        String sql = "SELECT pg.id,pg.grantee_identity_id,pg.resource_type,pg.resource_id,m.name "
                + "FROM privacy_grant pg JOIN user_identity i ON i.id=pg.grantee_identity_id "
                + "JOIN member m ON m.id=i.member_id WHERE pg.owner_member_id=? "
                + "AND pg.revoked_at IS NULL AND (pg.expires_at IS NULL OR pg.expires_at>?) "
                + "ORDER BY pg.id DESC";
        List<PrivacyGrantRow> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, ownerMemberId);
            ps.setString(2, Formatters.toDb(now));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new PrivacyGrantRow(rs.getLong(1), rs.getLong(2),
                        SecuredResourceType.valueOf(rs.getString(3)), rs.getLong(4), rs.getString(5)));
            }
            return result;
        } catch (SQLException e) { throw failure("读取隐私授权失败", e); }
    }

    public long activeAdminCount() {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM user_identity WHERE role='ADMIN' AND status='ACTIVE'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) { throw failure("检查管理员数量失败", e); }
    }

    private UserIdentity mapIdentity(ResultSet rs) throws SQLException {
        return new UserIdentity(rs.getLong("id"), rs.getLong("household_id"), rs.getLong("member_id"),
                FamilyRole.valueOf(rs.getString("role")), IdentityStatus.valueOf(rs.getString("status")),
                rs.getInt("requires_setup") != 0,
                Formatters.parseDateTime(rs.getString("created_at")).orElseThrow(),
                Formatters.parseDateTime(rs.getString("updated_at")).orElseThrow());
    }

    private DbException failure(String message, SQLException error) {
        return new DbException(message + "。", error);
    }

    public record CredentialRow(long identityId, String kind, int iterations, byte[] salt,
            byte[] hash, int failedAttempts, LocalDateTime lockedUntil) { }
    public record ResourceAccess(SecuredResourceType type, long resourceId, long householdId,
            long ownerMemberId, DataVisibility visibility) { }
    public record PrivacyGrantRow(long id, long granteeIdentityId, SecuredResourceType resourceType,
            long resourceId, String granteeName) { }
}

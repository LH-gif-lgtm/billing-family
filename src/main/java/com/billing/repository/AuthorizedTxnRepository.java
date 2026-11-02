package com.billing.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.domain.PageResult;
import com.billing.domain.AuthorizedTxnView;
import com.billing.domain.AnalysisRevision;
import com.billing.domain.DataVisibility;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import com.billing.security.AccessContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** SQL-level transaction visibility. No unauthorized row is materialized in Java. */
public final class AuthorizedTxnRepository {
    private static final String ACCESS = " EXISTS (SELECT 1 FROM resource_access ra WHERE "
            + "ra.resource_type='TXN' AND ra.resource_id=v.id AND ra.household_id=? AND ("
            + "ra.owner_member_id=? OR ra.visibility='FAMILY' OR "
            + "(ra.visibility='PERSONAL_SHARED' AND ?<>'GUEST') OR EXISTS (SELECT 1 FROM privacy_grant pg "
            + "WHERE pg.owner_member_id=ra.owner_member_id AND pg.grantee_identity_id=? "
            + "AND pg.revoked_at IS NULL AND (pg.expires_at IS NULL OR pg.expires_at>?) "
            + "AND ((pg.resource_type IS NULL AND pg.resource_id IS NULL) OR "
            + "(pg.resource_type='TXN' AND pg.resource_id=v.id))))) ";
    private static final String FILTER = " AND IFNULL(v.status IN (?,?),1) AND IFNULL(v.txn_type IN (?,?,?),1) "
            + "AND IFNULL(v.txn_time>=?,1) AND IFNULL(v.txn_time<?,1) "
            + "AND IFNULL(v.account_id=? OR IFNULL(v.target_account_id,-1)=?,1) "
            + "AND IFNULL(IFNULL(v.category_id,-1)=? OR IFNULL(v.category_parent_id,-1)=?,1) "
            + "AND IFNULL(v.member_id=?,1) AND IFNULL(v.amount_minor>=?,1) "
            + "AND IFNULL(v.amount_minor<=?,1) AND IFNULL(v.remark,'') LIKE IFNULL(?, '%') ESCAPE '\\'";

    private final ConnectionManager connections;

    public AuthorizedTxnRepository(ConnectionManager connections) { this.connections = connections; }

    /** Detects local and other-connection writes without inspecting any financial row. */
    public AnalysisRevision analysisRevision() {
        String sql = "SELECT total_changes(),data_version FROM pragma_data_version";
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) throw new DbException("无法读取本地分析版本。");
            return new AnalysisRevision(rs.getLong(1), rs.getLong(2));
        } catch (SQLException e) { throw new DbException("读取本地分析版本失败。", e); }
    }

    public java.util.Optional<TxnView> findById(AccessContext actor, long id, LocalDateTime now) {
        String sql = "SELECT v.* FROM v_txn_detail v WHERE v.id=? AND" + ACCESS;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            ps.setLong(1, id);
            bindAccess(ps, 2, actor, now);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? java.util.Optional.of(RowMappers.toTxnView(rs))
                        : java.util.Optional.empty();
            }
        } catch (SQLException e) { throw new DbException("读取授权账单详情失败。", e); }
    }

    public PageResult<TxnView> search(AccessContext actor, TxnQuery query, LocalDateTime now) {
        long total = count(actor, query, now);
        if (total == 0) return PageResult.empty(query.page(), query.pageSize());
        String sql = "SELECT v.* FROM v_txn_detail v WHERE" + ACCESS + FILTER + orderBy(query)
                + " LIMIT ? OFFSET ?";
        List<TxnView> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            int index = bind(ps, actor, query, now);
            ps.setInt(index++, query.pageSize());
            ps.setInt(index, query.offset());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(RowMappers.toTxnView(rs));
            }
            return new PageResult<>(result, query.page(), query.pageSize(), total);
        } catch (SQLException e) { throw new DbException("读取授权账单失败。", e); }
    }

    public long count(AccessContext actor, TxnQuery query, LocalDateTime now) {
        String sql = "SELECT COUNT(*) FROM v_txn_detail v WHERE" + ACCESS + FILTER;
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            bind(ps, actor, query, now);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0; }
        } catch (SQLException e) { throw new DbException("统计授权账单失败。", e); }
    }

    public List<TxnView> fetchAll(AccessContext actor, TxnQuery query, LocalDateTime now, int limit) {
        String sql = "SELECT v.* FROM v_txn_detail v WHERE" + ACCESS + FILTER + orderBy(query)
                + " LIMIT ?";
        List<TxnView> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            int index = bind(ps, actor, query, now);
            ps.setInt(index, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(RowMappers.toTxnView(rs));
            }
            return result;
        } catch (SQLException e) { throw new DbException("导出授权账单失败。", e); }
    }

    /**
     * Analysis-only projection. The access owner is selected in the same authorized SQL statement,
     * so the intelligence layer never has to read an unscoped resource table after materializing rows.
     */
    public List<AuthorizedTxnView> fetchAllWithOwner(AccessContext actor, TxnQuery query,
            LocalDateTime now, int limit) {
        String sql = "SELECT v.*,owner_access.owner_member_id AS access_owner_member_id,"
                + "owner_access.visibility AS access_visibility "
                + "FROM v_txn_detail v JOIN resource_access owner_access "
                + "ON owner_access.resource_type='TXN' AND owner_access.resource_id=v.id WHERE"
                + ACCESS + FILTER + orderBy(query) + " LIMIT ?";
        List<AuthorizedTxnView> result = new ArrayList<>();
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(sql)) {
            int index = bind(ps, actor, query, now);
            ps.setInt(index, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new AuthorizedTxnView(RowMappers.toTxnView(rs),
                            rs.getLong("access_owner_member_id"),
                            DataVisibility.valueOf(rs.getString("access_visibility"))));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DbException("读取授权分析账单失败。", e);
        }
    }

    private int bind(PreparedStatement ps, AccessContext actor, TxnQuery query, LocalDateTime now)
            throws SQLException {
        int i = bindAccess(ps, 1, actor, now);
        i = bindEnums(ps, i, query.statuses().toArray(TxnStatus[]::new), 2);
        i = bindEnums(ps, i, query.txnTypes().toArray(TxnType[]::new), 3);
        JdbcSupport.setDateTime(ps, i++, query.startTimeInclusive());
        JdbcSupport.setDateTime(ps, i++, query.endTimeExclusive());
        JdbcSupport.setNullableLong(ps, i++, query.accountId());
        JdbcSupport.setNullableLong(ps, i++, query.accountId());
        JdbcSupport.setNullableLong(ps, i++, query.categoryId());
        JdbcSupport.setNullableLong(ps, i++, query.categoryId());
        JdbcSupport.setNullableLong(ps, i++, query.memberId());
        JdbcSupport.setNullableLong(ps, i++, query.amountFrom() == null ? null : query.amountFrom().toMinor());
        JdbcSupport.setNullableLong(ps, i++, query.amountTo() == null ? null : query.amountTo().toMinor());
        JdbcSupport.setNullableString(ps, i++, query.hasKeyword()
                ? "%" + query.keyword().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
                : null);
        return i;
    }

    private int bindAccess(PreparedStatement ps, int i, AccessContext actor, LocalDateTime now)
            throws SQLException {
        ps.setLong(i++, actor.householdId()); ps.setLong(i++, actor.memberId());
        ps.setString(i++, actor.role().name()); ps.setLong(i++, actor.identityId());
        ps.setString(i++, Formatters.toDb(now));
        return i;
    }

    private static int bindEnums(PreparedStatement ps, int index, Enum<?>[] values, int slots)
            throws SQLException {
        if (values.length == 0) {
            // 没有筛选值：全部 NULL，让 IFNULL(IN(...),1) 保持“不过滤”。
            for (int n = 0; n < slots; n++) {
                ps.setNull(index++, java.sql.Types.VARCHAR);
            }
            return index;
        }
        for (int n = 0; n < slots; n++) {
            if (n >= values.length) {
                // 不能用 NULL 补槽：SQLite 中 IN (..., NULL) 可能得到 NULL，
                // IFNULL 后会被当成 true，导致“只看支出/只看正常”静默失效。
                ps.setString(index++, "");
            } else if (values[n] instanceof TxnStatus status) {
                ps.setString(index++, status.dbValue());
            } else if (values[n] instanceof TxnType type) {
                ps.setString(index++, type.dbValue());
            }
        }
        return index;
    }

    private static String orderBy(TxnQuery query) {
        String direction = query.descending() ? " DESC" : " ASC";
        String column = switch (query.sortField()) {
            case TIME -> "v.txn_time";
            case AMOUNT -> "v.amount_minor";
            case CREATED_AT -> "v.created_at";
        };
        return " ORDER BY " + column + direction + ",v.id DESC";
    }
}

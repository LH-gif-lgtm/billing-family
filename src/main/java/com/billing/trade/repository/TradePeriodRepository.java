package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.trade.domain.BusinessPeriod;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;

/** 业务期间访问。写操作由 Service 事务包裹；本类不 commit。 */
public final class TradePeriodRepository {

    private final ConnectionManager connections;

    public TradePeriodRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public void upsert(BusinessPeriod period) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "INSERT INTO biz_period(period_key,start_date,end_date,status,created_at,updated_at) VALUES(?,?,?,?,?,?) ON CONFLICT(period_key) DO UPDATE SET start_date=excluded.start_date,end_date=excluded.end_date,status=excluded.status,updated_at=excluded.updated_at")) {
            ps.setString(1, period.periodKey());
            ps.setString(2, Formatters.toDb(period.startDate()));
            ps.setString(3, Formatters.toDb(period.endDate()));
            ps.setString(4, period.status());
            String now = Formatters.toDb(Formatters.now());
            ps.setString(5, now);
            ps.setString(6, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("保存业务期间失败：" + e.getMessage(), e);
        }
    }

    public Optional<BusinessPeriod> find(String periodKey) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "SELECT id,period_key,start_date,end_date,status FROM biz_period WHERE period_key=?")) {
            ps.setString(1, periodKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new BusinessPeriod(rs.getLong("id"),
                        rs.getString("period_key"),
                        Formatters.parseDate(rs.getString("start_date")).orElseThrow(),
                        Formatters.parseDate(rs.getString("end_date")).orElseThrow(),
                        rs.getString("status")));
            }
        } catch (SQLException e) {
            throw new DbException("读取业务期间失败：" + e.getMessage(), e);
        }
    }

    /** 日期所在期间是否 OPEN；不存在或 CLOSED 都拒绝。 */
    public boolean isOpen(LocalDate date) {
        String periodKey = Formatters.monthKey(date);
        Optional<BusinessPeriod> period = find(periodKey);
        return period.isPresent()
                && "OPEN".equals(period.get().status())
                && !date.isBefore(period.get().startDate())
                && !date.isAfter(period.get().endDate());
    }

    public void setStatus(String periodKey, String status) {
        try (PreparedStatement ps = connections.writeConnection().prepareStatement(
                "UPDATE biz_period SET status=?,updated_at=? WHERE period_key=?")) {
            ps.setString(1, status);
            ps.setString(2, Formatters.toDb(Formatters.now()));
            ps.setString(3, periodKey);
            if (ps.executeUpdate() != 1) {
                throw new com.billing.infra.BusinessException("业务期间不存在：" + periodKey);
            }
        } catch (SQLException e) {
            throw new DbException("更新业务期间状态失败：" + e.getMessage(), e);
        }
    }
}

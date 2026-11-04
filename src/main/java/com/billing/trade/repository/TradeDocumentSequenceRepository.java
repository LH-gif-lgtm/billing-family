package com.billing.trade.repository;

import com.billing.db.ConnectionManager;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/** 单据/收款编号序列访问。写操作由 Service 事务包裹；本类不 commit。 */
public final class TradeDocumentSequenceRepository {

    private final ConnectionManager connections;

    public TradeDocumentSequenceRepository(ConnectionManager connections) {
        this.connections = connections;
    }

    public String next(String sequenceKey, String prefix, LocalDate documentDate) {
        String periodKey = Formatters.monthKey(documentDate);
        String periodForNo = periodKey.replace("-", "");
        try (PreparedStatement select = connections.writeConnection().prepareStatement(
                "SELECT id,next_value FROM biz_document_number_sequence WHERE document_type=? AND period_key=?")) {
            select.setString(1, sequenceKey);
            select.setString(2, periodKey);
            try (ResultSet rs = select.executeQuery()) {
                long id;
                int value;
                if (rs.next()) {
                    id = rs.getLong(1);
                    value = rs.getInt(2);
                } else {
                    id = 0;
                    value = 1;
                }
                if (id == 0) {
                    try (PreparedStatement insert = connections.writeConnection().prepareStatement(
                            "INSERT INTO biz_document_number_sequence(document_type,period_key,next_value,updated_at) VALUES(?,?,?,?)")) {
                        insert.setString(1, sequenceKey);
                        insert.setString(2, periodKey);
                        insert.setInt(3, value + 1);
                        insert.setString(4, Formatters.toDb(Formatters.now()));
                        insert.executeUpdate();
                    }
                } else {
                    try (PreparedStatement update = connections.writeConnection().prepareStatement(
                            "UPDATE biz_document_number_sequence SET next_value=?,updated_at=? WHERE id=?")) {
                        update.setInt(1, value + 1);
                        update.setString(2, Formatters.toDb(Formatters.now()));
                        update.setLong(3, id);
                        update.executeUpdate();
                    }
                }
                return String.format("%s-%s-%05d", prefix, periodForNo, value);
            }
        } catch (SQLException e) {
            throw new DbException("分配编号失败：" + e.getMessage(), e);
        }
    }
}

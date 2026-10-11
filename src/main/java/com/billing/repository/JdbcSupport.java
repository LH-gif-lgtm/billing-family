package com.billing.repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

/**
 * JDBC 取值/设值的公共小工具（只处理"值"，从不接触 SQL 文本）。
 *
 * <p>存在的理由：可空列在 SQLite 与 Java 之间的转换（{@code NULL} ↔ {@code null}）重复几十次，
 * 每次手写都容易漏掉 {@code wasNull()} 判断或把 {@code NULL} 当成 0。集中在这里之后，
 * "空值被当成 0" 这类错误不可能发生。
 *
 * <p>注意本类<b>不接收 SQL 文本</b>：所有 SQL 都是各 Repository 中的就地字面量。
 */
final class JdbcSupport {

    private JdbcSupport() {
    }

    static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    static long getLongOrZero(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? 0L : value;
    }

    /**
     * 按列序号取值，NULL 视为 0。
     *
     * <p>聚合查询（{@code SUM(...)}）在"没有任何匹配行"时返回 NULL，若直接读成 0 与
     * "合计恰好为 0"无法区分——但在这里两者对业务是等价的（没有记录 = 合计 0），
     * 因此统一按 0 处理，避免界面出现"空"。
     */
    static long getLongOrZero(ResultSet rs, int columnIndex) throws SQLException {
        long value = rs.getLong(columnIndex);
        return rs.wasNull() ? 0L : value;
    }

    static String getNullableString(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null || value.isBlank() ? null : value;
    }

    static boolean getBoolean(ResultSet rs, String column) throws SQLException {
        return rs.getInt(column) != 0;
    }

    static void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null || value.isBlank()) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    /** 时间统一以 {@code yyyy-MM-dd HH:mm:ss} 文本存储（见 DATABASE_DESIGN §1）。 */
    static void setDateTime(PreparedStatement ps, int index, java.time.LocalDateTime value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, com.billing.infra.Formatters.toDb(value));
        }
    }

    static void setDate(PreparedStatement ps, int index, java.time.LocalDate value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, com.billing.infra.Formatters.toDb(value));
        }
    }

    /**
     * 把用户输入的关键词转成可安全用于 LIKE 的模式串。
     *
     * <p>{@code %} 与 {@code _} 是 LIKE 的通配符，用户输入里出现时若原样拼入，会让
     * "搜索 100%" 变成"匹配任意"，因此必须转义；调用处配合 {@code ESCAPE '\'} 使用。
     */
    static String likePattern(String keyword) {
        String escaped = keyword.strip()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}

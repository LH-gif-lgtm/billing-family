package com.billing.db;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * 数据库结构的规范指纹。
 *
 * <p>把 {@code sqlite_master} 中所有对象（表/索引/触发器/视图）的 {@code type|name|sql}
 * 规范排序后做 SHA-256，得到当前数据库结构的指纹。
 *
 * <p><b>它解决什么问题</b>：数据库结构是安全保护的一部分——触发器 {@code trg_txn_no_delete}
 * 一旦被删除，"财务记录禁止物理删除"这条不变量就静默失效，而程序运行毫无异常。
 * 指纹比对能在启动时发现"结构与本程序记录的不一致"，把静默失效变成可见告警。
 *
 * <p><b>为什么只告警不拒绝启动</b>：拒绝启动会让用户在误报时完全无法使用账本，
 * 代价高于收益。告警 + 记入数据体检报告，让用户在「数据安全」页看到并处理。
 */
public final class SchemaFingerprint {

    private SchemaFingerprint() {
    }

    /** 计算当前数据库的结构指纹；无任何对象时返回空串。 */
    public static String compute(Connection connection) {
        List<String> entries = new ArrayList<>();
        String querySql = "SELECT type, name, IFNULL(sql, '') FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' ORDER BY type, name";
        try (PreparedStatement ps = connection.prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                entries.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3));
            }
        } catch (SQLException e) {
            throw new DbException("读取数据库结构信息失败：" + e.getMessage(), e);
        }
        if (entries.isEmpty()) {
            return "";
        }
        return sha256(String.join("\n", entries));
    }

    /** 结构对象统计（供数据安全中心展示与测试断言）。 */
    public static SchemaProfile profile(Connection connection) {
        String countSql = "SELECT type, COUNT(*) FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' GROUP BY type";
        int tables = 0;
        int indexes = 0;
        int triggers = 0;
        int views = 0;
        try (PreparedStatement ps = connection.prepareStatement(countSql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String type = rs.getString(1);
                int count = rs.getInt(2);
                switch (type) {
                    case "table" -> tables = count;
                    case "index" -> indexes = count;
                    case "trigger" -> triggers = count;
                    case "view" -> views = count;
                    default -> { }
                }
            }
        } catch (SQLException e) {
            throw new DbException("统计数据库结构对象失败：" + e.getMessage(), e);
        }
        return new SchemaProfile(tables, indexes, triggers, views);
    }

    /** 结构对象统计结果。注意 SQLite 会为部分唯一约束自动创建索引，因此索引数量包含自动索引。 */
    public record SchemaProfile(int tables, int indexes, int triggers, int views) {
    }

    /** 计算文本的 SHA-256（十六进制小写）。 */
    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("运行环境缺少 SHA-256 支持", e);
        }
    }
}

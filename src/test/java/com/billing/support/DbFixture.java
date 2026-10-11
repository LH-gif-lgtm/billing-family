package com.billing.support;

import com.billing.db.Database;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

/**
 * 测试夹具：向数据库写入测试数据。
 *
 * <p>写法约定（与主代码一致）：每条 SQL 都是<b>就地字面量</b>，调用方只传值，不传 SQL。
 * 这样测试代码本身就是"参数化查询"的示范，也避免安全扫描把测试当成注入样本。
 *
 * <p>本类<b>不捕获</b> SQLException：约束类测试正是要断言"数据库抛错"，
 * 异常必须原样冒泡给 {@code assertThrows}。
 */
public final class DbFixture {

    private DbFixture() {
    }

    /** 账单行（未指定的字段用默认值，测试通过 with 方法只改动关心的部分）。 */
    public record TxnRow(String type, long amountMinor, Long accountId, Long targetAccountId,
                         Long categoryId, Long memberId, String txnTime, String status,
                         String voidReason, String voidedAt, String source, Long importBatchId) {

        public TxnRow withAmount(long value) {
            return new TxnRow(type, value, accountId, targetAccountId, categoryId, memberId,
                    txnTime, status, voidReason, voidedAt, source, importBatchId);
        }

        public TxnRow withType(String value) {
            return new TxnRow(value, amountMinor, accountId, targetAccountId, categoryId, memberId,
                    txnTime, status, voidReason, voidedAt, source, importBatchId);
        }

        public TxnRow withTargetAccount(Long value) {
            return new TxnRow(type, amountMinor, accountId, value, categoryId, memberId,
                    txnTime, status, voidReason, voidedAt, source, importBatchId);
        }

        public TxnRow withCategory(Long value) {
            return new TxnRow(type, amountMinor, accountId, targetAccountId, value, memberId,
                    txnTime, status, voidReason, voidedAt, source, importBatchId);
        }

        public TxnRow withTime(String value) {
            return new TxnRow(type, amountMinor, accountId, targetAccountId, categoryId, memberId,
                    value, status, voidReason, voidedAt, source, importBatchId);
        }

        public TxnRow withStatus(String value) {
            return new TxnRow(type, amountMinor, accountId, targetAccountId, categoryId, memberId,
                    txnTime, value, voidReason, voidedAt, source, importBatchId);
        }

        public TxnRow withVoidReason(String value) {
            return new TxnRow(type, amountMinor, accountId, targetAccountId, categoryId, memberId,
                    txnTime, status, value, voidedAt, source, importBatchId);
        }

        public TxnRow withSource(String value) {
            return new TxnRow(type, amountMinor, accountId, targetAccountId, categoryId, memberId,
                    txnTime, status, voidReason, voidedAt, value, importBatchId);
        }
    }

    private static final String NOW = "2026-09-23 10:30:00";

    /** 一笔正常的支出。 */
    public static TxnRow expense(long amountMinor, long accountId, Long categoryId) {
        return new TxnRow("EXPENSE", amountMinor, accountId, null, categoryId, null,
                NOW, "NORMAL", null, null, "MANUAL", null);
    }

    /** 一笔正常的收入。 */
    public static TxnRow income(long amountMinor, long accountId, Long categoryId) {
        return new TxnRow("INCOME", amountMinor, accountId, null, categoryId, null,
                NOW, "NORMAL", null, null, "MANUAL", null);
    }

    /** 一笔正常的转账。 */
    public static TxnRow transfer(long amountMinor, long fromAccountId, Long toAccountId) {
        return new TxnRow("TRANSFER", amountMinor, fromAccountId, toAccountId, null, null,
                NOW, "NORMAL", null, null, "MANUAL", null);
    }

    /** 插入一笔账单（全部取值走参数绑定）。 */
    public static void insertTxn(Database database, TxnRow row) throws SQLException {
        String insertSql = "INSERT INTO txn(txn_type, amount_minor, account_id, target_account_id, category_id, member_id, txn_time, status, void_reason, voided_at, source, import_batch_id, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, row.type());
            ps.setLong(2, row.amountMinor());
            ps.setLong(3, row.accountId());
            setNullableLong(ps, 4, row.targetAccountId());
            setNullableLong(ps, 5, row.categoryId());
            setNullableLong(ps, 6, row.memberId());
            ps.setString(7, row.txnTime());
            ps.setString(8, row.status());
            ps.setString(9, row.voidReason());
            ps.setString(10, row.voidedAt());
            ps.setString(11, row.source());
            setNullableLong(ps, 12, row.importBatchId());
            ps.setString(13, NOW);
            ps.setString(14, NOW);
            ps.executeUpdate();
        }
    }

    /** 插入账户，返回其 id。 */
    public static long insertAccount(Database database, String name, String type, long initialBalanceMinor)
            throws SQLException {
        String insertSql = "INSERT INTO account(name, type, initial_balance_minor, balance_minor, status, sort_order, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, name);
            ps.setString(2, type);
            ps.setLong(3, initialBalanceMinor);
            ps.setLong(4, initialBalanceMinor);
            ps.setString(5, "ACTIVE");
            ps.setInt(6, 9);
            ps.setString(7, NOW);
            ps.setString(8, NOW);
            ps.executeUpdate();
        }
        return lastInsertId(database);
    }

    /** 插入分类，返回其 id。 */
    public static long insertCategory(Database database, String name, String txnType,
                                      Integer parentId, int level) throws SQLException {
        String insertSql = "INSERT INTO category(name, txn_type, parent_id, level, status, created_at, updated_at) VALUES(?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, name);
            ps.setString(2, txnType);
            if (parentId == null) {
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(3, parentId);
            }
            ps.setInt(4, level);
            ps.setString(5, "ACTIVE");
            ps.setString(6, NOW);
            ps.setString(7, NOW);
            ps.executeUpdate();
        }
        return lastInsertId(database);
    }

    /** 插入成员。 */
    public static void insertMember(Database database, String name, int isDefault) throws SQLException {
        String insertSql = "INSERT INTO member(name, status, is_default, sort_order, created_at, updated_at) VALUES(?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, name);
            ps.setString(2, "ACTIVE");
            ps.setInt(3, isDefault);
            ps.setInt(4, 9);
            ps.setString(5, NOW);
            ps.setString(6, NOW);
            ps.executeUpdate();
        }
    }

    /** 插入预算。 */
    public static void insertBudget(Database database, String periodType, String periodKey,
                                    Long categoryId, long amountMinor) throws SQLException {
        String insertSql = "INSERT INTO budget(period_type, period_key, category_id, amount_minor, created_at, updated_at) VALUES(?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, periodType);
            ps.setString(2, periodKey);
            setNullableLong(ps, 3, categoryId);
            ps.setLong(4, amountMinor);
            ps.setString(5, NOW);
            ps.setString(6, NOW);
            ps.executeUpdate();
        }
    }

    /** 插入预算（自定义提醒阈值，用于验证阈值顺序约束）。 */
    public static void insertBudgetWithThresholds(Database database, String periodType, String periodKey,
                                                  Long categoryId, long amountMinor,
                                                  int warn, int alert, int severe) throws SQLException {
        String insertSql = "INSERT INTO budget(period_type, period_key, category_id, amount_minor, warn_percent, alert_percent, severe_percent, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, periodType);
            ps.setString(2, periodKey);
            setNullableLong(ps, 3, categoryId);
            ps.setLong(4, amountMinor);
            ps.setInt(5, warn);
            ps.setInt(6, alert);
            ps.setInt(7, severe);
            ps.setString(8, NOW);
            ps.setString(9, NOW);
            ps.executeUpdate();
        }
    }

    /** 账户余额缓存值（制造"余额与流水不符"用于体检测试）。 */
    public static void setCachedBalance(Database database, long accountId, long balanceMinor)
            throws SQLException {
        String updateSql = "UPDATE account SET balance_minor = ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, balanceMinor);
            ps.setLong(2, accountId);
            ps.executeUpdate();
        }
    }

    /** 设置账户初始余额（同时把缓存余额对齐，便于构造"账本自洽"的测试场景）。 */
    public static void setInitialBalance(Database database, long accountId, long initialMinor)
            throws SQLException {
        String updateSql = "UPDATE account SET initial_balance_minor = ?, balance_minor = ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, initialMinor);
            ps.setLong(2, initialMinor);
            ps.setLong(3, accountId);
            ps.executeUpdate();
        }
    }

    /** 按"分"增减账户余额（模拟 Service 应用余额效应的结果）。 */
    public static void applyBalanceDelta(Database database, long accountId, long deltaMinor)
            throws SQLException {
        String updateSql = "UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, deltaMinor);
            ps.setLong(2, accountId);
            ps.executeUpdate();
        }
    }

    /** 账户状态（停用/启用）。 */
    public static void setAccountStatus(Database database, long accountId, String status) throws SQLException {
        String updateSql = "UPDATE account SET status = ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, status);
            ps.setLong(2, accountId);
            ps.executeUpdate();
        }
    }

    /** 作废一笔账单（带原因，模拟"作废后尝试改金额"等场景）。 */
    public static void voidTxn(Database database, long txnId, String reason) throws SQLException {
        String updateSql = "UPDATE txn SET status = 'VOID', void_reason = ?, voided_at = ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, reason);
            ps.setString(2, NOW);
            ps.setLong(3, txnId);
            ps.executeUpdate();
        }
    }

    /** 修改账单金额（用于验证"已作废账单不可修改"）。 */
    public static void setTxnAmount(Database database, long txnId, long amountMinor) throws SQLException {
        String updateSql = "UPDATE txn SET amount_minor = ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, txnId);
            ps.executeUpdate();
        }
    }

    /** 设置账单的提交令牌（用于验证唯一索引）。 */
    public static void setSubmitToken(Database database, long txnId, String token) throws SQLException {
        String updateSql = "UPDATE txn SET submit_token = ? WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(updateSql)) {
            ps.setString(1, token);
            ps.setLong(2, txnId);
            ps.executeUpdate();
        }
    }

    /** 按名称取账户 id；不存在时返回 null。 */
    public static Long accountIdByName(Database database, String name) throws SQLException {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT id FROM account WHERE name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    /** 按名称与类型取分类 id；不存在时返回 null。 */
    public static Long categoryIdByNameAndType(Database database, String name, String txnType)
            throws SQLException {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT id FROM category WHERE name = ? AND txn_type = ?")) {
            ps.setString(1, name);
            ps.setString(2, txnType);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    /** 插入一笔带备注的账单（用于验证备注长度约束）。 */
    public static void insertTxnWithRemark(Database database, TxnRow row, String remark)
            throws SQLException {
        String insertSql = "INSERT INTO txn(txn_type, amount_minor, account_id, category_id, txn_time, remark, status, source, created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, row.type());
            ps.setLong(2, row.amountMinor());
            ps.setLong(3, row.accountId());
            setNullableLong(ps, 4, row.categoryId());
            ps.setString(5, row.txnTime());
            ps.setString(6, remark);
            ps.setString(7, row.status());
            ps.setString(8, row.source());
            ps.setString(9, NOW);
            ps.setString(10, NOW);
            ps.executeUpdate();
        }
    }

    /** 删除指定账单（用于验证"财务记录禁止物理删除"触发器）。 */
    public static void deleteTxnById(Database database, long txnId) throws SQLException {
        String deleteByIdSql = "DELETE FROM txn WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(deleteByIdSql)) {
            ps.setLong(1, txnId);
            ps.executeUpdate();
        }
    }

    /** 无条件删除全部账单（用于验证触发器对"存在于表中的行"逐行生效）。 */
    public static void deleteAllTransactions(Database database) throws SQLException {
        String deleteAllSql = "DELETE FROM txn";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(deleteAllSql)) {
            ps.executeUpdate();
        }
    }

    /** 删除账户（用于验证"有账单引用的账户禁止删除"触发器）。 */
    public static void deleteAccountById(Database database, long accountId) throws SQLException {
        String deleteSql = "DELETE FROM account WHERE id = ?";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(deleteSql)) {
            ps.setLong(1, accountId);
            ps.executeUpdate();
        }
    }

    /** 插入导入批次，返回其 id（账单的 import_batch_id 外键需要它存在）。 */
    public static long insertImportBatch(Database database, String fileName) throws SQLException {
        String insertSql = "INSERT INTO import_batch(file_name, source_format, status, created_at, total_rows, imported_rows) VALUES(?,?,?,?,?,?)";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(insertSql)) {
            ps.setString(1, fileName);
            ps.setString(2, "XLSX");
            ps.setString(3, "SUCCESS");
            ps.setString(4, NOW);
            ps.setInt(5, 1);
            ps.setInt(6, 1);
            ps.executeUpdate();
        }
        return lastInsertId(database);
    }

    /** 最近一次插入的 rowid。 */
    public static long lastInsertId(Database database) throws SQLException {
        String querySql = "SELECT last_insert_rowid()";
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(querySql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : -1;
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }
}

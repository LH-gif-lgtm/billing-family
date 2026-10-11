package com.billing.repository;

import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.ActiveStatus;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupStatus;
import com.billing.domain.BackupType;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.ImportBatch;
import com.billing.domain.ImportBatchStatus;
import com.billing.domain.ImportProfile;
import com.billing.domain.Member;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringStatus;
import com.billing.domain.SourceFormat;
import com.billing.domain.Txn;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.domain.TxnView;
import com.billing.infra.Formatters;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 数据库行 ↔ 领域对象的映射（元↔分转换的第二个允许位置，见 TEST_PLAN 的 T-Arch-09）。
 *
 * <p>集中在这里的原因：金额与时间的存储格式是全库约定（整数分、{@code yyyy-MM-dd HH:mm:ss}），
 * 若每个 Repository 各自解析，约定会逐渐走样——某个仓库多转一次、某个仓库把空串当成了值。
 *
 * <p>本类只做"字段搬运"，不含业务判断：金额范围、类型匹配等由领域对象在构造时校验。
 * 列名一律写成字符串字面量，不做"列名参数化"——那会让映射变得难读，且掩盖了视图与表的列差异。
 */
final class RowMappers {

    private RowMappers() {
    }

    static Account toAccount(ResultSet rs) throws SQLException {
        return new Account(
                rs.getLong("id"),
                rs.getString("name"),
                AccountType.fromDb(rs.getString("type")),
                Money.ofMinor(rs.getLong("initial_balance_minor")),
                Money.ofMinor(rs.getLong("balance_minor")),
                ActiveStatus.fromDb(rs.getString("status")),
                rs.getInt("sort_order"),
                JdbcSupport.getNullableString(rs, "remark"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    static Category toCategory(ResultSet rs) throws SQLException {
        return new Category(
                rs.getLong("id"),
                rs.getString("name"),
                CategoryType.fromDb(rs.getString("txn_type")),
                JdbcSupport.getNullableLong(rs, "parent_id"),
                rs.getInt("level"),
                ActiveStatus.fromDb(rs.getString("status")),
                JdbcSupport.getBoolean(rs, "exclude_from_stats"),
                JdbcSupport.getBoolean(rs, "is_system"),
                JdbcSupport.getBoolean(rs, "is_hidden"),
                rs.getInt("sort_order"),
                JdbcSupport.getNullableString(rs, "icon"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    static Member toMember(ResultSet rs) throws SQLException {
        return new Member(
                rs.getLong("id"),
                rs.getString("name"),
                ActiveStatus.fromDb(rs.getString("status")),
                JdbcSupport.getBoolean(rs, "is_default"),
                rs.getInt("sort_order"),
                JdbcSupport.getNullableString(rs, "remark"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    /** 依据 {@code budget} 表的列构建预算实体。 */
    static Budget toBudget(ResultSet rs) throws SQLException {
        return new Budget(
                rs.getLong("id"),
                BudgetPeriod.fromDb(rs.getString("period_type")),
                rs.getString("period_key"),
                JdbcSupport.getNullableLong(rs, "category_id"),
                Money.ofMinor(rs.getLong("amount_minor")),
                rs.getInt("warn_percent"),
                rs.getInt("alert_percent"),
                rs.getInt("severe_percent"),
                ActiveStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableString(rs, "remark"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    /** 依据 {@code recurring_rule} 表的列构建固定账单规则。 */
    static RecurringRule toRecurringRule(ResultSet rs) throws SQLException {
        return new RecurringRule(
                rs.getLong("id"),
                rs.getString("name"),
                TxnType.fromDb(rs.getString("txn_type")),
                Money.ofMinor(rs.getLong("amount_minor")),
                rs.getLong("account_id"),
                JdbcSupport.getNullableLong(rs, "category_id"),
                JdbcSupport.getNullableLong(rs, "member_id"),
                RecurrenceFrequency.fromDb(rs.getString("frequency")),
                rs.getInt("interval_count"),
                Formatters.parseDate(rs.getString("start_date")).orElse(null),
                Formatters.parseDate(rs.getString("end_date")).orElse(null),
                Formatters.parseDate(rs.getString("next_due_date")).orElse(null),
                RecurringStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableString(rs, "remark"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    /** 依据 {@code recurring_occurrence} 表的列构建草稿。 */
    static RecurringOccurrence toRecurringOccurrence(ResultSet rs) throws SQLException {
        return new RecurringOccurrence(
                rs.getLong("id"),
                rs.getLong("rule_id"),
                Formatters.parseDate(rs.getString("due_date")).orElse(null),
                Money.ofMinor(rs.getLong("amount_minor")),
                OccurrenceStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableLong(rs, "confirmed_txn_id"),
                Formatters.parseDateTime(rs.getString("handled_at")).orElse(null),
                JdbcSupport.getNullableString(rs, "skip_reason"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null));
    }

    /** 依据 {@code backup_record} 表的列构建备份记录。 */
    static BackupRecord toBackupRecord(ResultSet rs) throws SQLException {
        return new BackupRecord(
                rs.getLong("id"),
                rs.getString("file_name"),
                rs.getString("file_path"),
                rs.getLong("file_size"),
                JdbcSupport.getNullableString(rs, "sha256"),
                BackupType.fromDb(rs.getString("backup_type")),
                JdbcSupport.getNullableString(rs, "trigger_action"),
                rs.getInt("schema_version"),
                JdbcSupport.getNullableString(rs, "app_version"),
                rs.getLong("txn_count"),
                rs.getLong("account_count"),
                JdbcSupport.getBoolean(rs, "integrity_ok"),
                Formatters.parseDateTime(rs.getString("verified_at")).orElse(null),
                BackupStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableString(rs, "note"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null));
    }

    /** 依据 {@code import_batch} 表的列构建导入批次。 */
    static ImportBatch toImportBatch(ResultSet rs) throws SQLException {
        return new ImportBatch(
                rs.getLong("id"),
                rs.getString("file_name"),
                JdbcSupport.getNullableString(rs, "file_path"),
                JdbcSupport.getNullableString(rs, "file_sha256"),
                SourceFormat.fromDb(rs.getString("source_format")),
                JdbcSupport.getNullableLong(rs, "profile_id"),
                rs.getInt("total_rows"),
                rs.getInt("imported_rows"),
                rs.getInt("warning_rows"),
                rs.getInt("error_rows"),
                ImportBatchStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableString(rs, "backup_file"),
                JdbcSupport.getNullableString(rs, "message"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("finished_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("reverted_at")).orElse(null),
                JdbcSupport.getNullableString(rs, "revert_reason"));
    }

    /** 依据 {@code import_profile} 表的列构建导入档案。 */
    static ImportProfile toImportProfile(ResultSet rs) throws SQLException {
        return new ImportProfile(
                rs.getLong("id"),
                rs.getString("name"),
                SourceFormat.fromDb(rs.getString("source_format")),
                rs.getString("mapping_json"),
                JdbcSupport.getNullableString(rs, "options_json"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    static AuditLog toAuditLog(ResultSet rs) throws SQLException {
        return new AuditLog(
                rs.getLong("id"),
                Formatters.parseDateTime(rs.getString("event_time")).orElse(null),
                AuditAction.fromDb(rs.getString("action")),
                JdbcSupport.getNullableString(rs, "target_type"),
                JdbcSupport.getNullableLong(rs, "target_id"),
                JdbcSupport.getNullableString(rs, "before_json"),
                JdbcSupport.getNullableString(rs, "after_json"),
                AuditLog.AuditResult.fromDb(rs.getString("result")),
                JdbcSupport.getNullableString(rs, "error_code"),
                JdbcSupport.getNullableString(rs, "message"),
                rs.getString("operator"),
                JdbcSupport.getNullableString(rs, "app_version"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null));
    }

    /** 依据 {@code txn} 表的列构建账单实体。 */
    static Txn toTxn(ResultSet rs) throws SQLException {
        return new Txn(
                rs.getLong("id"),
                TxnType.fromDb(rs.getString("txn_type")),
                Money.ofMinor(rs.getLong("amount_minor")),
                rs.getLong("account_id"),
                JdbcSupport.getNullableLong(rs, "target_account_id"),
                JdbcSupport.getNullableLong(rs, "category_id"),
                JdbcSupport.getNullableLong(rs, "member_id"),
                Formatters.parseDateTime(rs.getString("txn_time")).orElse(null),
                JdbcSupport.getNullableString(rs, "remark"),
                TxnStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableString(rs, "void_reason"),
                Formatters.parseDateTime(rs.getString("voided_at")).orElse(null),
                TxnSource.fromDb(rs.getString("source")),
                JdbcSupport.getNullableLong(rs, "import_batch_id"),
                JdbcSupport.getNullableString(rs, "submit_token"),
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
    }

    /**
     * 依据视图 {@code v_txn_detail} 的列构建账单 + 显示名（列表页与导出使用）。
     *
     * <p>刻意独立成一份而不是复用 {@link #toTxn}：视图不包含 {@code submit_token}
     * （幂等令牌只在创建那一刻有意义），列集合本就不同；把它们混在一个方法里会让
     * "某列在某些查询里不存在"变成运行期才知道的事。
     */
    static TxnView toTxnView(ResultSet rs) throws SQLException {
        Txn txn = new Txn(
                rs.getLong("id"),
                TxnType.fromDb(rs.getString("txn_type")),
                Money.ofMinor(rs.getLong("amount_minor")),
                rs.getLong("account_id"),
                JdbcSupport.getNullableLong(rs, "target_account_id"),
                JdbcSupport.getNullableLong(rs, "category_id"),
                JdbcSupport.getNullableLong(rs, "member_id"),
                Formatters.parseDateTime(rs.getString("txn_time")).orElse(null),
                JdbcSupport.getNullableString(rs, "remark"),
                TxnStatus.fromDb(rs.getString("status")),
                JdbcSupport.getNullableString(rs, "void_reason"),
                Formatters.parseDateTime(rs.getString("voided_at")).orElse(null),
                TxnSource.fromDb(rs.getString("source")),
                JdbcSupport.getNullableLong(rs, "import_batch_id"),
                null,
                Formatters.parseDateTime(rs.getString("created_at")).orElse(null),
                Formatters.parseDateTime(rs.getString("updated_at")).orElse(null));
        String accountType = JdbcSupport.getNullableString(rs, "account_type");
        return new TxnView(txn,
                JdbcSupport.getNullableString(rs, "account_name"),
                accountType == null ? null : AccountType.fromDb(accountType),
                JdbcSupport.getNullableString(rs, "target_account_name"),
                JdbcSupport.getNullableString(rs, "category_name"),
                JdbcSupport.getNullableString(rs, "category_parent_name"),
                JdbcSupport.getBoolean(rs, "exclude_from_stats"),
                JdbcSupport.getNullableString(rs, "member_name"));
    }
}

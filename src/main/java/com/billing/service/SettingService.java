package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.infra.ErrorCodes;
import com.billing.repository.SettingRepository;
import com.billing.security.AccessContext;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 应用设置服务（读写 {@code app_setting}）。
 *
 * <p>设置放在数据库里而不是配置文件里，是为了让它们<b>随备份一起迁移</b>：
 * 用户换电脑只要拷 data 目录，主题、提醒阈值、备份保留份数都跟着走
 * （见 docs/DESIGN.md §17.3 与 docs/DATABASE_DESIGN.md §5.5）。
 *
 * <p>刻意不做内存缓存：设置读取是"几行的本地查询"，代价微秒级；而缓存在"外部工具改了数据库"
 * 的场景下会给出过期值——用一点点性能换取"读到的永远是真的"。
 *
 * <p>本类同时实现 {@link ErrorCodes.SequenceStore}：错误编号的高水位存在 {@code error.seq.<年份>}。
 * 放在这里是因为"读写设置"正是本类的职责，而让 {@code ErrorCodes} 直接依赖 {@code SettingService}
 * 会形成环。
 */
public final class SettingService implements ErrorCodes.SequenceStore {

    /** 错误编号高水位的键前缀（如 {@code error.seq.2026}）。 */
    static final String ERROR_SEQ_PREFIX = "error.seq.";

    private final SettingRepository repository;
    private final TxManager transactions;
    private final AuditService audit;

    public SettingService(SettingRepository repository, TxManager transactions, AuditService audit) {
        this.repository = repository;
        this.transactions = transactions;
        this.audit = audit;
    }

    /** 读取字符串设置；不存在时返回默认值。 */
    public String getString(String key, String defaultValue) {
        return repository.find(key).orElse(defaultValue);
    }

    /** 读取整数设置；不存在或格式非法时返回默认值（一处坏数据不应让界面打不开）。 */
    public int getInt(String key, int defaultValue) {
        String value = repository.find(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * 读取小数设置（字号缩放这类）。
     *
     * <p>与 {@link #getInt} 同一原则：不存在或格式非法时回退默认值——
     * 一条坏数据不该让界面打不开。
     */
    public double getDouble(String key, double defaultValue) {
        String value = repository.find(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        try {
            double parsed = Double.parseDouble(value.strip());
            return Double.isFinite(parsed) ? parsed : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /** 读取布尔设置；只有 "true"/"1" 视为真，"false"/"0" 视为假，其余回退默认值。 */    public boolean getBoolean(String key, boolean defaultValue) {
        String value = repository.find(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized) || "1".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized) || "0".equals(normalized)) {
            return false;
        }
        return defaultValue;
    }

    /** 全部设置（设置页展示用）。 */
    public Map<String, String> all() {
        return repository.findAll();
    }

    /** 读取原始值（界面需要区分"未设置"与"空字符串"时使用）。 */
    public Optional<String> find(String key) {
        return repository.find(key);
    }

    public boolean exists(String key) {
        return repository.find(key).isPresent();
    }

    public long count() {
        return repository.count();
    }

    /** 写入字符串设置（同事务审计，记录变更前后值；系统内部与兼容调用，审计归 local）。 */
    public void set(String key, String value, String valueType, String remark) {
        set(null, key, value, valueType, remark);
    }

    /**
     * 写入字符串设置并归属到通过授权检查的操作身份（AUDIT-BACKUP-SETTING-P2）。
     *
     * <p>{@code actor} 必须来自本次操作实际通过守卫校验的同一上下文；null 仅用于系统
     * 内部与兼容调用，落库为 {@code local}。upsert 与审计保持同一事务，before/after
     * 语义不变，无条件写行（无变化写入的现有语义保持）。
     */
    public void set(AccessContext actor, String key, String value, String valueType, String remark) {
        String oldValue = repository.find(key).orElse(null);
        transactions.inTransaction(() -> {
            repository.upsert(key, value, valueType, remark);
            audit.success(actor, AuditAction.SETTING_UPDATE, AuditLog.TargetType.SETTING, null,
                    Map.of("key", key, "value", oldValue == null ? "" : oldValue),
                    Map.of("key", key, "value", value == null ? "" : value));
            return null;
        });
    }

    /** 写入整数设置。 */
    public void setInt(String key, int value) {
        set(key, String.valueOf(value), "INT", null);
    }

    /** 写入布尔设置（系统内部与兼容调用，审计归 local）。 */
    public void setBoolean(String key, boolean value) {
        set(key, value ? "true" : "false", "BOOL", null);
    }

    /** 写入布尔设置并归属操作身份（特权开关写入用）。 */
    public void setBoolean(AccessContext actor, String key, boolean value) {
        set(actor, key, value ? "true" : "false", "BOOL", null);
    }

    // =====================================================================
    // ErrorCodes.SequenceStore
    // =====================================================================

    @Override
    public long loadSequence(int year) {
        return getInt(ERROR_SEQ_PREFIX + year, 0);
    }

    @Override
    public void saveSequence(int year, long value) {
        // 用独立事务写入：错误编号的高水位不应与业务事务同生共死
        transactions.inTransaction(() -> {
            repository.upsert(ERROR_SEQ_PREFIX + year, String.valueOf(value), "INT",
                    "错误编号高水位（自动维护）");
            return null;
        });
    }
}

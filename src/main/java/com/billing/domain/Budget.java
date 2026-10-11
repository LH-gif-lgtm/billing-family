package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 预算（对应表 {@code budget}）—— 一个周期上一笔"打算花多少"。
 *
 * <p>{@code categoryId} 为空表示<b>总预算</b>（整个周期全部计入统计的支出），
 * 非空表示<b>分类预算</b>（该分类含其子分类的支出，BR-703/509）。
 * 数据库用两个部分唯一索引分别约束它们——因为 SQLite 中 NULL 互不相等，
 * 单靠一个 {@code UNIQUE(period_type, period_key, category_id)} 是拦不住"两条总预算"的。
 *
 * <h2>为什么阈值存在预算行上</h2>
 * 提醒线（80/100/120）是<b>可以逐条预算调整</b>的：给"餐饮"设 90% 提醒、给"房租"设 95%
 * 都是合理需求。数据库 CHECK 强制三者递增，本类只做"传进来的值是否成序"的提前校验，
 * 让用户看到的是"提醒线应小于超支线"而不是一句数据库约束错误。
 */
public record Budget(
        Long id,
        BudgetPeriod periodType,
        String periodKey,
        Long categoryId,
        Money amount,
        int warnPercent,
        int alertPercent,
        int severePercent,
        ActiveStatus status,
        String remark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    /** 默认提醒线（BR-705）。用户没改过设置时用它。 */
    public static final int DEFAULT_WARN_PERCENT = 80;
    /** 默认超支线。 */
    public static final int DEFAULT_ALERT_PERCENT = 100;
    /** 默认严重超支线。 */
    public static final int DEFAULT_SEVERE_PERCENT = 120;

    public Budget {
        Objects.requireNonNull(periodType, "预算周期不能为空");
        Objects.requireNonNull(amount, "预算金额不能为空");
        Objects.requireNonNull(status, "预算状态不能为空");
        if (periodKey == null || !periodType.isValidKey(periodKey)) {
            throw new DomainException(String.format("「%s」不是有效的%s周期（正确写法：%s）",
                    periodKey == null ? "" : periodKey, periodType.label(), periodType.exampleKey()));
        }
        if (!amount.isPositive()) {
            throw new DomainException("预算金额必须大于 0");
        }
        if (!(warnPercent < alertPercent && alertPercent < severePercent)) {
            throw new DomainException(String.format(
                    "提醒线必须依次增大：提醒 %d%% < 超支 %d%% < 严重超支 %d%%",
                    warnPercent, alertPercent, severePercent));
        }
    }

    /** 新建一条启用中的预算。 */
    public static Budget create(BudgetPeriod periodType, String periodKey, Long categoryId,
                                Money amount, int warnPercent, int alertPercent, int severePercent,
                                String remark) {
        return new Budget(null, periodType, periodKey, categoryId, amount, warnPercent,
                alertPercent, severePercent, ActiveStatus.ACTIVE, remark, null, null);
    }

    /** 用默认提醒线新建。 */
    public static Budget create(BudgetPeriod periodType, String periodKey, Long categoryId,
                                Money amount, String remark) {
        return create(periodType, periodKey, categoryId, amount, DEFAULT_WARN_PERCENT,
                DEFAULT_ALERT_PERCENT, DEFAULT_SEVERE_PERCENT, remark);
    }

    /** 是否为总预算（不区分分类）。 */
    public boolean isTotal() {
        return categoryId == null;
    }

    public boolean isActive() {
        return status.isActive();
    }

    /** 该预算属于哪个周期（用于界面分组与"复制上月"）。 */
    public String describePeriod() {
        return periodType == BudgetPeriod.MONTH
                ? periodKey
                : periodKey + " 年";
    }

    /** 提醒线配置的中文描述（例如 {@code 80% / 100% / 120%}）。 */
    public String describeThresholds() {
        return String.format("%d%% / %d%% / %d%%", warnPercent, alertPercent, severePercent);
    }

    public Budget withAmount(Money newAmount, String newRemark) {
        return new Budget(id, periodType, periodKey, categoryId, newAmount, warnPercent,
                alertPercent, severePercent, status, newRemark, createdAt, updatedAt);
    }

    public Budget withThresholds(int warn, int alert, int severe) {
        return new Budget(id, periodType, periodKey, categoryId, amount, warn, alert, severe,
                status, remark, createdAt, updatedAt);
    }

    public Budget withStatus(ActiveStatus newStatus) {
        return new Budget(id, periodType, periodKey, categoryId, amount, warnPercent,
                alertPercent, severePercent, newStatus, remark, createdAt, updatedAt);
    }

    public Budget withCategory(Long newCategoryId) {
        return new Budget(id, periodType, periodKey, newCategoryId, amount, warnPercent,
                alertPercent, severePercent, status, remark, createdAt, updatedAt);
    }
}

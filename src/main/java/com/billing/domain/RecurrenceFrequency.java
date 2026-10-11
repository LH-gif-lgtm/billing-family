package com.billing.domain;

/**
 * 固定账单的重复频率（BR-801）：每天 / 每周 / 每月 / 每年，配合间隔 N（1–99）。
 *
 * <p>"每 2 周""每 3 个月"这类需求由 {@code interval_count} 表达，而不是再加几个枚举值——
 * 否则枚举会变成"每周/每两周/每三周……"这样的无穷列表。
 */
public enum RecurrenceFrequency {

    DAILY("每天"),
    WEEKLY("每周"),
    MONTHLY("每月"),
    YEARLY("每年");

    private final String label;

    RecurrenceFrequency(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static RecurrenceFrequency fromDb(String value) {
        return EnumValues.parse(RecurrenceFrequency.class, value, "重复频率");
    }

    /** 完整描述（例如"每 3 个月"；间隔为 1 时就是"每月"）。 */
    public String describe(int intervalCount) {
        return intervalCount <= 1 ? label : String.format("每 %d %s", intervalCount, unit());
    }

    /** 间隔的量词（用于"每 N 个月"）。 */
    public String unit() {
        return switch (this) {
            case DAILY -> "天";
            case WEEKLY -> "周";
            case MONTHLY -> "个月";
            case YEARLY -> "年";
        };
    }
}

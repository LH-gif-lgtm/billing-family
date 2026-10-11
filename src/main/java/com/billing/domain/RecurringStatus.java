package com.billing.domain;

/**
 * 固定账单规则的状态（与账户/分类/成员的"启用/停用"语义不同，因此单独一个枚举）。
 *
 * <p>三者语义差别是实质性的，不能共用：停用账户是"历史保留、不再可选"，
 * 而暂停固定账单是"暂时不生成草稿"（BR-809），结束（{@code ENDED}）是"到期日已过完"（BR-813）。
 * 把它们塞进一个 ACTIVE/INACTIVE 里，"恢复时该不该补发历史草稿"这个问题就没有地方表达了。
 */
public enum RecurringStatus {

    /** 生效中：到点会生成待确认草稿。 */
    ACTIVE("生效中"),

    /** 已暂停：不生成草稿；恢复后从下一个到期日继续，<b>不补发历史</b>（BR-809）。 */
    PAUSED("已暂停"),

    /** 已结束：结束日期已过，不再生成（BR-813）。 */
    ENDED("已结束");

    private final String label;

    RecurringStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static RecurringStatus fromDb(String value) {
        return EnumValues.parse(RecurringStatus.class, value, "固定账单状态");
    }
}

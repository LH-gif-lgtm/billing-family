package com.billing.domain;

/**
 * 启用/停用状态（账户、分类、成员共用）。
 *
 * <p>三者共用同一个枚举而不是各写一份：数据库中的约束完全一致（{@code status IN ('ACTIVE','INACTIVE')}），
 * 语义也完全一致——"停用=保留历史、不再可选"（G-22/G-23/G-24）。共用可以避免三份实现逐渐走样。
 */
public enum ActiveStatus {

    /** 启用中（可被新账单选择）。 */
    ACTIVE("启用中"),

    /** 已停用（历史账单与统计保留；新账单不可选）。 */
    INACTIVE("已停用");

    private final String label;

    ActiveStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public boolean isActive() {
        return this == ACTIVE;
    }

    public static ActiveStatus fromDb(String value) {
        return EnumValues.parse(ActiveStatus.class, value, "状态");
    }
}

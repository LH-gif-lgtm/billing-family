package com.billing.domain;

/**
 * 账单类型（BR-201）。
 *
 * <p>三者互斥且覆盖全部账单。<b>转账不是收入也不是支出</b>——任何统计口径都必须排除它
 * （INV-5），因此它是独立类型而不是"带标记的收支"。
 */
public enum TxnType {

    /** 收入。 */
    INCOME("收入"),

    /** 支出。 */
    EXPENSE("支出"),

    /** 转账（账户之间移动资金，不产生收支）。 */
    TRANSFER("转账");

    private final String label;

    TxnType(String label) {
        this.label = label;
    }

    /** 中文名称。枚举值自身的名称（如"转账"）就是该概念的唯一叫法，不是可替换的界面文案。 */
    public String label() {
        return label;
    }

    /** 数据库存储值。 */
    public String dbValue() {
        return name();
    }

    /** 是否属于收支（可计入统计的类型）。 */
    public boolean isIncomeOrExpense() {
        return this != TRANSFER;
    }

    public static TxnType fromDb(String value) {
        return EnumValues.parse(TxnType.class, value, "账单类型");
    }
}

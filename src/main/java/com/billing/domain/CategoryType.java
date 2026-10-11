package com.billing.domain;

/**
 * 收支分类的类型（BR-207）。
 *
 * <p>数据库约束规定分类类型必须与账单类型一致（触发器 T-2）。因此这个枚举<b>不是</b> TxnType
 * 的别名：它刻意不包含 {@link TxnType#TRANSFER}——转账没有分类，从类型层面就表达不出来。
 */
public enum CategoryType {

    INCOME("收入"),
    EXPENSE("支出");

    private final String label;

    CategoryType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    /** 与账单类型是否匹配（BR-207）。 */
    public boolean matches(TxnType txnType) {
        return (this == INCOME && txnType == TxnType.INCOME)
                || (this == EXPENSE && txnType == TxnType.EXPENSE);
    }

    public static CategoryType fromDb(String value) {
        return EnumValues.parse(CategoryType.class, value, "分类类型");
    }
}

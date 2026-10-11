package com.billing.domain;

/**
 * 账户类型（BR-401）。
 *
 * <p>类型只影响展示（图标、分组）与默认排序，不影响余额计算——所有账户共用同一套余额规则
 * （INV-1），这样"微信里的钱"和"银行卡里的钱"在对账时没有区别。
 */
public enum AccountType {

    CASH("现金"),
    BANK_CARD("银行卡"),
    WECHAT("微信"),
    ALIPAY("支付宝"),
    OTHER("其他");

    private final String label;

    AccountType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static AccountType fromDb(String value) {
        return EnumValues.parse(AccountType.class, value, "账户类型");
    }
}

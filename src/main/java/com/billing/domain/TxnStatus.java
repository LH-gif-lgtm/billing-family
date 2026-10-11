package com.billing.domain;

/**
 * 账单状态（BR-309~BR-314）。
 *
 * <p>只有两个取值，因为<b>财务记录不允许物理删除</b>（INV-3）：作废是把记录留在原处并标记为
 * {@code VOID}，同时记录原因与时间，这样历史可追溯、统计可排除。
 */
public enum TxnStatus {

    /** 正常（计入余额与统计）。 */
    NORMAL("正常"),

    /** 已作废（不计入余额与统计，可被筛选找回）。 */
    VOID("已作废");

    private final String label;

    TxnStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static TxnStatus fromDb(String value) {
        return EnumValues.parse(TxnStatus.class, value, "账单状态");
    }
}

package com.billing.domain;

/**
 * 账单来源（BR-316）。用于区分"用户手输"与"系统生成"，是审计与排查的重要线索。
 *
 * <p>界面会把 {@link #IMPORT} 与 {@link #RECURRING} 的账单加上来源标记，用户一眼就能看出
 * "这笔不是我手输的"，从而判断是否需要核对。
 */
public enum TxnSource {

    /** 手动录入。 */
    MANUAL("手动录入"),

    /** 从 Excel/CSV 导入（带批次号，可整批撤销）。 */
    IMPORT("数据导入"),

    /** 由固定账单确认入账。 */
    RECURRING("固定账单"),

    /** 余额调整（走系统分类「余额调整」，不计入收支统计）。 */
    ADJUSTMENT("余额调整");

    private final String label;

    TxnSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static TxnSource fromDb(String value) {
        return EnumValues.parse(TxnSource.class, value, "账单来源");
    }
}

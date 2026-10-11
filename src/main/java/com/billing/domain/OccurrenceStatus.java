package com.billing.domain;

/**
 * 固定账单草稿（待确认账单）的状态。
 *
 * <p>核心安全设计（BR-802）：到期只生成 {@link #PENDING} 草稿，<b>绝不自动入账</b>。
 * 水电费每月都不一样、房租偶尔会提前退租，自动入账会让用户不得不去"修改"一笔根本没发生过的账单；
 * 而"确认"这一步只需点一下，代价小得多。
 */
public enum OccurrenceStatus {

    /** 待确认：睡在"待确认账单"页面上，不影响余额与统计。 */
    PENDING("待确认"),

    /** 已确认入账：关联到生成的那笔账单（{@code confirmed_txn_id}，唯一索引保证只能确认一次）。 */
    CONFIRMED("已入账"),

    /** 已跳过：本次不记账，必须填原因（BR-806）。 */
    SKIPPED("已跳过"),

    /** 已过期：到期日已过且未处理（由生成逻辑标记，避免历史草稿无限堆积）。 */
    EXPIRED("已过期");

    private final String label;

    OccurrenceStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    /** 是否为"需要用户处理"的状态。 */
    public boolean isOpen() {
        return this == PENDING;
    }

    public static OccurrenceStatus fromDb(String value) {
        return EnumValues.parse(OccurrenceStatus.class, value, "草稿状态");
    }
}

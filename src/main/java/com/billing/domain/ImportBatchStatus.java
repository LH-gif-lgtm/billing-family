package com.billing.domain;

/**
 * 导入批次的状态（与 {@code import_batch.status} 的 CHECK 一致）。
 *
 * <p>四个状态对应四个不同的问题，不能合并：
 * <ul>
 *   <li>{@link #RUNNING}：正在导入（一般只在崩溃后的残留里见到，阶段 16 的崩溃测试会检查它）；</li>
 *   <li>{@link #SUCCESS}：导入成功，可以整批撤销；</li>
 *   <li>{@link #FAILED}：导入失败（零写入），批次记录保留下来供排查——失败也要留痕；</li>
 *   <li>{@link #REVERTED}：已整批撤销（账单被作废，痕迹保留）。</li>
 * </ul>
 */
public enum ImportBatchStatus {

    RUNNING("进行中"),
    SUCCESS("已导入"),
    FAILED("失败"),
    REVERTED("已撤销");

    private final String label;

    ImportBatchStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    /** 能否被撤销：只有成功导入且未撤销过的批次可以。 */
    public boolean canRevert() {
        return this == SUCCESS;
    }

    public static ImportBatchStatus fromDb(String value) {
        return EnumValues.parse(ImportBatchStatus.class, value, "导入批次状态");
    }
}

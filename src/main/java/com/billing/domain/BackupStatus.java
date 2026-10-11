package com.billing.domain;

/**
 * 备份记录的状态（与 {@code backup_record.status} 的 CHECK 一致）。
 *
 * <p>四个状态回答四个不同的问题，其中两个是"发现时机"问题：
 * <ul>
 *   <li>{@link #VALID}：校验通过，可以用来恢复；</li>
 *   <li>{@link #CORRUPT}：文件在、但打不开或完整性检查不通过——这是最需要提前知道的状态，
 *       因为它意味着<b>这份备份救不了你</b>；</li>
 *   <li>{@link #MISSING}：记录在、文件没了（被用户手工删了、或 U 盘没插）——不是损坏，是找不到；</li>
 *   <li>{@link #FAILED}：生成过程本身失败（连文件都没留下）。</li>
 * </ul>
 * 把 CORRUPT 与 MISSING 分开，是因为处理方式完全不同：前者要重新备份并查原因，
 * 后者只是把盘插上或者接受它已经不在了。
 */
public enum BackupStatus {

    VALID("可用"),
    CORRUPT("已损坏"),
    MISSING("文件缺失"),
    FAILED("生成失败");

    private final String label;

    BackupStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    /** 能否用于恢复：只有校验通过的备份才行。 */
    public boolean canRestore() {
        return this == VALID;
    }

    public static BackupStatus fromDb(String value) {
        return EnumValues.parse(BackupStatus.class, value, "备份状态");
    }
}

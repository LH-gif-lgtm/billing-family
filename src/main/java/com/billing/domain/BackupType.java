package com.billing.domain;

import java.util.List;
import java.util.Locale;

/**
 * 备份类型（与 {@code backup_record.backup_type} 的 CHECK 一致，见 SAFETY_RULES §4.1）。
 *
 * <p>类型决定两件事：<b>能不能被自动清理</b>，以及<b>按什么策略保留</b>。
 * 这个判断放在枚举里而不是散落在清理代码里，是因为"删备份"是全项目最不可逆的动作之一：
 * 用户手工备份的东西一旦被自动清理删掉，"我明明备份过"就成了无法挽回的损失。
 */
public enum BackupType {

    /** 用户点「立即备份」——永久保留。 */
    MANUAL("手动备份", false, null),

    /** 每天首次启动——保留最近 N 份。 */
    AUTO_DAILY("每日自动备份", true, "backup.keep.auto"),

    /** 距上次备份超过 24 小时的启动（与每日备份去重）——保留最近 N 份。 */
    AUTO_STARTUP("启动自动备份", true, "backup.keep.auto"),

    /** 危险操作前（导入、批量作废、余额重算…）——保留最近 N 份。 */
    PRE_OPERATION("操作前快照", true, "backup.keep.preop"),

    /** 恢复数据库之前——保留最近 N 份。 */
    PRE_RESTORE("恢复前快照", true, "backup.keep.prerestore"),

    /** schema 升级之前——永久保留（没有它就无法回退到旧版本）。 */
    PRE_MIGRATION("升级前备份", false, null);

    private final String label;
    private final boolean cleanable;
    private final String keepSettingKey;

    BackupType(String label, boolean cleanable, String keepSettingKey) {
        this.label = label;
        this.cleanable = cleanable;
        this.keepSettingKey = keepSettingKey;
    }

    public String label() {
        return label;
    }

    /** 是否允许被自动清理（MANUAL 与 PRE_MIGRATION 永远不清理）。 */
    public boolean isCleanable() {
        return cleanable;
    }

    /** 保留份数所在的设置键；不可清理的类型返回 null。 */
    public String keepSettingKey() {
        return keepSettingKey;
    }

    public String dbValue() {
        return name();
    }

    public static BackupType fromDb(String value) {
        return EnumValues.parse(BackupType.class, value, "备份类型");
    }

    /** 可自动清理的类型（G-34 第 1 条条件的取值集合）。 */
    public static List<BackupType> cleanableTypes() {
        return java.util.Arrays.stream(values()).filter(BackupType::isCleanable).toList();
    }

    /** 文件名里出现的类型后缀（如 {@code PRE_IMPORT}）对应的类型；识别不出来返回 null。 */
    public static BackupType fromFileSuffix(String suffix) {
        if (suffix == null || suffix.isBlank()) {
            return null;
        }
        String value = suffix.strip().toUpperCase(Locale.ROOT);
        for (BackupType type : values()) {
            if (value.equals(type.name())) {
                return type;
            }
        }
        // 操作前快照的文件名带具体动作（PRE_IMPORT / PRE_BATCH / …），统一归入 PRE_OPERATION
        return value.startsWith("PRE_") ? PRE_OPERATION : null;
    }
}

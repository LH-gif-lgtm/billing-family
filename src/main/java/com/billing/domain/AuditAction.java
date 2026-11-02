package com.billing.domain;

/**
 * 审计动作（写入 {@code audit_log.action}）。
 *
 * <p>按"阶段实际需要"逐个添加，而不是一次罗列全部将来可能用到的动作：一个从没写进数据库的枚举值
 * 只会让人误以为"这个动作已经被记录了"。交易类动作（TXN 前缀）、导入类（IMPORT 前缀）、
 * 备份恢复类（BACKUP 前缀与 RESTORE）分别在阶段 7 / 12 / 13 添加。
 */
public enum AuditAction {

    TXN_CREATE("新增账单"),
    TXN_UPDATE("修改账单"),
    TXN_VOID("作废账单"),
    TXN_BATCH_VOID("批量作废账单"),
    TXN_UNVOID("撤销作废"),
    BALANCE_ADJUST("余额调整"),

    ACCOUNT_CREATE("新增账户"),
    ACCOUNT_UPDATE("修改账户"),
    ACCOUNT_DEACTIVATE("停用账户"),
    ACCOUNT_ACTIVATE("启用账户"),
    ACCOUNT_DELETE("删除空账户"),

    CATEGORY_CREATE("新增分类"),
    CATEGORY_UPDATE("修改分类"),
    CATEGORY_DEACTIVATE("停用分类"),
    CATEGORY_ACTIVATE("恢复分类"),

    MEMBER_CREATE("新增成员"),
    MEMBER_UPDATE("修改成员"),
    MEMBER_DEACTIVATE("停用成员"),
    MEMBER_DEFAULT_CHANGE("切换默认成员"),
    IDENTITY_CREATE("创建登录身份"),
    IDENTITY_DEACTIVATE("停用登录身份"),
    IDENTITY_ROLE_CHANGE("修改成员角色"),
    CREDENTIAL_CHANGE("修改登录凭据"),
    CREDENTIAL_RESET("重置登录凭据"),
    PRIVACY_GRANT("授予隐私访问"),
    PRIVACY_REVOKE("撤销隐私访问"),
    VISIBILITY_CHANGE("修改数据可见性"),
    SAVINGS_GOAL_CREATE("新增储蓄目标"),

    BUDGET_CREATE("新增预算"),
    BUDGET_UPDATE("修改预算"),
    BUDGET_DELETE("删除预算"),
    BUDGET_STATUS_CHANGE("启用/停用预算"),
    BUDGET_COPY("复制上期预算"),

    RECURRING_CREATE("新增固定账单"),
    RECURRING_UPDATE("修改固定账单"),
    RECURRING_STATUS_CHANGE("暂停/恢复/结束固定账单"),
    RECURRING_DELETE("删除固定账单"),
    RECURRING_GENERATE("生成待确认账单"),
    RECURRING_CONFIRM("确认固定账单入账"),
    RECURRING_SKIP("跳过固定账单"),
    RECURRING_EXPIRE("清理过期草稿"),

    SETTING_UPDATE("修改设置"),

    IMPORT("导入账单"),
    IMPORT_UNDO("撤销导入批次"),
    IMPORT_REPAIR("补写历史导入授权"),
    LEGACY_ACCESS_REPAIR("补写旧版资源授权"),

    BACKUP_CREATE("生成备份"),
    BACKUP_VERIFY("校验备份"),
    BACKUP_DELETE("删除备份"),
    RESTORE("恢复数据库"),
    RESTORE_ROLLBACK("恢复失败自动回滚"),

    BALANCE_RECALC("以流水重算余额"),
    DB_CHECK("数据库检查"),
    DATA_CLEANUP("数据清理");

    private final String label;

    AuditAction(String label) {
        this.label = label;
    }

    /** 中文名称（操作日志页直接显示）。 */
    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static AuditAction fromDb(String value) {
        return EnumValues.parse(AuditAction.class, value, "审计动作");
    }
}

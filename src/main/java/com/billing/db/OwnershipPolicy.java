package com.billing.db;

/** 数据库所有权处理策略。 */
public enum OwnershipPolicy {

    /** 正常启动：标记必须存在且 SID 匹配；缺失即 UNKNOWN_OWNER，阻断。 */
    STRICT,

    /**
     * 仅受控迁移 CLI 使用：在调用方已验证源文件 owner SID == 当前 SID 后，允许为旧库写入标记。
     * 不允许覆盖已有标记，也不允许 SID 不匹配的库。
     */
    ADOPT_LEGACY
}

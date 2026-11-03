package com.billing.security;

import java.util.Objects;

/**
 * 数据库所有权标记。首次初始化时写入 {@code app_setting}，之后每次启动比对。
 *
 * @param ownerSid       首次初始化时的 Windows 用户 SID
 * @param databaseUuid   首次初始化生成的账本 UUID
 * @param createdAt      首次初始化时间（ISO-8601 UTC）
 * @param databaseVersion 写入/最近一次迁移到的数据库结构版本
 */
public record LedgerIdentity(String ownerSid, String databaseUuid, String createdAt,
                             int databaseVersion) {

    public LedgerIdentity {
        Objects.requireNonNull(ownerSid, "ownerSid");
        Objects.requireNonNull(databaseUuid, "databaseUuid");
        Objects.requireNonNull(createdAt, "createdAt");
        if (ownerSid.isBlank() || !ownerSid.startsWith("S-1-")) {
            throw new IllegalArgumentException("ownerSid 不是有效 Windows SID: " + ownerSid);
        }
        if (databaseUuid.isBlank()) {
            throw new IllegalArgumentException("databaseUuid 为空");
        }
        if (databaseVersion <= 0) {
            throw new IllegalArgumentException("databaseVersion 必须为正数");
        }
    }
}

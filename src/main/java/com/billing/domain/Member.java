package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 家庭成员（对应表 {@code member}）。
 *
 * <p>账单的 {@code memberId} 可空——不指定成员时统计归入"未指定"，而不是伪造一个默认成员。
 * 全局有且仅有一个默认成员（数据库用部分唯一索引保证），新记账表单默认选中他/她，
 * 目的是减少点击次数（BR-603）。
 *
 * <p>v1 不做权限体系（家庭单机共享同一份数据），成员只用于"谁花的钱"这类统计。
 */
public record Member(
        Long id,
        String name,
        ActiveStatus status,
        boolean isDefault,
        int sortOrder,
        String remark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public Member {
        Objects.requireNonNull(name, "成员名称不能为空");
        Objects.requireNonNull(status, "成员状态不能为空");
    }

    /** 新建成员。 */
    public static Member create(String name) {
        return new Member(null, name, ActiveStatus.ACTIVE, false, 0, null, null, null);
    }

    public boolean isActive() {
        return status.isActive();
    }

    /** 是否可用于新记账（停用成员不可选，G-25）。 */
    public boolean isSelectable() {
        return isActive();
    }

    /**
     * 是否允许停用/删除（BR-604/605）：默认成员必须先改指定新的默认成员。
     *
     * <p>理由：默认成员被"新记账默认选中"依赖，停用会让记账表单失去默认值。
     */
    public boolean canBeDeactivated() {
        return !isDefault;
    }

    public Member withName(String newName) {
        return new Member(id, newName, status, isDefault, sortOrder, remark, createdAt, updatedAt);
    }

    public Member withStatus(ActiveStatus newStatus) {
        return new Member(id, name, newStatus, isDefault, sortOrder, remark, createdAt, updatedAt);
    }

    public Member withDefault(boolean newDefault) {
        return new Member(id, name, status, newDefault, sortOrder, remark, createdAt, updatedAt);
    }
}

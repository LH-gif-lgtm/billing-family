package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 收支分类（对应表 {@code category}），两级树。
 *
 * <p><b>停用而不是删除</b>（G-22）：历史账单必须继续可读、历史统计必须保持不变，
 * 因此分类只能停用；停用后仅"不可再被新账单选择"。三个标记位各有明确用途：
 * <ul>
 *   <li>{@code isSystem}：不可改名/停用/删除（「其他」「余额调整」）；</li>
 *   <li>{@code isHidden}：不出现在记账选择器（「余额调整」）；</li>
 *   <li>{@code excludeFromStats}：<b>不计入收支统计</b>——这是 INV-5 的承载字段，
 *       两个「余额调整」分类必须为 true，漏配会让余额调整被算成本月收入或支出。</li>
 * </ul>
 */
public record Category(
        Long id,
        String name,
        CategoryType type,
        Long parentId,
        int level,
        ActiveStatus status,
        boolean excludeFromStats,
        boolean isSystem,
        boolean isHidden,
        int sortOrder,
        String icon,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    /** 分类最多两级（BR-501）。 */
    public static final int MAX_LEVEL = 2;

    public Category {
        Objects.requireNonNull(name, "分类名称不能为空");
        Objects.requireNonNull(type, "分类类型不能为空");
        Objects.requireNonNull(status, "分类状态不能为空");
        if (level < 1 || level > MAX_LEVEL) {
            throw new DomainException("分类层级只能是 1 或 2");
        }
        if (level == 1 && parentId != null) {
            throw new DomainException("一级分类不能有父分类");
        }
        if (level > 1 && parentId == null) {
            throw new DomainException("二级分类必须指定父分类");
        }
    }

    /** 新建一级分类。 */
    public static Category root(String name, CategoryType type) {
        return new Category(null, name, type, null, 1, ActiveStatus.ACTIVE, false, false, false,
                0, null, null, null);
    }

    /** 新建二级分类。 */
    public static Category child(String name, CategoryType type, long parentId) {
        return new Category(null, name, type, parentId, 2, ActiveStatus.ACTIVE, false, false, false,
                0, null, null, null);
    }

    public boolean isRoot() {
        return parentId == null;
    }

    public boolean isActive() {
        return status.isActive();
    }

    /** 是否可用于新记账：启用中、且不是"隐藏"的系统分类（如「余额调整」）。 */
    public boolean isSelectable() {
        return status.isActive() && !isHidden;
    }

    /** 是否属于给定的一级分类（自身或它的子分类）。 */
    public boolean belongsTo(long rootCategoryId) {
        return (id != null && id == rootCategoryId) || (parentId != null && parentId == rootCategoryId);
    }

    /** 是否受保护：不可改名、不可停用、不可删除（BR-507）。 */
    public boolean isProtected() {
        return isSystem;
    }

    public Category withName(String newName) {
        return new Category(id, newName, type, parentId, level, status, excludeFromStats, isSystem,
                isHidden, sortOrder, icon, createdAt, updatedAt);
    }

    public Category withStatus(ActiveStatus newStatus) {
        return new Category(id, name, type, parentId, level, newStatus, excludeFromStats, isSystem,
                isHidden, sortOrder, icon, createdAt, updatedAt);
    }

    public Category withSortOrder(int newSortOrder) {
        return new Category(id, name, type, parentId, level, status, excludeFromStats, isSystem,
                isHidden, newSortOrder, icon, createdAt, updatedAt);
    }
}

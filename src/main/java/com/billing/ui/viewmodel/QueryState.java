package com.billing.ui.viewmodel;

/**
 * 一次只读查询的生命周期。
 *
 * <p>旧金额只有在 {@link #SUCCESS} 下才代表"本次查询结果"；一旦进入
 * {@link #ERROR} 或 {@link #STALE_SNAPSHOT}，页面必须隐藏或明确标记旧快照，
 * 不能让用户把上次成功的数据误认为最新数据。
 */
public enum QueryState {
    /** 尚未查询。 */
    IDLE,
    /** 正在查询；此前的数据不再保证属于当前条件。 */
    LOADING,
    /** 查询成功且有数据。 */
    SUCCESS,
    /** 查询成功但结果为空。 */
    EMPTY,
    /** 查询失败；不得保留旧金额，也不得更新"最后成功时间"。 */
    ERROR,
    /** 查询被取消；结果不可用。 */
    CANCELLED,
    /** 身份、权限或账本状态变化后旧快照已失效。 */
    STALE_SNAPSHOT;

    /** 当前状态是否禁止把旧快照当作最新结果展示。 */
    public boolean isStaleOrFailed() {
        return this == ERROR || this == CANCELLED || this == STALE_SNAPSHOT;
    }
}

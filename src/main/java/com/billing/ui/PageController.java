package com.billing.ui;

/**
 * 页面控制器生命周期（由 {@link com.billing.ui.shell.PageLoader} 调用）。
 *
 * <p>为什么需要它：切换页面时页面需要刷新数据（账户列表、分类树都可能刚被改过）。
 * 让控制器实现这个接口，比在加载器里反射调用 {@code reload()} 更明确——
 * 编译期就能发现"这个页面忘了实现刷新"。
 */
public interface PageController {

    /** 页面被显示时调用（每次切换都会调用，不只是第一次）。 */
    void onShow();

    /**
     * 页面即将被替换时调用。用于释放只应存在于可见页面期间的监听器，
     * 避免已离开的页面继续接收授权变化通知或持有敏感快照。
     */
    default void onHide() {
    }

    /**
     * 应用窗口重新获得焦点。页面可据此检查外部数据库变化并刷新；
     * 实现方必须避免在 ERROR 状态自动重试，否则会形成错误弹窗循环。
     */
    default void onWindowFocused() {
    }

    /**
     * 离开本页之前是否可以走（G-42）。
     *
     * <p>默认允许。带表单的页面（例如「记一笔」）在这里判断"有没有未保存的修改"，
     * 有就先问一句再决定——否则用户切一下页面，刚填了一半的账单就无声消失了。
     *
     * @return true 表示可以离开；false 表示用户选择留下
     */
    default boolean canLeave() {
        return true;
    }
}

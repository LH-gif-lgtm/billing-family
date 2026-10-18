package com.billing.ui.shell;

import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.time.YearMonth;
import com.billing.domain.TxnType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 跨页面跳转（例如"从账单列表点编辑 → 跳到记一笔并载入那笔账单"）。
 *
 * <p>与 {@link com.billing.ui.ToastCenter} 同样的取舍：页面由加载器独立装配、拿不到彼此的引用，
 * 因此用这个静态桥接而不是把壳层实例层层传参。未装配时（单元测试里）安静记日志，
 * 绝不因为"没有界面"而抛异常。
 */
public final class PageNavigator {

    private static final Logger log = LoggerFactory.getLogger(PageNavigator.class);

    private static volatile Consumer<NavItem> navigator;
    private static volatile LongConsumer editTxnOpener;
    private static volatile Runnable newTxnAction;
    private static volatile Runnable switchMemberAction;
    private static volatile Runnable logoutAction;
    private static volatile Consumer<TxnDrilldown> txnDrilldownOpener;

    /** 报表下钻的筛选上下文；只传条件，不传未授权的账单数据。 */
    public record TxnDrilldown(YearMonth month, TxnType type, Long categoryId, Long accountId) {
        public TxnDrilldown {
            java.util.Objects.requireNonNull(month, "month");
        }
    }

    private PageNavigator() {
    }

    /** 由壳层装配（见 {@code ShellController}）。 */
    public static void install(Consumer<NavItem> pageNavigator, LongConsumer txnEditor) {
        navigator = pageNavigator;
        editTxnOpener = txnEditor;
    }

    public static void installTxnDrilldown(Consumer<TxnDrilldown> action) {
        txnDrilldownOpener = action;
    }

    public static void openTxnDrilldown(TxnDrilldown context) {
        Consumer<TxnDrilldown> action = txnDrilldownOpener;
        if (action != null) {
            action.accept(context);
        } else {
            open(NavItem.TXN);
        }
    }

    /**
     * 装配"开始一笔新账"（V2：命令面板要用）。
     *
     * <p>单独一个方法而不是加进 {@link #install}：跳转与"新记账"是两件事，
     * 各自装配可以让"只装了跳转"的场景（测试）继续工作，不必造出多余的参数。
     */
    public static void installNewTxn(Runnable action) {
        newTxnAction = action;
    }

    /** 由外壳装配身份操作，个人中心无需持有 ShellController 实例。 */
    public static void installIdentityActions(Runnable switchMember, Runnable logout) {
        switchMemberAction = switchMember;
        logoutAction = logout;
    }

    public static void switchMember() {
        Runnable action = switchMemberAction;
        if (action == null) {
            log.info("[身份] 切换成员");
            return;
        }
        action.run();
    }

    public static void logout() {
        Runnable action = logoutAction;
        if (action == null) {
            log.info("[身份] 退出登录");
            return;
        }
        action.run();
    }

    /** 打开「记一笔」并开始一笔新账（与 {@code Ctrl+N} 同一条路径）。 */
    public static void openNewTxn() {
        Runnable current = newTxnAction;
        if (current == null) {
            log.info("[跳转] 记一笔（新账）");
            return;
        }
        current.run();
    }

    /** 切换到某个一级模块。 */
    public static void open(NavItem item) {
        Consumer<NavItem> current = navigator;
        if (current == null) {
            log.info("[跳转] {}", item.label());
            return;
        }
        current.accept(item);
    }

    /** 打开「记一笔」并载入指定账单用于修改。 */
    public static void openEditTxn(long txnId) {
        LongConsumer current = editTxnOpener;
        if (current == null) {
            log.info("[跳转] 编辑账单 {}", txnId);
            return;
        }
        current.accept(txnId);
    }
}

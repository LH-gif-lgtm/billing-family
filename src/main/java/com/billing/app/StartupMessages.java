package com.billing.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 启动阶段收集、窗口显示后一次性呈现的提示。
 *
 * <p>解决的问题很具体：自动备份结果、系统时间异常（G-14）、恢复残留（E-32）都产生于
 * <b>界面还没起来的时候</b>（Launcher 的启动流程里），而用户必须在窗口出现后看到它们。
 *
 * <h2>为什么放在 app 包而不是 ui 包</h2>
 * 收集方是 {@code Launcher}（app 层），展示方是壳层（ui 层）。如果收集器放在 ui 包，
 * 启动流程就要反过来依赖界面包——启动编排依赖界面代码是一种典型的层次倒置，
 * 会在"界面尚未初始化"的场景里制造出难以排查的顺序问题。
 * 因此数据放在中间层：app 层写，ui 层读。
 *
 * <p>用静态集合而不是往 {@link AppContext} 加字段：这些提示只在"启动 → 窗口显示"这一次有意义，
 * 与上下文生命周期无关；而且它们可能产生于 AppContext 装配之前（例如数据库打不开时的提示）。
 */
public final class StartupMessages {

    private static final List<String> MESSAGES =
            Collections.synchronizedList(new ArrayList<>());

    private StartupMessages() {
    }

    /** 记录一条提示（由启动流程调用）。 */
    public static void add(String message) {
        if (message != null && !message.isBlank()) {
            MESSAGES.add(message);
        }
    }

    /** 取出并清空全部提示（由界面在窗口显示后调用；只展示一次）。 */
    public static List<String> drain() {
        synchronized (MESSAGES) {
            List<String> pending = new ArrayList<>(MESSAGES);
            MESSAGES.clear();
            return pending;
        }
    }

    /** 当前待展示的条数（测试与诊断用；不清空）。 */
    public static int pendingCount() {
        return MESSAGES.size();
    }
}

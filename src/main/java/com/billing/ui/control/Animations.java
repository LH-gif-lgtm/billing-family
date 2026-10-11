package com.billing.ui.control;

import javafx.animation.FadeTransition;
import javafx.scene.Node;
import javafx.util.Duration;

/**
 * 动效（V2）：统一时长、统一形态，集中在一处。
 *
 * <h2>三条刻意的克制</h2>
 * <ol>
 *   <li><b>只做淡入，不做位移、缩放、旋转</b>。位移类动效会让控件在动画期间改变布局位置，
 *       鼠标 hover 时"按钮跑掉了"是很糟的体验；</li>
 *   <li><b>时长在 120~200ms 之间</b>：比这更慢会显得软件迟钝，更快则看不出来。
 *       时长写在本类里，避免各处随手写 250ms、400ms 这类散值；</li>
 *   <li><b>不做任何装饰性动画</b>（弹跳、粒子、渐变扫光）。这是财务软件，
 *       用户是来对账的，不是来看转场的。</li>
 * </ol>
 *
 * <h2>当前只启用了一处动效</h2>
 * 页面切换时的淡入（{@link #fadeInIfEnabled}）。这是刻意的：V2 先只在"整屏内容都换了"这个
 * 最需要过渡的时刻加动效，其余地方（列表刷新、Toast、对话框）保持零动画——
 * 频繁出现的动效很快就会从"舒服"变成"烦人"，而在没有真实使用反馈之前，
 * 少做比多做安全。设计文档里不再列出未启用的动效时长，避免文档与代码说法不一。
 *
 * <p>本类的方法在无 JavaFX 场景时也能安全调用（只创建过渡对象并播放）。
 */
public final class Animations {

    /** 页面切换淡入：整屏内容都在变，因此给得比"内容刷新"略慢一点。 */
    public static final Duration PAGE_FADE_IN = Duration.millis(160);

    private Animations() {
    }

    /** 页面/内容淡入（{@code node} 为空时安静跳过，绝不因此抛异常）。 */
    public static void fadeIn(Node node) {
        fadeIn(node, PAGE_FADE_IN);
    }

    public static void fadeIn(Node node, Duration duration) {
        if (node == null) {
            return;
        }
        node.setOpacity(0);
        FadeTransition fade = new FadeTransition(duration, node);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.play();
    }

    /**
     * 是否允许动效。
     *
     * <p>冒烟运行（{@code -Dbilling.smoke.exitAfterSeconds}）与自动化渲染测试里关掉动效：
     * 动画会让"渲染完成"这个时刻变得不确定，而测试要断言的是最终状态、不是过渡过程。
     */
    public static boolean enabled() {
        return !Boolean.getBoolean("billing.animations.disabled")
                && !com.billing.ui.shell.SmokeMode.enabled();
    }

    /** 按开关执行淡入（生产环境淡入、测试环境直接显示）。 */
    public static void fadeInIfEnabled(Node node) {
        if (enabled()) {
            fadeIn(node);
        } else if (node != null) {
            node.setOpacity(1);
        }
    }
}

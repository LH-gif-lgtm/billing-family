package com.billing.ui;

import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Toast 出口：让页面把"刚才发生了什么"交给壳层统一展示。
 *
 * <p>为什么用这个静态桥接而不是让每个页面自己拿壳层引用：页面由 {@code PageLoader} 独立加载，
 * 拿不到壳层的控制器实例；而把壳层实例层层传参会污染每个页面的构造签名。
 * 页面的职责只是"报一句结果"，具体怎么显示（右下角浮层、停留多久）是壳层的事（G-44）。
 *
 * <p>未装配时（例如单元测试里）退化为记日志——绝不因为"没有界面"而抛异常。
 */
public final class ToastCenter {

    private static final Logger log = LoggerFactory.getLogger(ToastCenter.class);

    private static volatile Consumer<String> sink;

    private ToastCenter() {
    }

    /** 由壳层装配（见 {@code ShellController}）。 */
    public static void install(Consumer<String> toastSink) {
        sink = toastSink;
    }

    public static void show(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        Consumer<String> current = sink;
        if (current == null) {
            log.info("[提示] {}", message);
            return;
        }
        current.accept(message);
    }
}

package com.billing.ui.shell;

/**
 * 冒烟模式开关（{@code -Dbilling.smoke.exitAfterSeconds=N}）。
 *
 * <p>这个开关的用途是"让程序能被自动启动一次并自己退出"，用于每次构建都验证
 * "启动 → 显示主窗口 → 干净关闭"这条链路（见 {@code AppLaunchTest}）。
 *
 * <p><b>它还会关掉所有会等人点击的启动对话框</b>：无人值守的启动里没有人可点，
 * 一个 {@code showAndWait} 就能让整个验证永远卡住——而且卡住的现象是"窗口开着不动"，
 * 看起来像界面卡死，很容易被误判成严重缺陷去查界面代码。
 *
 * <p>不设置该属性时行为完全不受影响。
 */
public final class SmokeMode {

    /** 与 {@code BillingApplication} 共用的属性名（两处必须一致，因此定义在这里由它引用）。 */
    public static final String EXIT_PROPERTY = "billing.smoke.exitAfterSeconds";

    private SmokeMode() {
    }

    /** 是否处于自动冒烟运行。 */
    public static boolean enabled() {
        String raw = System.getProperty(EXIT_PROPERTY);
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            return Integer.parseInt(raw.strip()) > 0;
        } catch (NumberFormatException notANumber) {
            // 值写错时按"没有开启"处理：宁可多弹一个提示，也不要静默地不弹
            return false;
        }
    }
}

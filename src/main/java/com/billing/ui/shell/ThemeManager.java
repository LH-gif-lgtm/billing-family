package com.billing.ui.shell;

import com.billing.app.AppContext;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.Parent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 主题与字号（P-21 设置页的"显示"部分）。
 *
 * <p>与 {@link com.billing.ui.ToastCenter}、{@link PageNavigator} 同样的静态桥接取舍：
 * 设置页由加载器独立装配、拿不到场景引用，而换主题必须动到场景的样式表列表。
 * 由 {@code BillingApplication} 在窗口装配时注入实现；未装配时（单元测试里）安静记日志。
 *
 * <h2>字号为什么改根节点的 -fx-font-size</h2>
 * JavaFX 没有全局字号开关。本项目的 {@code base.css} 把所有字号写成 {@code em}（相对根节点），
 * 因此"缩放"只需要改根节点上的一个值——不需要为每个控件单独调整，
 * 也不会出现"改了字号但表格行高没变"这类只改一半的情况。
 */
public final class ThemeManager {

    private static final Logger log = LoggerFactory.getLogger(ThemeManager.class);

    /** 主题标识（存进 {@code app_setting.ui.theme}）。 */
    public static final String THEME_LIGHT = "LIGHT";
    public static final String THEME_DARK = "DARK";

    /**
     * 可选的字号档位（存进 {@code app_setting.ui.font.scale}）。
     *
     * <p>2026-11 用户反馈“字有点小”，在原有 90%/100%/115%/130% 之后补了
     * 150%/175%/200% 三档，并同步放大弹窗最小尺寸；上限仍由 {@link #clampScale} 守住。
     */
    public static final List<String> FONT_SCALES =
            List.of("0.9", "1.0", "1.15", "1.3", "1.5", "1.75", "2.0");

    /** 基准字号（与 base.css 里 .root 的初始值一致）。 */
    public static final double BASE_FONT_SIZE = 13.0;

    /** 大字号布局断点：达到这一档时，首页主动把空间让给金额和标题。 */
    public static final double LARGE_FONT_THRESHOLD = 1.3;

    /** 根节点上的大字号布局标记，由 CSS 与动态卡片共同使用。 */
    public static final String LARGE_FONT_STYLE_CLASS = "font-scale-large";

    private static volatile Consumer<String> themeApplier;
    private static volatile Consumer<Double> fontScaleApplier;

    private ThemeManager() {
    }

    /** 由窗口装配时注入（见 {@code BillingApplication}）。 */
    public static void install(Consumer<String> themeApplier, Consumer<Double> fontScaleApplier) {
        ThemeManager.themeApplier = themeApplier;
        ThemeManager.fontScaleApplier = fontScaleApplier;
    }

    /** 切换主题。 */
    public static void applyTheme(String themeId) {
        Consumer<String> applier = themeApplier;
        if (applier == null) {
            log.debug("[主题] 未装配界面，仅记录：{}", themeId);
            return;
        }
        applier.accept(normalizeTheme(themeId));
    }

    /** 应用字号缩放倍数（1.0 = 基准）。 */
    public static void applyFontScale(double scale) {
        Consumer<Double> applier = fontScaleApplier;
        double safe = clampScale(scale);
        if (applier == null) {
            log.debug("[字号] 未装配界面，仅记录：{}", safe);
            return;
        }
        applier.accept(safe);
    }

    /**
     * 同步根节点的大字号布局标记。
     *
     * <p>只放大字体而不通知布局，会让金额和图表标题在 130%/150% 下被省略。
     * 这个标记不改变业务数据，只允许 CSS 在大字号时增加高度、换行并让出装饰空间。
     */
    public static void updateFontScaleStyleClass(Parent root, double scale) {
        if (root == null) {
            return;
        }
        root.getStyleClass().remove(LARGE_FONT_STYLE_CLASS);
        if (clampScale(scale) >= LARGE_FONT_THRESHOLD) {
            root.getStyleClass().add(LARGE_FONT_STYLE_CLASS);
        }
    }

    /** 从设置里读出当前主题并应用（启动时与切换后各调用一次）。 */
    public static void applyFromSettings() {
        AppContext context = AppContext.current();
        if (context == null || !context.hasDatabase()) {
            return;
        }
        applyTheme(context.services().settings().getString("ui.theme", THEME_LIGHT));
        applyFontScale(context.services().settings().getDouble("ui.font.scale", 1.0));
    }

    /**
     * 在浅色与深色之间切换，并把结果写回设置（V2：顶栏按钮与命令面板共用这一条路径）。
     *
     * <p>集中在这里的原因：顶栏与命令面板都要"切换主题"，如果各写一遍，
     * 就迟早会出现"从顶栏切不落库、从面板切落库"这类只有重启后才暴露的不一致。
     *
     * @return 切换后的主题标识；数据库未就绪时返回当前主题并只记日志（不抛异常）
     */
    public static String toggleFromSettings() {
        AppContext context = AppContext.current();
        if (context == null || !context.hasDatabase()) {
            log.debug("[主题] 数据库未就绪，忽略切换请求");
            return THEME_LIGHT;
        }
        String current = normalizeTheme(
                context.services().settings().getString("ui.theme", THEME_LIGHT));
        String next = THEME_DARK.equals(current) ? THEME_LIGHT : THEME_DARK;
        context.services().settings().set("ui.theme", next, "STRING", "界面主题");
        applyTheme(next);
        return next;
    }

    /** 当前主题（从设置读取；读不到时按浅色处理，不猜用户想要什么）。 */
    public static String currentTheme() {
        AppContext context = AppContext.current();
        if (context == null || !context.hasDatabase()) {
            return THEME_LIGHT;
        }
        try {
            return normalizeTheme(context.services().settings().getString("ui.theme", THEME_LIGHT));
        } catch (RuntimeException e) {
            log.debug("[主题] 读取设置失败，按浅色处理：{}", e.toString());
            return THEME_LIGHT;
        }
    }

    /** 主题标识归一化：只认浅色与深色，其它一律回退到浅色（不猜用户想要什么）。 */
    public static String normalizeTheme(String themeId) {
        return THEME_DARK.equalsIgnoreCase(themeId) ? THEME_DARK : THEME_LIGHT;
    }

    /**
     * 当前界面字号倍数（读取 {@code ui.font.scale}）。
     *
     * <p>登录框在主 Scene 装配之前显示，也必须能跟随字号设置；数据库未就绪或读取失败时
     * 按 1.0 处理，绝不因为设置读取失败而阻止登录。
     */
    public static double currentScale() {
        try {
            AppContext context = AppContext.current();
            if (context == null || !context.hasDatabase()) {
                return 1.0;
            }
            return clampScale(context.services().settings().getDouble("ui.font.scale", 1.0));
        } catch (RuntimeException e) {
            log.debug("[字号] 读取设置失败，按 100% 处理：{}", e.toString());
            return 1.0;
        }
    }

    /**
     * 让弹窗跟随字号设置并保证最小可读尺寸。
     *
     * <p>JavaFX 的 Dialog 有独立 Scene，不会继承主窗口根节点的字号；不显式同步，
     * 用户把主界面调到 150% 后弹窗仍然是 13px，且默认宽度常把中文按钮挤成两行。
     * 宽度最多放大到 1.5 倍，避免 200% 字号时弹窗宽过屏幕。
     *
     * @param pane       弹窗面板
     * @param baseWidth  100% 字号下的最小宽度
     * @param baseHeight 100% 字号下的最小高度；0 表示不限制高度
     */
    public static void applyDialogSize(javafx.scene.control.DialogPane pane,
                                       double baseWidth, double baseHeight) {
        if (pane == null) {
            return;
        }
        double scale = currentScale();
        pane.setMinWidth(Math.max(baseWidth, Math.round(baseWidth * Math.min(scale, 1.5))));
        if (baseHeight > 0) {
            pane.setMinHeight(Math.max(baseHeight, Math.round(baseHeight * Math.min(scale, 1.3))));
        }
        pane.setStyle("-fx-font-size: " + Math.round(BASE_FONT_SIZE * scale) + "px;");
    }

    /** 字号倍数的安全范围：0.8 ~ 2.0（再大就不是"看得清"而是"看不到内容"了）。 */
    public static double clampScale(double scale) {
        if (Double.isNaN(scale) || scale <= 0) {
            return 1.0;
        }
        return Math.max(0.8, Math.min(2.0, scale));
    }

    /** 主题对应的样式表资源路径。 */
    public static String stylesheetOf(String themeId) {
        return THEME_DARK.equals(normalizeTheme(themeId))
                ? "/css/theme-dark.css" : "/css/theme-light.css";
    }

    /** 主题的中文名（设置页下拉显示）。 */
    public static String labelOf(String themeId) {
        return THEME_DARK.equals(normalizeTheme(themeId)) ? "深色" : "浅色";
    }

    /** 字号档位的中文名。 */
    public static String scaleLabel(double scale) {
        return String.format("%d%%", Math.round(clampScale(scale) * 100));
    }
}

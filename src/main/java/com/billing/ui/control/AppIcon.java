package com.billing.ui.control;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.shape.StrokeLineCap;

/**
 * 图标（V2）：用 JavaFX 的 {@code SVGPath} 内联矢量绘制，<b>不依赖任何外部资源</b>。
 *
 * <h2>为什么不用图标字体 / 在线图标 / 图片</h2>
 * <ul>
 *   <li><b>在线图标</b>（Font Awesome CDN、Google Fonts 等）：直接违反"完全离线"这条根本约束，
 *       构建期的架构测试（T-Arch-05）也会拦下网络标识；</li>
 *   <li><b>本地图标字体</b>：要多打包一个字体文件、要处理授权，不同机器上的渲染也不稳定；</li>
 *   <li><b>PNG 图片</b>：在 125% / 150% / 200% 缩放下会糊，而本软件必须支持字号缩放与高 DPI；</li>
 *   <li><b>SVGPath 矢量</b>：纯 JavaFX 内置能力，缩放不失真、颜色跟着上下文走（由 CSS 设 `-fx-stroke`）、
 *       零文件零依赖——唯一同时满足"离线 + 高 DPI + 零依赖"的方案。</li>
 * </ul>
 *
 * <h2>图标集有限，这是刻意的</h2>
 * 只提供界面真正需要的那些。<b>分类图标不属于这里</b>——那是数据库里的业务数据
 * （{@code category.icon} 存 emoji），用户可以自己改，不该被 UI 图标体系接管。
 *
 * <p>路径按 24×24 网格绘制，线性风格（只描边不填充）。颜色由 CSS 决定：
 * <pre>
 *   .app-icon              { -fx-stroke: -color-text-secondary; }
 *   .nav-item:selected .app-icon { -fx-stroke: -color-primary; }
 * </pre>
 */
public final class AppIcon {

    /** 图标路径（24×24 网格）。 */
    private static final Map<String, String> PATHS = new LinkedHashMap<>();

    static {
        PATHS.put("dashboard", "M3 10.5 L12 3 L21 10.5 M5.5 9 L5.5 20 L18.5 20 L18.5 9");
        PATHS.put("plus", "M12 5 L12 19 M5 12 L19 12");
        PATHS.put("txn", "M5 4 L19 4 L19 20 L5 20 Z M8.5 9.5 L15.5 9.5 M8.5 13.5 L15.5 13.5");
        PATHS.put("account", "M3 7 L21 7 L21 18 L3 18 Z M3 11 L21 11 M16 14.5 L18 14.5");
        PATHS.put("category", "M4 4 L11 4 L20 13 L13 20 L4 11 Z M7.5 7.5 L8 7.5");
        PATHS.put("member",
                "M9 11 A3 3 0 1 0 9 5 A3 3 0 1 0 9 11 M3.5 20 C3.5 16.5 6 15 9 15 C12 15 14.5 16.5 14.5 20"
                        + " M16 11.5 A2.5 2.5 0 1 0 16 6.5 M16.5 15 C18.8 15.4 20.5 16.4 20.5 20");
        PATHS.put("budget", "M4 18 A9 9 0 0 1 20 18 M12 18 L16.5 12.5");
        PATHS.put("recurring",
                "M5 12 A7 7 0 0 1 17.5 7.5 M19 12 A7 7 0 0 0 6.5 16.5 M17.5 4 L17.5 8 L13.5 8"
                        + " M6.5 20 L6.5 16 L10.5 16");
        PATHS.put("report", "M4 20 L20 20 M7 20 L7 12 M12 20 L12 7 M17 20 L17 15");
        PATHS.put("import", "M12 4 L12 15 M7.5 10.5 L12 15 L16.5 10.5 M4 19 L20 19");
        PATHS.put("security",
                "M12 3 L20 6 L20 12 C20 17 16.5 20 12 21.5 C7.5 20 4 17 4 12 L4 6 Z M8.5 12 L11 14.5 L15.5 9.5");
        PATHS.put("settings",
                "M12 15 A3 3 0 1 0 12 9 A3 3 0 1 0 12 15 M12 3 L12 6 M12 18 L12 21 M3 12 L6 12"
                        + " M18 12 L21 12 M5.6 5.6 L7.7 7.7 M16.3 16.3 L18.4 18.4 M18.4 5.6 L16.3 7.7"
                        + " M7.7 16.3 L5.6 18.4");
        PATHS.put("search", "M11 18 A7 7 0 1 0 11 4 A7 7 0 1 0 11 18 M16 16 L20.5 20.5");
        PATHS.put("warning", "M12 4 L21 19.5 L3 19.5 Z M12 10 L12 14.5 M12 16.8 L12 17.1");
        PATHS.put("close", "M6 6 L18 18 M18 6 L6 18");
        PATHS.put("arrow-right", "M4 12 L19 12 M14 7 L19 12 L14 17");
        PATHS.put("check", "M5 12.5 L10 17.5 L19 7");
        PATHS.put("more", "M6 12 L6.1 12 M12 12 L12.1 12 M18 12 L18.1 12");
    }

    /** 图标在 24×24 网格里通常占 18 个单位，缩放时留一点呼吸空间。 */
    private static final double GRID_FILL_RATIO = 0.86;

    private AppIcon() {
    }

    /** 全部图标名（测试与文档据此核对，避免出现"名字写错的空图标"）。 */
    public static Set<String> names() {
        return Collections.unmodifiableSet(PATHS.keySet());
    }

    public static boolean exists(String name) {
        return PATHS.containsKey(name);
    }

    /** 构建图标（默认 16px、1.8 描边）。 */
    public static Node of(String name, double size) {
        return of(name, size, 1.8);
    }

    /**
     * 构建图标节点。
     *
     * <p>返回的是<b>固定布局尺寸</b>的容器（{@code StackPane}）：图标的视觉大小由缩放决定，
     * 但布局占位始终是 {@code size × size}，因此放在 HBox / 表格单元格里不会因为
     * 路径包围盒不同而参差不齐。
     *
     * @throws IllegalArgumentException 名称不存在——宁可当场报错，也不要一个看不见的空白图标
     */
    public static Node of(String name, double size, double strokeWidth) {
        String path = PATHS.get(name);
        if (path == null) {
            throw new IllegalArgumentException(String.format("没有名为「%s」的图标（可用：%s）",
                    name, String.join("、", PATHS.keySet())));
        }
        SVGPath shape = new SVGPath();
        shape.setContent(path);
        // 线性图标：只描边不填充——填充版在 16px 下会糊成一团
        shape.setFill(null);
        shape.getStyleClass().add("app-icon");
        shape.setStrokeLineCap(StrokeLineCap.ROUND);
        shape.setStrokeLineJoin(StrokeLineJoin.ROUND);

        // 按"最长边"缩放，让不同图标看起来大小一致（有的图标只占 14 个单位，有的占 20）
        double width = shape.getLayoutBounds().getWidth();
        double height = shape.getLayoutBounds().getHeight();
        double longest = Math.max(width, height);
        double scale = longest <= 0 ? 1 : (size * GRID_FILL_RATIO) / longest;
        shape.setScaleX(scale);
        shape.setScaleY(scale);
        // 描边宽度不随缩放变粗：先反算回原始坐标系的宽度
        shape.setStrokeWidth(strokeWidth / scale);

        StackPane holder = new StackPane(new Group(shape));
        holder.setMinSize(size, size);
        holder.setPrefSize(size, size);
        holder.setMaxSize(size, size);
        holder.setPickOnBounds(true);
        return holder;
    }
}

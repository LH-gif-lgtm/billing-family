package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.ui.shell.ThemeManager;
import java.util.List;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 主题与字号的纯逻辑测试（阶段 15）。
 *
 * <p>这些看起来只是"改个设置"，但两处细节会直接影响用户能不能看懂界面：
 * 主题标识写错了要能回退到浅色（而不是把界面变成一张白纸），字号倍数要给安全范围
 * （0 或负数会让整个界面消失）。数值一旦坏掉，用户看到的是"软件坏了"，而不是"设置写错了"。
 */
class SettingsAndThemeTest {

    @Test
    @DisplayName("主题标识：只认浅色与深色，其它一律回退浅色（不猜）")
    void themeIdsFallBackToLight() {
        assertEquals(ThemeManager.THEME_DARK, ThemeManager.normalizeTheme("DARK"));
        assertEquals(ThemeManager.THEME_DARK, ThemeManager.normalizeTheme("dark"), "大小写不敏感");
        assertEquals(ThemeManager.THEME_LIGHT, ThemeManager.normalizeTheme("LIGHT"));
        for (String broken : new String[] {null, "", "  ", "蓝色", "SYSTEM", "0"}) {
            assertEquals(ThemeManager.THEME_LIGHT, ThemeManager.normalizeTheme(broken),
                    "坏数据要回退到浅色而不是让界面变成空白：" + broken);
        }
    }

    @Test
    @DisplayName("主题对应到正确的样式表（深色真的加载 theme-dark.css）")
    void themeMapsToStylesheet() {
        assertEquals("/css/theme-dark.css", ThemeManager.stylesheetOf("DARK"));
        assertEquals("/css/theme-light.css", ThemeManager.stylesheetOf("LIGHT"));
        assertEquals("/css/theme-light.css", ThemeManager.stylesheetOf("坏数据"));
        assertEquals("深色", ThemeManager.labelOf("DARK"));
        assertEquals("浅色", ThemeManager.labelOf("LIGHT"));
    }

    @Test
    @DisplayName("字号倍数被限制在 0.8 ~ 2.0：0 或负数会让整个界面消失")
    void fontScaleIsClamped() {
        assertEquals(1.0, ThemeManager.clampScale(0), 0.001);
        assertEquals(1.0, ThemeManager.clampScale(-3), 0.001);
        assertEquals(1.0, ThemeManager.clampScale(Double.NaN), 0.001);
        assertEquals(0.8, ThemeManager.clampScale(0.1), 0.001);
        assertEquals(2.0, ThemeManager.clampScale(9), 0.001);
        assertEquals(1.15, ThemeManager.clampScale(1.15), 0.001, "范围内的值原样保留");
    }

    @Test
    @DisplayName("字号档位都落在安全范围内，且展示成百分比")
    void fontScaleOptionsAreSane() {
        List<String> options = ThemeManager.FONT_SCALES;

        assertTrue(options.size() >= 3, "至少要有小/中/大三档：" + options);
        for (String option : options) {
            double scale = Double.parseDouble(option);
            assertEquals(scale, ThemeManager.clampScale(scale), 0.001,
                    "档位本身不该被截断：" + option);
            assertTrue(ThemeManager.scaleLabel(scale).endsWith("%"),
                    ThemeManager.scaleLabel(scale));
        }
        assertEquals("100%", ThemeManager.scaleLabel(1.0));
        assertEquals("115%", ThemeManager.scaleLabel(1.15));
        assertEquals("130%", ThemeManager.scaleLabel(1.3));
        assertEquals("150%", ThemeManager.scaleLabel(1.5));
        assertEquals("175%", ThemeManager.scaleLabel(1.75));
        assertEquals("200%", ThemeManager.scaleLabel(2.0));
        assertTrue(options.contains("1.5"), "用户反馈字小，必须有 150% 档：" + options);
        assertTrue(options.contains("1.75"), "必须有 175% 档：" + options);
        assertTrue(options.contains("2.0"), "必须有 200% 档：" + options);
    }

    @Test
    @DisplayName("大字号断点：130% 与 150% 会启用响应式布局，普通字号不会")
    void largeFontScaleAddsLayoutMarker() {
        StackPane root = new StackPane();
        ThemeManager.updateFontScaleStyleClass(root, 1.0);
        assertTrue(!root.getStyleClass().contains(ThemeManager.LARGE_FONT_STYLE_CLASS));

        ThemeManager.updateFontScaleStyleClass(root, 1.3);
        assertTrue(root.getStyleClass().contains(ThemeManager.LARGE_FONT_STYLE_CLASS));

        ThemeManager.updateFontScaleStyleClass(root, 1.5);
        assertEquals(1, root.getStyleClass().stream()
                .filter(ThemeManager.LARGE_FONT_STYLE_CLASS::equals).count(),
                "重复应用字号不能叠加同名样式类");
    }

    @Test
    @DisplayName("基准字号与 base.css 里的初始值一致（改了一处忘了另一处会让缩放偏掉）")
    void baseFontSizeMatchesStylesheet() throws Exception {
        String css = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Path.of("src", "main", "resources", "css", "base.css")),
                java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(css.contains(String.format("-fx-font-size: %.0fpx;", ThemeManager.BASE_FONT_SIZE)),
                "base.css 的基准字号必须与 ThemeManager.BASE_FONT_SIZE 一致（"
                        + ThemeManager.BASE_FONT_SIZE + "px）");
    }
}

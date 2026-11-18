package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.ui.shell.ThemeManager;
import javafx.application.Platform;
import javafx.scene.control.DialogPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 弹窗尺寸与字号：Dialog 有独立 Scene，不显式同步就会停留在 13px / 300px 宽。
 */
class DialogSizingTest {

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // 其他 UI 测试可能已经启动 JavaFX。
        }
    }

    @Test
    @DisplayName("弹窗应用最小尺寸与当前字号，避免中文按钮挤成两行")
    void dialogGetsReadableMinimumSizeAndFont() {
        DialogPane pane = new DialogPane();
        ThemeManager.applyDialogSize(pane, 640, 300);

        assertEquals(640, pane.getMinWidth(), 0.5, "100% 字号下也至少 640px 宽");
        assertEquals(300, pane.getMinHeight(), 0.5);
        assertTrue(pane.getStyle().contains("-fx-font-size: 13px"),
                "弹窗必须显式继承字号，否则独立 Scene 不会跟随设置：" + pane.getStyle());
    }

    @Test
    @DisplayName("高度参数为 0 时不强行拉高简单确认框")
    void zeroHeightLeavesHeightUnset() {
        DialogPane pane = new DialogPane();
        ThemeManager.applyDialogSize(pane, 700, 0);
        assertEquals(700, pane.getMinWidth(), 0.5);
        assertEquals(-1, pane.getMinHeight(), 0.5, "未设置高度时应保持 JavaFX 默认值");
    }
}

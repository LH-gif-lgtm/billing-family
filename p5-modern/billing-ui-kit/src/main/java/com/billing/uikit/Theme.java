package com.billing.uikit;

import javafx.scene.Parent;
import javafx.scene.Scene;

/** 主题与缩放：浅色/深色 + 逻辑字号缩放。只改样式类与根字号，不触碰业务状态。 */
public final class Theme {
    private Theme() {}

    public static void apply(Parent root, boolean dark, double scale) {
        root.getStylesheets().removeIf(sheet -> sheet.contains("ui-kit.css"));
        root.getStylesheets().add(Tokens.sheet());
        root.getStyleClass().removeAll("kit-light", "kit-dark");
        root.getStyleClass().add(dark ? "kit-dark" : "kit-light");
        root.setStyle("-fx-font-size:" + (13 * scale) + "px;");
    }

    public static void apply(Scene scene, boolean dark, double scale) {
        apply(scene.getRoot(), dark, scale);
    }

    public static boolean isDark(Parent root) { return root.getStyleClass().contains("kit-dark"); }
}

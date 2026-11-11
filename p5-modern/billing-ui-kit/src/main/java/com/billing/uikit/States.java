package com.billing.uikit;

import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** 空、加载、错误、无权限四类标准状态；供所有页面复用。 */
public final class States {
    private States() {}

    public static VBox empty(String message, Node action) {
        var box = Kit.box(8, "kit-state");
        box.getChildren().addAll(Kit.text("暂无数据", "state-title"), Kit.wrap(message, "muted"));
        if (action != null) box.getChildren().add(action);
        return box;
    }

    public static VBox loading(String message) {
        var spinner = new javafx.scene.control.ProgressIndicator();
        spinner.setPrefSize(26, 26);
        var box = Kit.box(8, "kit-state");
        box.getChildren().addAll(spinner, Kit.wrap(message, "muted"));
        return box;
    }

    public static VBox error(String message, Node retry) {
        var box = Kit.box(8, "kit-state");
        box.getChildren().addAll(Kit.text("加载失败", "state-title", "negative"),
                Kit.wrap(message, "muted"));
        if (retry != null) box.getChildren().add(retry);
        return box;
    }

    public static VBox denied(String message, String detail) {
        var box = Kit.box(8, "kit-state", Kit.text("权限不足", "state-title", "negative"),
                Kit.wrap(message, "muted"), Kit.wrap(detail == null ? "" : detail, "muted", "small"));
        return box;
    }
}

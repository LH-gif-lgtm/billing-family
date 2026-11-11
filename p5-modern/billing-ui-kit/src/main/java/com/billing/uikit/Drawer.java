package com.billing.uikit;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** 详情抽屉：遮罩 + 右侧面板，支持关闭与重开；不依赖业务状态。 */
public final class Drawer {
    private final StackPane overlay = new StackPane();
    private final VBox panel = Kit.box(14, "kit-drawer-panel");
    private final Region backdrop = new Region();
    private final StackPane host;
    private final VBox body = Kit.box(10, null);
    private final javafx.scene.control.Label title = Kit.wrap("", "drawer-title");
    private final javafx.scene.control.Label subhead = Kit.wrap("", "muted", "small");
    private boolean open;

    public Drawer(StackPane host) {
        this.host = host;
        backdrop.getStyleClass().add("drawer-backdrop");
        backdrop.setOnMouseClicked(event -> close());
        panel.getStyleClass().add("kit-drawer");
        panel.setMaxWidth(470);
        panel.setPrefWidth(430);
        StackPane.setAlignment(panel, Pos.CENTER_RIGHT);
        var close = Kit.button("关闭", "close-drawer", "secondary", this::close);
        var head = Kit.row(8, Kit.box(3, null, title, subhead), Kit.stretch(), close);
        head.getStyleClass().add("drawer-head");
        var scroll = Kit.scroll(body);
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);
        panel.getChildren().setAll(head, scroll);
        overlay.getChildren().setAll(backdrop, panel);
        overlay.setVisible(false);
        overlay.setManaged(false);
        host.getChildren().add(overlay);
    }

    public void show(String heading, String subheading, Node... content) {
        title.setText(heading);
        subhead.setText(subheading);
        body.getChildren().setAll(content);
        overlay.setVisible(true);
        overlay.setManaged(true);
        open = true;
    }

    public void close() {
        overlay.setVisible(false);
        overlay.setManaged(false);
        open = false;
    }

    public boolean isOpen() { return open; }
    public Node view() { return overlay; }
}

package com.billing.integration.showcase;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** R11 集成演示入口：真实 JavaFX 窗口，仅连接合成适配器。 */
public final class ShowcaseApp extends Application {
    @Override public void start(Stage stage) {
        var view = new ShowcaseView();
        var scene = new Scene(view, 1440, 900);
        stage.setTitle("Billing 集成演示 · 合成数据 · 未连接正式账套");
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) { launch(args); }
}

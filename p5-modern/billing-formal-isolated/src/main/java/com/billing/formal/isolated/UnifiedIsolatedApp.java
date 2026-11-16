package com.billing.formal.isolated;

import java.io.IOException;
import java.nio.file.Path;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/**
 * V4.0 开发专用统一入口：同一 JavaFX 程序内提供
 * 商贸工作台（正式 FXML/Service）+ 财务分析 + 19 个正式数据集的现代浏览器，
 * 全部运行在显式隔离 SQLite 账套上。
 *
 * <p>不是发行入口：正式发行仍使用主应用；本类仅用于隔离验收。
 */
public final class UnifiedIsolatedApp extends Application {
    private IsolatedLedgerBootstrap ledger;
    private DatasetBrowser browser;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        Path home = Path.of(System.getProperty("billing.isolated.home",
                "build/formal-isolated-unified")).toAbsolutePath();
        var root = build(home);
        stage.setScene(new Scene(root, 1600, 960));
        stage.setTitle("Billing 统一隔离工作台（正式服务 + 19 数据集）");
        stage.show();
    }

    /** 构建统一根节点；测试可直接调用。 */
    public Parent build(Path home) {
        ledger = IsolatedLedgerBootstrap.open(home);
        var tabs = new TabPane();
        tabs.setId("unified-tabs");
        tabs.getTabs().add(tab("商贸经营", "/fxml/trade_workbench.fxml"));
        tabs.getTabs().add(tab("财务分析", "/fxml/reports.fxml"));
        browser = new DatasetBrowser(ledger.adapter());
        var datasetTab = new Tab("数据集（19）", browser);
        datasetTab.setId("unified-dataset-tab");
        tabs.getTabs().add(datasetTab);
        var root = new BorderPane(tabs);
        var styles = new String[]{"theme-light.css", "base.css"};
        for (var style : styles) {
            var url = getClass().getResource("/css/" + style);
            if (url != null) root.getStylesheets().add(url.toExternalForm());
        }
        return root;
    }

    private Tab tab(String title, String resource) {
        try {
            var url = getClass().getResource(resource);
            if (url == null) throw new IOException("missing resource " + resource);
            Parent content = new FXMLLoader(url).load();
            return new Tab(title, content);
        } catch (IOException | RuntimeException error) {
            var label = new Label("页面加载失败：" + error.getMessage());
            label.setId("unified-load-error");
            return new Tab(title, label);
        }
    }

    public DatasetBrowser datasetBrowser() {
        return browser;
    }

    /** 测试/验收用：在隔离账套内创建真实销售订单。 */
    public long createSaleOrder() {
        return ledger.createSaleOrder();
    }

    @Override
    public void stop() {
        if (ledger != null) ledger.close();
    }
}

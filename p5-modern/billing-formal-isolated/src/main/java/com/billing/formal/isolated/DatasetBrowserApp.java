package com.billing.formal.isolated;

import java.nio.file.Path;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * V4.0 开发专用启动器：在显式隔离目录上创建临时账套并打开现代数据集工作台。
 *
 * <p>运行示例（需先安装根构件）：
 * <pre>
 * mvn -o -Dmaven.test.skip=true install
 * mvn -o -f p5-modern/pom.xml -pl billing-formal-isolated -am package
 * java -cp "p5-modern/billing-formal-isolated/target/classes;$(cat build/formal-isolated-cp.txt)" \
 *      -Dbilling.isolated.home=build/formal-isolated-browser \
 *      com.billing.formal.isolated.DatasetBrowserApp
 * </pre>
 *
 * <p>默认数据目录为 build/formal-isolated-browser；不会打开用户默认数据目录。
 */
public final class DatasetBrowserApp extends Application {
    private IsolatedLedgerBootstrap ledger;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        Path home = Path.of(System.getProperty("billing.isolated.home",
                "build/formal-isolated-browser")).toAbsolutePath();
        ledger = IsolatedLedgerBootstrap.open(home);
        var browser = new DatasetBrowser(ledger.adapter());
        stage.setScene(new Scene(browser, 1440, 900));
        stage.setTitle("Billing 数据集工作台（隔离账套）");
        stage.show();
    }

    @Override
    public void stop() {
        if (ledger != null) ledger.close();
    }
}

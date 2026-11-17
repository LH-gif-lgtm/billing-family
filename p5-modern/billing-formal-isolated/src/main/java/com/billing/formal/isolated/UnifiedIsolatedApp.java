package com.billing.formal.isolated;

import java.nio.file.Path;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * V4.8 开发专用统一产品入口（隔离集成候选 ISOLATED_INTEGRATION_CANDIDATE）：
 * 单 Stage + 单身份会话 + 正式业务服务 + 隔离 SQLite；导航承载
 * 首页驾驶舱 / 商贸经营（正式 FXML）/ 财务分析（正式 FXML）/ 25 数据集 /
 * 智能库存中心 / 数据安全（正式 FXML）/ 家庭中心（正式 FXML）。
 *
 * <p>不是发行入口：正式发行仍使用主应用；本类仅用于隔离验收，
 * 绝不自动寻找真实账本目录、不连接正式数据源、不写正式发行目录。
 */
public final class UnifiedIsolatedApp extends Application {
    private IsolatedLedgerBootstrap ledger;
    private DatasetBrowser browser;
    private UnifiedProductShell shell;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        Path home = Path.of(System.getProperty("billing.isolated.home",
                "build/formal-isolated-unified")).toAbsolutePath();
        var root = build(home);
        stage.setScene(new Scene(root, 1600, 960));
        stage.setTitle("Billing 统一工作台 · 隔离集成候选（ISOLATED_INTEGRATION_CANDIDATE）");
        stage.show();
    }

    /** 构建统一产品壳；测试可直接调用。 */
    public Parent build(Path home) {
        ledger = IsolatedLedgerBootstrap.open(home);
        browser = new DatasetBrowser(ledger.adapter());
        var decisionService = new DecisionCenterService(ledger.trade(), ledger.operatorId());
        shell = new UnifiedProductShell(ledger.family(), ledger.trade(), ledger.operatorId(),
                "隔离账套（dev）", browser, decisionService);
        return shell;
    }

    public DatasetBrowser datasetBrowser() {
        return browser;
    }

    public UnifiedProductShell shell() {
        return shell;
    }

    public com.billing.app.AppServices familyServices() {
        return ledger.family();
    }

    public com.billing.app.TradeServices tradeServices() {
        return ledger.trade();
    }

    public long operatorId() {
        return ledger.operatorId();
    }

    public com.billing.db.Database ledgerDatabase() {
        return ledger.database();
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

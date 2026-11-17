package com.billing.formal.isolated;

import com.billing.app.TradeServices;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.io.IOException;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/**
 * V4.1 现代工作台正式架构适配层（dev/验收）：
 * 在既有 AppContext/SecuritySession/TradeServices 之上组装
 * 商贸工作台（正式 FXML）+ 财务分析（正式 FXML）+ 25 数据集浏览器。
 *
 * <p>本类不创建数据库、不创建 AppContext、不登录、不写业务数据；调用方必须已经完成
 * 正式应用启动/认证。正式产品载荷接入仍需 B1/C 审批（本类暂不加入正式启动路径）。
 */
public final class FormalWorkspaceView extends TabPane {
    public static final String TRADE_TAB_ID = "workspace-trade-tab";
    public static final String REPORT_TAB_ID = "workspace-report-tab";
    public static final String DATASET_TAB_ID = "workspace-dataset-tab";
    public static final String DECISION_TAB_ID = "workspace-decision-tab";

    private final DatasetBrowser datasetBrowser;
    private final DecisionCenterView decisionCenter;

    public FormalWorkspaceView(TradeServices trade, long operatorId) {
        this(trade, operatorId, new DatasetBrowser(new FormalIsolatedReportAdapter(trade, operatorId)),
                new DecisionCenterView(new DecisionCenterService(trade, operatorId),
                        canExport(trade, operatorId)));
    }

    public FormalWorkspaceView(TradeServices trade, long operatorId, DatasetBrowser browser,
                               DecisionCenterView decisionCenter) {
        this.datasetBrowser = browser;
        this.decisionCenter = decisionCenter;
        setId("formal-workspace-tabs");
        var datasetTab = new Tab("数据集（25）", browser);
        datasetTab.setId(DATASET_TAB_ID);
        var decisionTab = new Tab("智能库存中心", decisionCenter);
        decisionTab.setId(DECISION_TAB_ID);
        getTabs().addAll(
                tab("商贸经营", TRADE_TAB_ID, "/fxml/trade_workbench.fxml"),
                tab("财务分析", REPORT_TAB_ID, "/fxml/reports.fxml"),
                datasetTab,
                decisionTab
        );
        for (var style : new String[]{"theme-light.css", "base.css"}) {
            var url = getClass().getResource("/css/" + style);
            if (url != null) getStylesheets().add(url.toExternalForm());
        }
    }

    private static boolean canExport(TradeServices trade, long operatorId) {
        try {
            trade.authorization().require(operatorId, TradeModule.INVENTORY, TradeOperation.EXPORT);
            return true;
        } catch (RuntimeException denied) {
            return false;
        }
    }

    private Tab tab(String title, String id, String resource) {
        var tab = new Tab(title);
        tab.setId(id);
        try {
            var url = getClass().getResource(resource);
            if (url == null) throw new IOException("missing resource " + resource);
            Parent content = new FXMLLoader(url).load();
            tab.setContent(content);
        } catch (IOException | RuntimeException error) {
            var label = new Label("页面加载失败：" + error.getMessage());
            label.setId("workspace-load-error");
            tab.setContent(label);
        }
        return tab;
    }

    public DatasetBrowser datasetBrowser() {
        return datasetBrowser;
    }

    public DecisionCenterView decisionCenter() {
        return decisionCenter;
    }
}

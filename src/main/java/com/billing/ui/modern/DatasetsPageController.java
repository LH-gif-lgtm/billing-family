package com.billing.ui.modern;

import com.billing.app.AppContext;
import com.billing.app.TradeServices;
import com.billing.formal.isolated.DatasetBrowser;
import com.billing.formal.isolated.FormalIsolatedReportAdapter;
import com.billing.trade.repository.TradeOperatorRepository;
import com.billing.ui.PageController;
import java.net.URL;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;

/**
 * V6.0-B：25 数据集正式页面。
 *
 * <p>只使用正式登录会话与正式商贸服务；未绑定商贸操作员时显示明确提示，不伪造数据。
 */
public final class DatasetsPageController implements Initializable, PageController {

    @FXML private BorderPane page;

    private DatasetBrowser browser;

    @Override
    public void initialize(URL location, java.util.ResourceBundle resources) {
        try {
            var context = AppContext.current();
            TradeServices trade = TradeServices.create(context.database(), context.services());
            var operator = currentOperator(trade, context.services().securitySession()
                    .requireCurrent().identityId());
            if (operator == null) {
                page.setCenter(message("请先在「商贸经营」绑定当前身份为商贸操作员，"
                        + "再查看数据中心。"));
                return;
            }
            var adapter = new FormalIsolatedReportAdapter(trade, operator,
                    context.services().securitySession());
            browser = new DatasetBrowser(adapter);
            page.setCenter(browser);
        } catch (RuntimeException failure) {
            page.setCenter(message("数据中心暂不可用：" + rootMessage(failure)));
        }
    }

    private static Long currentOperator(TradeServices trade, long identityId) {
        return trade.operators().findByIdentityId(identityId)
                .filter(item -> "ACTIVE".equals(item.status()))
                .map(com.billing.trade.security.TradeOperator::id)
                .orElse(null);
    }

    private static Label message(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("page-body");
        return label;
    }

    private static String rootMessage(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    @Override
    public void onShow() {
        if (browser != null) {
            browser.refresh();
        }
    }
}

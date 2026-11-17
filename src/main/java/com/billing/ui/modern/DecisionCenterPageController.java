package com.billing.ui.modern;

import com.billing.app.AppContext;
import com.billing.app.TradeServices;
import com.billing.formal.isolated.DecisionCenterService;
import com.billing.formal.isolated.DecisionCenterView;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.ui.PageController;
import java.net.URL;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;

/**
 * V6.0-D：智能库存决策中心正式页面。
 *
 * <p>参数保持临时状态；页面只提供分析/建议/解释/受控采纳草稿，不自动下单或调拨。
 */
public final class DecisionCenterPageController implements Initializable, PageController {

    @FXML private BorderPane page;

    private DecisionCenterView view;
    private TradeServices trade;
    private long operator;
    private long loadedPermissionGeneration;
    private boolean loadedCost;

    @Override
    public void initialize(URL location, java.util.ResourceBundle resources) {
        try {
            var context = AppContext.current();
            TradeServices trade = TradeServices.create(context.database(), context.services());
            var operator = trade.operators().findByIdentityId(
                            context.services().securitySession().requireCurrent().identityId())
                    .filter(item -> "ACTIVE".equals(item.status()))
                    .map(com.billing.trade.security.TradeOperator::id)
                    .orElse(null);
            if (operator == null) {
                page.setCenter(message("请先在「商贸经营」绑定当前身份为商贸操作员，"
                        + "再查看智能库存。"));
                return;
            }
            this.trade = trade;
            this.operator = operator;
            this.loadedPermissionGeneration =
                    context.services().securitySession().permissionGeneration();
            this.loadedCost = hasCost(trade, operator);
            view = new DecisionCenterView(new DecisionCenterService(trade, operator),
                    allowed(trade, operator));
            page.setCenter(view);
        } catch (RuntimeException failure) {
            page.setCenter(message("智能库存暂不可用：" + rootMessage(failure)));
        }
    }

    private static boolean allowed(TradeServices trade, long operator) {
        try {
            trade.authorization().require(operator, TradeModule.INVENTORY, TradeOperation.EXPORT);
            return true;
        } catch (RuntimeException denied) {
            return false;
        }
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

    private static boolean hasCost(TradeServices trade, long operator) {
        try {
            return trade.inventoryAccessService().can(operator, InventoryAction.COST);
        } catch (RuntimeException denied) {
            return false;
        }
    }

    @Override
    public void onShow() {
        // 决策中心不自动重算；但每次显示都重新校验会话/权限，防止撤权后继续显示旧成本数据。
        if (view == null || trade == null) {
            return;
        }
        try {
            var context = AppContext.current();
            context.services().securitySession().requireCurrent();
            trade.authorization().require(operator, TradeModule.INVENTORY, TradeOperation.BROWSE);
            boolean exportAllowed = allowed(trade, operator);
            boolean cost = hasCost(trade, operator);
            view.setExportAllowed(exportAllowed);
            long generation = context.services().securitySession().permissionGeneration();
            if (cost != loadedCost || generation != loadedPermissionGeneration) {
                view.clearForPermissionChange("权限已变化，旧建议已清除；请重新计算。");
                loadedCost = cost;
                loadedPermissionGeneration = generation;
            }
        } catch (RuntimeException denied) {
            view.clearForPermissionChange("登录会话已失效或权限已撤销，请重新登录。");
        }
    }
}

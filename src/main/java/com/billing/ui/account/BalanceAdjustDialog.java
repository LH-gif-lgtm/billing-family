package com.billing.ui.account;

import com.billing.ui.UiErrors;
import com.billing.ui.viewmodel.BalanceAdjustViewModel;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 余额调整对话框（P-10）。
 *
 * <p>界面只让用户填<b>一个数字：实际余额</b>。系统余额、差额与"会生成什么账单"都由界面算出来展示，
 * 用户不需要理解"差额"这个概念——他只需要回答"我钱包里现在到底有多少钱"。
 *
 * <p>确认后的结果是"已生成一笔余额调整账单"的提示，而不是"余额已修改"——
 * 这个措辞差别正是 BR-404 的核心：改的是流水，不是余额本身。
 */
public final class BalanceAdjustDialog extends Dialog<String> {

    private final BalanceAdjustViewModel viewModel;
    private final Label systemBalanceLabel = new Label();
    private final Label deltaLabel = new Label();
    private final Label deltaHintLabel = new Label();
    private final Label errorLabel = new Label();
    private final TextField actualField = new TextField();
    private final TextField remarkField = new TextField();

    public BalanceAdjustDialog(Window owner, BalanceAdjustViewModel viewModel) {
        this.viewModel = viewModel;
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("余额调整");
        setHeaderText(viewModel.accountTitleProperty().get());

        systemBalanceLabel.textProperty().bind(viewModel.systemBalanceTextProperty());
        deltaLabel.textProperty().bind(viewModel.deltaTextProperty());
        deltaHintLabel.textProperty().bind(viewModel.deltaHintProperty());
        errorLabel.textProperty().bind(viewModel.errorTextProperty());
        actualField.textProperty().bindBidirectional(viewModel.actualBalanceInputProperty());
        remarkField.textProperty().bindBidirectional(viewModel.remarkInputProperty());
        deltaLabel.getStyleClass().add("kpi-strong");
        deltaHintLabel.setWrapText(true);
        deltaHintLabel.getStyleClass().add("hint-label");
        errorLabel.getStyleClass().add("field-error-label");
        remarkField.setPrefWidth(240);
        actualField.setPrefWidth(160);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label("实际余额"), actualField);
        grid.addRow(1, new Label("本次调整"), deltaLabel);
        grid.add(new Label("备注（可选）"), 0, 2);
        grid.add(remarkField, 1, 2);

        VBox content = new VBox(8, systemBalanceLabel, grid, deltaHintLabel, errorLabel);
        content.setPadding(new Insets(6));
        getDialogPane().setContent(content);
        getDialogPane().setMinWidth(480);

        ButtonType confirm = new ButtonType("确认调整", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirm,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        getDialogPane().lookupButton(confirm).disableProperty()
                .bind(Bindings.createBooleanBinding(() -> !viewModel.canConfirm(),
                        viewModel.actualBalanceInputProperty()));

        setResultConverter(button -> {
            if (button != confirm) {
                return null;
            }
            try {
                return viewModel.confirm();
            } catch (RuntimeException e) {
                UiErrors.show(owner, e);
                return null;
            }
        });
    }

    /** 供测试使用：直接填写实际余额并确认。 */
    public String adjustTo(String actualBalanceText, String remark) {
        actualField.setText(actualBalanceText);
        remarkField.setText(remark == null ? "" : remark);
        return viewModel.confirm();
    }
}

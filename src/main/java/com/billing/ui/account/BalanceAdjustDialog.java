package com.billing.ui.account;

import com.billing.ui.UiErrors;
import com.billing.ui.viewmodel.BalanceAdjustViewModel;
import javafx.beans.binding.Bindings;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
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

    /** 成功提交后的提示文案（由确认按钮的事件过滤器写入）。 */
    private String confirmedMessage;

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
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 620, 300);

        ButtonType confirm = new ButtonType("确认调整", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirm,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        getDialogPane().lookupButton(confirm).disableProperty()
                .bind(Bindings.createBooleanBinding(() -> !viewModel.canConfirm(),
                        viewModel.actualBalanceInputProperty()));

        // 提交必须在**事件过滤器**里完成，而不是结果转换器：
        // 转换器一旦返回，对话框就已经关闭——原来 confirm() 抛出任何异常时
        // （例如 Service 拒绝这次调整），对话框照样关闭，用户刚输入的实际余额与备注全部丢失
        // （BUG_REPORT §8.11 登记）。过滤器在失败时消费事件：
        // 对话框保持打开、输入原样保留、错误可见，用户修正后可以直接再点确认。
        // 成功时事件放行 → 对话框关闭 → 转换器带回提示文案；两次点击之间没有可重入窗口，
        // 因此不会产生重复的余额调整。
        Button confirmButton = (Button) getDialogPane().lookupButton(confirm);
        confirmButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            try {
                confirmedMessage = viewModel.confirm();
            } catch (RuntimeException e) {
                UiErrors.show(owner, e);
                event.consume();
            }
        });
        setResultConverter(button -> confirmedMessage);
    }

    /** 供测试使用：直接填写实际余额并确认。 */
    public String adjustTo(String actualBalanceText, String remark) {
        actualField.setText(actualBalanceText);
        remarkField.setText(remark == null ? "" : remark);
        return viewModel.confirm();
    }
}

package com.billing.ui.recurring;

import com.billing.domain.Money;
import com.billing.ui.control.MoneyField;
import java.time.LocalDate;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import com.billing.ui.control.DateField;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 「改金额后入账」对话框（P-17 的第二个动作，BR-805）。
 *
 * <p>水电费每月都不一样，直接按草稿金额入账十有八九是错的。这里把草稿的金额与日期预填好，
 * 用户只需要把金额改成实际扣款数——改完入账，草稿金额本身不变（它是生成时的快照，BR-812）。
 *
 * <p>对话框刻意只放三个字段：金额与日期是实际入账时真正会变的，备注用于日后回看时区分。
 * 账户与分类不允许在这里改（那属于改规则，不是改这一笔）。
 */
public final class OccurrenceConfirmDialog extends Dialog<OccurrenceConfirmDialog.Input> {

    /** 用户确认后的实际入账内容。 */
    public record Input(Money amount, LocalDate date, String remark) {
    }

    private final MoneyField amountField = new MoneyField();
    private final DateField datePicker = new DateField();
    private final TextField remarkField = new TextField();

    public OccurrenceConfirmDialog(Window owner, String description, Money draftAmount,
                                   LocalDate draftDate) {
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("确认入账");
        setHeaderText("按实际金额入账：" + description);

        amountField.setMoney(draftAmount);
        amountField.setPrefWidth(160);
        datePicker.setValue(draftDate);
        remarkField.setPromptText("备注（默认用固定账单的名称）");
        remarkField.setPrefWidth(240);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label("实际金额"), amountField);
        grid.addRow(1, new Label("入账日期"), datePicker);
        grid.addRow(2, new Label("备注"), remarkField);

        Label hint = new Label(String.format("草稿金额是 %s（生成时的快照）。改成实际金额后，"
                + "系统按你填写的金额记账，草稿本身不会变。", draftAmount.format()));
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        hint.getStyleClass().add("hint-label");

        VBox content = new VBox(8, grid, hint);
        content.setPadding(new Insets(6));
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 640, 280);

        ButtonType confirm = new ButtonType("入账", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirm,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        getDialogPane().lookupButton(confirm).disableProperty().bind(Bindings.createBooleanBinding(
                () -> amountField.getMoney() == null || datePicker.getValue() == null,
                amountField.moneyProperty(), datePicker.valueProperty()));

        setResultConverter(button -> {
            if (button != confirm || amountField.getMoney() == null || datePicker.getValue() == null) {
                return null;
            }
            return new Input(amountField.getMoney(), datePicker.getValue(), remarkField.getText());
        });
    }
}

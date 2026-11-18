package com.billing.ui.budget;

import com.billing.domain.Money;
import com.billing.ui.control.MoneyField;
import com.billing.ui.viewmodel.BudgetViewModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 预算编辑对话框（P-14）。
 *
 * <p>两个界面上的取舍：
 * <ul>
 *   <li><b>分类下拉里带层级路径</b>（"餐饮 / 买菜"）：两级分类里同名的情况并不少见，
 *       只显示名字会让用户选错；</li>
 *   <li><b>提醒线用微调框而不是文本框</b>：取值范围的约束交给控件本身，
 *       省掉一堆"提醒线必须是数字"这类与业务无关的报错。</li>
 * </ul>
 * 对话框只做"能不能点保存"的前置判断（金额能解析、三条线依次增大），
 * 真正的校验仍在 Service 层，因此每个值都过两道。
 */
public final class BudgetEditDialog extends Dialog<BudgetEditDialog.BudgetInput> {

    /** 编辑结果（新增时 {@code budgetId} 为 null）。 */
    public record BudgetInput(Long budgetId, Long categoryId, Money amount, int warnPercent,
                              int alertPercent, int severePercent, String remark) {
    }

    /** 预算对象下拉项：总预算 + 各支出分类。 */
    private record Target(Long categoryId, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final MoneyField amountField = new MoneyField();
    private final ComboBox<Target> targetBox = new ComboBox<>();
    private final Spinner<Integer> warnSpinner;
    private final Spinner<Integer> alertSpinner;
    private final Spinner<Integer> severeSpinner;
    private final TextField remarkField = new TextField();
    private final Label errorLabel = new Label();

    public BudgetEditDialog(Window owner, BudgetViewModel viewModel,
                            BudgetViewModel.BudgetRow editing) {
        if (owner != null) {
            initOwner(owner);
        }
        boolean create = editing == null;
        setTitle(create ? "设置预算" : "修改预算");
        setHeaderText(create
                ? String.format("为 %s 设置预算", viewModel.periodTextProperty().get())
                : String.format("修改「%s」在 %s 的预算",
                        editing.name(), viewModel.periodTextProperty().get()));

        List<Target> targets = new ArrayList<>();
        targets.add(new Target(null, "总预算（该周期的全部支出）"));
        viewModel.categoryOptions().forEach(option ->
                targets.add(new Target(option.categoryId(), option.label())));
        targetBox.setItems(FXCollections.observableArrayList(targets));
        targetBox.setPrefWidth(280);

        warnSpinner = percentSpinner(1, 200, viewModel.defaultWarnPercent());
        alertSpinner = percentSpinner(2, 300, viewModel.defaultAlertPercent());
        severeSpinner = percentSpinner(3, 500, viewModel.defaultSeverePercent());

        remarkField.setPromptText("备注（可选）");
        remarkField.setPrefWidth(280);
        amountField.setPrefWidth(160);
        errorLabel.getStyleClass().add("field-error-label");
        errorLabel.setWrapText(true);

        if (create) {
            targetBox.getSelectionModel().selectFirst();
        } else {
            targets.stream()
                    .filter(target -> Objects.equals(target.categoryId(), editing.categoryId()))
                    .findFirst()
                    .ifPresent(targetBox.getSelectionModel()::select);
            // 分类是这条预算的身份，改成别的分类意味着"另一条预算"，因此只读
            targetBox.setDisable(true);
            amountField.setMoney(editing.amount());
            remarkField.setText(editing.remark());
        }

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label("预算对象"), targetBox);
        grid.addRow(1, new Label("预算金额"), amountField);
        grid.addRow(2, new Label("提醒线"),
                new HBox(6, warnSpinner, new Label("% 提醒"), alertSpinner, new Label("% 超支"),
                        severeSpinner, new Label("% 严重超支")));
        grid.add(new Label("备注"), 0, 3);
        grid.add(remarkField, 1, 3);

        Label hint = new Label("分类预算包含该分类的全部子分类；已用额按账单时间实时计算，"
                + "补记上个月的账单会反映到上个月。");
        hint.setWrapText(true);
        hint.getStyleClass().add("hint-label");

        VBox content = new VBox(8, grid, hint, errorLabel);
        content.setPadding(new Insets(6));
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 680, 320);

        ButtonType confirm = new ButtonType(create ? "保存" : "保存修改", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirm,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        getDialogPane().lookupButton(confirm).disableProperty().bind(Bindings.createBooleanBinding(
                () -> amountField.getMoney() == null, amountField.moneyProperty()));

        setResultConverter(button -> {
            if (button != confirm) {
                return null;
            }
            Money amount = amountField.getMoney();
            Target target = targetBox.getValue();
            if (amount == null || target == null) {
                return null;
            }
            return new BudgetInput(create ? null : editing.id(), target.categoryId(), amount,
                    warnSpinner.getValue(), alertSpinner.getValue(), severeSpinner.getValue(),
                    remarkField.getText());
        });
    }

    /**
     * 提醒线是否依次增大。
     *
     * <p>放在对话框里判断而不是只靠服务层，是为了在<b>对话框还开着的时候</b>就把问题指出来——
     * 关掉之后再报错，用户已经看不到自己刚填的三个数字了。
     */
    public Optional<String> thresholdError() {
        int warn = warnSpinner.getValue();
        int alert = alertSpinner.getValue();
        int severe = severeSpinner.getValue();
        if (!(warn < alert && alert < severe)) {
            return Optional.of(String.format("提醒线要依次增大，现在是 %d%% / %d%% / %d%%",
                    warn, alert, severe));
        }
        return Optional.empty();
    }

    /** 在对话框内显示错误（校验不通过时由控制器调用，对话框保持打开以便用户修改）。 */
    public void showError(String message) {
        errorLabel.setText(message == null ? "" : message);
    }

    private static Spinner<Integer> percentSpinner(int min, int max, int initial) {
        Spinner<Integer> spinner = new Spinner<>();
        spinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max,
                Math.min(max, Math.max(min, initial))));
        spinner.setEditable(true);
        spinner.setPrefWidth(90);
        return spinner;
    }
}

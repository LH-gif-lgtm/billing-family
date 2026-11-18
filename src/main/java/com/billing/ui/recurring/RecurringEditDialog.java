package com.billing.ui.recurring;

import com.billing.domain.Category;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.ui.control.MoneyField;
import com.billing.ui.viewmodel.RecurringViewModel;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import com.billing.ui.control.DateField;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 固定账单编辑对话框（P-16）。
 *
 * <h2>为什么必须有"前 12 期到期日预览"</h2>
 * 只填"每月、从 1 月 31 日开始"是看不出结果对不对的：2 月是 28 号，那 3 月是 31 号还是 28 号？
 * 这个差别要等到下个月才会暴露，而那时用户只会觉得"系统算错了"。
 * 把接下来 12 期直接列出来，有歧义当场就能发现——预览与实际生成用的是同一套算法
 * （{@code RecurringRule.occurrenceAt}），所以预览里是什么，将来生成的就是什么。
 */
public final class RecurringEditDialog extends Dialog<RecurringEditDialog.RuleInput> {

    /** 编辑结果。 */
    public record RuleInput(Long ruleId, String name, TxnType txnType, Money amount, long accountId,
                            Long categoryId, Long memberId, RecurrenceFrequency frequency,
                            int intervalCount, LocalDate startDate, LocalDate endDate, String remark) {
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int PREVIEW_COUNT = 12;

    /** 下拉项：账户 / 分类 / 成员（直接显示名称）。 */
    private record Named(Long id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final RecurringViewModel viewModel;
    private final TextField nameField = new TextField();
    private final ComboBox<TxnType> typeBox = new ComboBox<>();
    private final MoneyField amountField = new MoneyField();
    private final ComboBox<Named> accountBox = new ComboBox<>();
    private final ComboBox<Named> categoryBox = new ComboBox<>();
    private final ComboBox<Named> memberBox = new ComboBox<>();
    private final ComboBox<RecurrenceFrequency> frequencyBox = new ComboBox<>();
    private final Spinner<Integer> intervalSpinner = new Spinner<>();
    private final DateField startPicker = new DateField();
    private final DateField endPicker = new DateField();
    private final CheckBox noEndCheck = new CheckBox("不设置结束日期");
    private final TextField remarkField = new TextField();
    private final ListView<String> previewList = new ListView<>();
    private final Label errorLabel = new Label();

    public RecurringEditDialog(Window owner, RecurringViewModel viewModel,
                               RecurringViewModel.RuleRow editing) {
        this.viewModel = viewModel;
        if (owner != null) {
            initOwner(owner);
        }
        boolean create = editing == null;
        setTitle(create ? "新增固定账单" : "修改固定账单");
        setHeaderText(create ? "周期性的支出或收入（房租、宽带、工资…）"
                : String.format("修改「%s」", editing.name()));

        nameField.setPromptText("例如：房租、宽带、房贷");
        nameField.setPrefWidth(240);
        typeBox.setItems(FXCollections.observableArrayList(TxnType.EXPENSE, TxnType.INCOME));
        typeBox.setValue(TxnType.EXPENSE);
        typeBox.setPrefWidth(120);

        List<Named> accountItems = viewModel.accounts().stream()
                .map(account -> new Named(account.id(), account.name())).toList();
        accountBox.setItems(FXCollections.observableArrayList(accountItems));
        accountBox.setPrefWidth(200);

        memberBox.setPrefWidth(160);
        refreshMemberItems();

        frequencyBox.setItems(FXCollections.observableArrayList(RecurrenceFrequency.values()));
        frequencyBox.setValue(RecurrenceFrequency.MONTHLY);
        frequencyBox.setPrefWidth(120);

        intervalSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 99, 1));
        intervalSpinner.setEditable(true);
        intervalSpinner.setPrefWidth(90);

        startPicker.setValue(LocalDate.now());
        endPicker.setDisable(true);
        noEndCheck.setSelected(true);
        noEndCheck.selectedProperty().addListener((observable, was, now) -> {
            endPicker.setDisable(now);
            if (now) {
                endPicker.setValue(null);
            }
            refreshPreview();
        });

        remarkField.setPromptText("备注（可选）");
        remarkField.setPrefWidth(240);
        errorLabel.getStyleClass().add("field-error-label");
        errorLabel.setWrapText(true);

        previewList.setPrefHeight(200);
        previewList.setPrefWidth(200);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label("名称"), nameField);
        grid.addRow(1, new Label("类型"), new HBox(8, typeBox,
                new javafx.scene.control.Label("金额"), amountField));
        grid.addRow(2, new Label("账户"), accountBox);
        grid.addRow(3, new Label("分类"), categoryBox);
        grid.addRow(4, new Label("成员"), memberBox);
        grid.addRow(5, new Label("重复"), new HBox(8, frequencyBox, new Label("每"), intervalSpinner,
                new Label("期")));
        grid.addRow(6, new Label("开始日期"), startPicker);
        HBox endRow = new HBox(8, endPicker, noEndCheck);
        grid.addRow(7, new Label("结束日期"), endRow);
        grid.add(new Label("备注"), 0, 8);
        grid.add(remarkField, 1, 8);

        VBox previewBox = new VBox(6, new Label("接下来 12 期到期日"), previewList);
        Label previewHint = new Label("预览与实际生成使用同一套推算规则；月末日期以「开始日期」为锚点"
                + "（1/31 → 2/28 → 3/31），不会越算越早。");
        previewHint.setWrapText(true);
        previewHint.setMaxWidth(220);
        previewHint.getStyleClass().add("hint-label");
        previewBox.getChildren().add(previewHint);

        HBox body = new HBox(14, grid, previewBox);
        VBox content = new VBox(8, body, errorLabel);
        content.setPadding(new Insets(6));
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 820, 520);

        // 选择变化即刷新预览与分类候选——预览不是"点一下按钮才算"，而是随填随看
        typeBox.valueProperty().addListener((observable, was, now) -> {
            refreshCategoryItems();
            refreshPreview();
        });
        frequencyBox.valueProperty().addListener((observable, was, now) -> refreshPreview());
        intervalSpinner.valueProperty().addListener((observable, was, now) -> refreshPreview());
        startPicker.valueProperty().addListener((observable, was, now) -> refreshPreview());
        endPicker.valueProperty().addListener((observable, was, now) -> refreshPreview());

        if (create) {
            accountBox.getSelectionModel().selectFirst();
            refreshCategoryItems();
        } else {
            nameField.setText(editing.name());
            typeBox.setValue(editing.txnType());
            amountField.setMoney(editing.amount());
            accountItems.stream().filter(item -> item.id() == editing.accountId()).findFirst()
                    .ifPresent(accountBox.getSelectionModel()::select);
            accountBox.setDisable(true);
            refreshCategoryItems();
            selectCategory(editing.categoryId());
            memberBox.getItems().stream()
                    .filter(item -> java.util.Objects.equals(item.id(), editing.memberId()))
                    .findFirst()
                    .ifPresent(memberBox.getSelectionModel()::select);
            frequencyBox.setValue(editing.frequency());
            intervalSpinner.getValueFactory().setValue(editing.intervalCount());
            startPicker.setValue(editing.startDate());
            if (editing.endDate() != null) {
                noEndCheck.setSelected(false);
                endPicker.setDisable(false);
                endPicker.setValue(editing.endDate());
            }
            remarkField.setText(editing.remark());
            // 已有规则不允许改周期起点与类型：改了会让已生成的草稿与账目对不上（要重排请新建一条）
            startPicker.setDisable(true);
            typeBox.setDisable(true);
        }
        refreshPreview();

        ButtonType confirm = new ButtonType(create ? "创建" : "保存修改", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirm,
                new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
        getDialogPane().lookupButton(confirm).disableProperty().bind(Bindings.createBooleanBinding(
                this::cannotSubmit, amountField.moneyProperty(), nameField.textProperty(),
                accountBox.valueProperty(), typeBox.valueProperty(), frequencyBox.valueProperty(),
                startPicker.valueProperty()));

        setResultConverter(button -> {
            if (button != confirm) {
                return null;
            }
            Named account = accountBox.getValue();
            Named category = categoryBox.getValue();
            Named member = memberBox.getValue();
            if (account == null || nameField.getText() == null || amountField.getMoney() == null) {
                return null;
            }
            return new RuleInput(create ? null : editing.id(), nameField.getText(),
                    typeBox.getValue(), amountField.getMoney(), account.id(),
                    category == null ? null : category.id(),
                    member == null ? null : member.id(), frequencyBox.getValue(),
                    intervalSpinner.getValue(), startPicker.getValue(),
                    noEndCheck.isSelected() ? null : endPicker.getValue(), remarkField.getText());
        });
    }

    /** 在对话框内显示错误（服务层拒绝时保持对话框打开）。 */
    public void showError(String message) {
        errorLabel.setText(message == null ? "" : message);
    }

    private boolean isExpense() {
        return typeBox.getValue() == TxnType.EXPENSE;
    }

    private boolean cannotSubmit() {
        return nameField.getText() == null || nameField.getText().isBlank()
                || amountField.getMoney() == null
                || accountBox.getValue() == null
                || typeBox.getValue() == null
                || frequencyBox.getValue() == null
                || startPicker.getValue() == null
                // 支出与收入都必须选分类：到期确认入账时，非转账账单没有分类是过不去的。
                // 原来只对支出检查，收入型规则因此可以"不带分类"创建出来——而它永远确认不了。
                || categoryBox.getValue() == null;
    }

    private void refreshCategoryItems() {
        List<Category> categories = isExpense()
                ? viewModel.expenseCategories() : viewModel.incomeCategories();
        List<Named> items = categories.stream()
                .map(category -> new Named(category.id(), categoryPath(category)))
                .toList();
        categoryBox.setItems(FXCollections.observableArrayList(items));
        // 分类对收入型规则同样必要，因此**两种类型都显示并选中第一项**。
        // 原实现对收入隐藏分类框并清空选择，结果"每月工资"这类规则创建出来后
        // 到期点「确认入账」必然失败（Service 要求非转账账单必须有分类），
        // 而界面上没有任何地方能补上这个分类。
        categoryBox.getSelectionModel().selectFirst();
    }

    private void refreshMemberItems() {
        List<Named> items = new java.util.ArrayList<>();
        items.add(new Named(null, "（不指定）"));
        viewModel.members().stream().map(member -> new Named(member.id(), member.name()))
                .forEach(items::add);
        memberBox.setItems(FXCollections.observableArrayList(items));
        memberBox.getSelectionModel().selectFirst();
    }

    private void selectCategory(Long categoryId) {
        if (categoryId == null) {
            return;
        }
        categoryBox.getItems().stream().filter(item -> categoryId.equals(item.id())).findFirst()
                .ifPresent(categoryBox.getSelectionModel()::select);
    }

    private String categoryPath(Category category) {
        return viewModel.categoryPathOf(category.id());
    }

    private void refreshPreview() {
        List<LocalDate> dates = viewModel.previewDates(frequencyBox.getValue(),
                intervalSpinner.getValue() == null ? 1 : intervalSpinner.getValue(),
                startPicker.getValue(), noEndCheck.isSelected() ? null : endPicker.getValue(),
                PREVIEW_COUNT);
        previewList.setItems(FXCollections.observableArrayList(
                dates.stream().map(date -> date.format(DATE)).toList()));
    }
}

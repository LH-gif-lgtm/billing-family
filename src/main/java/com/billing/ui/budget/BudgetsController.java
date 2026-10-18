package com.billing.ui.budget;

import com.billing.app.AppContext;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.viewmodel.BudgetViewModel;
import java.util.Optional;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 预算页控制器（P-13 总览 + P-14 编辑）。
 *
 * <p>页面的职责只有三件事：把视图模型的数据放进表格、把用户的点击转成视图模型调用、
 * 把异常交给统一错误出口。所有"该不该提醒、超没超支"的判断都在视图模型与服务里，
 * 因此那些规则可以用测试守住（见 {@code BudgetServiceTest} 与界面测试）。
 *
 * <p>进度列同时显示<b>进度条 + 百分比文字 + 分级颜色</b>：只靠颜色的话，
 * 色觉障碍用户看不出"接近超支"和"严重超支"的区别。
 */
public class BudgetsController implements PageController {

    /** 分级样式类前缀（换行时要先清掉上一行留下的分级类）。 */
    private static final String LEVEL_STYLE_PREFIX = "budget-";

    @FXML private VBox loadingOverlay;
    @FXML private Label periodLabel;
    @FXML private Label summaryLabel;
    @FXML private Label totalBudgetLabel;
    @FXML private Label totalUsedLabel;
    @FXML private Label totalRemainingLabel;
    @FXML private Label totalProgressLabel;
    @FXML private Label riskLabel;
    @FXML private TableView<BudgetViewModel.BudgetRow> budgetTable;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetName;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetAmount;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetUsed;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetProgress;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetRemaining;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetLevel;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetThresholds;
    @FXML private TableColumn<BudgetViewModel.BudgetRow, String> colBudgetStatus;
    @FXML private Button btnPrevious;
    @FXML private Button btnNext;
    @FXML private Button btnCurrent;
    @FXML private Button btnAddBudget;
    @FXML private Button btnEditBudget;
    @FXML private Button btnToggleBudget;
    @FXML private Button btnCopyPrevious;
    @FXML private Button btnDeleteBudget;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private final BooleanProperty canWrite = new SimpleBooleanProperty(false);
    private BudgetViewModel viewModel;

    @FXML
    private void initialize() {
        AppContext context = AppContext.current();
        viewModel = new BudgetViewModel(context.services().budgetService(),
                context.services().categoryService(), context.services().familyFinanceService(),
                context.services().securitySession());

        budgetTable.setItems(viewModel.rows());
        ContentDrivenHeight.bindTable(budgetTable, 7);
        colBudgetName.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().name()));
        colBudgetAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colBudgetUsed.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().usedText()));
        colBudgetProgress.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().progressText()));
        colBudgetProgress.setCellFactory(column -> new ProgressCell());
        colBudgetRemaining.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().remainingText()));
        colBudgetLevel.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().levelLabel()));
        colBudgetLevel.setCellFactory(column -> new LevelCell());
        colBudgetThresholds.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().thresholds()));
        colBudgetStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        budgetTable.setPlaceholder(EmptyState.forTable("budget", "这个周期还没有预算",
                "设置一个总预算或分类预算，之后每次打开这一页都会看到使用进度。"));

        periodLabel.textProperty().bind(viewModel.periodTextProperty());
        summaryLabel.textProperty().bind(viewModel.summaryTextProperty());
        totalBudgetLabel.textProperty().bind(viewModel.totalBudgetTextProperty());
        totalUsedLabel.textProperty().bind(viewModel.totalUsedTextProperty());
        totalRemainingLabel.textProperty().bind(viewModel.totalRemainingTextProperty());
        totalProgressLabel.textProperty().bind(viewModel.totalProgressTextProperty());
        riskLabel.textProperty().bind(viewModel.riskTextProperty());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        btnPrevious.setOnAction(event -> runAction(() -> {
            viewModel.previousPeriod();
            return null;
        }));
        btnNext.setOnAction(event -> runAction(() -> {
            viewModel.nextPeriod();
            return null;
        }));
        btnCurrent.setOnAction(event -> runAction(() -> {
            viewModel.currentPeriod();
            return null;
        }));
        btnAddBudget.setOnAction(event -> openEditor(null));
        btnEditBudget.setOnAction(event -> {
            if (selected() != null) {
                openEditor(selected());
            }
        });
        btnToggleBudget.setOnAction(event -> toggleSelected());
        btnCopyPrevious.setOnAction(event -> runAction(viewModel::copyFromPreviousPeriod));
        btnDeleteBudget.setOnAction(event -> deleteSelected());

        var selection = budgetTable.getSelectionModel().selectedItemProperty();
        btnAddBudget.disableProperty().bind(canWrite.not());
        btnCopyPrevious.disableProperty().bind(canWrite.not());
        btnEditBudget.disableProperty().bind(selection.isNull().or(canWrite.not()));
        btnToggleBudget.disableProperty().bind(selection.isNull().or(canWrite.not()));
        btnDeleteBudget.disableProperty().bind(selection.isNull().or(canWrite.not()));
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            canWrite.set(AppContext.current().services().securitySession()
                    .requireCurrent().role().canWrite());
            viewModel.reload();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private BudgetViewModel.BudgetRow selected() {
        return budgetTable.getSelectionModel().getSelectedItem();
    }

    /** 打开 P-14：{@code editing} 为 null 表示新增。 */
    private void openEditor(BudgetViewModel.BudgetRow editing) {
        BudgetEditDialog dialog = new BudgetEditDialog(window(), viewModel, editing);
        while (true) {
            Optional<BudgetEditDialog.BudgetInput> input = dialog.showAndWait();
            if (input.isEmpty()) {
                return;
            }
            Optional<String> thresholdError = dialog.thresholdError();
            if (thresholdError.isPresent()) {
                dialog.showError(thresholdError.get());
                continue;
            }
            BudgetEditDialog.BudgetInput value = input.get();
            try {
                ToastCenter.show(viewModel.save(value.budgetId(), value.categoryId(), value.amount(),
                        value.warnPercent(), value.alertPercent(), value.severePercent(),
                        value.remark()));
                return;
            } catch (RuntimeException e) {
                // 服务层拒绝时对话框保持打开并显示原因，避免用户重填一遍
                dialog.showError(UiErrors.userMessageOf(e));
            }
        }
    }

    private void toggleSelected() {
        BudgetViewModel.BudgetRow row = selected();
        if (row == null) {
            return;
        }
        runAction(() -> viewModel.setActive(row.id(), !row.active()));
    }

    private void deleteSelected() {
        BudgetViewModel.BudgetRow row = selected();
        if (row == null) {
            return;
        }
        if (ConfirmDialogs.confirmDangerous(window(), "删除预算",
                String.format("删除「%s」的预算？", row.name()),
                "删除后这个周期不再显示该预算；历史账单不受影响。", "删除")) {
            runAction(() -> viewModel.delete(row.id()));
        }
    }

    private void runAction(java.util.function.Supplier<String> action) {
        try {
            String message = action.get();
            if (message != null) {
                ToastCenter.show(message);
            }
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private Window window() {
        return budgetTable.getScene() == null ? null : budgetTable.getScene().getWindow();
    }

    /** 进度列：进度条 + 百分比文字，并按分级着色。 */
    private static final class ProgressCell extends TableCell<BudgetViewModel.BudgetRow, String> {

        private final ProgressBar bar = new ProgressBar();
        private final Label label = new Label();
        private final HBox box = new HBox(8, bar, label);

        private ProgressCell() {
            bar.setMinWidth(120);
            bar.setPrefWidth(150);
            bar.setMaxWidth(150);
        }

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            BudgetViewModel.BudgetRow row = rowItem();
            if (empty || text == null || row == null) {
                setGraphic(null);
                return;
            }
            bar.setProgress(row.progressRatio());
            applyLevel(bar, row.levelStyleClass());
            int percentStart = text.lastIndexOf('（');
            String compactText = percentStart >= 0 && text.endsWith("）")
                    ? text.substring(percentStart + 1, text.length() - 1)
                    : text;
            label.setText(compactText);
            label.setTooltip(new Tooltip(text));
            applyLevel(label, row.levelStyleClass());
            setGraphic(box);
        }

        private BudgetViewModel.BudgetRow rowItem() {
            return getTableRow() == null ? null : getTableRow().getItem();
        }
    }

    /** 状态列（正常 / 接近超支 / 已超支 / 严重超支），带分级颜色。 */
    private static final class LevelCell extends TableCell<BudgetViewModel.BudgetRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            BudgetViewModel.BudgetRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || row == null) {
                setGraphic(null);
                return;
            }
            setText(text);
            applyLevel(this, row.levelStyleClass());
        }
    }

    /** 换行时先清掉上一行的分级样式类，否则颜色会"粘"在单元格上。 */
    private static void applyLevel(javafx.scene.Node node, String styleClass) {
        node.getStyleClass().removeIf(name -> name.startsWith(LEVEL_STYLE_PREFIX));
        node.getStyleClass().add(styleClass);
    }
}

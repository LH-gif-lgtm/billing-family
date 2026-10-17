package com.billing.ui.category;

import com.billing.app.AppContext;
import com.billing.domain.CategoryType;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.viewmodel.CategoryViewModel;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 分类管理页控制器（P-11）。
 *
 * <p>界面刻意<b>没有"删除分类"按钮</b>：分类只能停用（G-22）。这不是隐藏功能，
 * 而是能力本身不存在——用户不会去点一个不存在的按钮，也就不会遇到"删了之后统计对不上"。
 */
public class CategoriesController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label summaryLabel;
    @FXML private Label usageLabel;
    @FXML private TableView<CategoryViewModel.CategoryRow> categoryTable;
    @FXML private TableColumn<CategoryViewModel.CategoryRow, String> colCategoryName;
    @FXML private TableColumn<CategoryViewModel.CategoryRow, String> colCategoryType;
    @FXML private TableColumn<CategoryViewModel.CategoryRow, String> colCategoryStatus;
    @FXML private TableColumn<CategoryViewModel.CategoryRow, String> colCategoryBadges;
    @FXML private Button btnAddRoot;
    @FXML private Button btnAddChild;
    @FXML private Button btnRename;
    @FXML private Button btnDeactivate;
    @FXML private Button btnActivate;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private CategoryViewModel viewModel;

    @FXML
    private void initialize() {
        viewModel = new CategoryViewModel(AppContext.current().services().categoryService());

        categoryTable.setItems(viewModel.rows());
        colCategoryName.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().indent() + (data.getValue().icon().isEmpty() ? "" : data.getValue().icon() + " ")
                        + data.getValue().name()));
        colCategoryType.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().typeLabel()));
        colCategoryStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        colCategoryBadges.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().badges()));
        categoryTable.setPlaceholder(EmptyState.forTable("category", "还没有分类",
                "分类决定账单归到哪里。Billing 已经带了常见分类，你可以直接改名使用。"));
        categoryTable.setRowFactory(table -> new javafx.scene.control.TableRow<>() {
            @Override
            protected void updateItem(CategoryViewModel.CategoryRow row, boolean empty) {
                super.updateItem(row, empty);
                getStyleClass().removeAll("category-root-row", "category-child-row",
                        "category-income-row", "category-expense-row", "category-inactive-row");
                if (empty || row == null) {
                    return;
                }
                getStyleClass().add(row.level() == 1 ? "category-root-row" : "category-child-row");
                getStyleClass().add(row.typeLabel().equals(CategoryType.INCOME.label())
                        ? "category-income-row" : "category-expense-row");
                if (!row.active()) {
                    getStyleClass().add("category-inactive-row");
                }
            }
        });

        summaryLabel.textProperty().bind(viewModel.summaryTextProperty());
        usageLabel.textProperty().bind(viewModel.selectedUsageTextProperty());

        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        btnAddRoot.setOnAction(event -> addCategory(true));
        btnAddChild.setOnAction(event -> addCategory(false));
        btnRename.setOnAction(event -> renameSelected());
        btnDeactivate.setOnAction(event -> deactivateSelected());
        btnActivate.setOnAction(event -> activateSelected());

        var noSelection = categoryTable.getSelectionModel().selectedItemProperty().isNull();
        btnRename.disableProperty().bind(noSelection);
        btnAddChild.disableProperty().bind(noSelection);
        btnDeactivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || !selected().active(),
                categoryTable.getSelectionModel().selectedItemProperty()));
        btnActivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || selected().active(),
                categoryTable.getSelectionModel().selectedItemProperty()));

        categoryTable.getSelectionModel().selectedItemProperty().addListener((observable, old, row) -> {
            if (row != null) {
                viewModel.select(row.id());
            }
        });
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            viewModel.reload();
            if (!viewModel.rows().isEmpty()) {
                categoryTable.getSelectionModel().selectFirst();
            }
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private CategoryViewModel.CategoryRow selected() {
        return categoryTable.getSelectionModel().getSelectedItem();
    }

    private void addCategory(boolean root) {
        CategoryViewModel.CategoryRow parent = selected();
        if (!root && parent == null) {
            return;
        }
        Long parentId = root ? null : parent.id();
        CategoryType type = root ? CategoryType.EXPENSE : typeOf(parent);
        if (!root && parent.level() == 2) {
            ToastCenter.show("分类最多两级，请选择一个一级分类作为父级");
            return;
        }
        Optional<String> name = ConfirmDialogs.promptText(window(), "新增分类",
                root ? "新建一级分类（默认支出类）" : "在「" + parent.name() + "」下新建子分类",
                "", input -> input == null || input.isBlank()
                        ? Optional.of("请填写分类名称") : Optional.empty(), "创建");
        name.ifPresent(value -> runAction(() -> viewModel.create(value, type, parentId, null)));
    }

    private CategoryType typeOf(CategoryViewModel.CategoryRow row) {
        return row.typeLabel().equals(CategoryType.INCOME.label())
                ? CategoryType.INCOME : CategoryType.EXPENSE;
    }

    private void renameSelected() {
        CategoryViewModel.CategoryRow row = selected();
        if (row == null) {
            return;
        }
        Optional<String> name = ConfirmDialogs.promptText(window(), "改名 / 排序",
                "把「" + row.name() + "」改名为", row.name(),
                input -> input == null || input.isBlank()
                        ? Optional.of("请填写分类名称") : Optional.empty(), "保存");
        name.ifPresent(value -> runAction(
                () -> viewModel.rename(row.id(), value, null,
                        row.icon().isEmpty() ? null : row.icon())));
    }

    private void deactivateSelected() {
        CategoryViewModel.CategoryRow row = selected();
        if (row == null) {
            return;
        }
        long references = AppContext.current().services().categoryService().referenceCount(row.id());
        String consequence = references == 0
                ? "该分类还没有被账单使用，停用后不会影响任何统计。"
                : String.format("该分类（含子分类）已被 %d 笔账单使用；停用后历史账单与统计保持不变，"
                        + "只是不能再用于新记账。", references);
        if (ConfirmDialogs.confirmDangerous(window(), "停用分类",
                String.format("是否停用分类「%s」？", row.name()), consequence, "停用")) {
            runAction(() -> viewModel.deactivate(row.id()));
        }
    }

    private void activateSelected() {
        CategoryViewModel.CategoryRow row = selected();
        if (row == null) {
            return;
        }
        runAction(() -> viewModel.activate(row.id()));
    }

    private void runAction(java.util.function.Supplier<String> action) {
        try {
            ToastCenter.show(action.get());
            onShow();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private Window window() {
        return categoryTable.getScene() == null ? null : categoryTable.getScene().getWindow();
    }
}

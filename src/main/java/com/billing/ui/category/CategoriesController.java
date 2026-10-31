package com.billing.ui.category;

import com.billing.app.AppContext;
import com.billing.domain.CategoryType;
import com.billing.security.AccessDeniedException;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.viewmodel.CategoryViewModel;
import java.util.Optional;
import java.lang.ref.WeakReference;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.util.Duration;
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
    private final BooleanProperty canWrite = new SimpleBooleanProperty(false);
    private CategoryViewModel viewModel;
    private long shownGeneration;
    private final Timeline permissionRefresh = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
        if (window() == null || !window().isShowing()) {
            permissionRefreshStop();
        } else {
            refreshWritePermission();
        }
    }));

    @FXML
    private void initialize() {
        viewModel = new CategoryViewModel(AppContext.current().services().categoryService());
        permissionRefresh.setCycleCount(Timeline.INDEFINITE);
        // 页面缓存被清理后不让会话监听器强引用旧 Controller。
        var weakWritable = new WeakReference<>(canWrite);
        AppContext.current().services().securitySession().onClearSensitiveState(() -> {
            Runnable clear = () -> {
                var writable = weakWritable.get();
                if (writable != null) writable.set(false);
            };
            if (Platform.isFxApplicationThread()) clear.run();
            else Platform.runLater(clear);
        });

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
        for (Button button : java.util.List.of(btnAddRoot, btnAddChild, btnRename,
                btnDeactivate, btnActivate)) {
            button.addEventFilter(ActionEvent.ACTION, event -> {
                refreshWritePermission();
                if (!canWrite.get()) event.consume();
            });
        }

        var noSelection = categoryTable.getSelectionModel().selectedItemProperty().isNull();
        // 访客等只读身份：写按钮随会话角色禁用（后端 CategoryService 亦有同等边界，PERM-P0-CATEGORY-01）
        btnAddRoot.disableProperty().bind(canWrite.not());
        btnRename.disableProperty().bind(noSelection.or(canWrite.not()));
        btnAddChild.disableProperty().bind(noSelection.or(canWrite.not()));
        btnDeactivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || !selected().active() || !canWrite.get(),
                categoryTable.getSelectionModel().selectedItemProperty(), canWrite));
        btnActivate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selected() == null || selected().active() || !canWrite.get(),
                categoryTable.getSelectionModel().selectedItemProperty(), canWrite));

        categoryTable.getSelectionModel().selectedItemProperty().addListener((observable, old, row) -> {
            if (row != null) {
                viewModel.select(row.id());
            }
        });
    }

    @Override
    public void onShow() {
        loading.set(true);
        canWrite.set(false);
        shownGeneration = AppContext.current().services().securitySession().generation();
        try {
            refreshWritePermission();
            viewModel.reload();
            if (!viewModel.rows().isEmpty()) {
                categoryTable.getSelectionModel().selectFirst();
            }
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
        if (window() != null && window().isShowing()) permissionRefresh.play();
    }

    private void permissionRefreshStop() {
        permissionRefresh.stop();
    }

    private void refreshWritePermission() {
        canWrite.set(false);
        var services = AppContext.current().services();
        if (shownGeneration != services.securitySession().generation()) return;
        try {
            var current = services.securitySession().requireCurrent();
            canWrite.set(current.role().canWrite() && services.authenticationService().identities()
                    .stream().anyMatch(identity -> identity.id() == current.identityId()
                            && identity.role().canWrite()));
        } catch (AccessDeniedException denied) {
            // 失效页面只读，服务层仍独立检查每一次写入。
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
            refreshWritePermission();
            if (!canWrite.get()) throw new AccessDeniedException();
            ToastCenter.show(action.get());
            onShow();
        } catch (RuntimeException e) {
            canWrite.set(false);
            UiErrors.show(window(), e);
        }
    }

    private Window window() {
        return categoryTable.getScene() == null ? null : categoryTable.getScene().getWindow();
    }
}

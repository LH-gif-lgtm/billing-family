package com.billing.ui.importer;

import com.billing.app.AppContext;
import com.billing.infra.OsIntegration;
import com.billing.ui.PageController;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.viewmodel.ImportExportViewModel;
import java.nio.file.Path;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 数据导入导出页控制器（P-19）。
 *
 * <p>与其它页面一样，这里只做三件事：把视图模型的数据放进表格、把点击转成视图模型调用、
 * 把异常交给统一错误出口。向导本身（五步）在 {@link ImportWizardDialog} 里。
 */
public class ImportExportController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label permissionNotice;
    @FXML private Label headerLabel;
    @FXML private TabPane tabPane;
    @FXML private Tab tabImport;
    @FXML private Tab tabProfile;
    @FXML private Tab tabExport;

    @FXML private TableView<ImportExportViewModel.BatchRow> batchTable;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchFile;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchTime;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchFormat;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchRows;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchImported;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchWarnings;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchStatus;
    @FXML private TableColumn<ImportExportViewModel.BatchRow, String> colBatchMessage;
    @FXML private Button btnStartImport;
    @FXML private Button btnRevertBatch;

    @FXML private TableView<ImportExportViewModel.ProfileRow> profileTable;
    @FXML private TableColumn<ImportExportViewModel.ProfileRow, String> colProfileName;
    @FXML private TableColumn<ImportExportViewModel.ProfileRow, String> colProfileFormat;
    @FXML private TableColumn<ImportExportViewModel.ProfileRow, String> colProfileUpdated;
    @FXML private Button btnDeleteProfile;

    @FXML private Button btnExportAllCsv;
    @FXML private Button btnExportAllXlsx;
    @FXML private Button btnExportMonthCsv;
    @FXML private Button btnExportMonthXlsx;
    @FXML private Button btnOpenExportDir;
    @FXML private TableView<String> exportTable;
    @FXML private TableColumn<String, String> colExportFile;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private final BooleanProperty managementAllowed = new SimpleBooleanProperty(true);
    private ImportExportViewModel viewModel;

    @FXML
    private void initialize() {
        AppContext context = AppContext.current();
        viewModel = new ImportExportViewModel(context.services().importService(),
                context.services().exportService(), context.services().accountService(),
                context.services().categoryService(), context.services().authorizedExportService(),
                context.services().privilegedOperations(), context.services().familyFinanceService(),
                context.services().securitySession());

        initBatchTable();
        initProfileTable();
        initExportTable();

        headerLabel.textProperty().bind(viewModel.headerTextProperty());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        btnStartImport.setOnAction(event -> startWizard());
        btnStartImport.disableProperty().bind(managementAllowed.not());
        btnRevertBatch.setOnAction(event -> revertSelected());

        var batchSelection = batchTable.getSelectionModel().selectedItemProperty();
        btnRevertBatch.disableProperty().bind(Bindings.createBooleanBinding(
                () -> !managementAllowed.get() || selectedBatch() == null
                        || !selectedBatch().canRevert(), batchSelection, managementAllowed));

        btnDeleteProfile.setOnAction(event -> deleteSelectedProfile());
        btnDeleteProfile.disableProperty().bind(Bindings.createBooleanBinding(
                () -> !managementAllowed.get()
                        || profileTable.getSelectionModel().getSelectedItem() == null,
                profileTable.getSelectionModel().selectedItemProperty(), managementAllowed));

        btnExportAllCsv.setOnAction(event -> export(ImportExportViewModel.allQuery(), false));
        btnExportAllXlsx.setOnAction(event -> export(ImportExportViewModel.allQuery(), true));
        btnExportMonthCsv.setOnAction(event -> export(
                ImportExportViewModel.monthQuery(java.time.LocalDate.now()), false));
        btnExportMonthXlsx.setOnAction(event -> export(
                ImportExportViewModel.monthQuery(java.time.LocalDate.now()), true));
        btnOpenExportDir.setOnAction(event -> openExportDirectory());
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            managementAllowed.set(AppContext.current().services().securitySession()
                    .requireCurrent().role() == com.billing.domain.FamilyRole.ADMIN);
            permissionNotice.setVisible(!managementAllowed.get());
            permissionNotice.setManaged(!managementAllowed.get());
            if (managementAllowed.get()) {
                viewModel.reload();
                refreshExportList();
            } else {
                viewModel.clearManagementData();
                exportTable.getItems().clear();
            }
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private void initBatchTable() {
        batchTable.setItems(viewModel.batches());
        ContentDrivenHeight.bindTable(batchTable, 8, 210);
        colBatchFile.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().fileName()));
        colBatchTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().createdText()));
        colBatchFormat.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().formatLabel()));
        colBatchRows.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                String.valueOf(data.getValue().totalRows())));
        colBatchImported.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                String.valueOf(data.getValue().importedRows())));
        colBatchWarnings.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().warningRows() == 0 ? "—" : data.getValue().warningRows() + " 行"));
        colBatchStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        colBatchMessage.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().revertReason().isEmpty() ? data.getValue().message()
                        : data.getValue().message() + "（撤销原因：" + data.getValue().revertReason() + "）"));
        batchTable.setPlaceholder(EmptyState.forTable("import", "还没有导入过文件",
                "选择 Excel 或 CSV，预览并确认后写入。"));
    }

    private void initProfileTable() {
        profileTable.setItems(viewModel.profiles());
        ContentDrivenHeight.bindTable(profileTable, 7, 210);
        colProfileName.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().name()));
        colProfileFormat.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().formatLabel()));
        colProfileUpdated.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().updatedText()));
        profileTable.setPlaceholder(EmptyState.forTable("import", "还没有导入档案",
                "把「哪一列是什么」存成档案，下次导入同类文件就不用再选一遍。"));
    }

    private void initExportTable() {
        ContentDrivenHeight.bindTable(exportTable, 7, 210);
        colExportFile.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue()));
        exportTable.setPlaceholder(EmptyState.forTable("import", "还没有导出过文件",
                "导出的是账单明细，可以直接用 Excel 打开。"));
    }

    private ImportExportViewModel.BatchRow selectedBatch() {
        return batchTable.getSelectionModel().getSelectedItem();
    }

    /** 打开五步向导；向导完成后刷新列表并把结果提示出来。 */
    private void startWizard() {
        try {
            ImportWizardDialog wizard = new ImportWizardDialog(window(), viewModel);
            Optional<String> outcome = wizard.showAndWait();
            outcome.ifPresent(message -> {
                if (!message.isBlank()) {
                    ToastCenter.show(message);
                }
                onShow();
            });
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void revertSelected() {
        ImportExportViewModel.BatchRow row = selectedBatch();
        if (row == null) {
            return;
        }
        boolean confirmed = ConfirmDialogs.confirmDangerous(window(), "撤销这次导入",
                String.format("撤销「%s」导入的 %d 笔账单？", row.fileName(), row.importedRows()),
                "撤销会把这批账单全部作废（保留痕迹），余额随之回退。同一批次只能撤销一次。"
                        + "撤销前会自动生成一次数据快照。", "撤销导入");
        if (!confirmed) {
            return;
        }
        Optional<String> reason = ConfirmDialogs.promptText(window(), "撤销原因",
                "为什么撤销这次导入？", "导错了文件",
                input -> input == null || input.isBlank() ? Optional.of("请填写原因") : Optional.empty(),
                "撤销");
        reason.ifPresent(text -> {
            var services = AppContext.current().services();
            var verified = com.billing.ui.security.MemberLoginDialog.reverify(
                    window(), services.securitySession().requireCurrent());
            if (verified.isEmpty()) return;
            services.securitySession().adoptReverified(verified.get());
            runAction(actor -> viewModel.undo(actor, row.id(), text));
        });
    }

    private void deleteSelectedProfile() {
        ImportExportViewModel.ProfileRow row = profileTable.getSelectionModel().getSelectedItem();
        if (row == null) {
            return;
        }
        if (ConfirmDialogs.confirmDangerous(window(), "删除导入档案",
                String.format("删除档案「%s」？", row.name()),
                "删除后下次导入同类文件需要重新选择列映射。", "删除")) {
            runAction(actor -> viewModel.deleteProfile(row.id()));
        }
    }

    private void export(com.billing.domain.TxnQuery query, boolean xlsx) {
        runAction(actor -> xlsx
                ? viewModel.exportXlsx(actor, query, exportDir())
                : viewModel.exportCsv(actor, query, exportDir()));
    }

    private Path exportDir() {
        return AppContext.current().paths().exportDir();
    }

    private void openExportDirectory() {
        if (!OsIntegration.openDirectory(exportDir())) {
            ToastCenter.show("无法自动打开目录，路径为：" + exportDir());
        }
    }

    private void refreshExportList() {
        exportTable.setItems(javafx.collections.FXCollections.observableArrayList(
                viewModel.recentExports(exportDir())));
        ContentDrivenHeight.bindTable(exportTable, 7, 210);
    }

    private void runAction(java.util.function.Function<com.billing.security.AccessContext, String> action) {
        if (loading.get()) {
            return;
        }
        // R-P2-6 F-1：FX 线程捕获发起者身份，随任务显式传递（不在 worker 出队时重读）
        var actor = com.billing.app.AppContext.current().services()
                .securitySession().requireCurrent();
        loading.set(true);
        FxBackgroundTasks.submit(() -> action.apply(actor), message -> {
            loading.set(false);
            if (message != null && !message.isBlank()) {
                ToastCenter.show(message);
            }
            onShow();
        }, error -> {
            loading.set(false);
            UiErrors.show(window(), error);
        });
    }

    private Window window() {
        return tabPane.getScene() == null ? null : tabPane.getScene().getWindow();
    }
}

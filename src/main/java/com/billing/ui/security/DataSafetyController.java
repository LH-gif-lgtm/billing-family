package com.billing.ui.security;

import com.billing.app.AppContext;
import com.billing.backup.RestoreService;
import com.billing.domain.BackupType;
import com.billing.infra.OsIntegration;
import com.billing.ui.PageController;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.viewmodel.DataSafetyViewModel;
import java.util.Optional;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 数据安全页控制器（P-20）。
 *
 * <p>恢复的交互刻意重：先是"选中 + 点按钮"，然后弹出一个把<b>代价写清楚</b>的对话框
 * （回到哪个时间点、会少掉多少笔账），最后要求用户手输「恢复」二字。
 * 三步不是形式主义——恢复是整个软件里唯一会<b>覆盖现有数据</b>的操作。
 */
public class DataSafetyController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label summaryLabel;
    @FXML private Label statusLabel;
    @FXML private Label retentionLabel;
    @FXML private Label selectedBackupLabel;
    @FXML private Label permissionNotice;
    @FXML private TabPane tabPane;
    @FXML private Tab tabBackup;
    @FXML private Tab tabRestore;
    @FXML private Tab tabOrphan;

    @FXML private Button btnBackupNow;
    @FXML private Button btnVerifyAll;
    @FXML private Button btnCleanup;
    @FXML private Button btnDeleteBackup;
    @FXML private Button btnOpenBackupDir;
    @FXML private CheckBox dailyBackupCheck;
    @FXML private TableView<DataSafetyViewModel.BackupRow> backupTable;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupFile;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupType;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupTime;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupSize;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupSchema;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupTxns;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupStatus;
    @FXML private TableColumn<DataSafetyViewModel.BackupRow, String> colBackupNote;

    @FXML private Button btnRestore;
    @FXML private Button btnRollback;
    @FXML private Button btnOpenDataDir;
    @FXML private TableView<String> residueTable;
    @FXML private TableColumn<String, String> colResidueFile;

    @FXML private TableView<String> orphanTable;
    @FXML private TableColumn<String, String> colOrphanFile;
    @FXML private Button btnAdoptOrphan;
    @FXML private Button btnRefresh;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);

    {
        // 后台任务（尤其是恢复这类替换数据库文件的操作）执行期间**阻止关闭窗口**：
        // 直接关闭会连着界面线程一起结束，而恢复涉及真实文件替换，
        // 中断它属于"可能产生半完成危险操作"的情形。任务结束后自动解除。
        // FX 线程在其它线程完成数据库操作期间不会被关闭，符合 SQLite 的线程约束。
        loading.addListener((observable, was, now) -> {
            javafx.stage.Window window = window();
            if (window == null) {
                return;
            }
            if (now) {
                window.setOnCloseRequest(event -> {
                    event.consume();
                    ToastCenter.show("操作仍在后台执行，请等待完成后再关闭程序。");
                });
            } else {
                window.setOnCloseRequest(null);
            }
        });
    }
    private final BooleanProperty managementAllowed = new SimpleBooleanProperty(true);
    private DataSafetyViewModel viewModel;
    /** 程序化恢复复选框选中态时防监听器重入（与 SettingsController 同款模式）。 */
    private boolean syncing;

    private void restoreDailyBackupSelection(boolean selected) {
        syncing = true;
        try {
            dailyBackupCheck.setSelected(selected);
        } finally {
            syncing = false;
        }
    }

    @FXML
    private void initialize() {
        AppContext context = AppContext.current();
        viewModel = new DataSafetyViewModel(context.services().backupService(),
                context.services().restoreService(), context.services().accountService(),
                context.services().settings(), context.paths().dataDir(),
                context.paths().backupDir(), context.services().privilegedOperations(),
                context.services().familyFinanceService(), context.services().securitySession());

        initBackupTable();
        initResidueTable();
        initOrphanTable();

        summaryLabel.textProperty().bind(viewModel.backupSummaryProperty());
        statusLabel.textProperty().bind(viewModel.statusTextProperty());
        retentionLabel.setText(viewModel.retentionSummary());
        dailyBackupCheck.setSelected(viewModel.dailyBackupEnabled());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        btnBackupNow.setOnAction(event -> runAction(actor -> viewModel.backupNow(actor, "手动备份")));
        btnBackupNow.disableProperty().bind(managementAllowed.not());
        btnVerifyAll.setOnAction(event -> runAction(actor -> viewModel.verifyAll(actor)));
        btnVerifyAll.disableProperty().bind(managementAllowed.not());
        btnCleanup.setOnAction(event -> cleanup());
        btnCleanup.disableProperty().bind(managementAllowed.not());
        btnDeleteBackup.setOnAction(event -> deleteSelected());
        btnOpenBackupDir.setOnAction(event -> openDirectory(viewModel.backupDir()));
        btnOpenDataDir.setOnAction(event -> openDirectory(viewModel.dataDir()));
        btnRestore.setOnAction(event -> restoreSelected());
        btnRollback.setOnAction(event -> rollbackSelected());
        btnAdoptOrphan.setOnAction(event -> adoptSelected());
        btnRefresh.setOnAction(event -> onShow());
        dailyBackupCheck.selectedProperty().addListener((observable, was, now) -> {
            if (syncing) {
                return;
            }
            try {
                var services = AppContext.current().services();
                var current = services.securitySession().requireCurrent();
                // 与设置页统一：超过五分钟未验证时先弹 PIN 再验证；取消或失败不改设置
                if (services.authenticationService().needsRecentVerification(current)) {
                    var verified = MemberLoginDialog.reverify(window(), current);
                    if (verified.isEmpty()) {
                        restoreDailyBackupSelection(was);
                        return;
                    }
                    services.securitySession().adoptReverified(verified.get());
                }
                // R-P2-6 D2：以再验证后的当前会话捕获发起者身份（不做二次弹窗）
                var actor = services.securitySession().requireCurrent();
                viewModel.setDailyBackupEnabled(actor, now);
                ToastCenter.show(now ? "已开启每日自动备份" : "已关闭每日自动备份（仍可手动备份）");
            } catch (RuntimeException e) {
                restoreDailyBackupSelection(was);
                UiErrors.show(window(), e);
            }
        });
        dailyBackupCheck.disableProperty().bind(managementAllowed.not());

        var selection = backupTable.getSelectionModel().selectedItemProperty();
        selection.addListener((observable, was, now) -> selectedBackupLabel.setText(now == null
                ? "选择一份备份，可查看完整文件名和状态。"
                : "已选：" + now.fileName() + " · " + now.statusLabel()));
        selectedBackupLabel.setText("选择一份备份，可查看完整文件名和状态。");
        btnDeleteBackup.disableProperty().bind(selection.isNull().or(managementAllowed.not()));
        btnRestore.disableProperty().bind(Bindings.createBooleanBinding(
                () -> !managementAllowed.get() || selectedBackup() == null
                        || !selectedBackup().canRestore(), selection, managementAllowed));
        var residueSelection = residueTable.getSelectionModel().selectedItemProperty();
        btnRollback.disableProperty().bind(residueSelection.isNull().or(managementAllowed.not()));
        var orphanSelection = orphanTable.getSelectionModel().selectedItemProperty();
        btnAdoptOrphan.disableProperty().bind(orphanSelection.isNull().or(managementAllowed.not()));
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            managementAllowed.set(AppContext.current().services().securitySession()
                    .requireCurrent().role() == com.billing.domain.FamilyRole.ADMIN);
            permissionNotice.setVisible(!managementAllowed.get());
            permissionNotice.setManaged(!managementAllowed.get());
            if (!managementAllowed.get()) {
                viewModel.clearSensitiveData();
                backupTable.setPlaceholder(EmptyState.forTable("security", "无法查看备份",
                        "请切换至家庭管理员身份。"));
                selectedBackupLabel.setText("仅家庭管理员可查看备份信息。");
                return;
            }
            backupTable.setPlaceholder(EmptyState.forTable("security", "还没有备份",
                    "点「立即备份」生成第一份本地备份。"));
            viewModel.reload();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private void initBackupTable() {
        backupTable.setItems(viewModel.backups());
        ContentDrivenHeight.bindTable(backupTable, 8);
        colBackupFile.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().fileName()));
        colBackupType.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().typeLabel()));
        colBackupTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().createdText()));
        colBackupSize.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().sizeText()));
        colBackupSchema.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                "v" + data.getValue().schemaVersion()));
        colBackupTxns.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().txnCount() + " 笔"));
        colBackupStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        colBackupNote.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().note()));
        backupTable.setPlaceholder(EmptyState.forTable("security", "还没有备份",
                "备份是你唯一的后悔药。点「立即备份」生成第一份，之后按策略自动清理旧的。"));
    }

    private void initResidueTable() {
        residueTable.setItems(viewModel.residues());
        ContentDrivenHeight.bindTable(residueTable, 5);
        colResidueFile.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue()));
        residueTable.setPlaceholder(EmptyState.forTable("check", "没有恢复操作留下的旧数据库",
                "每次恢复都会把被替换的数据库留在这里，可以随时回滚到它。"));
    }

    private void initOrphanTable() {
        orphanTable.setItems(viewModel.orphans());
        ContentDrivenHeight.bindTable(orphanTable, 7);
        colOrphanFile.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue()));
        orphanTable.setPlaceholder(EmptyState.forTable("check", "备份目录里没有多余的文件",
                "手工拷进备份目录、但没有备份记录的文件会出现在这里。"));
    }

    private DataSafetyViewModel.BackupRow selectedBackup() {
        return backupTable.getSelectionModel().getSelectedItem();
    }

    private void cleanup() {
        if (ConfirmDialogs.confirmDangerous(window(), "清理旧备份",
                "按保留策略清理过期的自动备份？",
                "手工备份与升级前备份永远不在清理范围内；路径不在备份目录内的文件也不会被删。",
                "开始清理")) {
            runAction(viewModel::cleanup);
        }
    }

    private void deleteSelected() {
        DataSafetyViewModel.BackupRow row = selectedBackup();
        if (row == null) {
            return;
        }
        if (ConfirmDialogs.confirmDangerous(window(), "删除备份",
                String.format("确定要删除「%s」吗？", row.fileName()),
                "删除后这份备份无法找回。如果只是磁盘紧张，建议用「按策略清理」而不是手工删除。",
                "删除备份")) {
            runAction(actor -> viewModel.deleteBackup(actor, row.id(), "用户手动删除"));
        }
    }

    private void adoptSelected() {
        String fileName = orphanTable.getSelectionModel().getSelectedItem();
        if (fileName == null) {
            return;
        }
        if (!ConfirmDialogs.confirmDangerous(window(), "纳入管理",
                String.format("把「%s」纳入备份列表？", fileName),
                "程序会先校验它能不能打开、完整性是否通过；校验不通过的话会被标记为损坏，不会影响其它数据。",
                "纳入管理")) {
            return;
        }
        runAction(actor -> viewModel.adoptOrphan(actor, fileName, BackupType.MANUAL));
    }

    /** 恢复：代价说明 → 手输确认词 → 执行 → 提示重启。 */
    private void restoreSelected() {
        DataSafetyViewModel.BackupRow row = selectedBackup();
        if (row == null || !row.canRestore()) {
            return;
        }
        String impact;
        try {
            impact = viewModel.describeRestoreImpact(row.id());
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
            return;
        }
        Optional<String> typed = ConfirmDialogs.promptText(window(), "确认恢复账本",
                impact + "\n\n请输入「" + RestoreService.CONFIRM_WORD + "」两个字以继续：",
                "", input -> input == null || !RestoreService.CONFIRM_WORD.equals(input.strip())
                        ? Optional.of("请输入「" + RestoreService.CONFIRM_WORD + "」两个字")
                        : Optional.empty(), "开始恢复");
        if (typed.isEmpty()) {
            return;
        }
        runRestoreAction(actor -> viewModel.restore(actor, row.id(), typed.get()), "恢复完成");
    }

    /** 回滚到"上一次恢复之前"（E-32）。 */
    private void rollbackSelected() {
        String fileName = residueTable.getSelectionModel().getSelectedItem();
        if (fileName == null) {
            return;
        }
        Optional<String> typed = ConfirmDialogs.promptText(window(), "回滚到恢复之前",
                String.format("将把数据库换回「%s」，当前账本会被替换。%n%n"
                        + "请输入「%s」两个字以继续：", fileName, RestoreService.CONFIRM_WORD),
                "", input -> input == null || !RestoreService.CONFIRM_WORD.equals(input.strip())
                        ? Optional.of("请输入「" + RestoreService.CONFIRM_WORD + "」两个字")
                        : Optional.empty(), "开始回滚");
        if (typed.isEmpty()) {
            return;
        }
        runRestoreAction(actor -> viewModel.rollbackToReplaced(actor, fileName, typed.get()),
                "已回滚到恢复之前");
    }

    private void runRestoreAction(
            java.util.function.Function<com.billing.security.AccessContext,
                    RestoreService.RestoreResult> action,
            String title) {
        if (loading.get()) {
            return;
        }
        if (!reverify()) {
            return;
        }
        // R-P2-6 D2：再验证通过后立即捕获发起者身份，随恢复任务显式传递
        var actor = AppContext.current().services().securitySession().requireCurrent();
        loading.set(true);
        FxBackgroundTasks.submit(() -> action.apply(actor), result -> {
            loading.set(false);
            showRestartNotice(title, result.describe()
                    + "\n\n程序需要重新打开才能使用恢复后的数据。");
        }, error -> {
            loading.set(false);
            UiErrors.show(window(), error);
        });
    }

    /**
     * 恢复类操作完成后的提示：说明数据已就位，并<b>建议退出程序</b>。
     *
     * <p>不强制退出：用户可能还想看看日志、抄下文件名。但必须把"现在这个窗口里的数据是旧的"
     * 说清楚，否则他继续记账就会写进一个已经被替换掉的文件里。
     */
    private void showRestartNotice(String title, String message) {
        boolean exit = ConfirmDialogs.confirmDangerous(window(), title,
                message,
                "建议现在关闭程序（点「立即退出」会自动关闭）。", "立即退出");
        if (exit) {
            Platform.exit();
        }
    }

    private void openDirectory(java.nio.file.Path dir) {
        if (!OsIntegration.openDirectory(dir)) {
            ToastCenter.show("无法自动打开目录，路径为：" + dir);
        }
    }

    private void runAction(java.util.function.Function<com.billing.security.AccessContext, String> action) {
        if (loading.get()) {
            return;
        }
        if (!reverify()) {
            return;
        }
        // R-P2-6 D2：再验证通过后立即捕获发起者身份，随任务显式传递；
        // 后台出队时以该 actor 走服务层 authorize，不在后台重新读取当前身份。
        var actor = AppContext.current().services().securitySession().requireCurrent();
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

    private boolean reverify() {
        var services = AppContext.current().services();
        Optional<com.billing.security.AccessContext> verified = MemberLoginDialog.reverify(
                window(), services.securitySession().requireCurrent());
        if (verified.isEmpty()) return false;
        services.securitySession().adoptReverified(verified.get());
        return true;
    }
}

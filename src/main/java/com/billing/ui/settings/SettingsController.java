package com.billing.ui.settings;

import com.billing.ui.FxBackgroundTasks;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.domain.AuditLog;
import com.billing.domain.FamilyRole;
import com.billing.infra.Formatters;
import com.billing.infra.OsIntegration;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.UiErrors;
import com.billing.ui.shell.ThemeManager;
import com.billing.ui.security.MemberLoginDialog;
import java.util.List;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 设置页控制器（P-21）。
 *
 * <p>四个页签对应四类"偶尔才改一次、但改不了就一直别扭"的东西：显示、数据与备份、操作日志、关于。
 *
 * <p>主题与字号**改完立即生效**（不需要重启）：换主题就是替换样式表，
 * 改字号就是在根节点上覆盖基准字号。这两件事如果要求重启，用户就永远不会去调它们。
 */
public class SettingsController implements PageController {

    /** 日志页一次展示的行数（够看最近发生了什么，又不至于把界面拖慢）。 */
    private static final int LOG_LIMIT = 200;

    @FXML private VBox loadingOverlay;
    @FXML private Label summaryLabel;
    @FXML private Label shortcutLabel;
    @FXML private TabPane tabPane;
    @FXML private Tab tabDisplay;
    @FXML private Tab tabData;
    @FXML private Tab tabLogs;
    @FXML private Tab tabAbout;

    @FXML private ComboBox<String> themeBox;
    @FXML private ComboBox<String> fontScaleBox;

    @FXML private Label dataDirLabel;
    @FXML private Label backupDirLabel;
    @FXML private Label integrityLabel;
    @FXML private Label retentionLabel;
    @FXML private CheckBox dailyBackupCheck;
    @FXML private Button btnOpenDataDir;
    @FXML private Button btnOpenBackupDir;
    @FXML private Button btnRunCheck;

    @FXML private Button btnRefreshLogs;
    @FXML private TableView<LogRow> logTable;
    @FXML private TableColumn<LogRow, String> colLogTime;
    @FXML private TableColumn<LogRow, String> colLogAction;
    @FXML private TableColumn<LogRow, String> colLogTarget;
    @FXML private TableColumn<LogRow, String> colLogResult;
    @FXML private TableColumn<LogRow, String> colLogMessage;

    @FXML private Label aboutLabel;
    @FXML private Label dataLocationNotice;

    /** 操作日志的一行。 */
    public record LogRow(String timeText, String actionLabel, String targetText, String resultLabel,
                         String message) {
    }

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private boolean syncing;

    @FXML
    private void initialize() {
        AppContext context = AppContext.current();
        AppPaths paths = context.paths();

        summaryLabel.setText(AppVersion.describe());
        shortcutLabel.setText("""
                · Ctrl+K —— 命令面板（搜页面名或动作，回车直达）
                · Ctrl+N —— 记一笔（在任何页面都能用）
                · Enter —— 在对话框里触发默认按钮（危险操作的默认按钮是「取消」）
                · Esc —— 关闭当前对话框或命令面板
                · Tab —— 在表单里按视觉顺序移动到下一个字段
                说明：Billing 刻意不占用 Ctrl+F 等文本编辑常用键——在输入框里它们仍然是输入框的语义。""");

        themeBox.setItems(FXCollections.observableArrayList(
                ThemeManager.THEME_LIGHT, ThemeManager.THEME_DARK));
        themeBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(String id) {
                return id == null ? "" : ThemeManager.labelOf(id);
            }

            @Override
            public String fromString(String label) {
                return "深色".equals(label) ? ThemeManager.THEME_DARK : ThemeManager.THEME_LIGHT;
            }
        });
        fontScaleBox.setItems(FXCollections.observableArrayList(ThemeManager.FONT_SCALES));
        fontScaleBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(String scale) {
                return scale == null ? "" : ThemeManager.scaleLabel(Double.parseDouble(scale));
            }

            @Override
            public String fromString(String label) {
                return label == null ? "1.0" : label.replace("%", "");
            }
        });

        initLogTable();

        dataDirLabel.setText(paths.dataDir().toString());
        backupDirLabel.setText(paths.backupDir().toString());
        retentionLabel.setText(String.format(
                "备份策略：每日/启动备份保留 %d 份，操作前快照 %d 份，恢复前快照 %d 份；"
                        + "手工备份与升级前备份永不自动清理（可在「数据安全」页调整与清理）。",
                context.services().settings().getInt("backup.keep.auto", 30),
                context.services().settings().getInt("backup.keep.preop", 20),
                context.services().settings().getInt("backup.keep.prerestore", 10)));
        dailyBackupCheck.setSelected(context.services().settings()
                .getBoolean("backup.daily.enabled", true));

        aboutLabel.setText(String.format("""
                %s

                完全离线的家庭记账工具：所有数据都在这台电脑上，不联网、不上传、不需要账号。

                数据库结构版本：v%d
                数据目录：%s
                备份目录：%s
                日志目录：%s""",
                AppVersion.describe(), context.database().schemaVersion(),
                paths.dataDir(), paths.backupDir(), paths.logDir()));
        dataLocationNotice.setText(paths.fallbackUsed()
                ? "注意：程序目录不可写，数据当前保存在上面显示的回退位置（这是为了避免无法保存）。"
                : "数据保存在程序目录下的 data 子目录里，整体拷贝该目录即可换机。");

        themeBox.valueProperty().addListener((observable, was, now) -> {
            if (!syncing && now != null) {
                applyTheme(now);
            }
        });
        fontScaleBox.valueProperty().addListener((observable, was, now) -> {
            if (!syncing && now != null) {
                applyFontScale(now);
            }
        });
        dailyBackupCheck.selectedProperty().addListener((observable, was, now) -> {
            if (!syncing) {
                changeDailyBackup(was, now);
            }
        });

        btnOpenDataDir.setOnAction(event -> openDirectory(paths.dataDir()));
        btnOpenBackupDir.setOnAction(event -> openDirectory(paths.backupDir()));
        btnRunCheck.setOnAction(event -> runIntegrityCheck());
        btnRefreshLogs.setOnAction(event -> loadLogs());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            AppContext context = AppContext.current();
            syncing = true;
            try {
                themeBox.setValue(ThemeManager.normalizeTheme(
                        context.services().settings().getString("ui.theme", ThemeManager.THEME_LIGHT)));
                fontScaleBox.setValue(String.valueOf(ThemeManager.clampScale(
                        context.services().settings().getDouble("ui.font.scale", 1.0))));
                dailyBackupCheck.setSelected(context.services().settings()
                        .getBoolean("backup.daily.enabled", true));
                boolean admin = context.services().securitySession().requireCurrent().role()
                        == FamilyRole.ADMIN;
                dailyBackupCheck.setDisable(!admin);
                tabLogs.setDisable(!admin);
            } finally {
                syncing = false;
            }
            loadLogs();
            integrityLabel.setText("尚未检查");
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private void initLogTable() {
        ContentDrivenHeight.bindTable(logTable, 9);
        colLogTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().timeText()));
        colLogAction.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().actionLabel()));
        colLogTarget.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().targetText()));
        colLogResult.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().resultLabel()));
        colLogMessage.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().message()));
        logTable.setPlaceholder(EmptyState.forTable("settings", "还没有操作记录",
                "每一次增改、作废、导入、备份都会记在这里，包含改前与改后的内容。"));
    }

    /** 读操作日志（最近 {@value #LOG_LIMIT} 条，按时间倒序）。 */
    private void loadLogs() {
        try {
            var services = AppContext.current().services();
            if (services.securitySession().requireCurrent().role() != FamilyRole.ADMIN) {
                logTable.setItems(FXCollections.observableArrayList());
                return;
            }
            List<AuditLog> logs = services.privilegedOperations()
                    .auditLogs(services.securitySession().requireCurrent(), 1, LOG_LIMIT).items();
            logTable.setItems(FXCollections.observableArrayList(
                    logs.stream().map(SettingsController::toRow).toList()));
            ContentDrivenHeight.bindTable(logTable, 9);
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void changeDailyBackup(boolean previous, boolean enabled) {
        var services = AppContext.current().services();
        try {
            var verified = MemberLoginDialog.reverify(window(),
                    services.securitySession().requireCurrent());
            if (verified.isEmpty()) {
                restoreDailyBackupSelection(previous);
                return;
            }
            services.securitySession().adoptReverified(verified.get());
            services.privilegedOperations().setDailyBackupEnabled(
                    services.securitySession().requireCurrent(), enabled);
            ToastCenter.show(enabled ? "已开启每日自动备份" : "已关闭每日自动备份（仍可手动备份）");
        } catch (RuntimeException e) {
            restoreDailyBackupSelection(previous);
            UiErrors.show(window(), e);
        }
    }

    private void restoreDailyBackupSelection(boolean selected) {
        syncing = true;
        try {
            dailyBackupCheck.setSelected(selected);
        } finally {
            syncing = false;
        }
    }

    private void applyTheme(String themeId) {
        try {
            AppContext.current().services().settings()
                    .set("ui.theme", themeId, "STRING", "界面主题");
            ThemeManager.applyTheme(themeId);
            ToastCenter.show("主题已切换为「" + ThemeManager.labelOf(themeId) + "」");
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void applyFontScale(String scaleText) {
        try {
            double scale = ThemeManager.clampScale(Double.parseDouble(scaleText));
            AppContext.current().services().settings()
                    .set("ui.font.scale", String.valueOf(scale), "DECIMAL", "界面字号缩放");
            ThemeManager.applyFontScale(scale);
            ToastCenter.show("字号已调整为 " + ThemeManager.scaleLabel(scale));
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    /**
     * 立即体检：让用户不必去命令行也能确认"账本现在是健康的"。
     *
     * <p>体检在**后台线程**执行（完整体检要逐表逐页扫库，大账本上会把界面卡住数秒）。
     * {@code loading} 同时驱动遮罩与本页交互禁用，执行期间不能再次点击或触发其它查询。
     */
    private void runIntegrityCheck() {
        if (loading.get()) {
            return;
        }
        loading.set(true);
        integrityLabel.setText("体检中…（账本越大耗时越长，请稍候）");
        FxBackgroundTasks.submit(
            () -> AppContext.current().database().integrity().fullCheck(),
            report -> {
                loading.set(false);
                integrityLabel.setText(report.isHealthy()
                        ? "体检通过（未发现问题）"
                        : String.format("发现 %d 项需要关注：%s", report.issues().size(),
                                String.join("；", report.integrityMessages())));
                ToastCenter.show(report.isHealthy() ? "体检通过" : "体检发现问题，详情见上方说明");
            },
            error -> {
                loading.set(false);
                UiErrors.show(window(), error);
            });
    }

    private void openDirectory(java.nio.file.Path dir) {
        if (!OsIntegration.openDirectory(dir)) {
            ToastCenter.show("无法自动打开目录，路径为：" + dir);
        }
    }

    private static LogRow toRow(AuditLog log) {
        String target = log.targetType() == null ? "—"
                : log.targetType() + (log.targetId() == null ? "" : " #" + log.targetId());
        return new LogRow(Formatters.toDisplay(log.eventTime()),
                log.action() == null ? "—" : log.action().label(), target,
                log.result().label(),
                log.message() == null ? "" : log.message());
    }

    private Window window() {
        return tabPane.getScene() == null ? null : tabPane.getScene().getWindow();
    }
}

package com.billing.formal.isolated;

import com.billing.integration.contract.Contracts.AccessDeniedException;
import com.billing.integration.contract.Contracts.ReportDefinition;
import com.billing.integration.contract.Contracts.ReportReadPort;
import com.billing.integration.synthetic.ReportWorkspace;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * V4.0 现代数据集浏览工作台（开发/测试专用）：在隔离 SQLite 账套上，
 * 用 {@link ReportWorkspace} 浏览/筛选/分页/导出正式适配器返回的 19 个数据集。
 *
 * <p>只读；不包含业务写入；不直接访问数据库；权限由适配器边界执行。
 */
public final class DatasetBrowser extends BorderPane {
    private final ReportWorkspace workspace;
    private final List<ReportDefinition> available;
    private final ComboBox<ReportDefinition> dataset = new ComboBox<>();
    private final TextField search = new TextField();
    private final ComboBox<String> groupBy = new ComboBox<>();
    private final TableView<List<String>> table = new TableView<>();
    private final Label summary = new Label();
    private final Label totals = new Label();
    private final Label notice = new Label();
    private final Button previous = new Button("上一页");
    private final Button next = new Button("下一页");
    private final Button export = new Button("导出预览");
    private final Button exportFile = new Button("导出 CSV");
    private final java.nio.file.Path exportDir;
    private int page;

    public DatasetBrowser(ReportReadPort reports) {
        this(reports, null);
    }

    /**
     * @param exportDir 非空时显示“导出 CSV”，点击后直接写入该目录（不弹文件选择框，便于桌面/自动化）；
     *                  为空时只保留导出预览。
     */
    public DatasetBrowser(ReportReadPort reports, java.nio.file.Path exportDir) {
        this.exportDir = exportDir;
        this.workspace = new ReportWorkspace(reports);
        this.available = workspaceAvailable(reports);
        setPadding(new Insets(12));
        setTop(toolbar());
        setCenter(table);
        setBottom(footer());
        dataset.getSelectionModel().selectFirst();
        dataset.valueProperty().addListener((unused, before, after) -> {
            page = 0;
            refreshGroupOptions();
            render();
        });
        search.textProperty().addListener((unused, before, after) -> {
            page = 0;
            render();
        });
        groupBy.valueProperty().addListener((unused, before, after) -> {
            page = 0;
            render();
        });
        // 首次 selectFirst 发生在监听器注册之前，必须再刷新一次分组选项。
        refreshGroupOptions();
        previous.setOnAction(event -> {
            if (page > 0) {
                page--;
                render();
            }
        });
        next.setOnAction(event -> {
            page++;
            render();
        });
        export.setOnAction(event -> exportPreview());
        exportFile.setId("dataset-browser-export-file");
        exportFile.setOnAction(event -> exportToDirectory());
        exportFile.setVisible(exportDir != null);
        exportFile.setManaged(exportDir != null);
        render();
    }

    private static List<ReportDefinition> workspaceAvailable(ReportReadPort reports) {
        var result = new ArrayList<ReportDefinition>();
        for (var definition : reports.definitions()) {
            if (definition.availability() == com.billing.integration.contract.Contracts
                    .ReportAvailability.AVAILABLE) {
                result.add(definition);
            }
        }
        return List.copyOf(result);
    }

    private VBox toolbar() {
        dataset.setId("dataset-browser-dataset");
        dataset.getItems().setAll(available);
        dataset.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(ReportDefinition value) {
                return value == null ? "" : value.title();
            }
            @Override public ReportDefinition fromString(String text) { return null; }
        });
        search.setId("dataset-browser-search");
        search.setPromptText("搜索（首个文本字段包含）");
        groupBy.setId("dataset-browser-group");
        refreshGroupOptions();
        var row = new HBox(8, new Label("数据集"), dataset, search,
                new Label("分组"), groupBy);
        row.setPadding(new Insets(0, 0, 8, 0));
        var title = new Label("正式业务数据集");
        title.getStyleClass().add("page-title");
        notice.setId("dataset-browser-notice");
        return new VBox(6, title, row, notice);
    }

    private HBox footer() {
        summary.setId("dataset-browser-summary");
        totals.setId("dataset-browser-totals");
        previous.setId("dataset-browser-prev");
        next.setId("dataset-browser-next");
        export.setId("dataset-browser-export");
        var spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        var bar = new HBox(8, previous, next, spacer, totals, summary, export, exportFile);
        bar.setPadding(new Insets(8, 0, 0, 0));
        return bar;
    }

    private ReportWorkspace.Plan currentPlan() {
        var selected = dataset.getValue();
        if (selected == null) return null;
        var textField = selected.fields().stream().filter(field -> field.type().equals("TEXT"))
                .findFirst();
        var conditions = new ArrayList<ReportWorkspace.Condition>();
        if (!search.getText().isBlank() && textField.isPresent()) {
            conditions.add(new ReportWorkspace.Condition(textField.get().label(), "包含",
                    search.getText().strip()));
        }
        var fields = selected.fields().stream().map(field -> field.label()).toList();
        String group = groupBy.getValue();
        String groupLabel = group == null || "不分组".equals(group) ? "" : group;
        return new ReportWorkspace.Plan(selected.id(), fields, conditions, false, "", false,
                groupLabel, true, true, 50);
    }

    private void refreshGroupOptions() {
        var selected = dataset.getValue();
        var labels = new ArrayList<String>();
        labels.add("不分组");
        if (selected != null) {
            for (String key : selected.groupable()) {
                selected.fields().stream().filter(field -> field.key().equals(key))
                        .findFirst().ifPresent(field -> labels.add(field.label()));
            }
        }
        String previous = groupBy.getValue();
        groupBy.getItems().setAll(labels);
        groupBy.setValue(labels.contains(previous) ? previous : "不分组");
    }

    private void render() {
        var plan = currentPlan();
        if (plan == null) return;
        try {
            var preview = workspace.preview(plan, page);
            page = preview.page();
            table.getColumns().clear();
            var keys = preview.columnKeys();
            for (int index = 0; index < preview.columns().size(); index++) {
                int column = index;
                var tableColumn = new TableColumn<List<String>, String>(preview.columns().get(index));
                tableColumn.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                        data.getValue().get(column)));
                tableColumn.setPrefWidth(120);
                table.getColumns().add(tableColumn);
            }
            table.getItems().setAll(preview.pageRows());
            summary.setText("共 " + preview.matchedRows() + " 行 · 第 " + (preview.page() + 1)
                    + "/" + preview.pages() + " 页");
            totals.setText(totalText(preview.totals()));
            previous.setDisable(preview.page() <= 0);
            next.setDisable(preview.page() >= preview.pages() - 1);
            export.setDisable(false);
            notice.setText(preview.warnings().isEmpty() ? "" : String.join("；", preview.warnings()));
        } catch (AccessDeniedException denied) {
            table.getItems().clear();
            summary.setText("");
            totals.setText("");
            notice.setText("拒绝：" + denied.getMessage() + "（" + denied.code() + "）");
            export.setDisable(true);
        }
    }

    private String totalText(java.util.Map<String, BigDecimal> values) {
        if (values.isEmpty()) return "无可加总字段";
        var labels = dataset.getValue().fields().stream()
                .collect(java.util.stream.Collectors.toMap(field -> field.key(),
                        field -> field.label(), (left, right) -> left));
        var parts = new ArrayList<String>();
        values.forEach((key, value) -> parts.add(labels.getOrDefault(key, key) + " " + value.toPlainString()));
        return "全表合计 " + String.join(" / ", parts);
    }

    private void exportToDirectory() {
        var plan = currentPlan();
        if (plan == null) return;
        try {
            var csv = workspace.exportCsv(plan);
            java.nio.file.Files.createDirectories(exportDir);
            String name = dataset.getValue().id() + "-"
                    + java.time.LocalDateTime.now().format(
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv";
            var target = exportDir.resolve(name);
            byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            byte[] body = csv.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] all = new byte[bom.length + body.length];
            System.arraycopy(bom, 0, all, 0, bom.length);
            System.arraycopy(body, 0, all, bom.length, body.length);
            java.nio.file.Files.write(target, all);
            notice.setText("已导出 CSV：" + target.getFileName() + "（"
                    + csv.lines().count() + " 行）");
        } catch (AccessDeniedException denied) {
            notice.setText("导出被拒绝：" + denied.getMessage() + "（" + denied.code() + "）");
        } catch (java.io.IOException failure) {
            notice.setText("导出失败：" + failure.getMessage());
        }
    }

    private void exportPreview() {
        var plan = currentPlan();
        if (plan == null) return;
        try {
            var csv = workspace.exportCsv(plan);
            notice.setText("导出预览生成：" + csv.lines().count() + " 行（未写文件）");
        } catch (AccessDeniedException denied) {
            notice.setText("导出被拒绝：" + denied.getMessage() + "（" + denied.code() + "）");
        }
    }

    /** 供 Stage 验收读取当前表格行数（不暴露控件依赖）。 */
    public int visibleRowCount() {
        return table.getItems().size();
    }

    /** 当前可用数据集数量（应为 19）。 */
    public int datasetCount() {
        return available.size();
    }

    /** 可用数据集 ID（供逐集 GUI 验收）。 */
    public java.util.List<String> datasetIds() {
        return available.stream().map(ReportDefinition::id).toList();
    }

    /** 当前表格列数。 */
    public int columnCount() {
        return table.getColumns().size();
    }

    public String totalsText() {
        return totals.getText();
    }

    /** 重新执行当前数据集查询（用于业务变更后的刷新验收）。 */
    public void refresh() {
        render();
    }

    public String noticeText() {
        return notice.getText();
    }

    /** 供 Stage 验收读取当前数据集 ID。 */
    public String selectedDatasetId() {
        return dataset.getValue() == null ? "" : dataset.getValue().id();
    }

    /** 供 Stage 验收选择数据集。 */
    public void selectDataset(String reportId) {
        available.stream().filter(item -> item.id().equals(reportId)).findFirst()
                .ifPresent(item -> {
                    dataset.setValue(item);
                    page = 0;
                    render();
                });
    }

    /** 供 Stage 验收触发导出预览。 */
    public void exportNow() {
        exportPreview();
    }
}

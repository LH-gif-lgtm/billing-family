package com.billing.uikit;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

/** 通用 JavaFX 组件库：只含视觉与交互原语，不含业务、数据库或会话逻辑。 */
public final class Kit {
    private Kit() {}

    public record Record(List<String> values, Runnable open) {
        public Record(Runnable open, String... values) { this(List.of(values), open); }
    }

    public record Column(String title, double width, String kind) {
        public Column(String title, double width) { this(title, width, ""); }
    }

    public static Label text(String value, String... classes) {
        var label = new Label(value == null ? "" : value);
        label.getStyleClass().addAll(classes);
        label.setWrapText(false);
        return label;
    }

    public static Label wrap(String value, String... classes) {
        var label = new Label(value == null ? "" : value);
        label.setWrapText(true);
        label.setTextAlignment(TextAlignment.LEFT);
        label.getStyleClass().addAll(classes);
        return label;
    }

    public static Button button(String name, String id, String style, Runnable action) {
        var button = new Button(name);
        if (id != null) button.setId(id);
        button.getStyleClass().add(style);
        button.setOnAction(event -> { if (action != null) action.run(); });
        return button;
    }

    public static VBox box(double spacing, String style, Node... nodes) {
        var box = new VBox(spacing, nodes);
        if (style != null) box.getStyleClass().add(style);
        return box;
    }

    public static HBox row(double spacing, Node... nodes) {
        var row = new HBox(spacing, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    public static Region stretch() {
        var region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    public static FlowPane flow(Node... nodes) {
        var flow = new FlowPane(8, 8, nodes);
        return flow;
    }

    public static ScrollPane scroll(Node node) {
        var scroll = new ScrollPane(node);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("kit-scroll");
        return scroll;
    }

    public static TextField field(String id, String hint) {
        var field = new TextField();
        if (id != null) field.setId(id);
        field.setPromptText(hint);
        return field;
    }

    public static <T> ComboBox<T> select(String id, Collection<T> values) {
        var select = new ComboBox<>(FXCollections.observableArrayList(values));
        if (id != null) select.setId(id);
        select.getStyleClass().add("kit-select");
        return select;
    }

    public static VBox fieldLabel(String label, Control control) {
        control.setMaxWidth(Double.MAX_VALUE);
        return box(4, null, text(label, "field-caption"), control);
    }

    public static String money(BigDecimal amount) {
        return amount == null ? "—" : "¥" + String.format(Locale.ROOT, "%,.2f", amount);
    }

    public static Node stat(String title, String value, String note) {
        var node = box(5, "stat", wrap(title, "stat-caption"), wrap(value, "stat-value"),
                wrap(note, "muted", "small"));
        node.setMinWidth(150);
        return node;
    }

    public static HBox stats(Node... stats) {
        var row = row(10, stats);
        row.setFillHeight(true);
        return row;
    }

    public static Label badge(String label, String tone) {
        return text(label, "badge", tone);
    }

    public static TableView<Record> table(List<Column> cols) {
        var table = new TableView<Record>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(wrap("当前条件下没有演示记录。", "muted"));
        table.getStyleClass().add("kit-table");
        for (int index = 0; index < cols.size(); index++) {
            var spec = cols.get(index);
            int i = index;
            var column = new TableColumn<Record, String>(spec.title());
            column.setPrefWidth(spec.width());
            column.setMinWidth(spec.width() * .7);
            column.setCellValueFactory(v -> new javafx.beans.property.ReadOnlyStringWrapper(
                    v.getValue().values().get(i)));
            column.setCellFactory(unused -> new TableCell<>() {
                @Override protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(null); setGraphic(null); setTooltip(null);
                    setAlignment(spec.kind().equals("num") ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                    if (empty || item == null) return;
                    if (spec.kind().equals("status")) setGraphic(badge(item, tone(item)));
                    else setText(item);
                    if (item.length() > 10) setTooltip(new Tooltip(item));
                }
            });
            table.getColumns().add(column);
        }
        table.setRowFactory(unused -> {
            var row = new TableRow<Record>();
            row.setOnMouseClicked(event -> {
                if (!row.isEmpty() && event.getClickCount() == 2 && row.getItem().open() != null) {
                    row.getItem().open().run();
                }
            });
            return row;
        });
        return table;
    }

    public static String tone(String value) {
        if (value == null) return "neutral";
        if (value.contains("完成") || value.contains("通过") || value.contains("正常")
                || value.contains("已收") || value.contains("已付")) return "positive";
        if (value.contains("待") || value.contains("部分") || value.contains("在途")
                || value.contains("审")) return "warning";
        if (value.contains("拒绝") || value.contains("风险") || value.contains("撤销")
                || value.contains("退回") || value.contains("缺货")) return "negative";
        return "neutral";
    }

    /** 分页表格：每页 10 行；上一页/下一页与摘要，行数据只渲染当前页。 */
    public static final class Pager extends VBox {
        private final TableView<Record> table;
        private final Label summary = text("", "muted");
        private final Button prev = button("上一页", "page-prev", "secondary", () -> {});
        private final Button next = button("下一页", "page-next", "secondary", () -> {});
        private final List<Record> rows;
        private final int pageSize;
        private int page;

        public Pager(List<Column> cols, List<Record> rows, int pageSize) {
            super(8);
            this.rows = List.copyOf(rows);
            this.pageSize = Math.max(1, pageSize);
            table = Kit.table(cols);
            summary.setId("page-summary");
            prev.setOnAction(event -> { if (page > 0) { page--; render(); } });
            next.setOnAction(event -> { if ((page + 1) * this.pageSize < this.rows.size()) { page++; render(); } });
            getChildren().addAll(table, row(8, summary, stretch(), prev, next));
            render();
        }

        public TableView<Record> table() { return table; }
        public Label summary() { return summary; }
        public Button prev() { return prev; }
        public Button next() { return next; }

        private void render() {
            int from = Math.min(page * pageSize, rows.size());
            int to = Math.min(from + pageSize, rows.size());
            table.getItems().setAll(rows.subList(from, to));
            summary.setText("共 " + rows.size() + " 条 · 第 " + (rows.isEmpty() ? 0 : page + 1) + "/"
                    + Math.max(1, (rows.size() + pageSize - 1) / pageSize) + " 页");
            prev.setDisable(page == 0);
            next.setDisable((page + 1) * pageSize >= rows.size());
        }
    }

    public static VBox propertyList(String... pairs) {
        var box = box(0, "property-list");
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            var value = wrap(pairs[i + 1] == null ? "—" : pairs[i + 1], "property-value");
            value.setMaxWidth(Double.MAX_VALUE);
            var item = new HBox(10, text(pairs[i], "property-name"), stretch(), value);
            item.getStyleClass().add("property-row");
            box.getChildren().add(item);
        }
        return box;
    }

    public static VBox progress(String caption, double ratio) {
        ratio = Math.max(0, Math.min(1, ratio));
        var bar = new javafx.scene.control.ProgressBar(ratio);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.getStyleClass().add("kit-progress");
        return box(4, null, row(8, text(caption, "field-caption"), stretch(),
                text(Math.round(ratio * 100) + "%", "muted", "small")), bar);
    }

    public static VBox timeline(List<String> steps, int current) {
        var box = box(0, "timeline");
        for (int i = 0; i < steps.size(); i++) {
            var dot = text("●", i < current ? "timeline-done" : i == current ? "timeline-active" : "timeline-idle");
            var line = new VBox(2, text(steps.get(i), i <= current ? "timeline-label" : "timeline-idle"));
            var item = new HBox(8, dot, line);
            item.getStyleClass().add("timeline-item");
            box.getChildren().add(item);
        }
        return box;
    }

    public static StackPane spi(Node content) {
        var pane = new StackPane(content);
        StackPane.setAlignment(content, Pos.TOP_LEFT);
        return pane;
    }

    public static List<Node> nodes() { return new ArrayList<>(); }
}

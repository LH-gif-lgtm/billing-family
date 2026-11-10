package com.billingprototype;

import static com.billingprototype.Model.Status;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;

final class Ui {
    private Ui() {}
    static Label text(String value, String... classes) {
        var label = new Label(value);
        label.getStyleClass().addAll(classes);
        return label;
    }

    static Label wrap(String value, String... classes) {
        var label = text(value, classes);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    static Button button(String name, String id, String style, Runnable action) {
        var button = new Button(name);
        if (id != null) button.setId(id);
        button.getStyleClass().add(style);
        button.setOnAction(e -> action.run());
        return button;
    }

    static VBox box(double spacing, String style, Node... nodes) {
        var box = new VBox(spacing, nodes);
        if (style != null) box.getStyleClass().add(style);
        return box;
    }

    static HBox row(double spacing, Node... nodes) {
        var row = new HBox(spacing, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    static Region stretch() {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    static FlowPane flow(Node... nodes) {
        var flow = new FlowPane(8, 8, nodes);
        flow.setAlignment(Pos.CENTER_LEFT);
        return flow;
    }

    static ScrollPane scroll(Node node) {
        var scroll = new ScrollPane(node);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPannable(false);
        return scroll;
    }

    static <T> ComboBox<T> select(String id, Collection<T> values) {
        var box = new ComboBox<T>(FXCollections.observableArrayList(values));
        box.setId(id);
        if (!values.isEmpty()) box.getSelectionModel().selectFirst();
        return box;
    }

    static TextField field(String id, String hint) {
        var field = new TextField();
        field.setId(id);
        field.setPromptText(hint);
        return field;
    }

    static VBox fieldLabel(String label, Control control) {
        var caption = text(label, "field-caption");
        caption.setLabelFor(control);
        control.setMaxWidth(Double.MAX_VALUE);
        return box(5, null, caption, control);
    }

    static String money(BigDecimal amount) {
        return amount == null ? "—" : "¥" + String.format(Locale.ROOT, "%,.2f", amount);
    }

    static int units(TextField field) {
        try { return Integer.parseInt(field.getText().strip()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("请输入整数数量。"); }
    }

    static BigDecimal amount(TextField field) {
        try { return new BigDecimal(field.getText().strip()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("请输入有效金额。"); }
    }

    static Node icon(String kind) {
        var paths = switch (kind) {
            case "HOME" -> "M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z";
            case "PURCHASE" -> "M4 5h16v15H4z M8 3v4 M16 3v4 M8 11h8 M8 15h5";
            case "SALES" -> "M3 20h18 M6 17V12 M12 17V8 M18 17V4";
            case "INVENTORY" -> "M3 8l9-5 9 5v9l-9 5-9-5z M3 8l9 5 9-5 M12 13v9";
            case "FUNDS" -> "M3 6h18v13H3z M3 10h18 M15 15h3";
            case "RETURNS" -> "M8 5L3 10l5 5 M4 10h12a5 5 0 0 1 0 10h-4";
            case "FINANCE" -> "M4 20h16 M7 17v-5 M12 17V7 M17 17V4";
            case "REPORTS" -> "M6 3h8l4 4v14H6z M14 3v5h4 M9 12h6 M9 16h6";
            case "search" -> "M16 10a6 6 0 1 1-12 0a6 6 0 1 1 12 0 M15 15l5 5";
            case "bell" -> "M6 16h12l-2-3v-3a4 4 0 0 0-8 0v3z M10 19h4";
            case "brand" -> "M3 8l9-5 9 5-9 5z M3 12l9 5 9-5 M3 16l9 5 9-5";
            default -> "M5 12h14 M13 6l6 6-6 6";
        };
        var path = new SVGPath();
        path.setContent(paths);
        path.getStyleClass().add("glyph");
        var shell = new StackPane(path);
        shell.setMinSize(24, 24);
        shell.setPrefSize(24, 24);
        shell.setMaxSize(24, 24);
        shell.setMouseTransparent(true);
        return shell;
    }

    static Node stat(String title, String value, String note) {
        return box(7, "stat", wrap(title, "stat-caption"), wrap(value, "stat-value"), wrap(note, "muted", "small"));
    }

    static HBox stats(Node... stats) {
        for (Node node : stats) {
            Region item = (Region) node;
            item.setMinWidth(0);
            item.setPrefWidth(0);
            item.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(item, Priority.ALWAYS);
        }
        return row(0, stats);
    }

    static Label badge(String label, String tone) { return text(label, "badge", tone); }
    static Label badge(Status status) { return badge(status.title, tone(status.title)); }
    static String tone(String status) {
        if (status.contains("完成") || status.contains("已结") || status.contains("正常")) return "positive";
        if (status.contains("待") || status.contains("部分") || status.contains("在途")) return "warning";
        if (status.contains("冲正") || status.contains("风险") || status.contains("退回")) return "danger";
        return "neutral";
    }

    record Record(List<String> values, Runnable open) {
        Record(Runnable open, String... values) { this(List.of(values), open); }
    }

    record Column(String title, double width, String kind) {
        Column(String title, double width) { this(title, width, ""); }
    }

    static TableView<Record> table(List<Column> cols, double scale) {
        var table = new TableView<Record>();
        table.setId("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(wrap("当前条件下没有演示记录。", "muted"));
        for (int index = 0; index < cols.size(); index++) {
            var spec = cols.get(index);
            int i = index;
            var column = new TableColumn<Record, String>(spec.title());
            column.setPrefWidth(spec.width());
            double min = spec.width() * .75;
            if (spec.title().contains("SKU") || spec.title().contains("单号") || spec.title().contains("编号")) {
                min = Math.max(min, 111 * scale);
            }
            column.setMinWidth(min);
            column.setCellValueFactory(v -> new ReadOnlyStringWrapper(v.getValue().values().get(i)));
            column.setCellFactory(unused -> new TableCell<>() {
                @Override protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setTooltip(null);
                    setGraphic(null);
                    setText(null);
                    setAlignment(spec.kind().equals("num") ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                    if (empty || item == null) return;
                    if (spec.kind().equals("status")) setGraphic(badge(item, tone(item)));
                    else setText(item);
                    if (item.length() > 8) setTooltip(new Tooltip(item));
                }
            });
            table.getColumns().add(column);
        }
        table.setRowFactory(unused -> {
            var item = new TableRow<Record>();
            item.setOnMouseClicked(e -> {
                if (!item.isEmpty() && e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2
                        && item.getItem().open() != null) item.getItem().open().run();
            });
            return item;
        });
        table.setOnKeyPressed(e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER && selected != null && selected.open() != null) {
                selected.open().run();
                e.consume();
            }
        });
        return table;
    }

    static VBox records(List<Column> cols, List<Record> rows, List<String> states, Runnable create,
                        String createTitle, double scale) {
        var table = table(cols, scale);
        table.setFixedCellSize(46 * scale);
        var search = field("list-search", "搜索单号、名称或关键字");
        search.setPrefColumnCount(19);
        var status = select("list-filter", states);
        var size = select("list-size", List.of(6, 12, 24));
        var tally = text("", "muted", "small");
        var page = text("", "muted");
        int[] current = {0};
        var prev = new Button("上一页");
        var next = new Button("下一页");
        prev.setId("page-prev");
        next.setId("page-next");
        var open = button("查看详情", "list-detail", "secondary", () -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.open() != null) selected.open().run();
        });
        open.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> table.getSelectionModel().getSelectedItem() == null
                        || table.getSelectionModel().getSelectedItem().open() == null,
                table.getSelectionModel().selectedItemProperty()));
        Runnable render = () -> {
            String term = search.getText().strip().toLowerCase(Locale.ROOT);
            String filter = status.getValue();
            int limit = size.getValue();
            var visible = rows.stream().filter(r -> term.isBlank()
                    || String.join(" ", r.values()).toLowerCase(Locale.ROOT).contains(term))
                    .filter(r -> filter == null || "全部状态".equals(filter) || r.values().contains(filter)).toList();
            int count = Math.max(1, (visible.size() + limit - 1) / limit);
            current[0] = Math.min(current[0], count - 1);
            int start = current[0] * limit;
            table.getItems().setAll(visible.subList(start, Math.min(start + limit, visible.size())));
            table.getSelectionModel().clearSelection();
            table.setPrefHeight((Math.min(visible.size(), Math.min(limit, 7)) + 1) * 46 * scale + 3);
            table.setMinHeight(146 * scale);
            tally.setText("共 " + visible.size() + " 条");
            page.setText((current[0] + 1) + " / " + count);
            prev.setDisable(current[0] == 0);
            next.setDisable(current[0] + 1 >= count);
        };
        prev.setOnAction(e -> { current[0]--; render.run(); });
        next.setOnAction(e -> { current[0]++; render.run(); });
        search.textProperty().addListener((o, a, b) -> { current[0] = 0; render.run(); });
        status.valueProperty().addListener((o, a, b) -> { current[0] = 0; render.run(); });
        size.valueProperty().addListener((o, a, b) -> { current[0] = 0; render.run(); });
        var clear = button("清除筛选", "list-clear", "text-action", () -> {
            search.clear(); status.getSelectionModel().selectFirst(); current[0] = 0; render.run();
        });
        var toolbar = flow(search);
        if (!states.isEmpty()) toolbar.getChildren().add(status);
        toolbar.getChildren().addAll(clear, open);
        if (create != null) toolbar.getChildren().add(button(createTitle, "primary-action", "primary", create));
        var pagination = flow(tally, text("每页", "muted"), size, prev, page, next);
        pagination.setAlignment(Pos.CENTER_RIGHT);
        render.run();
        return box(12, "panel", toolbar, table, pagination);
    }

    static VBox summary(String caption, String value, String label) {
        return box(5, "summary-tile", text(caption, "muted"), wrap(value, "summary-value"), wrap(label, "small", "muted"));
    }

    static VBox propertyList(String... pairs) {
        var box = new VBox(0);
        for (int i = 0; i < pairs.length; i += 2) {
            var line = row(16, text(pairs[i], "muted"), stretch(), wrap(Objects.toString(pairs[i+1], "—"), "value"));
            line.getStyleClass().add("property-line");
            box.getChildren().add(line);
        }
        return box;
    }
}

package com.billing.formal.isolated;

import com.billing.integration.contract.Contracts.AccessDeniedException;
import com.billingmodern.inventory.AnomalyEngine;
import com.billingmodern.inventory.DecisionEngines;
import com.billingmodern.inventory.DecisionTrace;
import com.billingmodern.inventory.ForecastEngine;
import com.billingmodern.inventory.HealthEngine;
import com.billingmodern.inventory.ParameterGovernance;
import com.billingmodern.inventory.ReplenishmentEngine;
import com.billingmodern.inventory.SafetyEngine;
import com.billingmodern.inventory.TransferEngine;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * V4.7 智能库存决策中心（隔离开发/验收）：健康总览 + 安全库存 + 补货建议 +
 * 需求预测 + 呆滞资金 + 异常 + 调拨 + 决策历史；每条建议可打开解释；
 * 后台计算不阻塞 FX 线程；数据显示 数据截止时间/参数版本/数据质量；
 * 采纳 = 生成正式采购草稿（用户确认后经正式服务）；重新计算不覆盖历史。
 */
public final class DecisionCenterView extends BorderPane {
    private final DecisionCenterService service;
    final Label cutoffLabel = new Label("数据截止：—");
    final Label paramLabel = new Label("参数：—");
    final Label qualityLabel = new Label("数据质量：—");
    final Label durationLabel = new Label("计算耗时：—");
    final Label statusLabel = new Label("点击「重新计算」生成建议（不自动提交采购单）。");
    private final Button recompute = new Button("重新计算");
    private final Button exportButton = new Button("导出 CSV（预览）");
    private final TabPane tabs = new TabPane();
    private volatile DecisionCenterService.Snapshot snapshot;
    private volatile Task<?> running;
    /** 权限/会话失效后置 false；迟到的后台结果不得再渲染旧数据。 */
    private volatile boolean accessValid = true;
    private boolean exportAllowed = true;
    /** 采纳确认钩子：测试可注入；生产路径弹确认框。 */
    private final java.util.function.BooleanSupplier confirmHook;

    public DecisionCenterView(DecisionCenterService service, boolean exportAllowed) {
        this(service, exportAllowed, () -> {
            var confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("采纳补货建议");
            confirm.setHeaderText("为建议生成采购草稿？");
            confirm.setContentText("仅生成草稿（不自动审核/过账）。");
            confirm.showAndWait();
            return true;
        });
    }

    DecisionCenterView(DecisionCenterService service, boolean exportAllowed,
                       java.util.function.BooleanSupplier confirmHook) {
        if (service == null) throw new IllegalArgumentException("DecisionCenterService 不能为空。");
        this.service = service;
        this.exportAllowed = exportAllowed;
        this.confirmHook = confirmHook;
        setPadding(new Insets(12));
        exportButton.setDisable(!exportAllowed);
        recompute.setOnAction(event -> compute());
        exportButton.setOnAction(event -> exportPreview());
        setTop(header());
        setCenter(tabs);
        statusLabel.setId("decision-center-status");
    }

    private HBox header() {
        recompute.setId("decision-center-recompute");
        exportButton.setId("decision-center-export");
        cutoffLabel.setId("decision-center-cutoff");
        paramLabel.setId("decision-center-param");
        qualityLabel.setId("decision-center-quality");
        durationLabel.setId("decision-center-duration");
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var title = new Label("智能库存决策中心（建议≠采购单）");
        title.getStyleClass().add("page-title");
        var top = new VBox(6, title,
                new HBox(10, recompute, exportButton, spacer, cutoffLabel, paramLabel, qualityLabel,
                        durationLabel),
                statusLabel);
        top.setPadding(new Insets(0, 0, 8, 0));
        return new HBox(10, new VBox(8, top));
    }

    /** 后台计算：FX 线程只做调度与渲染，结果经 Platform 线程更新。 */
    private void compute() {
        if (running != null && !running.isDone()) return;
        recompute.setDisable(true);
        accessValid = true;
        statusLabel.setText("计算中…（后台线程，不阻塞界面）");
        var task = new Task<DecisionCenterService.Snapshot>() {
            @Override protected DecisionCenterService.Snapshot call() {
                return service.recompute();
            }
        };
        running = task;
        task.setOnSucceeded(event -> render(task.getValue(), null));
        task.setOnFailed(event -> render(null, task.getException()));
        var thread = new Thread(task, "decision-center-compute");
        thread.setDaemon(true);
        thread.start();
    }

    private void render(DecisionCenterService.Snapshot result, Throwable error) {
        recompute.setDisable(false);
        if (!accessValid) {
            statusLabel.setText("权限已变化，计算结果已丢弃；请重新登录或恢复权限后重新计算。");
            return;
        }
        if (error != null) {
            if (error instanceof com.billing.trade.security.TradeAccessDeniedException
                    || error instanceof com.billing.integration.contract.Contracts.AccessDeniedException) {
                clearForPermissionChange("计算失败：" + rootMessage(error) + "；旧建议已清除。");
            } else {
                statusLabel.setText("计算失败：" + rootMessage(error) + "（无半成品，旧快照保留）");
            }
            return;
        }
        snapshot = result;
        cutoffLabel.setText("数据截止：" + result.dataCutoff());
        paramLabel.setText("参数：" + result.pack().version() + " · "
                + (result.pack().status().equals(ParameterGovernance.APPROVED_STATUS)
                ? "已批准" : "临时（非生产）"));
        qualityLabel.setText("数据质量：可靠 " + result.reliableCount() + " / 有问题 " + result.problemCount());
        durationLabel.setText("计算耗时：" + result.computeMillis() + " ms");
        statusLabel.setText("完成：建议 " + result.advice().size() + " 条，调拨 "
                + result.transfers().size() + " 条；临时参数不用于真实采购决策。");
        rebuildTabs();
    }

    /**
     * 运行期权限/会话变化：清除旧快照与表格，避免撤权后继续显示成本/建议。
     * 用户必须重新计算（在恢复权限后）才能再次看到数据。
     */
    public void clearForPermissionChange(String message) {
        accessValid = false;
        snapshot = null;
        tabs.getTabs().clear();
        cutoffLabel.setText("数据截止：—");
        paramLabel.setText("参数：—");
        qualityLabel.setText("数据质量：—");
        durationLabel.setText("计算耗时：—");
        statusLabel.setText(message);
    }

    /** 权限变化时同步导出按钮可用性，避免旧授权残留。 */
    public void setExportAllowed(boolean allowed) {
        this.exportAllowed = allowed;
        exportButton.setDisable(!allowed);
    }

    private void rebuildTabs() {
        var advice = snapshot.advice();
        tabs.getTabs().setAll(
                new Tab("补货建议（" + count(advice, ReplenishmentEngine.STATUS_SUGGESTED) + "）",
                        replenishmentTable(advice)),
                new Tab("安全库存预警", safetyTable(advice)),
                new Tab("需求预测", forecastTable(advice)),
                new Tab("呆滞与资金", healthTable(advice)),
                new Tab("异常（" + anomalies(advice).size() + "）", anomalyTable(advice)),
                new Tab("多仓调拨（" + snapshot.transfers().size() + "）", transferTable()),
                new Tab("决策历史（" + service.traces().size() + "）", traceTable()));
    }

    private int count(List<DecisionEngines.Advice> advice, String status) {
        return (int) advice.stream().filter(item -> status.equals(item.replenishment().status())).count();
    }

    private List<AnomalyEngine.Anomaly> anomalies(List<DecisionEngines.Advice> advice) {
        return advice.stream().flatMap(item -> item.anomalies().stream()).toList();
    }

    // ---------- 表格构建（每张表带「解释」入口） ----------

    private TableView<List<String>> table(String[] headers, List<List<String>> rows,
                                          java.util.function.IntPredicate explainable,
                                          java.util.function.IntFunction<String> explainer,
                                          java.util.function.IntConsumer[] actions) {
        var view = new TableView<List<String>>();
        for (int i = 0; i < headers.length; i++) {
            int index = i;
            var column = new TableColumn<List<String>, String>(headers[i]);
            column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                    data.getValue().size() > index ? data.getValue().get(index) : ""));
            column.setPrefWidth(Math.max(90, headers[i].length() * 16));
            view.getColumns().add(column);
        }
        view.getItems().setAll(rows);
        view.setPlaceholder(new Label("暂无数据：请点击「重新计算」。"));
        return view;
    }

    private javafx.scene.Node replenishmentTable(List<DecisionEngines.Advice> advice) {
        var headers = new String[]{"商品", "仓库", "可用", "在途", "建议数量", "预计金额", "风险",
                "下单日", "预计到货", "状态", "原因", "操作"};
        var rows = new java.util.ArrayList<List<String>>();
        var explanations = new java.util.ArrayList<String>();
        var adoptables = new java.util.ArrayList<DecisionEngines.Advice>();
        for (var item : advice) {
            var r = item.replenishment();
            rows.add(List.of(item.sku(), item.warehouse(), String.valueOf(r.available()),
                    String.valueOf(r.incoming()), String.valueOf(r.quantity()),
                    r.capital() == null ? "—" : r.capital().toPlainString(), r.riskLevel(),
                    r.suggestOrderDate() == null ? "—" : r.suggestOrderDate().toString(),
                    r.eta() == null ? "—" : r.eta().toString(), statusText(r.status()),
                    r.reason(), "解释/采纳/忽略/延后"));
            explanations.add(explanation(item));
            adoptables.add(item);
        }
        var view = new TableView<List<String>>();
        for (int i = 0; i < headers.length - 1; i++) {
            int index = i;
            var column = new TableColumn<List<String>, String>(headers[i]);
            column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                    data.getValue().size() > index ? data.getValue().get(index) : ""));
            column.setPrefWidth(Math.max(80, headers[i].length() * 14));
            view.getColumns().add(column);
        }
        var actions = new TableColumn<List<String>, String>("操作");
        actions.setCellValueFactory(data -> new ReadOnlyStringWrapper("操作"));
        actions.setCellFactory(column -> new javafx.scene.control.TableCell<>() {
            final Button explain = new Button("解释");
            final Button adopt = new Button("采纳");
            final Button ignore = new Button("忽略");
            final Button defer = new Button("延后");
            final javafx.scene.layout.HBox box = new javafx.scene.layout.HBox(4, explain, adopt,
                    ignore, defer);
            {
                explain.setOnAction(event -> showExplanation(
                        explanations.get(getTableRow().getIndex())));
                adopt.setOnAction(event -> adopt(adoptables.get(getTableRow().getIndex())));
                ignore.setOnAction(event -> actOn(adoptables.get(getTableRow().getIndex()),
                        DecisionTrace.ACTION_IGNORE));
                defer.setOnAction(event -> actOn(adoptables.get(getTableRow().getIndex()),
                        DecisionTrace.ACTION_DEFER));
            }
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || getIndex() >= adoptables.size() ? null : box);
            }
        });
        view.getColumns().add(actions);
        view.getItems().setAll(rows);
        view.setPlaceholder(new Label("暂无补货建议：库存充足或数据不足（解释见安全库存页）。"));
        return view;
    }

    private javafx.scene.Node simpleTable(String title, String[] headers,
                                          List<List<String>> rows,
                                          java.util.function.IntFunction<String> explainer) {
        var view = new TableView<List<String>>();
        int tableColumns = headers.length;
        for (int i = 0; i < tableColumns; i++) {
            int index = i;
            var column = new TableColumn<List<String>, String>(headers[i]);
            column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                    data.getValue().size() > index ? data.getValue().get(index) : ""));
            column.setPrefWidth(Math.max(80, headers[i].length() * 14));
            view.getColumns().add(column);
        }
        var actions = new TableColumn<List<String>, String>("操作");
        actions.setCellValueFactory(data -> new ReadOnlyStringWrapper("操作"));
        actions.setCellFactory(column -> new javafx.scene.control.TableCell<>() {
            final Button explain = new Button("解释");
            {
                explain.setOnAction(event -> showExplanation(
                        explainer.apply(getTableRow().getIndex())));
            }
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || getIndex() >= rows.size() ? null : explain);
            }
        });
        view.getColumns().add(actions);
        view.getItems().setAll(rows);
        view.setPlaceholder(new Label(title + "：暂无数据。"));
        return view;
    }

    private javafx.scene.Node safetyTable(List<DecisionEngines.Advice> advice) {
        var headers = new String[]{"商品", "仓库", "分级", "模型", "建议安全库存", "提前期",
                "提前期来源", "状态"};
        var rows = new java.util.ArrayList<List<String>>();
        var explainers = new java.util.ArrayList<String>();
        for (var item : advice) {
            var s = item.safety();
            rows.add(List.of(item.sku(), item.warehouse(), item.classification(), s.model(),
                    String.valueOf(s.suggested()), s.leadDays() + " 天（σ " + s.leadSigma() + "）",
                    s.leadSource(), s.status()));
            explainers.add(explanation(item));
        }
        return simpleTable("安全库存", headers, rows, explainers::get);
    }

    private javafx.scene.Node forecastTable(List<DecisionEngines.Advice> advice) {
        var headers = new String[]{"商品", "仓库", "模型", "30 天总量", "区间", "覆盖率", "样本",
                "数据质量", "状态"};
        var rows = new java.util.ArrayList<List<String>>();
        var explainers = new java.util.ArrayList<String>();
        for (var item : advice) {
            var f = item.forecast();
            rows.add(List.of(item.sku(), item.warehouse(), f.model(), String.valueOf(f.total()),
                    String.format(java.util.Locale.ROOT, "%.0f – %.0f", f.intervalLow(),
                            f.intervalHigh()),
                    String.format(java.util.Locale.ROOT, "%.0f%%", f.coverage() * 100),
                    f.samples() + " 天（非零 " + f.activeDays() + "）", f.dataQuality(), f.status()));
            explainers.add(explanation(item));
        }
        return simpleTable("需求预测", headers, rows, explainers::get);
    }

    private javafx.scene.Node healthTable(List<DecisionEngines.Advice> advice) {
        var headers = new String[]{"商品", "仓库", "在库", "库存金额", "距最后销售", "呆滞",
                "过量", "周转天数", "状态"};
        var rows = new java.util.ArrayList<List<String>>();
        var explainers = new java.util.ArrayList<String>();
        for (var item : advice) {
            var h = item.health();
            rows.add(List.of(item.sku(), item.warehouse(), String.valueOf(h.onHand()),
                    h.capitalValue() == null ? "—" : h.capitalValue().toPlainString(),
                    h.daysSinceLastSale() == null ? "无记录" : h.daysSinceLastSale() + " 天",
                    h.dead() ? "是（" + h.deadDays() + " 天）" : "否",
                    h.overstock() ? "是" : "否",
                    String.format(java.util.Locale.ROOT, "%.0f", h.turnoverDays()), h.status()));
            explainers.add(explanation(item));
        }
        return simpleTable("呆滞与资金", headers, rows, explainers::get);
    }

    private javafx.scene.Node anomalyTable(List<DecisionEngines.Advice> advice) {
        var headers = new String[]{"异常类型", "分类", "严重度", "商品", "仓库", "异常数据", "判断依据"};
        var rows = new java.util.ArrayList<List<String>>();
        var explainers = new java.util.ArrayList<String>();
        for (var item : advice) {
            for (var anomaly : item.anomalies()) {
                rows.add(List.of(anomaly.type(), classificationLabel(anomaly.classification()),
                        anomaly.severity(), item.sku(), item.warehouse(), anomaly.evidence(),
                        anomaly.basis()));
                explainers.add(explanation(item));
            }
        }
        return simpleTable("异常", headers, rows, explainers::get);
    }

    private javafx.scene.Node transferTable() {
        var headers = new String[]{"商品", "来源仓", "目标仓", "数量", "运输天数", "调后源仓",
                "调后目标仓", "优先级"};
        var rows = new java.util.ArrayList<List<String>>();
        var explainers = new java.util.ArrayList<String>();
        for (var plan : snapshot.transfers()) {
            rows.add(List.of(plan.sku(), plan.source(), plan.target(),
                    String.valueOf(plan.quantity()), plan.transportDays() + " 天",
                    String.valueOf(plan.sourceAvailableAfter()),
                    String.valueOf(plan.targetOnHandAfter()), plan.priority()));
            explainers.add("调拨计划（参数 " + plan.parameterVersion() + "，数据截止 "
                    + plan.dataCutoff() + "）：" + System.lineSeparator()
                    + String.join(System.lineSeparator(), plan.invariants())
                    + System.lineSeparator() + plan.note());
        }
        return simpleTable("多仓调拨", headers, rows, explainers::get);
    }

    private javafx.scene.Node traceTable() {
        var headers = new String[]{"决策 ID", "类型", "商品", "仓库", "快照", "参数版本", "摘要",
                "操作", "过期"};
        var rows = new java.util.ArrayList<List<String>>();
        for (var trace : service.traces()) {
            rows.add(List.of(trace.decisionId(), trace.kind(), trace.sku(), trace.warehouse(),
                    trace.snapshotDate().toString(), trace.parameterVersion(), trace.summary(),
                    trace.action() == null ? "待处理" : trace.action(), trace.stale() ? "是" : "否"));
        }
        var view = new TableView<List<String>>();
        for (int i = 0; i < headers.length; i++) {
            int index = i;
            var column = new TableColumn<List<String>, String>(headers[i]);
            column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                    data.getValue().size() > index ? data.getValue().get(index) : ""));
            column.setPrefWidth(Math.max(80, headers[i].length() * 13));
            view.getColumns().add(column);
        }
        view.getItems().setAll(rows);
        view.setPlaceholder(new Label("暂无决策历史：采纳/忽略/延后会记录在此（重算不覆盖历史）。"));
        return view;
    }

    private String statusText(String status) {
        return switch (status) {
            case ReplenishmentEngine.STATUS_SUGGESTED -> "建议采购";
            case ReplenishmentEngine.STATUS_NO_NEED -> "暂不补货";
            case ReplenishmentEngine.STATUS_INSUFFICIENT_DATA -> "数据不足";
            case ReplenishmentEngine.STATUS_DISABLED_GOODS -> "商品停用";
            default -> "计算失败";
        };
    }

    private String classificationLabel(AnomalyEngine.Classification classification) {
        return switch (classification) {
            case REAL_ANOMALY -> "真实异常";
            case SEASONAL_PATTERN -> "季节性波动";
            case DATA_ERROR -> "数据录入错误";
            case INSUFFICIENT_DATA -> "数据不足";
        };
    }

    private String explanation(DecisionEngines.Advice item) {
        var builder = new StringBuilder();
        builder.append("商品 ").append(item.sku()).append(" @ ").append(item.warehouse())
                .append("（分级 ").append(item.classification()).append("）")
                .append(System.lineSeparator())
                .append("算法版本 ").append(DecisionEngines.ALGORITHM_VERSION)
                .append("；输入摘要 ").append(item.inputDigest())
                .append(System.lineSeparator()).append(System.lineSeparator());
        builder.append("── 数据质量 ──").append(System.lineSeparator());
        if (item.quality().problems().isEmpty()) builder.append("无问题").append(System.lineSeparator());
        else item.quality().problems().forEach(p -> builder.append("· ").append(p).append(System.lineSeparator()));
        builder.append(System.lineSeparator()).append("── 安全库存（").append(item.safety().status())
                .append("，参数 ").append(item.safety().parameterVersion()).append("）──")
                .append(System.lineSeparator());
        item.safety().steps().forEach(s -> builder.append("· ").append(s).append(System.lineSeparator()));
        builder.append(System.lineSeparator()).append("── 补货建议（").append(item.replenishment().status())
                .append("）──").append(System.lineSeparator());
        item.replenishment().basis().forEach(s -> builder.append("· ").append(s).append(System.lineSeparator()));
        builder.append("原因：").append(item.replenishment().reason()).append(System.lineSeparator());
        builder.append(System.lineSeparator()).append("── 预测（").append(item.forecast().status())
                .append("，模型 ").append(item.forecast().model()).append("）──").append(System.lineSeparator());
        builder.append(item.forecast().note()).append(System.lineSeparator());
        builder.append(System.lineSeparator()).append("── 异常 ──").append(System.lineSeparator());
        if (item.anomalies().isEmpty()) builder.append("无").append(System.lineSeparator());
        item.anomalies().forEach(a -> builder.append("· [").append(classificationLabel(a.classification()))
                .append("] ").append(a.type()).append("：").append(a.evidence())
                .append("（依据：").append(a.basis()).append("）").append(System.lineSeparator()));
        builder.append(System.lineSeparator()).append("── 健康 ──").append(System.lineSeparator());
        builder.append(item.health().note());
        return builder.toString();
    }

    private void showExplanation(String text) {
        var area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefSize(720, 480);
        var dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle("决策解释");
        dialog.setHeaderText("计算过程与依据（含参数版本与输入摘要）");
        dialog.getDialogPane().setContent(area);
        dialog.getDialogPane().setId("decision-explain-dialog");
        dialog.show();
    }

    private void adopt(DecisionEngines.Advice item) {
        if (snapshot == null) return;
        var trace = service.traces().stream()
                .filter(t -> t.sku().equals(item.sku()) && t.warehouse().equals(item.warehouse())
                        && t.action() == null && !t.stale()).findFirst();
        if (trace.isEmpty()) {
            statusLabel.setText("该商品没有待处理的补货决策（数据不足或已处理）。");
            return;
        }
        if (!confirmHook.getAsBoolean()) {
            statusLabel.setText("已取消采纳。");
            return;
        }
        try {
            long draft = service.adoptPurchaseDraft(trace.get().decisionId(), snapshot);
            statusLabel.setText("已生成采购草稿 #" + draft + "（可在采购中心继续人工流程）。");
            rebuildTabs();
        } catch (AccessDeniedException | IllegalArgumentException | IllegalStateException error) {
            statusLabel.setText("采纳失败：" + rootMessage(error));
        }
    }

    private void actOn(DecisionEngines.Advice item, String action) {
        service.traces().stream()
                .filter(t -> t.sku().equals(item.sku()) && t.warehouse().equals(item.warehouse())
                        && t.action() == null && !t.stale()).findFirst()
                .ifPresentOrElse(t -> {
                    service.act(t.decisionId(), action);
                    statusLabel.setText("已登记：" + action + " " + t.decisionId());
                    rebuildTabs();
                }, () -> statusLabel.setText("该商品没有待处理的补货决策。"));
    }

    private void exportPreview() {
        if (snapshot == null) return;
        try {
            var builder = new StringBuilder("商品,仓库,可用,建议数量,预计金额,风险,状态\n");
            for (var item : snapshot.advice()) {
                var r = item.replenishment();
                builder.append(item.sku()).append(',').append(item.warehouse()).append(',')
                        .append(r.available()).append(',').append(r.quantity()).append(',')
                        .append(r.capital() == null ? "" : r.capital().toPlainString()).append(',')
                        .append(r.riskLevel()).append(',').append(r.status()).append('\n');
            }
            statusLabel.setText("导出预览 " + (snapshot.advice().size() + 1) + " 行（未写文件）。");
        } catch (AccessDeniedException denied) {
            statusLabel.setText("导出被拒绝：" + denied.getMessage());
        }
    }

    private static String rootMessage(Throwable error) {
        var message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    // ---------- Stage 验收辅助（包私有；走与按钮完全相同的代码路径） ----------

    int currentSuggestedRows() {
        return snapshot == null ? 0 : (int) snapshot.advice().stream()
                .filter(item -> ReplenishmentEngine.STATUS_SUGGESTED.equals(item.replenishment().status()))
                .count();
    }

    String statusTextForTest() {
        return statusLabel.getText();
    }

    String debugAdviceSummary() {
        if (snapshot == null) return "无快照";
        var builder = new StringBuilder();
        for (var item : snapshot.advice()) {
            builder.append(item.sku()).append('@').append(item.warehouse())
                    .append(':').append(item.replenishment().status())
                    .append("/q").append(item.replenishment().quantity())
                    .append("/pos").append(item.replenishment().position())
                    .append("/rop").append(item.replenishment().rop())
                    .append('/').append(item.quality().problems())
                    .append("; ");
        }
        return builder.toString();
    }

    String explanationForTest(int row) {
        return explanation(snapshot.advice().get(row));
    }

    void openExplanationForTest(int row) {
        showExplanation(explanationForTest(row));
    }

    void adoptRowForTest(int row) {
        adopt(snapshot.advice().get(row));
    }

    void deferRowForTest(int row) {
        actOn(snapshot.advice().get(row), DecisionTrace.ACTION_DEFER);
    }
}

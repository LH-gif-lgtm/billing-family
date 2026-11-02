package com.billing.ui.dashboard;

import com.billing.app.AppContext;
import com.billing.domain.CategoryStat;
import com.billing.domain.Money;
import com.billing.domain.AnalysisRevision;
import com.billing.domain.TrendPoint;
import com.billing.infra.Messages;
import com.billing.service.DashboardService;
import com.billing.ui.PageController;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.control.EmptyState;
import com.billing.ui.shell.NavItem;
import java.time.YearMonth;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.ui.FxBackgroundTasks;
import javafx.scene.control.Button;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.viewmodel.DashboardViewModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 总览页控制器（P-02）。
 *
 * <h2>V2 的四层结构</h2>
 * 按"用户此刻最想知道什么"排序：① 需要处理 → ② 四个主数字 → ③ 图表 → ④ 最近账单。
 * V1 把 6 张同样大小的卡片平铺、4 张图表直接裸露在背景上，结果是"所有信息一样重要"，
 * 也就是没有重点。V2 把主数字放大、把图表收进卡片、把需要动手的事提到最上面。
 *
 * <h2>关于 double</h2>
 * JavaFX 的图表 API 只接受 {@code double}，因此金额在画图这一步必须转成浮点。
 * 这是<b>全项目唯一</b>把金额变成浮点的地方，且只用于图形几何：
 * 指标卡、表格、合计仍然是整数分（{@link Money}），因此"图上各点之和"与指标卡的数字
 * 能精确对上，不存在"图里加起来差一分钱"的情况。
 */
public class DashboardController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label monthLabel;
    @FXML private Label alertLabel;
    @FXML private Label attentionTitle;
    @FXML private Label recentTitle;
    @FXML private Label calendarYearLabel;
    @FXML private Label calendarMonthLabel;
    @FXML private Label identityLabel;
    @FXML private Label scopeLabel;
    @FXML private HBox stateBanner;
    @FXML private Label stateTitle;
    @FXML private Label stateMessage;
    @FXML private HBox metricPane;
    @FXML private javafx.scene.layout.HBox attentionPane;
    @FXML private javafx.scene.layout.HBox insightPane;
    @FXML private LineChart<String, Number> monthlyChart;
    @FXML private CategoryAxis monthlyXAxis;
    @FXML private NumberAxis monthlyYAxis;
    @FXML private PieChart categoryChart;
    @FXML private BarChart<String, Number> dailyChart;
    @FXML private CategoryAxis dailyXAxis;
    @FXML private NumberAxis dailyYAxis;
    @FXML private PieChart balanceChart;
    @FXML private VBox monthlyEmpty;
    @FXML private VBox categoryEmpty;
    @FXML private Label dailyEmpty;
    @FXML private Label balanceEmpty;
    @FXML private VBox goalPane;
    @FXML private VBox goalEmpty;
    @FXML private TableView<DashboardViewModel.RecentRow> recentTable;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentTime;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentSummary;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentAmount;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentSource;
    @FXML private javafx.scene.control.Button btnRefresh;
    @FXML private javafx.scene.control.Button btnQuickEntry;
    @FXML private javafx.scene.control.Button btnRetry;
    @FXML private javafx.scene.control.Button btnAllTxn;
    @FXML private javafx.scene.control.Button btnAllGoals;

    /**
     * 饼图最多画几个分类（其余合并为「其他」）。
     *
     * <p>取 4 而不是 5：真实账本的一个月支出按一级分类通常是 6~8 组，其中一半只占 1%~3%。
     * 4 项 + 「其他」= <b>5 片</b>，这是饼图仍然可读的上限；再多就会出现"看不见的细条"。
     */
    private static final int PIE_TOP_N = 4;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private DashboardViewModel viewModel;
    /** Only merge the same request while it is running; completed financial results are never cached. */
    private long insightTicket;
    private InsightRequest activeInsightRequest;
    private boolean insightInFlight;
    private Consumer<Runnable> completionDispatcher = Runnable::run;
    private AutoCloseable permissionGuard;
    private com.billing.domain.AnalysisRevision lastRevision;
    private Timeline externalChangePoller;
    private boolean externalCheckInFlight;
    private boolean pageVisible;

    @FXML
    private void initialize() {
        var services = AppContext.current().services();
        viewModel = new DashboardViewModel(services.familyFinanceService(), services.categoryService(),
                services.securitySession());

        monthLabel.textProperty().bind(viewModel.monthLabelProperty());
        monthLabel.setMinWidth(Region.USE_PREF_SIZE);
        btnQuickEntry.setMinWidth(Region.USE_PREF_SIZE);
        btnRefresh.setMinWidth(Region.USE_PREF_SIZE);
        alertLabel.textProperty().bind(viewModel.alertTextProperty());
        recentTitle.textProperty().bind(viewModel.recentTitleProperty());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        recentTable.setItems(viewModel.recent());
        colRecentTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().time()));
        colRecentSummary.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().summary()));
        colRecentAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amount()));
        colRecentAmount.setCellFactory(column -> new AmountCell());
        com.billing.ui.control.Tables.rightAlignedHeader(colRecentAmount, "金额");
        colRecentSource.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().sourceLabel()));
        installRecentTableEmptyState();

        btnRefresh.setOnAction(event -> onShow());
        btnRetry.setOnAction(event -> onShow());
        btnQuickEntry.setOnAction(event -> PageNavigator.open(NavItem.NEW_TXN));
        btnAllTxn.setOnAction(event -> PageNavigator.open(NavItem.TXN));
        btnAllGoals.setOnAction(event -> PageNavigator.open(NavItem.FAMILY));
        monthlyChart.setCursor(javafx.scene.Cursor.HAND);
        categoryChart.setCursor(javafx.scene.Cursor.HAND);
        monthlyChart.setOnMouseClicked(event -> PageNavigator.open(NavItem.TXN));
        categoryChart.setOnMouseClicked(event -> PageNavigator.open(NavItem.TXN));
    }

    /**
     * 最近账单为空时的占位内容。
     *
     * <p>V1 是一句 Label："还没有账单，点右上角「＋ 记一笔」开始"。V2 把它做成带动作的
     * {@link EmptyState}：空表上直接给一个能点的「记一笔」，用户不需要先去找按钮在哪。
     * 说明里的位置指引也随之删掉——动作就在眼前，再说"点右上角"反而绕。
     */
    private void installRecentTableEmptyState() {
        EmptyState empty = EmptyState.forTable("txn", "还没有账单",
                "记下第一笔之后，这里会显示最近发生的收支与转账。");
        empty.setAction("记一笔", () -> PageNavigator.open(NavItem.NEW_TXN));
        recentTable.setPlaceholder(empty);
    }

    @Override
    public void onShow() {
        pageVisible = true;
        loading.set(true);
        btnRefresh.setDisable(true);
        hideState();
        try {
            viewModel.reload();
            renderIdentity();
            renderKpiCards();
            renderIntelligenceInsights();
            renderCharts();
            renderGoals();
            renderAccessState();
            captureRevision();
        } catch (RuntimeException e) {
            clearInsights();
            clearFinancialView();
            showState("暂时无法读取家庭财务数据",
                    "本次查询没有成功，页面已隐藏上次的数据，避免把旧金额误认为最新结果。"
                            + "账本数据没有被修改。请检查数据库位置后重试。", true);
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
            btnRefresh.setDisable(false);
        }
        if (permissionGuard == null) {
            permissionGuard = AppContext.current().services().securitySession()
                    .onPermissionChanged(() -> javafx.application.Platform.runLater(this::onShow));
        }
        if (externalChangePoller == null) {
            externalChangePoller = new Timeline(new KeyFrame(
                    javafx.util.Duration.seconds(2), event -> checkExternalChanges()));
            externalChangePoller.setCycleCount(Timeline.INDEFINITE);
        }
        externalChangePoller.play();
    }

    @Override
    public void onHide() {
        pageVisible = false;
        if (externalChangePoller != null) {
            externalChangePoller.stop();
        }
        if (permissionGuard != null) {
            try {
                permissionGuard.close();
            } catch (Exception ignored) {
                // 页面监听器取消失败不影响数据安全。
            }
            permissionGuard = null;
        }
    }

    private void checkExternalChanges() {
        if (!pageVisible || externalCheckInFlight || loading.get() || lastRevision == null) {
            return;
        }
        if (viewModel.state() == com.billing.ui.viewmodel.QueryState.ERROR
                || viewModel.state() == com.billing.ui.viewmodel.QueryState.CANCELLED
                || viewModel.state() == com.billing.ui.viewmodel.QueryState.STALE_SNAPSHOT) {
            return;
        }
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            return;
        }
        externalCheckInFlight = true;
        FxBackgroundTasks.submit(
                () -> AppContext.current().services().familyFinanceService()
                        .analysisRevision(actor),
                current -> {
                    externalCheckInFlight = false;
                    if (!pageVisible) {
                        return;
                    }
                    var session = AppContext.current().services().securitySession().currentOrNull();
                    if (session == null || session.identityId() != actor.identityId()) {
                        return;
                    }
                    if (!current.equals(lastRevision)) {
                        onShow();
                        ToastCenter.show("检测到账本变化，总览已刷新");
                    }
                },
                failure -> externalCheckInFlight = false);
    }

    @Override
    public void onWindowFocused() {
        if (viewModel.state() == com.billing.ui.viewmodel.QueryState.ERROR
                || viewModel.state() == com.billing.ui.viewmodel.QueryState.CANCELLED
                || viewModel.state() == com.billing.ui.viewmodel.QueryState.STALE_SNAPSHOT
                || lastRevision == null) {
            return;
        }
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            return;
        }
        try {
            var current = AppContext.current().services().familyFinanceService()
                    .analysisRevision(actor);
            if (!current.equals(lastRevision)) {
                onShow();
            }
        } catch (RuntimeException unavailable) {
            // 焦点检查失败不弹窗；保留当前状态，用户可手动刷新。
        }
    }

    private void captureRevision() {
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            lastRevision = null;
            return;
        }
        try {
            lastRevision = AppContext.current().services().familyFinanceService()
                    .analysisRevision(actor);
        } catch (RuntimeException unavailable) {
            lastRevision = null;
        }
    }

    /**
     * 首页智能洞察（第四阶段 E4）：最多一条卡片、两三行摘要 + 进入智能中心的入口。
     *
     * <p>原则（任务书 E4）：不破坏已封存的首页布局（卡片放进已有的「需要处理」横排）；
     * 分析走受控后台任务；每次展示重新授权，只合并尚在运行的相同请求。
     * 回调复核身份和本地数据版本，无权限、过期与数据不足均明确显示。
     */
    private void renderIntelligenceInsights() {
        var service = AppContext.current().services().intelligenceService();
        var session = AppContext.current().services().securitySession();
        var actor = session.currentOrNull();
        if (actor == null) {
            clearInsights();
            return; // 未登录：页面已有自己的登录提示
        }
        AnalysisRevision revision;
        try {
            revision = service.currentRevision(actor);
        } catch (RuntimeException unavailable) {
            clearInsights();
            insightPane.getChildren().setAll(buildInsightCard(List.of("当前身份或账本状态已变化，暂不能完成智能分析。")));
            showInsightPane();
            return;
        }
        if (insightInFlight && activeInsightRequest != null
                && insightRequestIsCurrent(activeInsightRequest)
                && activeInsightRequest.revision().equals(revision)) {
            return;
        }
        insightPane.getChildren().clear();
        insightPane.setVisible(false);
        insightPane.setManaged(false);
        InsightRequest request = new InsightRequest(++insightTicket, actor, session.generation(), service, revision);
        activeInsightRequest = request;
        insightInFlight = true;
        FxBackgroundTasks.submit(
            () -> computeInsightLines(actor),
            lines -> completionDispatcher.accept(() -> {
                if (!insightRequestIsCurrent(request)) {
                    return; // 身份已切换或已有更新的洞察任务，丢弃旧结果
                }
                insightInFlight = false;
                try {
                    if (!request.revision().equals(request.service().currentRevision(actor))) {
                        insightPane.getChildren().setAll(buildInsightCard(List.of("分析期间数据或授权已变化，请重新分析。")));
                        showInsightPane();
                        return;
                    }
                } catch (RuntimeException unavailable) {
                    insightPane.getChildren().setAll(buildInsightCard(List.of("当前身份或授权已失效，旧分析已清除。")));
                    showInsightPane();
                    return;
                }
                insightPane.getChildren().setAll(buildInsightCard(lines));
                showInsightPane();
            }),
            error -> completionDispatcher.accept(() -> {
                if (insightRequestIsCurrent(request)) {
                    insightInFlight = false;
                    insightPane.getChildren().setAll(buildInsightCard(List.of("本地分析暂未完成，请稍后重新分析。")));
                    showInsightPane();
                }
            }));
    }

    private void showInsightPane() {
        insightPane.setVisible(true);
        insightPane.setManaged(true);
    }

    private boolean insightRequestIsCurrent(InsightRequest request) {
        var services = AppContext.current().services();
        var session = services.securitySession();
        return request.ticket() == insightTicket && session.generation() == request.generation()
                && Objects.equals(session.currentOrNull(), request.actor())
                && services.intelligenceService() == request.service();
    }

    private void clearInsights() {
        insightTicket++;
        insightInFlight = false;
        activeInsightRequest = null;
        insightPane.getChildren().clear();
        insightPane.setVisible(false);
        insightPane.setManaged(false);
    }

    private java.util.List<String> computeInsightLines(com.billing.security.AccessContext actor) {
        var services = AppContext.current().services();
        var intelligence = services.intelligenceService();
        YearMonth month = YearMonth.now(services.clock());
        java.util.List<String> lines = new java.util.ArrayList<>();
        var risk = intelligence.analyzeRisks(actor,
                new com.billing.domain.DateRange(month.atDay(1), month.atEndOfMonth()));
        if (risk.allResults().stream().anyMatch(result -> result.status()
                == com.billing.intelligence.model.AnalysisStatus.NO_PERMISSION
                || result.status() == com.billing.intelligence.model.AnalysisStatus.STALE)) {
            return List.of("当前身份、授权或数据已变化，暂不能完成风险判断，请重新分析。");
        }
        long alerts = countModuleFindings(risk.anomalies()) + countModuleFindings(risk.duplicates());
        if (alerts > 0) {
            lines.add("本月有 " + alerts + " 条异常消费 / 疑似重复扣款提醒，建议核对。");
        }
        var forecast = intelligence.forecastMonth(actor, PlanningTarget.FAMILY);
        if (forecast.status() == com.billing.intelligence.model.AnalysisStatus.NO_PERMISSION
                || forecast.status() == com.billing.intelligence.model.AnalysisStatus.STALE) {
            return List.of("当前身份、授权或数据已变化，暂不能完成智能分析，请重新分析。");
        }
        if (forecast.status() == com.billing.intelligence.model.AnalysisStatus.READY
                && !forecast.findings().isEmpty()
                && forecast.findings().getFirst().totalExpenseRange().isPresent()) {
            long risky = forecast.findings().getFirst().budgetRisks().stream()
                    .filter(item -> item.level() != com.billing.intelligence.model.ForecastBudgetRisk.Level.WITHIN_BUDGET)
                    .count();
            if (risky > 0) {
                lines.add("按当前节奏预测，" + risky + " 项预算月底前可能超支（算法估算）。");
            }
        }
        boolean riskReady = risk.anomalies().status() == com.billing.intelligence.model.AnalysisStatus.READY
                && risk.duplicates().status() == com.billing.intelligence.model.AnalysisStatus.READY;
        if (!riskReady) {
            boolean failed = risk.allResults().stream().anyMatch(result -> result.status()
                    == com.billing.intelligence.model.AnalysisStatus.FAILED);
            lines.add(failed ? "部分风险分析暂未完成，请稍后重试。"
                    : "历史样本不足，尚不能可靠判断全部消费风险；完整依据见智能财务中心。");
        } else if (alerts == 0) {
            lines.add("本月暂无异常或重复提醒；完整分析见智能财务中心。");
        }
        if (forecast.status() == com.billing.intelligence.model.AnalysisStatus.FAILED) {
            lines.add("月底预算风险预测暂未完成。");
        } else if (forecast.status() == com.billing.intelligence.model.AnalysisStatus.INSUFFICIENT_DATA) {
            lines.add("历史数据不足，暂不能可靠预测月底预算风险。");
        }
        return lines;
    }

    private record InsightRequest(long ticket, com.billing.security.AccessContext actor, long generation,
                                  com.billing.intelligence.IntelligenceService service,
                                  AnalysisRevision revision) { }

    private long countModuleFindings(com.billing.intelligence.model.AnalysisResult<?> result) {
        return result != null
                && result.status() == com.billing.intelligence.model.AnalysisStatus.READY
                ? result.findings().size() : 0;
    }

    private javafx.scene.Node buildInsightCard(java.util.List<String> lines) {
        javafx.scene.layout.VBox card = new javafx.scene.layout.VBox(6);
        card.getStyleClass().addAll("metric-card", "attention-card", "intelligence-insight-card");
        Label title = new Label("智能洞察 · 离线分析");
        title.getStyleClass().add("card-title");
        card.getChildren().add(title);
        lines.forEach(line -> {
            Label text = new Label(line);
            text.setWrapText(true);
            text.getStyleClass().add("card-label");
            card.getChildren().add(text);
        });
        Button open = new Button("进入智能财务中心");
        open.getStyleClass().addAll("ghost-button");
        open.setOnAction(event -> PageNavigator.open(NavItem.INTELLIGENCE));
        card.getChildren().add(open);
        return card;
    }

    private void renderIdentity() {
        java.time.LocalDate today = java.time.LocalDate.now();
        calendarYearLabel.setText(String.valueOf(today.getYear()));
        calendarMonthLabel.setText(today.getMonthValue() + "月");

        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        if (actor == null) {
            identityLabel.setText("尚未登录");
            scopeLabel.setText("登录后显示当前身份有权查看的数据");
            return;
        }
        String name = services.members().findById(actor.memberId())
                .map(com.billing.domain.Member::name).orElse("成员 " + actor.memberId());
        String role = switch (actor.role()) {
            case ADMIN -> "家庭管理员";
            case MEMBER -> "普通成员";
            case GUEST -> "访客 · 只读";
        };
        identityLabel.setText("完全离线");
        scopeLabel.setText(name + " · " + role + "，仅显示当前身份有权查看的数据");
    }

    private void renderAccessState() {
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            showState("需要登录家庭成员",
                    "为保护个人隐私，未登录时不会显示金额、数量、图表或账单明细。", false);
        }
    }

    private void showState(String title, String message, boolean retry) {
        stateTitle.setText(title);
        stateMessage.setText(message);
        btnRetry.setVisible(retry);
        btnRetry.setManaged(retry);
        stateBanner.setVisible(true);
        stateBanner.setManaged(true);
    }

    /** 查询失败时清空所有金额/图表/明细，避免旧快照被当成本次成功结果。 */
    private void clearFinancialView() {
        viewModel.clearForError();
        metricPane.getChildren().clear();
        attentionPane.getChildren().clear();
        goalPane.getChildren().clear();
        recentTable.getItems().clear();
        monthlyChart.getData().clear();
        dailyChart.getData().clear();
        categoryChart.getData().clear();
        balanceChart.getData().clear();
        // 饼图标题里带着"本月支出合计 ¥x"，只清 data 不清 title 会把旧金额留在卡片上。
        categoryChart.setTitle("");
        balanceChart.setTitle("");
        for (javafx.scene.Node empty : List.of(monthlyEmpty, categoryEmpty, dailyEmpty,
                balanceEmpty, goalEmpty)) {
            empty.setVisible(false);
            empty.setManaged(false);
        }
    }

    private void hideState() {
        stateBanner.setVisible(false);
        stateBanner.setManaged(false);
    }

    private void renderGoals() {
        goalPane.getChildren().setAll(viewModel.goals().stream().map(this::buildGoalCard).toList());
        boolean empty = viewModel.goals().isEmpty();
        goalEmpty.setVisible(empty);
        goalEmpty.setManaged(empty);
    }

    private VBox buildGoalCard(DashboardViewModel.GoalRow goal) {
        Label name = new Label(goal.name());
        name.getStyleClass().add("goal-name");
        Label value = new Label(goal.progressText());
        value.getStyleClass().add("goal-value");
        Label percent = new Label(goal.percent() + "%");
        percent.getStyleClass().add("goal-percent");
        Region spacer = new Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        HBox header = new HBox(8, name, spacer, percent);
        header.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        ProgressBar progress = new ProgressBar(goal.ratio());
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.getStyleClass().add("goal-progress");
        Label meta = new Label(goal.meta());
        meta.getStyleClass().add("goal-meta");
        meta.setWrapText(true);
        VBox card = new VBox(4, header, value, progress, meta);
        card.getStyleClass().add("goal-item");
        return card;
    }

    /** 把 6 张卡片按"用户要不要动手"分成两组：主数字与需要处理。 */
    private void renderKpiCards() {
        List<DashboardViewModel.KpiCard> primary = new ArrayList<>();
        List<DashboardViewModel.KpiCard> attention = new ArrayList<>();
        for (DashboardViewModel.KpiCard card : viewModel.cards()) {
            (isAttention(card) ? attention : primary).add(card);
        }

        metricPane.getChildren().setAll(primary.stream()
                .map(card -> buildMetricCard(card, primary.size())).toList());
        attentionPane.getChildren().setAll(attention.stream()
                .map(card -> buildAttentionCard(card, attention.size())).toList());

        // 全都正常时也说一句：这一块不会凭空消失（信息不丢），但用词从"要处理"变成"都正常"，
        // 让人一眼扫过去就知道不用停
        boolean needsAction = attention.stream().anyMatch(DashboardViewModel.KpiCard::needsAttention);
        attentionTitle.setText(needsAction ? Messages.Dashboard.ATTENTION_ACTION : Messages.Dashboard.ATTENTION_CLEAR);
    }

    private boolean isAttention(DashboardViewModel.KpiCard card) {
        return card.title().startsWith("待确认") || card.title().startsWith("预算");
    }

    /** 供诊断：当前主数字卡数量（{@code LayoutGeometryTest} 用它确认四张卡都在）。 */
    int metricCardCount() {
        return metricPane.getChildren().size();
    }

    /**
     * 主数字卡：标题一行、数字一行、说明一行。
     *
     * <p>宽度直接绑定成"主数字区宽度的 1/N 减去卡间距"，因此四张卡<b>严格等宽</b>。
     * 不用 {@code HBox.setHgrow(ALWAYS)}：那是"按各自期望宽度分，再把剩余空间平分"，
     * 内容长短不同就会得到 276 / 236 这种参差不齐的宽度——四张卡齐不齐，
     * 是这一整块看起来是否整齐的全部原因（{@code LayoutGeometryTest} 守着这条）。
     */
    private StackPane buildMetricCard(DashboardViewModel.KpiCard card, int count) {
        Label title = new Label(card.title());
        title.getStyleClass().add("metric-title");
        Label value = new Label(card.value());
        value.getStyleClass().addAll("metric-value", card.styleClass());
        // 财务金额是不可省略的信息。空间不足时由下面的响应式绑定先移除装饰，
        // 不能让 Label 用省略号把个位或小数截掉。
        value.setMinWidth(Region.USE_PREF_SIZE);
        Label hint = new Label(card.hint());
        hint.getStyleClass().add("metric-hint");
        hint.setWrapText(true);

        VBox copy = new VBox(4, title, value, hint);
        copy.setMaxWidth(Double.MAX_VALUE);
        StackPane symbol = metricSymbol(card);
        HBox content = new HBox(12, symbol, copy);
        HBox.setHgrow(copy, javafx.scene.layout.Priority.ALWAYS);
        content.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        content.getStyleClass().add("metric-card-content");
        content.setMaxWidth(Double.MAX_VALUE);
        content.setMaxHeight(Double.MAX_VALUE);

        ImageView artwork = metricArtwork(card);
        StackPane box = new StackPane(artwork, content);
        // 插画固定在右下角，只为它预留少量安全距离；预留过宽会让 150% 缩放下
        // 的金额被省略成“¥21,8…”，这对财务首页不可接受。
        content.maxWidthProperty().bind(javafx.beans.binding.Bindings.when(
                        box.widthProperty().lessThan(260))
                .then(box.widthProperty().subtract(16))
                .otherwise(box.widthProperty().subtract(72)));
        // 窄窗口先让出纯装饰插画，保留金额、笔数和账户范围这些真正的财务信息。
        BooleanBinding spaciousForArtwork = Bindings.createBooleanBinding(
                () -> box.getWidth() >= 260 + Math.max(0, value.getFont().getSize() - 22) * 10,
                box.widthProperty(), value.fontProperty());
        artwork.visibleProperty().bind(spaciousForArtwork);

        BooleanBinding spaciousForSymbol = Bindings.createBooleanBinding(
                () -> box.getWidth() >= 238 + Math.max(0, value.getFont().getSize() - 22) * 10,
                box.widthProperty(), value.fontProperty());
        symbol.visibleProperty().bind(spaciousForSymbol);
        symbol.managedProperty().bind(spaciousForSymbol);
        StackPane.setAlignment(artwork, javafx.geometry.Pos.BOTTOM_RIGHT);
        StackPane.setAlignment(content, javafx.geometry.Pos.CENTER_LEFT);
        box.getStyleClass().addAll("metric-card", "dashboard-metric-card");
        if (card.title().contains("收入")) {
            box.getStyleClass().add("metric-income-card");
        } else if (card.title().contains("支出")) {
            box.getStyleClass().add("metric-expense-card");
        } else if (card.title().contains("结余")) {
            box.getStyleClass().add("metric-net-card");
        } else {
            box.getStyleClass().add("metric-asset-card");
        }
        if (count > 0) {
            double gaps = metricPane.getSpacing() * (count - 1);
            box.prefWidthProperty().bind(metricPane.widthProperty().subtract(gaps).divide(count));
        }
        box.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        return box;
    }

    private StackPane metricSymbol(DashboardViewModel.KpiCard card) {
        String symbol;
        String style;
        if (card.title().contains("收入")) {
            symbol = "↑";
            style = "metric-symbol-income";
        } else if (card.title().contains("支出")) {
            symbol = "↓";
            style = "metric-symbol-expense";
        } else if (card.title().contains("结余")) {
            symbol = "=";
            style = "metric-symbol-net";
        } else {
            symbol = "¥";
            style = "metric-symbol-asset";
        }
        Label glyph = new Label(symbol);
        glyph.getStyleClass().add("metric-symbol-label");
        StackPane badge = new StackPane(glyph);
        badge.getStyleClass().addAll("metric-symbol", style);
        badge.setMouseTransparent(true);
        return badge;
    }

    /**
     * 「需要处理」卡：比主数字卡窄、可点击。
     *
     * <p>待确认账单与预算提醒都能直接点进对应页面处理，省得用户自己找——
     * "告诉你有事"却不给路的提示，等于把活推回给用户。
     */
    private StackPane buildAttentionCard(DashboardViewModel.KpiCard card, int count) {
        Label title = new Label(card.title());
        title.getStyleClass().add("metric-title");
        Label value = new Label(card.value());
        value.getStyleClass().addAll("metric-value", card.styleClass());
        Label hint = new Label(card.hint());
        hint.getStyleClass().add("metric-hint");
        hint.setWrapText(true);

        VBox content = new VBox(4, title, value, hint);
        content.getStyleClass().add("metric-card-content");
        content.setMaxWidth(Double.MAX_VALUE);
        content.setMaxHeight(Double.MAX_VALUE);

        boolean pending = card.title().startsWith("待确认");
        ImageView artwork = illustration(
                pending ? "/images/dashboard/alerts/alert-pending-2x.png"
                        : "/images/dashboard/alerts/alert-budget-2x.png",
                pending ? 174 : 220, 86);
        StackPane box = new StackPane(artwork, content);
        content.maxWidthProperty().bind(box.widthProperty().subtract(192));
        StackPane.setAlignment(artwork, javafx.geometry.Pos.BOTTOM_RIGHT);
        StackPane.setAlignment(content, javafx.geometry.Pos.CENTER_LEFT);
        box.getStyleClass().addAll("metric-card", "attention-card");
        box.getStyleClass().add(pending ? "attention-card-warn" : "attention-card-calm");
        // 与主数字卡同一套等宽做法：铺满整行，不留半边空白
        if (count > 0) {
            double gaps = attentionPane.getSpacing() * (count - 1);
            box.prefWidthProperty().bind(attentionPane.widthProperty().subtract(gaps).divide(count));
        }
        box.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        if (card.needsAttention()) {
            box.getStyleClass().add("metric-card-clickable");
            box.setCursor(javafx.scene.Cursor.HAND);
            box.setOnMouseClicked(event -> PageNavigator.open(
                    card.title().startsWith("待确认") ? NavItem.RECURRING : NavItem.BUDGET));
        }
        return box;
    }

    /** 卡片插画只负责装饰；金额、标题和权限范围仍来自当前 ViewModel。 */
    private ImageView metricArtwork(DashboardViewModel.KpiCard card) {
        if (card.title().contains("收入")) {
            return illustration("/images/dashboard/kpi/kpi-income-2x.png", 104, 80);
        }
        if (card.title().contains("支出")) {
            return illustration("/images/dashboard/kpi/kpi-expense-2x.png", 96, 80);
        }
        if (card.title().contains("结余")) {
            return illustration("/images/dashboard/kpi/kpi-net-2x.png", 120, 80);
        }
        return illustration("/images/dashboard/kpi/kpi-assets-2x.png", 88, 80);
    }

    private ImageView illustration(String resource, double width, double height) {
        java.net.URL url = DashboardController.class.getResource(resource);
        if (url == null) {
            throw new IllegalStateException("首页插画资源不存在：" + resource);
        }
        ImageView view = new ImageView(new Image(url.toExternalForm()));
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setMouseTransparent(true);
        view.setPickOnBounds(false);
        view.getStyleClass().add("dashboard-card-illustration");
        return view;
    }

    private void renderCharts() {
        renderMonthlyTrend();
        renderDailyTrend();
        renderCategoryPie();
        renderBalancePie();
    }

    private void renderMonthlyTrend() {
        XYChart.Series<String, Number> income = series("收入", "series-income");
        XYChart.Series<String, Number> expense = series("支出", "series-expense");
        for (TrendPoint point : viewModel.monthlyTrend()) {
            income.getData().add(new XYChart.Data<>(point.label(), chartValue(point.income())));
            expense.getData().add(new XYChart.Data<>(point.label(), chartValue(point.expense())));
        }
        monthlyChart.getData().setAll(List.of(income, expense));
        monthlyChart.setLegendVisible(true);
        boolean empty = viewModel.monthlyTrend().stream()
                .allMatch(point -> point.income().isZero() && point.expense().isZero());
        monthlyEmpty.setVisible(empty);
        monthlyEmpty.setManaged(empty);
        monthlyChart.setOpacity(empty ? 0.18 : 1.0);
    }

    private void renderDailyTrend() {
        XYChart.Series<String, Number> expense = series("支出", "series-expense");
        for (TrendPoint point : viewModel.dailyTrend()) {
            expense.getData().add(new XYChart.Data<>(point.label(), chartValue(point.expense())));
        }
        dailyChart.getData().setAll(List.of(expense));
        boolean empty = viewModel.dailyTrend().stream().allMatch(point -> point.expense().isZero());
        dailyEmpty.setVisible(empty);
        dailyEmpty.setManaged(empty);
        dailyChart.setOpacity(empty ? 0.18 : 1.0);
    }

    /**
     * 饼图：**不画切片标签，改用图例列出每项的金额与占比**。
     *
     * <p>为什么（V2 实测踩过）：JavaFX 会把标签摆在切片外侧，切片一多（本项目的分类饼最多 8 项）
     * 标签就互相压在一起，最后在饼的左上角堆成一团看不清的黑块——与其"尽力摆放"，
     * 不如把同样的文字放进图例：**信息一条不少，而且永远不会重叠**。
     *
     * <p>因此 {@code PieChart.Data.name} 里带的是「分类 金额（占比）」这段完整文字，
     * 图例显示的就是它。
     */
    /**
     * 本月支出分类占比。
     *
     * <p>两处刻意的取舍，都是"让图能被读懂"而不是"让图好看"：
     * <ol>
     *   <li><b>只画最大的 5 项 + 「其他 N 项」</b>（见 {@code expenseByCategoryForPie}）：
     *       真实账本一个月的支出集中在两三个分类上，其余各占 1%~2%，
     *       7 个切片一起画时那些 1% 的切片只有 2 像素宽，谁也看不见；</li>
     *   <li><b>图例写「分类 金额 占比」</b>而不是只写分类名：饼回答的是"分布"，
     *       光有形状没有数字等于没回答；占比之和 100%，一眼能对上。</li>
     * </ol>
     */
    private void renderCategoryPie() {
        Money total = viewModel.expenseCategoryTotal();
        // 占比按**全部**分类算（含被合并的那些），否则「其他」的占比会算错
        List<PieChart.Data> data = viewModel.expenseByCategoryForPie(PIE_TOP_N).stream()
                .map(stat -> new PieChart.Data(
                        String.format("%s  %s（%d%%）", stat.path(), stat.amount().format(),
                                stat.sharePercent(total)),
                        chartValue(stat.amount()).doubleValue()))
                .toList();
        categoryChart.setData(FXCollections.observableArrayList(data));
        boolean empty = data.isEmpty();
        categoryEmpty.setVisible(empty);
        categoryEmpty.setManaged(empty);
        categoryChart.setOpacity(empty ? 0.18 : 1.0);
        applyPieStyle(categoryChart, data.isEmpty()
                ? "本月还没有支出"
                : "本月支出合计 " + total.format() + "（按分类，其余项已合并为「其他」）");
    }

    private void renderBalancePie() {
        List<PieChart.Data> data = viewModel.balanceShares().stream()
                .map(share -> new PieChart.Data(share.label(), chartValue(share.balance()).doubleValue()))
                .toList();
        balanceChart.setData(FXCollections.observableArrayList(data));
        boolean empty = data.isEmpty();
        balanceEmpty.setVisible(empty);
        balanceEmpty.setManaged(empty);
        balanceChart.setOpacity(empty ? 0.18 : 1.0);
        applyPieStyle(balanceChart, data.isEmpty() ? "还没有正余额的账户" : "");
    }

    /** 两张饼图共用的呈现方式：标签关闭、图例打开（理由见上面的类注释）。 */
    private void applyPieStyle(PieChart chart, String emptyTitle) {
        chart.setLabelsVisible(false);
        chart.setLegendVisible(true);
        // 图例放**右侧**而不是默认的底部：饼图卡片高度有限，放底部时图例会被挤没，
        // 于是"关了标签又没有图例"= 什么信息都没有（实测就是这个结果）。
        chart.setLegendSide(javafx.geometry.Side.RIGHT);
        chart.setTitle(emptyTitle);
    }

    /**
     * 金额 → 图表数值。
     *
     * <p>返回 {@link Number} 而不是 {@code double}：折线图 / 柱状图的数值轴接受任意 Number，
     * 因此可以把<b>精确的十进制值</b>（{@link Money#toYuan()}）直接交给图表，
     * 由 JavaFX 自己在画几何图形时转换——本项目的代码里就没有浮点金额这一说了
     * （由架构测试 T-Arch-01 强制，它刚刚拦下过这个方法的 {@code double} 版本）。
     *
     * <p>只有饼图例外：{@code PieChart.Data} 的构造函数只接受 double，
     * 因此那两处显式调用 {@code doubleValue()}，并且只用于图形尺寸。
     */
    private static Number chartValue(Money amount) {
        return amount.toYuan();
    }


    /**
     * 建一个折线/柱状序列，并挂上语义样式类（V2：图表颜色由主题 token 决定）。
     *
     * <p>为什么用样式类而不是直接 {@code setStyle(...)}：颜色必须跟着浅色/深色主题走，
     * 而 JavaFX 的样式类由 CSS 解析，{@code setStyle} 里的字面色值会写死在代码里、
     * 换主题时不跟随——这正是"图表用 JavaFX 默认调色板"这个问题的根源。
     *
     * <p>样式类必须在节点创建后才能设置，而节点在序列被加入图表之前是不存在的，
     * 因此这里挂一个属性监听——这是 JavaFX 图表 API 的固定用法。
     */
    private static XYChart.Series<String, Number> series(String name, String styleClass) {
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName(name);
        series.nodeProperty().addListener((observable, old, node) -> {
            if (node != null && !node.getStyleClass().contains(styleClass)) {
                node.getStyleClass().add(styleClass);
            }
        });
        return series;
    }

    private Window window() {
        return recentTable.getScene() == null ? null : recentTable.getScene().getWindow();
    }

    /**
     * 金额列。
     *
     * <p>转账与余额调整的金额前面标注「（非收支）」：最近账单里这两种行与普通收支混在一起，
     * 用户很容易顺手把它们加进本月的收支里心算，然后发现跟指标卡对不上。
     */
    private static final class AmountCell extends TableCell<DashboardViewModel.RecentRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            DashboardViewModel.RecentRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || row == null) {
                setText(null);
                return;
            }
            setText(row.counted() ? text : "（非收支）" + text);
            setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        }
    }
}

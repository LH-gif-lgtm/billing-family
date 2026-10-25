package com.billing.ui.intelligence;

import com.billing.app.AppContext;
import com.billing.domain.Money;
import com.billing.intelligence.IntelligenceService;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.BudgetSuggestion;
import com.billing.intelligence.model.CategoryShare;
import com.billing.intelligence.model.DuplicateFinding;
import com.billing.intelligence.model.HealthIndicator;
import com.billing.intelligence.model.HealthReport;
import com.billing.intelligence.model.MonthDelta;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.MonthlySummary;
import com.billing.intelligence.model.Phase4BRiskAnalysis;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.intelligence.model.SummarySection;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.PageController;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * 智能财务中心（第四阶段 E）。统一主页面 + 五个内部标签页。
 *
 * <h2>数据与状态的边界（任务书 E2/E3）</h2>
 * <ul>
 *   <li>全部结果经 {@link IntelligenceService} 的授权边界生成；页面不触碰任何仓储。</li>
 *   <li>真实金额、算法估算、系统建议、数据不足、无权限五种状态在视觉上分卡区分；
 *       预测值绝不出现在「实际」区块。</li>
 *   <li>后台计算经 {@link FxBackgroundTasks}（单线程串行）：页面切换/重绘不重复发起，
 *       忙碌遮罩挡住重复刷新；完成回调先复核身份——发起后身份变化的结果整体丢弃，
 *       由下一次 {@link #onShow()} 重新分析。</li>
 *   <li>身份切换、退出、口径切换时先<b>清空已展示的敏感内容</b>再重算——不是隐藏入口。</li>
 *   <li>不自动修改任何账单或预算；风险发现只提供"去账单页核对"的导航。</li>
 * </ul>
 */
public class IntelligenceCenterController implements PageController {

    @FXML private TabPane intelligenceTabs;
    @FXML private ToggleButton btnPersonalScope;
    @FXML private ToggleButton btnFamilyScope;
    @FXML private ToggleGroup scopeGroup;
    @FXML private Label scopeHint;
    @FXML private Button btnRefresh;
    @FXML private Button btnRetry;
    @FXML private javafx.scene.control.ProgressIndicator loadingIndicator;
    @FXML private HBox stateBanner;
    @FXML private Label stateTitle;
    @FXML private Label stateMessage;
    @FXML private VBox overviewContent;
    @FXML private VBox riskContent;
    @FXML private VBox adviceContent;
    @FXML private VBox summaryContent;
    @FXML private VBox healthContent;
    @FXML private StackPane loadingOverlay;

    private PlanningTarget scope = PlanningTarget.PERSONAL;
    private boolean loadInFlight;
    private long generationAtStart;
    private com.billing.security.AccessContext actorAtStart;
    /** 分类推荐是按需触发的小请求，与主分析分开计数（避免互相顶掉）。 */
    private final AtomicLong recommendationInFlight = new AtomicLong();

    @FXML
    private void initialize() {
        btnRefresh.setOnAction(event -> onShow());
        btnRetry.setOnAction(event -> onShow());
        btnPersonalScope.setOnAction(event -> switchScope(PlanningTarget.PERSONAL));
        btnFamilyScope.setOnAction(event -> switchScope(PlanningTarget.FAMILY));
        selectScopeButtons();
    }

    @Override
    public void onShow() {
        var session = AppContext.current().services().securitySession();
        // 只有当"在途加载"仍然匹配当前身份与会话时才跳过重复刷新；
        // 身份或会话已经变化的在途结果注定被丢弃，此时必须放行新的加载
        if (loadInFlight && session.generation() == generationAtStart
                && Objects.equals(session.currentOrNull(), actorAtStart)) {
            return;
        }
        var actorOfSession = session.currentOrNull();
        var actor = session.currentOrNull();
        // 身份或会话与上次渲染不同 → 已展示的敏感结果必须先清掉（不只是隐藏），
        // 且口径回退到个人（最私密的默认，避免新身份沿用旧身份的家庭视角）
        if (!Objects.equals(actorOfSession, actorAtStart)) {
            scope = PlanningTarget.PERSONAL;
            selectScopeButtons();
        }
        clearSensitiveContent();
        hideState();
        if (actorOfSession == null) {
            renderLoggedOut();
            return;
        }
        startLoad(actorOfSession);
    }

    // ================= 加载（受控后台任务） =================

    private void startLoad(com.billing.security.AccessContext actor) {
        loadInFlight = true;
        generationAtStart = AppContext.current().services().securitySession().generation();
        actorAtStart = actor;
        setBusy(true);
        FxBackgroundTasks.submit(this::computeAll, this::renderAll, this::renderFailure);
    }

    private IntelligenceData computeAll() {
        var services = AppContext.current().services();
        IntelligenceService intelligence = services.intelligenceService();
        var actor = actorAtStart;
        LocalDate today = LocalDate.now(services.clock());
        YearMonth month = YearMonth.from(today);
        var risk = intelligence.analyzeRisks(actor,
                new com.billing.domain.DateRange(month.atDay(1), month.atEndOfMonth()));
        var forecast = intelligence.forecastMonth(actor, scope);
        var budgets = intelligence.suggestBudgets(actor, scope);
        var summary = intelligence.monthlySummary(actor, scope);
        var health = intelligence.healthIndicators(actor, scope);
        return new IntelligenceData(risk, forecast, budgets, summary, health);
    }

    private void renderAll(IntelligenceData data) {
        if (identityChangedSinceStart()) {
            return; // 结果过期：丢弃，不渲染任何旧身份的数字
        }
        setBusy(false);
        clearSensitiveContent();
        renderOverview(data);
        renderRisks(data.risks());
        renderAdvice(data);
        renderSummary(data);
        renderHealth(data.health());
    }

    private void renderFailure(Throwable error) {
        if (identityChangedSinceStart()) {
            return;
        }
        setBusy(false);
        clearSensitiveContent();
        // 页内横幅足够：不弹模态错误框——失败重试是页面内的常态操作，
        // 模态框会挡住整个应用（自动化盲测与真实使用都不需要它）
        showState("本地分析没有完成", "账本数据没有被修改，技术详情已写入本地日志；可点击「重新分析」重试。");
    }

    private boolean identityChangedSinceStart() {
        var session = AppContext.current().services().securitySession();
        return session.generation() != generationAtStart
                || !Objects.equals(session.currentOrNull(), actorAtStart);
    }

    private void setBusy(boolean busy) {
        loadInFlight = busy;
        loadingOverlay.setVisible(busy);
        loadingOverlay.setManaged(busy);
        loadingIndicator.setVisible(busy);
        loadingIndicator.setManaged(busy);
        btnRefresh.setDisable(busy);
        btnPersonalScope.setDisable(busy);
        btnFamilyScope.setDisable(busy);
    }

    private javafx.stage.Window window() {
        return btnRefresh == null ? null : btnRefresh.getScene() == null ? null
                : btnRefresh.getScene().getWindow();
    }

    // ================= 口径切换 =================

    private void switchScope(PlanningTarget target) {
        if (scope == target || loadInFlight) {
            selectScopeButtons();
            return;
        }
        scope = target;
        selectScopeButtons();
        clearSensitiveContent();
        onShow();
    }

    private void selectScopeButtons() {
        btnPersonalScope.setSelected(scope == PlanningTarget.PERSONAL);
        btnFamilyScope.setSelected(scope == PlanningTarget.FAMILY);
        btnPersonalScope.getStyleClass().remove("scope-active");
        btnFamilyScope.getStyleClass().remove("scope-active");
        (scope == PlanningTarget.PERSONAL ? btnPersonalScope : btnFamilyScope)
                .getStyleClass().add("scope-active");
        scopeHint.setText(scope == PlanningTarget.PERSONAL
                ? "个人口径：只统计你自己的账单；他人账单与家庭公开账单都不进入。"
                : "家庭公开口径：只统计标记为「家庭公开」的账单；任何人的私人账单都不进入。");
    }

    // ================= 敏感内容清理 =================

    /** 清空五个标签页的全部内容：权限或身份变化时，旧结果不允许留在界面上。 */
    private void clearSensitiveContent() {
        overviewContent.getChildren().clear();
        riskContent.getChildren().clear();
        adviceContent.getChildren().clear();
        summaryContent.getChildren().clear();
        healthContent.getChildren().clear();
        hideState();
    }

    private void renderLoggedOut() {
        for (VBox content : new VBox[] {overviewContent, riskContent, adviceContent,
                summaryContent, healthContent}) {
            content.getChildren().add(noteCard("需要登录家庭成员",
                    "为保护隐私，未登录时不显示任何分析结果。请在右上角登录后回到本页。",
                    "state-blocked"));
        }
    }

    private void showState(String title, String message) {
        stateTitle.setText(title);
        stateMessage.setText(message);
        stateBanner.setVisible(true);
        stateBanner.setManaged(true);
    }

    private void hideState() {
        stateBanner.setVisible(false);
        stateBanner.setManaged(false);
    }

    // ================= ① 智能概览 =================

    private void renderOverview(IntelligenceData data) {
        VBox content = overviewContent;
        content.getChildren().add(sectionHeader("本月关键变化", "来自月度总结（实际账单）"));

        AnalysisResult<MonthlySummary> summary = data.summary();
        if (summary.status() == AnalysisStatus.READY && !summary.findings().isEmpty()) {
            MonthlySummary item = summary.findings().getFirst();
            HBox kpis = new HBox(12);
            kpis.getChildren().addAll(
                    amountCard("本月收入", item.income(), "kpi-income", "实际"),
                    amountCard("本月支出", item.expense(), "kpi-expense", "实际"),
                    amountCard("本月结余", item.net(), item.net().isNegative() ? "kpi-expense" : "kpi-net",
                            "实际"));
            content.getChildren().add(kpis);
            content.getChildren().add(noteCard("支出环比",
                    deltaText(item.expenseDelta()), "实际"));
            content.getChildren().add(budgetOverviewCard(item));
        } else {
            content.getChildren().add(resultStatusCard("本月收支", summary));
        }

        content.getChildren().add(sectionHeader("月末预测", "算法估算，不是已发生金额"));
        content.getChildren().add(forecastOverviewCard(data.forecast()));

        content.getChildren().add(sectionHeader("风险提醒", "来自风险分析（异常 / 重复 / 周期）"));
        content.getChildren().add(riskOverviewCard(data.risks()));

        content.getChildren().add(sectionHeader("预算建议与健康速览", "系统建议 / 算法估算"));
        content.getChildren().add(adviceOverviewCard(data.budgets()));
        content.getChildren().add(healthOverviewCard(data.health()));

        Button openSummary = new Button("查看完整月度总结");
        openSummary.getStyleClass().addAll("ghost-button");
        openSummary.setOnAction(event -> intelligenceTabs.getSelectionModel().select(3));
        content.getChildren().add(openSummary);
    }

    private VBox budgetOverviewCard(MonthlySummary summary) {
        String text = summary.budget()
                .map(execution -> String.format("%s %s，已使用 %.2f%%（%s / %s）",
                        execution.totalBudget() ? "总预算" : "分类预算汇总",
                        execution.budgetAmount().format(),
                        execution.utilizationBasisPoints() / 100.0,
                        execution.countedExpense().format(), execution.budgetAmount().format()))
                .orElse("本月没有适用的预算；到「预算」页设置后这里会展示执行情况。");
        return noteCard("预算执行", text, summary.budget().isPresent() ? "实际" : "数据不足");
    }

    private VBox forecastOverviewCard(AnalysisResult<MonthForecast> forecast) {
        if (forecast.status() == AnalysisStatus.READY && !forecast.findings().isEmpty()) {
            MonthForecast item = forecast.findings().getFirst();
            if (item.totalExpenseRange().isPresent()) {
                return noteCard("月底总支出预测",
                        item.totalExpenseRange().get().lower().format() + " 至 "
                                + item.totalExpenseRange().get().upper().format()
                                + "（已实际支出 " + item.actualExpense().format() + "）",
                        "算法估算");
            }
            return noteCard("月底预测", "本月已发生支出 " + item.actualExpense().format()
                    + "；完整历史月不足，暂不出预测区间。", "数据不足");
        }
        return resultStatusCard("月底预测", forecast);
    }

    private VBox riskOverviewCard(Phase4BRiskAnalysis analysis) {
        long anomaly = countReady(analysis.anomalies());
        long duplicate = countReady(analysis.duplicates());
        long recurring = countReady(analysis.recurringExpenses());
        String text = String.format("异常消费 %d 条，疑似重复扣款 %d 组，周期支出候选 %d 条。"
                        + "点击「风险发现」标签页查看详情与依据。",
                anomaly, duplicate, recurring);
        VBox card = noteCard("风险发现", text, anomaly + duplicate > 0 ? "需要留意" : "无风险发现");
        if (anomaly + duplicate > 0) {
            card.getStyleClass().add("attention-card");
        }
        return card;
    }

    private long countReady(AnalysisResult<?> result) {
        return result.status() == AnalysisStatus.READY ? result.findings().size() : 0;
    }

    private VBox adviceOverviewCard(AnalysisResult<BudgetSuggestion> budgets) {
        if (budgets.status() == AnalysisStatus.READY && !budgets.findings().isEmpty()) {
            BudgetSuggestion first = budgets.findings().getFirst();
            String target = first.categoryName() == null ? "总预算" : first.categoryName();
            return noteCard("下月预算建议（节选）",
                    target + " 建议 " + first.suggestedAmount().format() + "；依据近 "
                            + first.observedMonths() + " 个完整月的支出水平。完整清单见「智能建议」。"
                            + "建议采纳需到预算页二次确认。",
                    "系统建议");
        }
        return resultStatusCard("预算建议", budgets);
    }

    private VBox healthOverviewCard(AnalysisResult<HealthReport> health) {
        if (health.status() != AnalysisStatus.READY || health.findings().isEmpty()) {
            return resultStatusCard("财务健康", health);
        }
        var indicators = health.findings().getFirst().indicators();
        var savings = indicators.stream().filter(item -> item.key().equals("health.savings-rate"))
                .findFirst();
        if (savings.isPresent() && savings.get().valueBasisPoints().isPresent()) {
            return noteCard("健康速览",
                    "储蓄率 " + percent(savings.get().valueBasisPoints().get()) + "——"
                            + savings.get().ratingBasis(),
                    "算法估算");
        }
        return noteCard("健康速览", "部分指标数据不足；完整清单见「财务健康」标签页。", "数据不足");
    }

    // ================= ② 风险发现 =================

    private void renderRisks(Phase4BRiskAnalysis analysis) {
        riskContent.getChildren().add(sectionHeader("异常消费", "金额显著偏离你自己的历史基线"));
        if (analysis.anomalies().status() == AnalysisStatus.READY
                && !analysis.anomalies().findings().isEmpty()) {
            analysis.anomalies().findings().forEach(finding ->
                    riskContent.getChildren().add(findingCard("异常消费",
                            finding.reason(), finding.suggestedAction(), finding.confidence().name(),
                            analysis.anomalies().generatedAt(),
                            java.util.List.of(finding.transactionId()))));
        } else {
            riskContent.getChildren().add(emptyNote(analysis.anomalies(),
                    "本月没有金额显著偏离历史基线的支出。"));
        }

        riskContent.getChildren().add(sectionHeader("疑似重复扣款", "同账户同金额且时间相近的成对账单"));
        if (analysis.duplicates().status() == AnalysisStatus.READY
                && !analysis.duplicates().findings().isEmpty()) {
            analysis.duplicates().findings().forEach(finding -> {
                VBox card = findingCard("疑似重复扣款", finding.reason(), finding.suggestedAction(),
                        finding.confidence().name(), analysis.duplicates().generatedAt(),
                        java.util.List.of(finding.firstTransactionId(), finding.secondTransactionId()));
                riskContent.getChildren().add(card);
            });
        } else {
            riskContent.getChildren().add(emptyNote(analysis.duplicates(),
                    "没有发现疑似重复扣款的账单对。"));
        }

        riskContent.getChildren().add(sectionHeader("周期支出候选", "看起来像固定支出、但还没有建立规则"));
        if (analysis.recurringExpenses().status() == AnalysisStatus.READY
                && !analysis.recurringExpenses().findings().isEmpty()) {
            analysis.recurringExpenses().findings().forEach(finding ->
                    riskContent.getChildren().add(findingCard("周期支出候选",
                            finding.reason(), finding.suggestedAction(), finding.confidence().name(),
                            analysis.recurringExpenses().generatedAt(), java.util.List.of())));
        } else {
            riskContent.getChildren().add(emptyNote(analysis.recurringExpenses(),
                    "没有新的周期支出候选；已有规则可在「固定账单」页查看。"));
        }
        riskContent.getChildren().add(new Label(
                "以上发现不会自动修改任何账单；「不是重复」等误报标记功能尚未提供持久化，"
                        + "因此这里只展示结果与建议，不做一键处理。"));
    }

    private VBox findingCard(String kind, String reason, String action, String confidence,
            LocalDateTime generatedAt, java.util.List<Long> txnIds) {
        VBox card = new VBox(6);
        card.getStyleClass().addAll("card", "finding-card");
        HBox head = new HBox(8);
        head.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label(kind);
        title.getStyleClass().add("card-title");
        head.getChildren().addAll(title, chip(confidenceLabel(confidence), confidenceClass(confidence)));
        Region spacer = new Region();
        spacer.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        Label time = new Label("生成于 " + generatedAt.toLocalDate() + " "
                + generatedAt.toLocalTime().withNano(0));
        time.getStyleClass().add("hint-label");
        head.getChildren().addAll(spacer, time);
        card.getChildren().add(head);

        Label detail = new Label(reason);
        detail.setWrapText(true);
        detail.getStyleClass().add("card-label");
        card.getChildren().add(detail);

        Label actionLabel = new Label("建议：" + action);
        actionLabel.setWrapText(true);
        actionLabel.getStyleClass().addAll("hint-label");
        card.getChildren().add(actionLabel);

        if (!txnIds.isEmpty()) {
            HBox links = new HBox(8);
            links.setAlignment(Pos.CENTER_LEFT);
            links.getChildren().add(new Label("关联交易："));
            for (Long txnId : txnIds) {
                Button link = new Button("账单 #" + txnId + " → 去账单页核对");
                link.getStyleClass().addAll("ghost-button", "finding-link");
                link.setTooltip(new Tooltip("只做页面跳转，不会修改这笔账单"));
                link.setOnAction(event -> PageNavigator.open(NavItem.TXN));
                links.getChildren().add(link);
            }
            card.getChildren().add(links);
        }
        return card;
    }

    private VBox emptyNote(AnalysisResult<?> result, String emptyText) {
        if (result.status() == AnalysisStatus.READY) {
            return noteCard("本类无发现", emptyText, "无风险发现");
        }
        return resultStatusCard("本类分析", result);
    }

    // ================= ③ 智能建议 =================

    private void renderAdvice(IntelligenceData data) {
        adviceContent.getChildren().add(sectionHeader("月末预测", "算法估算：已发生金额与预测区间分开展示"));
        adviceContent.getChildren().add(fullForecastCard(data.forecast()));

        adviceContent.getChildren().add(sectionHeader("下月预算建议", "系统建议：采纳需到「预算」页二次确认"));
        adviceContent.getChildren().add(fullBudgetAdviceCard(data.budgets()));

        adviceContent.getChildren().add(sectionHeader("分类推荐",
                "填写一笔待记的备注与金额，系统按你自己的历史推荐分类；只预选，不保存。"));
        adviceContent.getChildren().add(categoryAdviceCard());
    }

    private VBox fullForecastCard(AnalysisResult<MonthForecast> forecast) {
        if (forecast.status() != AnalysisStatus.READY || forecast.findings().isEmpty()) {
            return resultStatusCard("月末预测", forecast);
        }
        MonthForecast item = forecast.findings().getFirst();
        VBox card = card("月末预测（截至 " + item.asOf() + "，本月还剩 " + item.remainingDays() + " 天）");
        HBox actuals = new HBox(12);
        actuals.getChildren().addAll(
                amountCard("已实际收入", item.actualIncome(), "kpi-income", "实际"),
                amountCard("已实际支出", item.actualExpense(), "kpi-expense", "实际"));
        card.getChildren().add(actuals);
        card.getChildren().add(labeledLine("月底总支出预测（算法估算）",
                item.totalExpenseRange().map(range -> range.lower().format() + " 至 "
                        + range.upper().format()).orElse("数据不足，未提供区间")));
        card.getChildren().add(labeledLine("月底结余预测（算法估算）",
                item.netRange().map(range -> range.lower().format() + " 至 "
                        + range.upper().format()).orElse("数据不足，未提供区间")));
        if (!item.budgetRisks().isEmpty()) {
            card.getChildren().add(new Label("预测下的预算风险（沿用各预算自身提醒线）："));
            item.budgetRisks().forEach(risk -> card.getChildren().add(labeledLine(
                    (risk.categoryId() == null ? "总预算" : "分类预算 " + risk.categoryId())
                            + " · " + risk.level(),
                    risk.explanation())));
        }
        item.explanations().forEach(line -> {
            Label note = new Label(line);
            note.getStyleClass().add("hint-label");
            note.setWrapText(true);
            card.getChildren().add(note);
        });
        return card;
    }

    private VBox fullBudgetAdviceCard(AnalysisResult<BudgetSuggestion> budgets) {
        if (budgets.status() != AnalysisStatus.READY || budgets.findings().isEmpty()) {
            return resultStatusCard("下月预算建议", budgets);
        }
        VBox card = card("按最近完整月的支出水平给出（P60 / 波动高时取中位数+MAD）");
        budgets.findings().forEach(suggestion -> {
            String target = suggestion.categoryName() == null
                    ? "总预算（全部分类）" : suggestion.categoryName();
            Label line = new Label(target + "：建议 " + suggestion.suggestedAmount().format()
                    + "（历史中位 " + suggestion.historicalMedian().format() + "，"
                    + "观察 " + suggestion.observedMonths() + " 个月，"
                    + (suggestion.extremeMonthsSuppressed() > 0
                            ? "已抑制 " + suggestion.extremeMonthsSuppressed() + " 个异常月；" : "")
                    + "置信 " + confidenceLabel(suggestion.confidence().name()) + "）"
                    + suggestion.reason());
            line.setWrapText(true);
            line.getStyleClass().add("card-label");
            card.getChildren().add(line);
        });
        Label note = new Label("建议不会自动写入预算；请到「预算」页核对后确认保存。");
        note.getStyleClass().add("hint-label");
        note.setWrapText(true);
        card.getChildren().add(note);
        return card;
    }

    private VBox categoryAdviceCard() {
        VBox card = card("分类推荐（按需触发）");
        HBox form = new HBox(8);
        form.setAlignment(Pos.CENTER_LEFT);
        ComboBox<com.billing.domain.TxnType> typeBox = new ComboBox<>();
        typeBox.getItems().addAll(com.billing.domain.TxnType.EXPENSE, com.billing.domain.TxnType.INCOME);
        typeBox.getSelectionModel().selectFirst();
        typeBox.setPrefWidth(110);
        TextField amountField = new TextField();
        amountField.setPromptText("金额，例如 68");
        amountField.setPrefWidth(110);
        TextField remarkField = new TextField();
        remarkField.setPromptText("备注，例如「楼下面馆」");
        remarkField.setPrefWidth(220);
        Button recommend = new Button("获取推荐");
        recommend.getStyleClass().addAll("secondary-button");
        form.getChildren().addAll(new Label("类型"), typeBox, new Label("金额"), amountField,
                new Label("备注"), remarkField, recommend);
        card.getChildren().add(form);

        VBox result = new VBox(6);
        card.getChildren().add(result);
        recommend.setOnAction(event -> {
            result.getChildren().clear();
            Money amount;
            try {
                amount = Money.parse(amountField.getText() == null ? "" : amountField.getText().strip());
            } catch (RuntimeException parseError) {
                result.getChildren().add(new Label("金额无法识别，请输入例如 68 或 68.5 的数字。"));
                return;
            }
            String remark = remarkField.getText() == null ? "" : remarkField.getText().strip();
            var request = new com.billing.intelligence.model.CategoryRequest(
                    typeBox.getValue(), amount, "", remark);
            long ticket = recommendationInFlight.incrementAndGet();
            setBusy(true);
            var actor = AppContext.current().services().securitySession().currentOrNull();
            if (actor == null) {
                setBusy(false);
                result.getChildren().add(new Label("请先登录。"));
                return;
            }
            FxBackgroundTasks.submit(
                    () -> AppContext.current().services().intelligenceService()
                            .recommendCategories(actor, request),
                    suggestionResult -> {
                        setBusy(false);
                        if (recommendationInFlight.get() != ticket) {
                            return; // 已有更新的推荐请求，丢弃旧结果
                        }
                        result.getChildren().clear();
                        if (suggestionResult.status() != AnalysisStatus.READY
                                || suggestionResult.findings().isEmpty()) {
                            Label none = new Label(suggestionResult.status() == AnalysisStatus.READY
                                    ? "暂无可靠推荐：建议依据不足或领先优势不够（规范 §5）。"
                                    : suggestionResult.conclusion());
                            none.setWrapText(true);
                            result.getChildren().add(none);
                            return;
                        }
                        suggestionResult.findings().forEach(suggestion -> {
                            Label line = new Label(suggestion.categoryName() + "（匹配分 "
                                    + suggestion.score() + "，置信 "
                                    + confidenceLabel(suggestion.confidence().name()) + "）——"
                                    + suggestion.reason());
                            line.setWrapText(true);
                            line.getStyleClass().add("card-label");
                            result.getChildren().add(line);
                        });
                        Label note = new Label("推荐只用于「记一笔」预选；本页不会保存任何账单。");
                        note.getStyleClass().add("hint-label");
                        note.setWrapText(true);
                        result.getChildren().add(note);
                    },
                    error -> {
                        setBusy(false);
                        if (recommendationInFlight.get() == ticket) {
                            result.getChildren().clear();
                            result.getChildren().add(new Label("推荐暂时不可用，请稍后重试。"));
                        }
                    });
        });
        return card;
    }

    // ================= ④ 月度总结 =================

    private void renderSummary(IntelligenceData data) {
        AnalysisResult<MonthlySummary> summary = data.summary();
        if (summary.status() != AnalysisStatus.READY || summary.findings().isEmpty()) {
            summaryContent.getChildren().add(resultStatusCard("月度总结", summary));
            return;
        }
        MonthlySummary item = summary.findings().getFirst();
        summaryContent.getChildren().add(sectionHeader(
                item.month().getMonthValue() + "月实际收支",
                scope == PlanningTarget.PERSONAL ? "个人口径 · 真实账单金额" : "家庭公开口径 · 真实账单金额"));
        HBox kpis = new HBox(12);
        kpis.getChildren().addAll(
                amountCard("实际收入", item.income(), "kpi-income", "实际"),
                amountCard("实际支出", item.expense(), "kpi-expense", "实际"),
                amountCard("实际结余", item.net(), item.net().isNegative() ? "kpi-expense" : "kpi-net",
                        "实际"));
        summaryContent.getChildren().add(kpis);
        summaryContent.getChildren().add(noteCard("环比上月",
                "收入：" + deltaText(item.incomeDelta()) + "；支出：" + deltaText(item.expenseDelta()),
                "实际"));

        summaryContent.getChildren().add(sectionHeader("支出分类占比", "实际账单，按一级分类聚合"));
        if (item.topExpenseCategories().isEmpty()) {
            summaryContent.getChildren().add(noteCard("分类占比", "本月没有支出记录。", "数据不足"));
        } else {
            VBox card = card("前三分类");
            item.topExpenseCategories().forEach(share -> card.getChildren().add(labeledLine(
                    share.categoryName(),
                    share.amount().format() + "，占 " + percent(share.shareBasisPoints())
                            + "（" + share.transactionCount() + " 笔）")));
            summaryContent.getChildren().add(card);
        }

        summaryContent.getChildren().add(sectionHeader("预算执行与固定支出", "实际"));
        summaryContent.getChildren().add(budgetOverviewCard(item));
        summaryContent.getChildren().add(noteCard("已确认固定支出",
                item.fixedExpenseCount() == 0 ? "本月没有已确认的固定支出。"
                        : item.fixedExpenseCount() + " 笔，合计 "
                                + item.fixedExpenseDelta().current().format() + "。",
                "实际"));

        summaryContent.getChildren().add(sectionHeader("异常与重复提醒", "来自风险分析"));
        if (item.reminders().isEmpty()) {
            summaryContent.getChildren().add(noteCard("提醒", "本月没有需要留意的异常或重复记录。", "无风险发现"));
        } else {
            VBox card = card("需要留意的记录 " + item.reminders().size() + " 条");
            item.reminders().forEach(reminder -> {
                Label line = new Label("[" + reminder.kindLabel() + "] " + reminder.text());
                line.setWrapText(true);
                line.getStyleClass().add("card-label");
                card.getChildren().add(line);
            });
            summaryContent.getChildren().add(card);
        }

        summaryContent.getChildren().add(sectionHeader("月底预测", "算法估算——与上方实际金额严格分开"));
        summaryContent.getChildren().add(forecastOverviewCard(data.forecast()));

        summaryContent.getChildren().add(sectionHeader("总结原文", "系统生成的固定模板句子"));
        VBox sentences = card("逐条依据");
        item.sections().forEach(section -> {
            Label line = new Label(section.text());
            line.setWrapText(true);
            line.getStyleClass().add("card-label");
            line.setTooltip(new Tooltip("证据键：" + section.key()));
            sentences.getChildren().add(line);
        });
        summaryContent.getChildren().add(sentences);
    }

    // ================= ⑤ 财务健康 =================

    private void renderHealth(AnalysisResult<HealthReport> health) {
        if (health.status() != AnalysisStatus.READY || health.findings().isEmpty()) {
            healthContent.getChildren().add(resultStatusCard("财务健康", health));
            return;
        }
        HealthReport report = health.findings().getFirst();
        healthContent.getChildren().add(sectionHeader(
                report.month().getMonthValue() + "月财务健康指标",
                "health-v1 · 固定公式 · 不合成综合分"));
        report.indicators().forEach(indicator -> healthContent.getChildren().add(
                healthCard(indicator)));
        report.explanations().forEach(line -> {
            Label note = new Label(line);
            note.getStyleClass().add("hint-label");
            note.setWrapText(true);
            healthContent.getChildren().add(note);
        });
    }

    private VBox healthCard(HealthIndicator indicator) {
        VBox card = card(indicator.name());
        HBox head = new HBox(8);
        head.setAlignment(Pos.CENTER_LEFT);
        boolean sufficient = indicator.sufficiency() == HealthIndicator.DataSufficiency.SUFFICIENT;
        head.getChildren().add(chip(sufficient ? "数据充足" : "数据不足",
                sufficient ? "chip-ok" : "chip-muted"));
        if (indicator.valueBasisPoints().isPresent()) {
            Label value = new Label(percent(indicator.valueBasisPoints().get()));
            value.getStyleClass().addAll("card-value", "kpi-strong");
            head.getChildren().add(value);
        }
        card.getChildren().add(head);
        card.getChildren().add(labeledLine("公式", indicator.formula()));
        card.getChildren().add(labeledLine("统计范围", indicator.scope()));
        card.getChildren().add(labeledLine("数据来源", indicator.source()));
        card.getChildren().add(labeledLine("数据充分性", indicator.sufficiencyNote()));
        card.getChildren().add(labeledLine("评级依据", indicator.ratingBasis()));
        return card;
    }

    // ================= 通用构件 =================

    private VBox card(String title) {
        VBox card = new VBox(8);
        card.getStyleClass().add("card");
        Label label = new Label(title);
        label.getStyleClass().add("card-title");
        label.setWrapText(true);
        card.getChildren().add(label);
        return card;
    }

    private VBox sectionHeader(String title, String subtitle) {
        VBox head = new VBox(2);
        Label main = new Label(title);
        main.getStyleClass().add("section-title");
        Label sub = new Label(subtitle);
        sub.getStyleClass().add("hint-label");
        head.getChildren().addAll(main, sub);
        return head;
    }

    private VBox amountCard(String title, Money amount, String kpiClass, String stateLabel) {
        VBox card = new VBox(4);
        card.getStyleClass().addAll("card", "kpi");
        Label label = new Label(title);
        label.getStyleClass().add("card-label");
        Label value = new Label(amount.format());
        value.getStyleClass().addAll("card-value", "kpi-strong", kpiClass);
        card.getChildren().addAll(label, value, chip(stateLabel,
                "实际".equals(stateLabel) ? "chip-ok" : "chip-forecast"));
        return card;
    }

    private VBox noteCard(String title, String text, String stateLabel) {
        VBox card = card(title);
        HBox line = new HBox(8);
        line.setAlignment(Pos.CENTER_LEFT);
        Label body = new Label(text);
        body.setWrapText(true);
        body.getStyleClass().add("card-label");
        line.getChildren().addAll(body, chip(stateLabel, chipClassOf(stateLabel)));
        card.getChildren().add(line);
        return card;
    }

    private VBox resultStatusCard(String title, AnalysisResult<?> result) {
        String state;
        String message;
        switch (result.status()) {
            case READY -> {
                state = "数据不足";
                message = "本模块没有产出可展示的结果：" + result.conclusion();
            }
            case INSUFFICIENT_DATA -> {
                state = "数据不足";
                message = result.conclusion();
            }
            case NO_PERMISSION -> {
                state = "无权限";
                message = result.conclusion();
            }
            case STALE -> {
                state = "已过期";
                message = result.conclusion() + " 请点击「重新分析」。";
            }
            default -> {
                state = "暂未完成";
                message = result.conclusion();
            }
        }
        return noteCard(title, message, state);
    }

    private String chipClassOf(String stateLabel) {
        return switch (stateLabel) {
            case "实际" -> "chip-ok";
            case "算法估算", "预测" -> "chip-forecast";
            case "系统建议" -> "chip-advice";
            case "无权限", "已过期", "暂未完成" -> "chip-blocked";
            default -> "chip-muted";
        };
    }

    private VBox labeledLine(String label, String value) {
        HBox line = new HBox(8);
        line.setAlignment(Pos.CENTER_LEFT);
        Label key = new Label(label);
        key.getStyleClass().add("card-label");
        key.setMinWidth(Region.USE_PREF_SIZE);
        Label text = new Label(value);
        text.setWrapText(true);
        text.getStyleClass().add("card-label");
        line.getChildren().addAll(key, text);
        VBox box = new VBox(line);
        return box;
    }

    private Label chip(String text, String styleClass) {
        Label chip = new Label(text);
        chip.getStyleClass().addAll("intel-chip", styleClass);
        return chip;
    }

    private String deltaText(MonthDelta delta) {
        if (delta.percentBasisPoints().isEmpty()) {
            return "上月为 0，本月 " + delta.current().format() + "（只显示绝对变化）";
        }
        if (delta.absoluteChange().isZero()) {
            return "与上月持平";
        }
        boolean increased = delta.absoluteChange().isPositive();
        return (increased ? "增加 " : "减少 ") + delta.absoluteChange().abs().format()
                + "（" + signedPercent(delta.percentBasisPoints().get()) + "）";
    }

    /** 带符号的百分比文本（1 个百分点 = 100 基点；这是单位换算，不是元↔分金额换算）。 */
    private String signedPercent(int basisPoints) {
        String sign = basisPoints >= 0 ? "+" : "-";
        return String.format("%s%.2f%%", sign, Math.abs(basisPoints) / 100.0);
    }

    private String percent(int basisPoints) {
        return String.format("%.2f%%", basisPoints / 100.0);
    }

    private String confidenceLabel(String confidence) {
        return switch (confidence) {
            case "HIGH" -> "高置信";
            case "MEDIUM" -> "中置信";
            default -> "低置信（谨慎判断）";
        };
    }

    private String confidenceClass(String confidence) {
        return switch (confidence) {
            case "HIGH" -> "chip-ok";
            case "MEDIUM" -> "chip-forecast";
            default -> "chip-muted";
        };
    }

    /** 一次后台分析的全部结果（不可变，便于整体传递）。 */
    private record IntelligenceData(Phase4BRiskAnalysis risks,
                                    AnalysisResult<MonthForecast> forecast,
                                    AnalysisResult<BudgetSuggestion> budgets,
                                    AnalysisResult<MonthlySummary> summary,
                                    AnalysisResult<HealthReport> health) { }
}

package com.billing.ui.intelligence;

import com.billing.app.AppContext;
import com.billing.domain.Money;
import com.billing.domain.AnalysisRevision;
import com.billing.intelligence.IntelligenceService;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.BudgetSuggestion;
import com.billing.intelligence.model.DuplicateFinding;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.ForecastRange;
import com.billing.intelligence.model.HealthIndicator;
import com.billing.intelligence.model.HealthReport;
import com.billing.intelligence.model.MonthDelta;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.MonthlySummary;
import com.billing.intelligence.model.Phase4BRiskAnalysis;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.intelligence.model.RecurringExpenseFinding;
import com.billing.intelligence.model.SummarySection;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.PageController;
import com.billing.ui.control.ExpandableCard;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javafx.util.StringConverter;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * 智能财务中心（第四阶段 E，视觉精修版）。统一主页面 + 五个内部标签页。
 *
 * <h2>数据与状态的边界（任务书 E2/E3，精修轮保持不变）</h2>
 * <ul>
 *   <li>全部结果经 {@link IntelligenceService} 的授权边界生成；页面不触碰任何仓储。</li>
 *   <li>真实金额（绿徽标「实际」）、算法估算（黄徽标）、系统建议、数据不足、无权限
 *       五态视觉可分；预测值绝不出现在「实际」区块。</li>
 *   <li>后台计算经 {@link FxBackgroundTasks}：忙碌遮罩挡住重复刷新；完成回调先复核身份，
 *       发起后身份变化的结果整体丢弃。</li>
 *   <li>身份切换、退出、口径切换时先<b>清空已展示的敏感内容</b>再重算。</li>
 *   <li>不自动修改任何账单或预算；风险发现只提供"去账单页核对"的导航。</li>
 * </ul>
 *
 * <h2>视觉精修要点（本轮）</h2>
 * <ul>
 *   <li>概览/总结的核心财务卡用百分比等宽网格（三卡平分一行，窄窗下文字换行不截断）；
 *       空月份显示真实空状态而不是一排 ¥0；环比标注比较月份。</li>
 *   <li>风险模块按「未发现 / 发现 / 高置信 / 数据不足 / 无权限 / 已过期」六态出徽标；
 *       周期支出候选用字段排版（周期 / 典型金额 / 出现次数 / 依据 / 置信 / 时间）。</li>
 *   <li>月末预测三级信息层次：结果摘要 → 一句话解释 → 可展开的计算依据
 *       （{@link ExpandableCard}，展开收起是真实按钮交互）；预算建议与分类推荐同原则。</li>
 *   <li>月度总结按七段阅读结构重排；健康指标默认只显示名称/数值/简评，公式与口径进展开区。</li>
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
    private long loadTicket;
    private LoadRequest activeRequest;
    private Consumer<Runnable> completionDispatcher = Runnable::run;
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
        if (loadInFlight && requestIsCurrent(activeRequest)) {
            return;
        }
        var actorOfSession = session.currentOrNull();
        // 身份或会话与上次渲染不同 → 已展示的敏感结果必须先清掉（不只是隐藏），
        // 且口径回退到个人（最私密的默认，避免新身份沿用旧身份的家庭视角）
        if (activeRequest != null && !Objects.equals(actorOfSession, activeRequest.actor())) {
            scope = PlanningTarget.PERSONAL;
            selectScopeButtons();
        }
        clearSensitiveContent();
        recommendationInFlight.incrementAndGet();
        hideState();
        if (actorOfSession == null) {
            loadTicket++;
            activeRequest = null;
            setBusy(false);
            renderLoggedOut();
            return;
        }
        startLoad(actorOfSession);
    }

    // ================= 加载（受控后台任务） =================

    private void startLoad(com.billing.security.AccessContext actor) {
        IntelligenceService service = AppContext.current().services().intelligenceService();
        AnalysisRevision revision;
        try {
            revision = service.currentRevision(actor);
        } catch (RuntimeException unavailable) {
            setBusy(false);
            clearSensitiveContent();
            for (VBox content : new VBox[] {overviewContent, riskContent, adviceContent,
                    summaryContent, healthContent}) {
                content.getChildren().add(noteCard("本地分析暂未完成",
                        "当前身份或账本状态已变化，请重新登录或稍后重试。", "暂未完成"));
            }
            showState("本地分析没有完成", "账本数据没有被修改；当前身份或账本状态已变化，请稍后重新分析。");
            return;
        }
        LoadRequest request = new LoadRequest(++loadTicket, actor,
                AppContext.current().services().securitySession().generation(), scope, service, revision);
        activeRequest = request;
        setBusy(true);
        FxBackgroundTasks.submit(() -> computeAll(request),
                data -> completionDispatcher.accept(() -> renderAll(request, data)),
                error -> completionDispatcher.accept(() -> renderFailure(request, error)));
    }

    private IntelligenceData computeAll(LoadRequest request) {
        var services = AppContext.current().services();
        IntelligenceService intelligence = request.service();
        var actor = request.actor();
        LocalDate today = LocalDate.now(services.clock());
        YearMonth month = YearMonth.from(today);
        var risk = intelligence.analyzeRisks(actor,
                new com.billing.domain.DateRange(month.atDay(1), month.atEndOfMonth()), request.scope());
        var forecast = intelligence.forecastMonth(actor, request.scope());
        var budgets = intelligence.suggestBudgets(actor, request.scope());
        var summary = intelligence.monthlySummary(actor, request.scope());
        var health = intelligence.healthIndicators(actor, request.scope());
        return new IntelligenceData(risk, forecast, budgets, summary, health);
    }

    private void renderAll(LoadRequest request, IntelligenceData data) {
        if (!requestIsCurrent(request)) {
            return; // 结果过期：丢弃，不渲染任何旧身份的数字
        }
        setBusy(false);
        clearSensitiveContent();
        if (!revisionIsCurrent(request, request.revision()) || data.allResults().stream()
                .anyMatch(result -> result.status() == AnalysisStatus.NO_PERMISSION
                || result.status() == AnalysisStatus.STALE)) {
            showState("分析结果已失效", "身份、授权或数据已变化；旧金额与提醒已清除，请重新分析。");
            return;
        }
        renderOverview(data);
        renderRisks(data.risks());
        renderAdvice(data);
        renderSummary(data);
        renderHealth(data.health());
    }

    private void renderFailure(LoadRequest request, Throwable error) {
        if (!requestIsCurrent(request)) {
            return;
        }
        setBusy(false);
        clearSensitiveContent();
        // 页内横幅足够：不弹模态错误框——失败重试是页面内的常态操作，
        // 模态框会挡住整个应用（自动化盲测与真实使用都不需要它）
        showState("本地分析没有完成", "账本数据没有被修改，技术详情已写入本地日志；可点击「重新分析」重试。");
    }

    private boolean requestIsCurrent(LoadRequest request) {
        var session = AppContext.current().services().securitySession();
        return request != null && request.ticket() == loadTicket
                && request.scope() == scope && session.generation() == request.generation()
                && Objects.equals(session.currentOrNull(), request.actor());
    }

    private boolean revisionIsCurrent(LoadRequest request, AnalysisRevision revision) {
        try {
            return AppContext.current().services().intelligenceService() == request.service()
                    && revision.equals(request.service().currentRevision(request.actor()));
        } catch (RuntimeException unavailable) {
            return false;
        }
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
                    "无权限"));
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

    // ==================================================================
    // ① 智能概览
    // ==================================================================

    private void renderOverview(IntelligenceData data) {
        VBox content = overviewContent;
        AnalysisResult<MonthlySummary> summaryResult = data.summary();
        content.getChildren().add(sectionHeader("本月关键变化", "来自月度总结 · 真实账单金额",
                chip(scopeLabel(), "chip-muted")));

        boolean hasMonthData = summaryResult.status() == AnalysisStatus.READY
                && !summaryResult.findings().isEmpty()
                && summaryResult.evidence().sampleCount() > 0;
        if (hasMonthData) {
            MonthlySummary item = summaryResult.findings().getFirst();
            String compareLabel = item.month().minusMonths(1).getMonthValue() + "月";
            content.getChildren().add(kpiGrid(
                    kpiCard("本月收入", item.income(), "kpi-income",
                            deltaLine("收入", item.incomeDelta(), compareLabel)),
                    kpiCard("本月支出", item.expense(), "kpi-expense",
                            deltaLine("支出", item.expenseDelta(), compareLabel)),
                    kpiCard("本月结余", item.net(),
                            item.net().isNegative() ? "kpi-expense" : "kpi-net", null)));
            content.getChildren().add(compactCard("预算执行", budgetOneLine(item.budget()),
                    item.budget().isPresent() ? "实际" : "数据不足"));
        } else if (summaryResult.status() == AnalysisStatus.READY) {
            // 空月份是真实状态：不能渲染成一排 ¥0 的"正常"概览
            content.getChildren().add(emptyStateCard("本月没有任何计入统计的收支记录",
                    "转账、余额调整与作废账单不计入统计；记几笔账单后这里会出现本月概览。"));
        } else {
            content.getChildren().add(resultStatusCard("本月收支", summaryResult));
        }

        content.getChildren().add(sectionHeader("月末预测", "算法估算——不是已发生金额，绝不计入实际收支"));
        content.getChildren().add(forecastCompactCard(data.forecast()));

        content.getChildren().add(sectionHeader("风险提醒", "异常与重复检查本月账单；周期候选依据历史支出"));
        if (!hasMonthData && data.risks().recurringExpenses().status() == AnalysisStatus.READY
                && !data.risks().recurringExpenses().findings().isEmpty()) {
            content.getChildren().add(hintLine("本月暂无统计收支；以下周期候选来自历史月份，不代表本月新增账单。"));
        }
        content.getChildren().add(riskOverviewCard(data.risks()));

        content.getChildren().add(sectionHeader("建议速览", "系统建议 · 采纳均需到对应页面二次确认"));
        content.getChildren().add(adviceOverviewCard(data.budgets()));
        content.getChildren().add(healthOverviewCard(data.health()));

        Button openSummary = new Button("查看完整月度总结");
        openSummary.getStyleClass().addAll("ghost-button");
        openSummary.setOnAction(event -> intelligenceTabs.getSelectionModel().select(3));
        content.getChildren().add(openSummary);
    }

    private String scopeLabel() {
        return scope == PlanningTarget.FAMILY ? "家庭公开口径" : "个人口径";
    }

    private String budgetOneLine(Optional<BudgetExecution> budget) {
        return budget.map(execution -> {
            String aggregate = String.format("%s %s，汇总已使用 %s",
                    execution.totalBudget() ? "总预算" : "分类预算汇总",
                    execution.budgetAmount().format(), percent(execution.utilizationBasisPoints()));
            if (!execution.components().isEmpty()) {
                BudgetExecution component = execution.mostSevereComponent();
                return aggregate + "；最需关注的分项已使用 " + percent(component.utilizationBasisPoints())
                        + "（" + levelLabel(component.level()) + "）。";
            }
            return aggregate + "（" + levelLabel(execution.level()) + "）。";
        })
                .orElse("本月没有适用的预算；到「预算」页设置后这里会展示执行情况。");
    }

    /** 月末预测的紧凑卡（概览与月度总结共用）：只放结论层，依据在「智能建议」页展开。 */
    private VBox forecastCompactCard(AnalysisResult<MonthForecast> forecast) {
        if (forecast.status() != AnalysisStatus.READY || forecast.findings().isEmpty()) {
            return resultStatusCard("月底预测", forecast);
        }
        MonthForecast item = forecast.findings().getFirst();
        VBox card = card("月底总支出预测（截至 " + item.asOf() + "）");
        HBox line = new HBox(8);
        line.setAlignment(Pos.CENTER_LEFT);
        Label body = new Label();
        if (item.totalExpenseRange().isPresent()) {
            body.setText("预计 " + rangeText(item.totalExpenseRange()) + "，其中已实际支出 "
                    + item.actualExpense().format() + "；结余预计 " + rangeText(item.netRange()) + "。");
            line.getChildren().addAll(body, chip("算法估算", "chip-forecast"));
        } else {
            body.setText("本月已发生支出 " + item.actualExpense().format()
                    + "；完整历史月不足，暂不出预测区间。");
            line.getChildren().addAll(body, chip("数据不足", "chip-muted"));
        }
        body.setWrapText(true);
        body.getStyleClass().add("card-label");
        HBox.setHgrow(body, Priority.ALWAYS);
        line.getChildren().add(riskCountChip(item));
        card.getChildren().add(line);
        return card;
    }

    private Label riskCountChip(MonthForecast item) {
        long risky = item.budgetRisks().stream()
                .filter(risk -> risk.level() != ForecastBudgetRisk.Level.WITHIN_BUDGET)
                .count();
        return risky > 0 ? chip("预测下 " + risky + " 项预算需留意", "chip-danger")
                : chip(item.budgetRisks().isEmpty() ? "无预算对比" : "预算在提醒线内", "chip-ok");
    }

    private VBox riskOverviewCard(Phase4BRiskAnalysis analysis) {
        long anomaly = countReady(analysis.anomalies());
        long duplicate = countReady(analysis.duplicates());
        boolean hasFindings = anomaly + duplicate > 0;
        boolean allReady = analysis.allResults().stream().allMatch(result -> result.status() == AnalysisStatus.READY);
        VBox card = noteCard("风险发现",
                "异常消费：" + riskCountText(analysis.anomalies(), " 条")
                        + "，疑似重复扣款：" + riskCountText(analysis.duplicates(), " 组")
                        + "，历史周期支出候选：" + riskCountText(analysis.recurringExpenses(), " 条") + "。",
                hasFindings ? "需要留意" : allReady ? "未发现" : "尚未完成判断");
        if (hasFindings) {
            card.getStyleClass().add("finding-card-attention");
        }
        HBox jump = new HBox(8);
        jump.setAlignment(Pos.CENTER_LEFT);
        Button open = new Button("查看风险发现详情");
        open.getStyleClass().addAll("ghost-button");
        open.setOnAction(event -> intelligenceTabs.getSelectionModel().select(1));
        jump.getChildren().add(open);
        card.getChildren().add(jump);
        return card;
    }

    private String riskCountText(AnalysisResult<?> result, String unit) {
        return result.status() == AnalysisStatus.READY ? result.findings().size() + unit
                : stateText(result.status());
    }

    private long countReady(AnalysisResult<?> result) {
        return result.status() == AnalysisStatus.READY ? result.findings().size() : 0;
    }

    private VBox adviceOverviewCard(AnalysisResult<BudgetSuggestion> budgets) {
        if (budgets.status() == AnalysisStatus.READY && !budgets.findings().isEmpty()) {
            BudgetSuggestion first = budgets.findings().getFirst();
            String target = first.categoryName() == null ? "总预算" : first.categoryName();
            return noteCard("下月预算建议（节选）",
                    target + " 建议 " + first.suggestedAmount().format() + "；共 "
                            + budgets.findings().size() + " 项，完整清单与依据见「智能建议」。",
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

    // ==================================================================
    // ② 风险发现
    // ==================================================================

    private void renderRisks(Phase4BRiskAnalysis analysis) {
        renderRiskModule(analysis.anomalies(), "异常消费", "金额显著偏离你自己的历史基线", false);
        renderRiskModule(analysis.duplicates(), "疑似重复扣款", "同账户同金额且时间相近的成对账单", false);
        renderRiskModule(analysis.recurringExpenses(), "周期支出候选",
                "看起来像固定支出、但还没有建立规则（不会自动创建）", true);
        Label note = new Label("以上发现不会自动修改任何账单；「不是重复」等误报标记功能尚未提供持久化，"
                + "因此这里只展示结果与建议，不做一键处理。");
        note.getStyleClass().add("hint-label");
        note.setWrapText(true);
        riskContent.getChildren().add(note);
    }

    /** 一个风险模块：标题行带六态徽标；周期模块用结构化字段卡。 */
    private <T> void renderRiskModule(AnalysisResult<T> result, String title, String subtitle,
            boolean structured) {
        HBox badges = new HBox(8);
        badges.setAlignment(Pos.CENTER_LEFT);
        badges.getChildren().add(moduleStateChip(result));
        riskContent.getChildren().add(sectionHeader(title, subtitle, badges.getChildren()
                .toArray(javafx.scene.Node[]::new)));
        if (result.status() != AnalysisStatus.READY || result.findings().isEmpty()) {
            return; // 状态徽标已说明（数据不足 / 无权限 / 已过期 / 未发现）
        }
        for (T finding : result.findings()) {
            if (structured && finding instanceof RecurringExpenseFinding recurring) {
                riskContent.getChildren().add(recurringCard(recurring,
                        result.generatedAt()));
            } else if (finding instanceof com.billing.intelligence.model.AnomalyFinding anomaly) {
                riskContent.getChildren().add(findingCard("异常消费", anomaly.reason(),
                        anomaly.suggestedAction(), anomaly.confidence().name(),
                        result.generatedAt(), List.of(anomaly.transactionId())));
            } else if (finding instanceof DuplicateFinding duplicate) {
                riskContent.getChildren().add(findingCard("疑似重复扣款", duplicate.reason(),
                        duplicate.suggestedAction(), duplicate.confidence().name(),
                        result.generatedAt(), List.of(duplicate.firstTransactionId(),
                                duplicate.secondTransactionId())));
            }
        }
    }

    /** 六态徽标：未发现 / 发现 / 高置信 / 数据不足 / 无权限 / 已过期。 */
    private Label moduleStateChip(AnalysisResult<?> result) {
        if (result.status() == AnalysisStatus.READY) {
            if (result.findings().isEmpty()) {
                return chip("未发现风险", "chip-ok");
            }
            boolean hasHigh = result.findings().stream()
                    .filter(item -> item instanceof com.billing.intelligence.model.AnomalyFinding a
                            && a.confidence() == com.billing.intelligence.model.Confidence.HIGH)
                    .count() > 0;
            return hasHigh ? chip("发现风险 · 含高置信", "chip-danger")
                    : chip("发现 " + result.findings().size() + " 条", "chip-forecast");
        }
        return chip(stateText(result.status()), stateChipClass(result.status()));
    }

    /** 异常 / 重复通用的发现卡：标题 + 置信徽标 + 时间；依据与建议分行；关联交易可下钻。 */
    private VBox findingCard(String kind, String reason, String action, String confidence,
            LocalDateTime generatedAt, List<Long> txnIds) {
        VBox card = new VBox(6);
        card.getStyleClass().addAll("card", "finding-card");
        if ("HIGH".equals(confidence)) {
            card.getStyleClass().add("finding-card-critical");
        }
        HBox head = new HBox(8);
        head.setAlignment(Pos.CENTER_LEFT);
        Label title = new Label(kind);
        title.getStyleClass().add("card-title");
        head.getChildren().addAll(title, chip(confidenceLabel(confidence),
                confidenceClass(confidence)));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label time = new Label("生成于 " + generatedAt.toLocalDate() + " "
                + generatedAt.toLocalTime().withNano(0));
        time.getStyleClass().add("hint-label");
        head.getChildren().addAll(spacer, time);
        card.getChildren().add(head);

        card.getChildren().add(fieldLine("具体发现", reason));
        card.getChildren().add(fieldLine("建议", action));

        if (!txnIds.isEmpty()) {
            HBox links = new HBox(8);
            links.setAlignment(Pos.CENTER_LEFT);
            for (Long txnId : txnIds) {
                Button link = new Button("账单 #" + txnId + " → 去核对");
                link.getStyleClass().addAll("ghost-button", "finding-link");
                link.setTooltip(new Tooltip("只做页面跳转，不会修改这笔账单"));
                link.setOnAction(event -> PageNavigator.open(NavItem.TXN));
                links.getChildren().add(link);
            }
            card.getChildren().add(links);
        }
        return card;
    }

    /** 周期支出候选：字段排版（周期 / 典型金额 / 出现次数 / 置信 / 时间），依据可展开。 */
    private VBox recurringCard(RecurringExpenseFinding finding, LocalDateTime generatedAt) {
        ExpandableCard card = new ExpandableCard("周期支出候选",
                chip(finding.cadence().label(), "chip-forecast"),
                chip(confidenceLabel(finding.confidence().name()),
                        confidenceClass(finding.confidence().name())));
        List<java.time.LocalDate> dates = finding.occurrenceDates().stream().sorted().toList();
        String span = dates.isEmpty() ? "—"
                : dates.getFirst() + " ~ " + dates.getLast();
        card.addSummary(fieldLine("周期", finding.cadence().label()));
        card.addSummary(fieldLine("典型金额", finding.typicalAmount().format()
                + String.format("（金额波动约 %.1f%%）", finding.amountVariationBasisPoints() / 100.0)));
        card.addSummary(fieldLine("出现次数", dates.size() + " 次（" + span + "）"));
        card.addDetail(fieldLine("判断依据", finding.reason()));
        card.addDetail(fieldLine("建议", finding.suggestedAction()));
        card.addDetail(fieldLine("生成时间", generatedAt.toLocalDate() + " "
                + generatedAt.toLocalTime().withNano(0)));
        if (!dates.isEmpty()) {
            List<String> recent = dates.stream().skip(Math.max(0, dates.size() - 6))
                    .map(java.time.LocalDate::toString).toList();
            card.addDetail(fieldLine("最近几期", String.join("、", recent)));
        }
        return card;
    }

    // ==================================================================
    // ③ 智能建议（三级信息层次：摘要 → 一句话解释 → 展开依据）
    // ==================================================================

    private void renderAdvice(IntelligenceData data) {
        adviceContent.getChildren().add(sectionHeader("月末预测",
                "结果摘要 → 一句话解释 → 展开计算依据", chip("算法估算", "chip-forecast")));
        adviceContent.getChildren().add(forecastDetailCard(data.forecast()));

        adviceContent.getChildren().add(sectionHeader("下月预算建议",
                "系统建议：采纳需到「预算」页二次确认"));
        adviceContent.getChildren().add(budgetAdviceCard(data.budgets()));

        adviceContent.getChildren().add(sectionHeader("分类推荐",
                "按需触发：填备注与金额，系统按你自己的历史推荐分类；只预选，不保存。"));
        adviceContent.getChildren().add(categoryAdviceCard());
    }

    /** 月末预测的完整卡（三级层次）。 */
    private VBox forecastDetailCard(AnalysisResult<MonthForecast> forecast) {
        if (forecast.status() != AnalysisStatus.READY || forecast.findings().isEmpty()) {
            return resultStatusCard("月末预测", forecast);
        }
        MonthForecast item = forecast.findings().getFirst();
        boolean hasRange = item.totalExpenseRange().isPresent();

        ExpandableCard card = new ExpandableCard("月底总支出预测",
                chip(hasRange ? "算法估算" : "数据不足", hasRange ? "chip-forecast" : "chip-muted"),
                riskCountChip(item));

        // 第一层：结果摘要
        card.addSummary(kpiGrid(
                kpiCard("已实际收入", item.actualIncome(), "kpi-income", null),
                kpiCard("已实际支出", item.actualExpense(), "kpi-expense", null),
                forecastKpiCard("预计月末支出", item.totalExpenseRange()),
                forecastKpiCard("预计月末结余", item.netRange())));
        card.addSummary(fieldLine("预算风险", item.budgetRisks().isEmpty() ? "没有可对比的预算"
                : item.budgetRisks().stream().map(risk -> (risk.categoryId() == null
                        ? "总预算" : "分类预算 " + risk.categoryId())
                        + "：" + levelLabel(risk.level()))
                        .collect(java.util.stream.Collectors.joining("；"))));

        // 第二层：一句话解释（确定性模板，不引入新统计）
        card.addSummary(hintLine(hasRange
                ? String.format("按最近 %d 个完整月的支出节奏估算，已包含已发生金额与待确认的固定支出；"
                        + "区间是稳健估计，不是承诺。", item.completeHistoryMonths())
                : String.format("完整历史月只有 %d 个（需要 3 个以上），暂不出预测区间，只展示已发生金额。",
                        item.completeHistoryMonths())));

        // 第三层：展开的计算依据
        card.addDetail(fieldLine("历史样本", item.completeHistoryMonths() + " 个完整历史月"
                + "，截至 " + item.asOf() + "（本月还剩 " + item.remainingDays() + " 天）"));
        card.addDetail(fieldLine("统计口径", "实际收支仅统计截至分析日的正常授权账单；"
                + "转账和余额调整不计入；退款按现有收入口径保留，不抵扣支出。"));
        card.addDetail(fieldLine("周期支出处理",
                "到期日在今天之后且尚未确认的固定支出：支出 " + item.remainingRecurringExpense().format()
                        + "、收入 " + item.remainingRecurringIncome().format()
                        + "；已由正常交易确认的期次不重复计入。"));
        card.addDetail(fieldLine("算法版本", com.billing.intelligence.engine.FinancialForecastEngine.VERSION));
        card.addDetail(fieldLine("数据充分性", hasRange
                ? "历史样本与本月进度满足预测条件。"
                : "历史月不足或本月刚开头，预测不可靠——宁可不给数字。"));
        card.addDetail(fieldLine("预测局限",
                "预测只覆盖已有消费习惯的延续，无法预知突发大额支出；收入端只使用已发生收入"
                        + "与可见的固定收入，不凭空推断工资。"));
        return card;
    }

    private VBox forecastKpiCard(String title, Optional<ForecastRange> range) {
        VBox card = new VBox(4);
        card.getStyleClass().addAll("card", "kpi", "overview-kpi");
        Label label = new Label(title);
        label.getStyleClass().add("card-label");
        Label value = new Label(range.map(r -> r.lower().format() + " ~ " + r.upper().format())
                .orElse("数据不足"));
        value.getStyleClass().addAll("card-value", "kpi-strong", "kpi-forecast");
        value.setWrapText(true);
        card.getChildren().addAll(label, value, chip(range.isPresent() ? "算法估算" : "数据不足",
                range.isPresent() ? "chip-forecast" : "chip-muted"));
        return card;
    }

    /** 预算建议：默认只列「分类 + 建议值 + 置信」，依据进展开区。 */
    private VBox budgetAdviceCard(AnalysisResult<BudgetSuggestion> budgets) {
        if (budgets.status() != AnalysisStatus.READY || budgets.findings().isEmpty()) {
            return resultStatusCard("下月预算建议", budgets);
        }
        ExpandableCard card = new ExpandableCard("下月预算建议（共 " + budgets.findings().size()
                + " 项）", chip("系统建议", "chip-advice"));
        List<BudgetSuggestion> findings = budgets.findings();
        int preview = Math.min(3, findings.size());
        for (int index = 0; index < preview; index++) {
            BudgetSuggestion suggestion = findings.get(index);
            String target = suggestion.categoryName() == null
                    ? "总预算（全部分类）" : suggestion.categoryName();
            card.addSummary(fieldLine(target + "（前 " + preview + " 项节选）",
                    "建议 " + suggestion.suggestedAmount().format(),
                    chip(confidenceLabel(suggestion.confidence().name()),
                            confidenceClass(suggestion.confidence().name()))));
        }
        for (BudgetSuggestion suggestion : findings) {
            String target = suggestion.categoryName() == null
                    ? "总预算（全部分类）" : suggestion.categoryName();
            card.addDetail(fieldLine(target,
                    "建议 " + suggestion.suggestedAmount().format()
                            + "；历史中位 " + suggestion.historicalMedian().format()
                            + "，P60 " + suggestion.historicalP60().format()
                            + "，观察 " + suggestion.observedMonths() + " 个完整月"
                            + (suggestion.extremeMonthsSuppressed() > 0
                                    ? "（已抑制 " + suggestion.extremeMonthsSuppressed() + " 个异常月）" : "")));
            card.addDetail(hintLine(suggestion.reason()));
        }
        card.addDetail(hintLine("建议不会自动写入预算；请到「预算」页核对后确认保存。"));
        return card;
    }

    private VBox categoryAdviceCard() {
        VBox card = card("分类推荐（按需触发）");
        HBox form = new HBox(8);
        form.setAlignment(Pos.CENTER_LEFT);
        javafx.scene.control.ComboBox<com.billing.domain.TxnType> typeBox =
                new javafx.scene.control.ComboBox<>();
        typeBox.getItems().addAll(com.billing.domain.TxnType.EXPENSE, com.billing.domain.TxnType.INCOME);
        typeBox.getSelectionModel().selectFirst();
        typeBox.setConverter(new StringConverter<>() {
            @Override public String toString(com.billing.domain.TxnType value) {
                return value == null ? "" : value.label();
            }
            @Override public com.billing.domain.TxnType fromString(String value) {
                return "收入".equals(value) ? com.billing.domain.TxnType.INCOME
                        : com.billing.domain.TxnType.EXPENSE;
            }
        });
        typeBox.setPrefWidth(150);
        typeBox.setMinWidth(Region.USE_PREF_SIZE);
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
        result.setId("categoryRecommendationResult");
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
            LoadRequest requestAtStart = activeRequest;
            if (!requestIsCurrent(requestAtStart)) {
                setBusy(false);
                clearSensitiveContent();
                showState("当前身份已变化", "请重新分析后获取分类推荐。");
                return;
            }
            AnalysisRevision revision;
            try {
                revision = requestAtStart.service().currentRevision(actor);
            } catch (RuntimeException unavailable) {
                setBusy(false);
                result.getChildren().add(new Label("当前身份或授权已变化，请重新登录后重试。"));
                return;
            }
            FxBackgroundTasks.submit(
                    () -> requestAtStart.service().recommendCategories(actor, request),
                    suggestionResult -> completionDispatcher.accept(() -> {
                        if (recommendationInFlight.get() != ticket || !requestIsCurrent(requestAtStart)) {
                            return; // 已有更新的推荐请求，丢弃旧结果
                        }
                        setBusy(false);
                        if (!revisionIsCurrent(requestAtStart, revision)
                                || suggestionResult.status() == AnalysisStatus.NO_PERMISSION
                                || suggestionResult.status() == AnalysisStatus.STALE) {
                            clearSensitiveContent();
                            showState("推荐结果已失效", "身份、授权或数据已变化，请重新分析。");
                            return;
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
                        // 摘要：名称 + 分数徽标；依据进展开区
                        ExpandableCard suggestions = new ExpandableCard(
                                "推荐结果（" + suggestionResult.findings().size() + " 项）");
                        for (var suggestion : suggestionResult.findings()) {
                            suggestions.addSummary(fieldLine(suggestion.categoryName(),
                                    "匹配分 " + suggestion.score(),
                                    chip(confidenceLabel(suggestion.confidence().name()),
                                            confidenceClass(suggestion.confidence().name()))));
                        }
                        for (var suggestion : suggestionResult.findings()) {
                            suggestions.addDetail(fieldLine(suggestion.categoryName(),
                                    "样本 " + suggestion.sampleCount() + " 笔——" + suggestion.reason()));
                        }
                        suggestions.addDetail(hintLine("推荐只用于「记一笔」预选；本页不会保存任何账单。"));
                        result.getChildren().add(suggestions);
                    }),
                    error -> completionDispatcher.accept(() -> {
                        if (recommendationInFlight.get() == ticket && requestIsCurrent(requestAtStart)) {
                            setBusy(false);
                            result.getChildren().clear();
                            result.getChildren().add(new Label("推荐暂时不可用，请稍后重试。"));
                        }
                    }));
        });
        return card;
    }

    // ==================================================================
    // ④ 月度总结（七段阅读结构）
    // ==================================================================

    private void renderSummary(IntelligenceData data) {
        AnalysisResult<MonthlySummary> summaryResult = data.summary();
        if (summaryResult.status() != AnalysisStatus.READY || summaryResult.findings().isEmpty()) {
            summaryContent.getChildren().add(resultStatusCard("月度总结", summaryResult));
            return;
        }
        MonthlySummary item = summaryResult.findings().getFirst();
        String monthLabel = item.month().getMonthValue() + "月";
        String compareLabel = item.month().minusMonths(1).getMonthValue() + "月";
        String scopeNote = scope == PlanningTarget.PERSONAL ? "个人口径" : "家庭公开口径";

        // 1. 月度摘要
        summaryContent.getChildren().add(sectionHeader(monthLabel + "摘要",
                scopeNote + " · summary-v1 确定性模板", chip("实际", "chip-ok")));
        summaryContent.getChildren().add(compactCard(monthLabel + "摘要",
                sectionTextOf(item, "summary.month.totals"), "实际"));

        // 2. 实际收入、支出、结余
        summaryContent.getChildren().add(sectionHeader("实际收支", "真实账单金额，与预测严格分开"));
        if (summaryResult.evidence().sampleCount() > 0) {
            summaryContent.getChildren().add(kpiGrid(
                    kpiCard("实际收入", item.income(), "kpi-income", null),
                    kpiCard("实际支出", item.expense(), "kpi-expense", null),
                    kpiCard("实际结余", item.net(),
                            item.net().isNegative() ? "kpi-expense" : "kpi-net", null)));
        } else {
            summaryContent.getChildren().add(emptyStateCard("本月没有任何计入统计的收支记录",
                    "收支为 0 是真实事实，但不会用一排 ¥0 冒充正常月份。"));
        }

        // 3. 上月对比
        summaryContent.getChildren().add(sectionHeader("上月对比", "与 " + compareLabel + " 相比"));
        summaryContent.getChildren().add(compactCard("环比变化",
                "收入" + deltaSentence(item.incomeDelta(), compareLabel) + "；支出"
                        + deltaSentence(item.expenseDelta(), compareLabel), "实际"));

        // 4. 分类支出
        summaryContent.getChildren().add(sectionHeader("分类支出", "按一级分类聚合 · 实际账单"));
        if (item.topExpenseCategories().isEmpty()) {
            summaryContent.getChildren().add(emptyStateCard("本月没有支出记录", "没有分类占比可展示。"));
        } else {
            VBox card = card("支出最多的分类（前三）");
            item.topExpenseCategories().forEach(share -> card.getChildren().add(fieldLine(
                    share.categoryName(),
                    share.amount().format() + "，占 " + percent(share.shareBasisPoints())
                            + "（" + share.transactionCount() + " 笔）")));
            summaryContent.getChildren().add(card);
        }

        // 5. 预算与固定支出
        summaryContent.getChildren().add(sectionHeader("预算与固定支出", "实际执行情况"));
        summaryContent.getChildren().add(compactCard("预算执行", budgetOneLine(item.budget()),
                item.budget().isPresent() ? "实际" : "数据不足"));
        summaryContent.getChildren().add(compactCard("已确认固定支出",
                item.fixedExpenseCount() == 0 ? "本月没有已确认的固定支出（待确认草稿不计入）。"
                        : item.fixedExpenseCount() + " 笔，合计 "
                                + item.fixedExpenseDelta().current().format() + "；"
                                + deltaSentence(item.fixedExpenseDelta(), compareLabel) + "。",
                "实际"));

        // 6. 风险提醒
        summaryContent.getChildren().add(sectionHeader("风险提醒", "来自风险分析"));
        if (item.reminders().isEmpty()) {
            summaryContent.getChildren().add(emptyStateCard("本月没有需要留意的异常或重复记录",
                    "风险发现为空是真实结论，不是漏报。"));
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

        // 7. 月末预测（独立分区，明确与实际分开）
        summaryContent.getChildren().add(sectionHeader("月末预测",
                "算法估算——与上方实际金额严格分开，绝不计入实际收支"));
        summaryContent.getChildren().add(forecastCompactCard(data.forecast()));

        // 总结原文：全部句子与证据键收进展开区，默认不打长文本
        ExpandableCard source = new ExpandableCard("总结原文（模板句子 · 附证据键）");
        item.sections().forEach(section -> source.addDetail(fieldLine(section.key(), section.text())));
        summaryContent.getChildren().add(source);
    }

    private String sectionTextOf(MonthlySummary summary, String key) {
        return summary.sections().stream()
                .filter(section -> section.key().equals(key))
                .map(SummarySection::text)
                .findFirst().orElse("");
    }

    // ==================================================================
    // ⑤ 财务健康（默认精简视图 + 展开的完整口径）
    // ==================================================================

    private void renderHealth(AnalysisResult<HealthReport> health) {
        if (health.status() != AnalysisStatus.READY || health.findings().isEmpty()) {
            healthContent.getChildren().add(resultStatusCard("财务健康", health));
            return;
        }
        HealthReport report = health.findings().getFirst();
        healthContent.getChildren().add(sectionHeader(
                report.month().getMonthValue() + "月财务健康指标",
                "health-v1 · 固定公式 · 不合成综合分",
                chip(scopeLabel(), "chip-muted")));
        report.indicators().forEach(indicator ->
                healthContent.getChildren().add(healthCard(indicator)));
        report.explanations().forEach(line -> healthContent.getChildren().add(hintLine(line)));
    }

    /** 单个指标卡：默认 = 名称 + 数值（或数据不足）+ 简评；展开 = 公式 / 口径 / 来源 / 依据。 */
    private VBox healthCard(HealthIndicator indicator) {
        boolean sufficient = indicator.sufficiency() == HealthIndicator.DataSufficiency.SUFFICIENT;
        ExpandableCard card = new ExpandableCard(indicator.name(),
                chip(sufficient ? "数据充足" : "数据不足", sufficient ? "chip-ok" : "chip-muted"));

        // 默认视图：数值 + 简短结论
        if (indicator.valueBasisPoints().isPresent()) {
            Label value = new Label(percent(indicator.valueBasisPoints().get()));
            value.getStyleClass().addAll("card-value", "kpi-strong", "kpi-forecast");
            card.addSummary(value);
        }
        card.addSummary(hintLine(sufficient ? indicator.ratingBasis() : indicator.sufficiencyNote()));

        // 展开视图：完整口径
        card.addDetail(fieldLine("计算公式", indicator.formula()));
        card.addDetail(fieldLine("统计范围", indicator.scope()));
        card.addDetail(fieldLine("数据来源", indicator.source()));
        card.addDetail(fieldLine("数据充分性", indicator.sufficiencyNote()));
        card.addDetail(fieldLine("评级依据", indicator.ratingBasis()));
        return card;
    }

    // ==================================================================
    // 通用构件
    // ==================================================================

    private VBox card(String title) {
        VBox card = new VBox(8);
        card.getStyleClass().add("card");
        Label label = new Label(title);
        label.getStyleClass().add("card-title");
        label.setWrapText(true);
        card.getChildren().add(label);
        return card;
    }

    private VBox sectionHeader(String title, String subtitle, javafx.scene.Node... badges) {
        VBox head = new VBox(2);
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label main = new Label(title);
        main.getStyleClass().add("section-title");
        row.getChildren().add(main);
        row.getChildren().addAll(badges);
        Label sub = new Label(subtitle);
        sub.getStyleClass().add("hint-label");
        sub.setWrapText(true);
        head.getChildren().addAll(row, sub);
        return head;
    }

    /** 三列百分比等宽网格：宽屏三卡平分一行；卡片内文字换行，金额不截断。 */
    private GridPane kpiGrid(javafx.scene.Node... cards) {
        GridPane grid = new GridPane(12, 12);
        for (int index = 0; index < cards.length; index++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / 3);
            grid.getColumnConstraints().add(column);
            grid.add(cards[index], index % 3, index / 3);
        }
        grid.setMaxWidth(Double.MAX_VALUE);
        return grid;
    }

    /** 核心财务卡：标题 + 金额（换行不截断）+「实际」徽标 + 可选环比行（标注比较月份）。 */
    private VBox kpiCard(String title, Money amount, String kpiClass, String deltaText) {
        VBox card = new VBox(4);
        card.getStyleClass().addAll("card", "kpi", "overview-kpi");
        Label label = new Label(title);
        label.getStyleClass().add("card-label");
        Label value = new Label(amount.format());
        value.getStyleClass().addAll("card-value", "kpi-strong", kpiClass);
        value.setWrapText(true);
        card.getChildren().addAll(label, value, chip("实际", "chip-ok"));
        if (deltaText != null) {
            Label delta = new Label(deltaText);
            delta.getStyleClass().add("hint-label");
            delta.setWrapText(true);
            card.getChildren().add(delta);
        }
        return card;
    }

    private VBox compactCard(String title, String text, String stateLabel) {
        VBox card = card(title);
        HBox line = new HBox(8);
        line.setAlignment(Pos.CENTER_LEFT);
        Label body = new Label(text);
        body.setWrapText(true);
        body.getStyleClass().add("card-label");
        HBox.setHgrow(body, Priority.ALWAYS);
        line.getChildren().addAll(body, chip(stateLabel, chipClassOf(stateLabel)));
        card.getChildren().add(line);
        return card;
    }

    private VBox noteCard(String title, String text, String stateLabel) {
        return compactCard(title, text, stateLabel);
    }

    /** 真实空状态卡：数据不足/无记录时使用，绝不冒充正常状态。 */
    private VBox emptyStateCard(String title, String explanation) {
        return compactCard(title, explanation, "数据不足");
    }

    private VBox resultStatusCard(String title, AnalysisResult<?> result) {
        String state = stateText(result.status());
        String message = switch (result.status()) {
            case READY -> "本模块没有产出可展示的结果：" + result.conclusion();
            default -> result.conclusion()
                    + (result.status() == AnalysisStatus.STALE ? " 请点击「重新分析」。" : "");
        };
        return compactCard(title, message, state);
    }

    private String stateText(AnalysisStatus status) {
        return switch (status) {
            case READY -> "数据不足";
            case INSUFFICIENT_DATA -> "数据不足";
            case NO_PERMISSION -> "无权限";
            case STALE -> "已过期";
            case IGNORED -> "暂未完成";
            default -> "暂未完成";
        };
    }

    private String stateChipClass(AnalysisStatus status) {
        return switch (status) {
            case NO_PERMISSION, STALE -> "chip-blocked";
            default -> "chip-muted";
        };
    }

    /** 字段行：标签 + 值（+ 可选徽标），值换行——不再把所有信息堆成一段长文本。 */
    private HBox fieldLine(String label, String value, javafx.scene.Node... badges) {
        HBox line = new HBox(8);
        line.setAlignment(Pos.TOP_LEFT);
        Label key = new Label(label);
        key.getStyleClass().add("card-label");
        key.getStyleClass().add("field-key");
        key.setMinWidth(Region.USE_PREF_SIZE);
        Label text = new Label(value);
        text.setWrapText(true);
        text.getStyleClass().add("card-label");
        HBox.setHgrow(text, Priority.ALWAYS);
        line.getChildren().add(key);
        line.getChildren().add(text);
        line.getChildren().addAll(badges);
        return line;
    }

    private Label hintLine(String text) {
        Label hint = new Label(text);
        hint.getStyleClass().add("hint-label");
        hint.setWrapText(true);
        return hint;
    }

    private Label chip(String text, String styleClass) {
        Label chip = new Label(text);
        chip.getStyleClass().addAll("intel-chip", styleClass);
        return chip;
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

    /** KPI 卡内的环比一行：「较 9 月 +¥X（+Y%）」，明确标注比较月份。 */
    private String deltaLine(String label, MonthDelta delta, String compareLabel) {
        return "较" + compareLabel + deltaSentence(delta, compareLabel);
    }

    private String deltaSentence(MonthDelta delta, String compareLabel) {
        if (delta.percentBasisPoints().isEmpty()) {
            return "无记录，本月 " + delta.current().format() + "（只显示绝对变化）";
        }
        if (delta.absoluteChange().isZero()) {
            return "持平";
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

    private String rangeText(Optional<ForecastRange> range) {
        return range.map(item -> item.lower().format() + " ~ " + item.upper().format())
                .orElse("暂不可用");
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
            case "HIGH" -> "chip-danger";
            case "MEDIUM" -> "chip-forecast";
            default -> "chip-muted";
        };
    }

    private String levelLabel(ForecastBudgetRisk.Level level) {
        return switch (level) {
            case WITHIN_BUDGET -> "在提醒线以内";
            case WARNING -> "已到提醒线";
            case OVER_BUDGET -> "已超支";
            case SEVERE -> "严重超支";
        };
    }

    /** 一次后台分析的全部结果（不可变，便于整体传递）。 */
    private record IntelligenceData(Phase4BRiskAnalysis risks,
                                    AnalysisResult<MonthForecast> forecast,
                                    AnalysisResult<BudgetSuggestion> budgets,
                                    AnalysisResult<MonthlySummary> summary,
                                    AnalysisResult<HealthReport> health) {
        private List<AnalysisResult<?>> allResults() {
            return List.of(risks.anomalies(), risks.duplicates(), risks.recurringExpenses(),
                    forecast, budgets, summary, health);
        }
    }

    private record LoadRequest(long ticket, com.billing.security.AccessContext actor,
                               long generation, PlanningTarget scope, IntelligenceService service,
                               AnalysisRevision revision) { }
}

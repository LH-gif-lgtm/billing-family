package com.billing.ui.report;

import com.billing.app.AppContext;
import com.billing.domain.BudgetLevel;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TxnType;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.MemberReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.security.AccessContext;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.PageController;
import com.billing.ui.control.EmptyState;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.viewmodel.ReportCenterViewModel;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/** P5-2 专业报表工作台控制器：只做绑定、异步调度与展示，不计算财务数字。 */
public class ReportCenterController implements PageController {

    @FXML private ComboBox<ReportPeriod> periodBox;
    @FXML private Button btnPrevious;
    @FXML private Button btnNext;
    @FXML private Button btnCurrent;
    @FXML private DatePicker customStart;
    @FXML private DatePicker customEnd;
    @FXML private ComboBox<ComparisonMode> comparisonBox;
    @FXML private ComboBox<Integer> topNBox;
    @FXML private Button btnRefresh;
    @FXML private Button btnCancel;
    @FXML private Label metadataLabel;
    @FXML private HBox summaryBox;
    @FXML private Label overviewTotals;
    @FXML private Label overviewComparison;
    @FXML private Label overviewMessage;
    @FXML private PieChart categoryPie;
    @FXML private TableView<CategoryRow> expenseTable;
    @FXML private TableColumn<CategoryRow, String> colExpenseCategory;
    @FXML private TableColumn<CategoryRow, String> colExpenseAmount;
    @FXML private TableColumn<CategoryRow, String> colExpenseShare;
    @FXML private TableColumn<CategoryRow, String> colExpenseCount;
    @FXML private TableColumn<CategoryRow, String> colExpenseChange;
    @FXML private TableView<CategoryRow> incomeTable;
    @FXML private TableColumn<CategoryRow, String> colIncomeCategory;
    @FXML private TableColumn<CategoryRow, String> colIncomeAmount;
    @FXML private TableColumn<CategoryRow, String> colIncomeShare;
    @FXML private TableColumn<CategoryRow, String> colIncomeCount;
    @FXML private TableColumn<CategoryRow, String> colIncomeChange;
    @FXML private TableView<MemberRow> memberTable;
    @FXML private TableColumn<MemberRow, String> colMemberName;
    @FXML private TableColumn<MemberRow, String> colMemberIncome;
    @FXML private TableColumn<MemberRow, String> colMemberExpense;
    @FXML private TableColumn<MemberRow, String> colMemberNet;
    @FXML private TableColumn<MemberRow, String> colMemberShare;
    @FXML private TableColumn<MemberRow, String> colMemberChange;
    @FXML private Label accountNotice;
    @FXML private TableView<AccountRow> accountTable;
    @FXML private TableColumn<AccountRow, String> colAccountName;
    @FXML private TableColumn<AccountRow, String> colAccountType;
    @FXML private TableColumn<AccountRow, String> colAccountIncome;
    @FXML private TableColumn<AccountRow, String> colAccountExpense;
    @FXML private TableColumn<AccountRow, String> colAccountTransferIn;
    @FXML private TableColumn<AccountRow, String> colAccountTransferOut;
    @FXML private TableColumn<AccountRow, String> colAccountAdjust;
    @FXML private TableColumn<AccountRow, String> colAccountCount;
    @FXML private TableColumn<AccountRow, String> colAccountCurrent;
    @FXML private TableColumn<AccountRow, String> colAccountComplete;
    @FXML private Label budgetSummary;
    @FXML private TableView<BudgetRow> budgetTable;
    @FXML private TableColumn<BudgetRow, String> colBudgetName;
    @FXML private TableColumn<BudgetRow, String> colBudgetAmount;
    @FXML private TableColumn<BudgetRow, String> colBudgetUsed;
    @FXML private TableColumn<BudgetRow, String> colBudgetRemaining;
    @FXML private TableColumn<BudgetRow, String> colBudgetRatio;
    @FXML private TableColumn<BudgetRow, String> colBudgetLevel;
    @FXML private TableColumn<BudgetRow, String> colBudgetVariance;
    @FXML private Label annualSummary;
    @FXML private LineChart<String, Number> annualTrend;
    @FXML private CategoryAxis annualXAxis;
    @FXML private NumberAxis annualYAxis;
    @FXML private TableView<MonthRow> monthTable;
    @FXML private TableColumn<MonthRow, String> colMonthLabel;
    @FXML private TableColumn<MonthRow, String> colMonthIncome;
    @FXML private TableColumn<MonthRow, String> colMonthExpense;
    @FXML private TableColumn<MonthRow, String> colMonthNet;
    @FXML private Label scopeLabel;
    @FXML private Label generatedLabel;
    @FXML private VBox stateBanner;
    @FXML private Label stateTitle;
    @FXML private Label stateMessage;
    @FXML private Button btnRetry;
    @FXML private VBox loadingOverlay;
    @FXML private Label loadingLabel;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private ReportCenterViewModel viewModel;
    private Task<ReportCenterViewModel.Bundle> activeTask;
    private long requestTicket;
    private AccessContext requestActor;
    private long requestGeneration;
    private DateRange currentRange;

    @FXML
    private void initialize() {
        viewModel = new ReportCenterViewModel(AppContext.current().services().reportQueryService());
        configureSelectors();
        configureTables();
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);
        btnRefresh.setOnAction(event -> startLoad());
        btnRetry.setOnAction(event -> startLoad());
        btnCancel.setOnAction(event -> cancelLoad());
        btnPrevious.setOnAction(event -> navigate(-1));
        btnNext.setOnAction(event -> navigate(1));
        btnCurrent.setOnAction(event -> {
            periodBox.setValue(ReportPeriod.THIS_MONTH);
            startLoad();
        });
        periodBox.valueProperty().addListener((observable, old, value) -> onPeriodChanged(value));
        comparisonBox.valueProperty().addListener((observable, old, value) -> startLoad());
        topNBox.valueProperty().addListener((observable, old, value) -> startLoad());
        customStart.valueProperty().addListener((observable, old, value) -> customDateChanged());
        customEnd.valueProperty().addListener((observable, old, value) -> customDateChanged());
        showPeriodFields(false);
    }

    @Override
    public void onShow() {
        startLoad();
    }

    @Override
    public boolean canLeave() {
        cancelLoad();
        return true;
    }

    private void configureSelectors() {
        periodBox.setItems(FXCollections.observableArrayList(ReportPeriod.values()));
        periodBox.setConverter(new StringConverter<>() {
            @Override public String toString(ReportPeriod value) { return value == null ? "" : value.label(); }
            @Override public ReportPeriod fromString(String text) { return null; }
        });
        periodBox.setValue(ReportPeriod.THIS_MONTH);
        comparisonBox.setItems(FXCollections.observableArrayList(ComparisonMode.values()));
        comparisonBox.setConverter(new StringConverter<>() {
            @Override public String toString(ComparisonMode value) {
                if (value == null) return "";
                return switch (value) {
                    case NONE -> "不比较";
                    case PREVIOUS_PERIOD -> "较上一期";
                    case YEAR_OVER_YEAR -> "较去年同期";
                };
            }
            @Override public ComparisonMode fromString(String text) { return null; }
        });
        comparisonBox.setValue(ComparisonMode.PREVIOUS_PERIOD);
        topNBox.setItems(FXCollections.observableArrayList(5, 10, 20, 0));
        topNBox.setConverter(new StringConverter<>() {
            @Override public String toString(Integer value) {
                return value == null || value == 0 ? "全部分类" : "TOP " + value;
            }
            @Override public Integer fromString(String text) { return null; }
        });
        topNBox.setValue(10);
    }

    private void configureTables() {
        expenseTable.setItems(FXCollections.observableArrayList());
        incomeTable.setItems(FXCollections.observableArrayList());
        memberTable.setItems(FXCollections.observableArrayList());
        accountTable.setItems(FXCollections.observableArrayList());
        budgetTable.setItems(FXCollections.observableArrayList());
        monthTable.setItems(FXCollections.observableArrayList());

        colExpenseCategory.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().path()));
        colExpenseAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colExpenseShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colExpenseCount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().count()));
        colExpenseChange.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().change()));
        colIncomeCategory.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().path()));
        colIncomeAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colIncomeShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colIncomeCount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().count()));
        colIncomeChange.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().change()));
        colMemberName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colMemberIncome.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().income()));
        colMemberExpense.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().expense()));
        colMemberNet.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().net()));
        colMemberShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colMemberChange.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().change()));
        colAccountName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colAccountType.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().type()));
        colAccountIncome.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().income()));
        colAccountExpense.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().expense()));
        colAccountTransferIn.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().transferIn()));
        colAccountTransferOut.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().transferOut()));
        colAccountAdjust.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().adjustment()));
        colAccountCount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().count()));
        colAccountCurrent.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().current()));
        colAccountComplete.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().complete()));
        colBudgetName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colBudgetAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().budget()));
        colBudgetUsed.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().used()));
        colBudgetRemaining.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().remaining()));
        colBudgetRatio.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().ratio()));
        colBudgetLevel.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().level()));
        colBudgetVariance.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().variance()));
        colMonthLabel.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().label()));
        colMonthIncome.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().income()));
        colMonthExpense.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().expense()));
        colMonthNet.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().net()));

        expenseTable.setPlaceholder(EmptyState.forTable("report", "当前范围没有支出", "调整日期或筛选后再看。"));
        incomeTable.setPlaceholder(EmptyState.forTable("report", "当前范围没有收入", "调整日期或筛选后再看。"));
        memberTable.setPlaceholder(EmptyState.forTable("member", "没有成员数据", "当前范围没有可见的收支记录。"));
        accountTable.setPlaceholder(EmptyState.forTable("account", "没有可见账户", "当前身份没有可见账户。"));
        budgetTable.setPlaceholder(EmptyState.forTable("budget", "没有预算", "当前范围没有可见预算。"));
        monthTable.setPlaceholder(EmptyState.forTable("report", "没有年度数据", "当前年度没有可见收支。"));
        expenseTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && expenseTable.getSelectionModel().getSelectedItem() != null) {
                CategoryRow row = expenseTable.getSelectionModel().getSelectedItem();
                openDrilldown(TxnType.EXPENSE, row.categoryId(), null);
            }
        });
        incomeTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && incomeTable.getSelectionModel().getSelectedItem() != null) {
                CategoryRow row = incomeTable.getSelectionModel().getSelectedItem();
                openDrilldown(TxnType.INCOME, row.categoryId(), null);
            }
        });
        accountTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && accountTable.getSelectionModel().getSelectedItem() != null) {
                openDrilldown(null, null, accountTable.getSelectionModel().getSelectedItem().accountId());
            }
        });
    }

    private void openDrilldown(TxnType type, Long categoryId, Long accountId) {
        if (currentRange == null || currentRange.from().getDayOfMonth() != 1
                || !currentRange.to().equals(currentRange.from()
                        .withDayOfMonth(currentRange.from().lengthOfMonth()))) {
            return;
        }
        PageNavigator.openTxnDrilldown(new PageNavigator.TxnDrilldown(
                YearMonth.from(currentRange.from()), type, categoryId, accountId));
    }

    private void startLoad() {
        var services = AppContext.current().services();
        AccessContext actor = services.securitySession().currentOrNull();
        if (actor == null) {
            cancelActiveTask();
            clearData();
            showState("需要登录", "登录家庭成员后才能查看专业报表。", false);
            return;
        }
        ReportPeriod period = periodBox.getValue() == null ? ReportPeriod.THIS_MONTH : periodBox.getValue();
        DateRange custom = null;
        if (period == ReportPeriod.CUSTOM) {
            if (customStart.getValue() == null || customEnd.getValue() == null) {
                showState("请选择自定义范围", "自定义报表需要开始日期和结束日期。", false);
                return;
            }
            if (customEnd.getValue().isBefore(customStart.getValue())) {
                showState("日期范围无效", "结束日期不能早于开始日期。", false);
                return;
            }
            custom = new DateRange(customStart.getValue(), customEnd.getValue());
        }
        cancelActiveTask();
        final long ticket = ++requestTicket;
        requestActor = actor;
        requestGeneration = services.securitySession().generation();
        final DateRange range = custom;
        final ComparisonMode comparison = comparisonBox.getValue() == null
                ? ComparisonMode.NONE : comparisonBox.getValue();
        final int topN = topNBox.getValue() == null ? 0 : topNBox.getValue();
        showState("", "", false);
        loading.set(true);
        setBusy(true);
        activeTask = FxBackgroundTasks.submitTask(
                () -> viewModel.load(actor, period, range, comparison, topN),
                bundle -> {
                    if (!isCurrent(ticket, actor)) return;
                    hideLoading(true);
                    setBusy(false);
                    apply(bundle);
                },
                failure -> {
                    if (!isCurrent(ticket, actor)) return;
                    hideLoading(true);
                    setBusy(false);
                    clearData();
                    showState("报表加载失败", "账本数据没有被修改，请稍后重试。", true);
                });
    }

    private void cancelLoad() {
        if (activeTask != null) {
            activeTask.cancel(true);
            activeTask = null;
        }
        requestTicket++;
        hideLoading(true);
        setBusy(false);
        showState("已取消", "本次报表查询已取消。", true);
    }

    private void cancelActiveTask() {
        if (activeTask != null) {
            activeTask.cancel(true);
            activeTask = null;
        }
    }

    private boolean isCurrent(long ticket, AccessContext actor) {
        var services = AppContext.current().services();
        return ticket == requestTicket
                && services.securitySession().generation() == requestGeneration
                && java.util.Objects.equals(services.securitySession().currentOrNull(), actor);
    }

    private void apply(ReportCenterViewModel.Bundle bundle) {
        if (bundle.summary().status() == ReportStatus.NO_PERMISSION) {
            clearData();
            showState("无权限", "当前身份无权读取这份报表。", false);
            return;
        }
        if (bundle.summary().status() == ReportStatus.FAILED) {
            clearData();
            showState("报表读取失败", "账本数据没有被修改，请稍后重试。", true);
            return;
        }
        if (bundle.summary().metadata() != null) {
            var metadata = bundle.summary().metadata();
            currentRange = metadata.range();
            metadataLabel.setText(String.format("%s · %s%s", metadata.title(), metadata.range().label(),
                    metadata.comparisonRange() == null ? "" : " · 对比 " + metadata.comparisonRange().label()));
            scopeLabel.setText(metadata.scopeNote());
            generatedLabel.setText("生成于 " + metadata.generatedAt());
        }
        applySummary(bundle.summary());
        applyCategories(bundle.expenseCategories(), expenseTable, true);
        applyCategories(bundle.incomeCategories(), incomeTable, false);
        applyMembers(bundle.members());
        applyAccounts(bundle.accounts());
        applyBudget(bundle.budget());
        applyAnnual(bundle.annual());
        if (bundle.summary().status() == ReportStatus.EMPTY) {
            showState("当前范围没有数据", "没有可展示的收支；空数据不会显示成 0。", false);
        }
    }

    private void applySummary(ReportResult<ReportSummary> result) {
        summaryBox.getChildren().clear();
        if (result.data() == null) {
            overviewTotals.setText("暂无汇总");
            overviewComparison.setText("");
            overviewMessage.setText(result.message());
            return;
        }
        ReportSummary summary = result.data();
        PeriodTotals totals = summary.totals();
        summaryBox.getChildren().addAll(
                card("收入", totals.income().format(), totals.incomeCount() + " 笔", "kpi-income"),
                card("支出", totals.expense().format(), totals.expenseCount() + " 笔", "kpi-expense"),
                card("结余", totals.net().format(), totals.netText(), "kpi-net"),
                card("收支笔数", String.valueOf(totals.totalCount()), "可见范围内", "kpi-normal"),
                card("平均支出", summary.averageExpense().format(), "按可见支出笔数", "kpi-normal"));
        overviewTotals.setText(String.format("收入 %s · 支出 %s · 结余 %s",
                totals.income().format(), totals.expense().format(), totals.netText()));
        overviewComparison.setText(comparisonText(summary.comparison()));
        overviewMessage.setText(result.status() == ReportStatus.EMPTY ? result.message() : "");
    }

    private VBox card(String title, String value, String hint, String styleClass) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("card-title");
        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().addAll("card-value", styleClass);
        valueLabel.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        Label hintLabel = new Label(hint);
        hintLabel.getStyleClass().add("hint-label");
        hintLabel.setWrapText(true);
        VBox box = new VBox(4, titleLabel, valueLabel, hintLabel);
        box.getStyleClass().addAll("card", "metric-card");
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private String comparisonText(ReportComparison comparison) {
        if (comparison == null || comparison.availability() == ReportComparison.Availability.NOT_REQUESTED) {
            return "未选择比较期";
        }
        if (comparison.availability() == ReportComparison.Availability.NO_DATA) {
            return "比较期与当前期都没有数据";
        }
        if (comparison.availability() == ReportComparison.Availability.ZERO_BASE) {
            return "比较期基数为 0，不计算百分比";
        }
        return String.format("较上期：收入 %s（%s） · 支出 %s（%s） · 结余 %s（%s）",
                comparison.incomeDelta().format(), percent(comparison.incomePercent()),
                comparison.expenseDelta().format(), percent(comparison.expensePercent()),
                comparison.netDelta().format(), percent(comparison.netPercent()));
    }

    private void applyCategories(ReportResult<CategoryReport> result, TableView<CategoryRow> table,
            boolean expense) {
        if (result.data() == null) {
            table.getItems().clear();
            if (expense) categoryPie.setData(FXCollections.observableArrayList());
            return;
        }
        List<CategoryRow> rows = result.data().rows().stream()
                .map(row -> new CategoryRow(row.categoryId(), row.path(), row.amount().format(),
                        percent(row.shareBasisPoints()), row.count() + " 笔",
                        percent(row.changePercent()))).toList();
        table.setItems(FXCollections.observableArrayList(rows));
        if (expense) {
            List<PieChart.Data> data = result.data().rows().stream()
                    .filter(row -> row.amount().isPositive())
                    .map(row -> new PieChart.Data(row.path(), row.amount().toYuan().doubleValue()))
                    .toList();
            categoryPie.setData(FXCollections.observableArrayList(data));
            categoryPie.setLabelsVisible(false);
            categoryPie.setLegendVisible(true);
            categoryPie.setLegendSide(javafx.geometry.Side.RIGHT);
            categoryPie.setTitle(data.isEmpty() ? "当前范围没有支出" : "");
        }
    }

    private void applyMembers(ReportResult<MemberReport> result) {
        if (result.data() == null) {
            memberTable.getItems().clear();
            return;
        }
        memberTable.setItems(FXCollections.observableArrayList(result.data().rows().stream()
                .map(row -> new MemberRow(row.name(), row.income().format(), row.expense().format(),
                        row.net().format(), percent(row.shareBasisPoints()),
                        percent(row.changePercent()))).toList()));
    }

    private void applyAccounts(ReportResult<AccountFlowReport> result) {
        if (result.data() == null) {
            accountTable.getItems().clear();
            accountNotice.setText(result.message());
            return;
        }
        accountTable.setItems(FXCollections.observableArrayList(result.data().rows().stream()
                .map(row -> new AccountRow(row.accountId(), row.accountName(), row.typeLabel(), row.income().format(),
                        row.expense().format(), row.transferIn().format(), row.transferOut().format(),
                        row.adjustment().format(), row.txnCount() + " 笔", row.currentBalance().format(),
                        row.periodComplete() ? "期间可见流水完整" : "仅可见流水，不可完整对账"))
                .toList()));
        accountNotice.setText("本报表仅统计当前身份有权查看的交易；当前余额不是本期期末余额，不能用于完整账户对账。");
    }

    private void applyBudget(ReportResult<BudgetVarianceReport> result) {
        if (result.data() == null) {
            budgetTable.getItems().clear();
            budgetSummary.setText(result.message());
            return;
        }
        BudgetVarianceReport report = result.data();
        budgetTable.setItems(FXCollections.observableArrayList(report.rows().stream()
                .map(row -> new BudgetRow(row.name(), row.budget().format(), row.used().format(),
                        row.remaining().format(), percent(row.ratioBasisPoints()),
                        row.level().label(), row.variance().format())).toList()));
        budgetSummary.setText(String.format("预算 %s · 已用 %s · 剩余 %s · %s",
                report.totalBudget().format(), report.totalUsed().format(),
                report.totalRemaining().format(),
                report.rows().stream().anyMatch(BudgetVarianceReport.Row::overBudget)
                        ? "存在超支" : "未超支"));
    }

    private void applyAnnual(ReportResult<AnnualReport> result) {
        if (result.data() == null) {
            monthTable.getItems().clear();
            annualSummary.setText(result.message());
            annualTrend.getData().clear();
            return;
        }
        AnnualReport report = result.data();
        annualSummary.setText(String.format("%d 年 · 收入 %s · 支出 %s · 结余 %s",
                report.year(), report.summary().totals().income().format(),
                report.summary().totals().expense().format(),
                report.summary().totals().net().format()));
        monthTable.setItems(FXCollections.observableArrayList(report.months().stream()
                .map(row -> new MonthRow(row.label(), row.totals().income().format(),
                        row.totals().expense().format(), row.totals().net().format())).toList()));
        XYChart.Series<String, Number> income = series("收入", "series-income");
        XYChart.Series<String, Number> expense = series("支出", "series-expense");
        for (AnnualReport.MonthRow row : report.months()) {
            income.getData().add(new XYChart.Data<>(row.label(), row.totals().income().toYuan()));
            expense.getData().add(new XYChart.Data<>(row.label(), row.totals().expense().toYuan()));
        }
        annualTrend.getData().setAll(List.of(income, expense));
    }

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

    private void onPeriodChanged(ReportPeriod period) {
        showPeriodFields(period == ReportPeriod.CUSTOM);
        if (period != ReportPeriod.CUSTOM) {
            startLoad();
        }
    }

    private void navigate(int direction) {
        ReportPeriod period = periodBox.getValue() == null ? ReportPeriod.THIS_MONTH : periodBox.getValue();
        if (period == ReportPeriod.CUSTOM) {
            if (customStart.getValue() == null || customEnd.getValue() == null) {
                return;
            }
            long days = customStart.getValue().until(customEnd.getValue()).getDays() + 1;
            customStart.setValue(customStart.getValue().plusDays(direction * days));
            customEnd.setValue(customEnd.getValue().plusDays(direction * days));
            startLoad();
            return;
        }
        ReportPeriod next = switch (period) {
            case THIS_MONTH, LAST_MONTH -> direction < 0 ? ReportPeriod.LAST_MONTH : ReportPeriod.THIS_MONTH;
            case THIS_QUARTER, LAST_QUARTER -> direction < 0 ? ReportPeriod.LAST_QUARTER : ReportPeriod.THIS_QUARTER;
            case THIS_YEAR, LAST_YEAR -> direction < 0 ? ReportPeriod.LAST_YEAR : ReportPeriod.THIS_YEAR;
            case CUSTOM -> period;
        };
        periodBox.setValue(next);
    }

    private void customDateChanged() {
        if (periodBox.getValue() == ReportPeriod.CUSTOM
                && customStart.getValue() != null && customEnd.getValue() != null) {
            startLoad();
        }
    }

    private void showPeriodFields(boolean visible) {
        customStart.setVisible(visible);
        customStart.setManaged(visible);
        customEnd.setVisible(visible);
        customEnd.setManaged(visible);
    }

    private void setBusy(boolean busy) {
        btnRefresh.setDisable(busy);
        btnCancel.setVisible(busy);
        btnCancel.setManaged(busy);
        btnPrevious.setDisable(busy);
        btnNext.setDisable(busy);
        btnCurrent.setDisable(busy);
        periodBox.setDisable(busy);
        comparisonBox.setDisable(busy);
        topNBox.setDisable(busy);
    }

    private void hideLoading(boolean animate) {
        loading.set(false);
        btnCancel.setVisible(false);
        btnCancel.setManaged(false);
    }

    private void showState(String title, String message, boolean retry) {
        if (title == null || title.isBlank()) {
            stateBanner.setVisible(false);
            stateBanner.setManaged(false);
            return;
        }
        stateTitle.setText(title);
        stateMessage.setText(message);
        btnRetry.setVisible(retry);
        btnRetry.setManaged(retry);
        stateBanner.setVisible(true);
        stateBanner.setManaged(true);
    }

    private void clearData() {
        summaryBox.getChildren().clear();
        expenseTable.getItems().clear();
        incomeTable.getItems().clear();
        memberTable.getItems().clear();
        accountTable.getItems().clear();
        budgetTable.getItems().clear();
        monthTable.getItems().clear();
        categoryPie.setData(FXCollections.observableArrayList());
        annualTrend.getData().clear();
        overviewTotals.setText("");
        overviewComparison.setText("");
        overviewMessage.setText("");
        metadataLabel.setText("");
        scopeLabel.setText("");
        generatedLabel.setText("");
        accountNotice.setText("");
        budgetSummary.setText("");
        annualSummary.setText("");
    }

    private static String percent(long basisPoints) {
        return (basisPoints / 100) + "%";
    }

    private static String percent(OptionalInt value) {
        return value.isPresent() ? (value.getAsInt() >= 0 ? "+" : "") + value.getAsInt() + "%" : "—";
    }

    private Window window() {
        return summaryBox.getScene() == null ? null : summaryBox.getScene().getWindow();
    }

    public record CategoryRow(long categoryId, String path, String amount, String share,
                              String count, String change) { }
    public record MemberRow(String name, String income, String expense, String net,
                            String share, String change) { }
    public record AccountRow(long accountId, String name, String type, String income, String expense,
                             String transferIn, String transferOut, String adjustment,
                             String count, String current, String complete) { }
    public record BudgetRow(String name, String budget, String used, String remaining,
                            String ratio, String level, String variance) { }
    public record MonthRow(String label, String income, String expense, String net) { }
}

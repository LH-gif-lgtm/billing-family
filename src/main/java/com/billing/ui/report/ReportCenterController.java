package com.billing.ui.report;

import com.billing.app.AppContext;
import com.billing.app.TradeServices;
import com.billing.ui.FxBackgroundTasks;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import com.billing.domain.BudgetLevel;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TxnType;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetAttributionReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.ExpenseStructureReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportComparison;
import com.billing.report.ReportDetailReport;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.SavingsReport;
import com.billing.report.StructuralReport;
import com.billing.report.TimeDistributionReport;
import com.billing.security.AccessContext;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.PageController;
import com.billing.ui.control.EmptyState;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.viewmodel.ReportCenterViewModel;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CancellationException;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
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
    @FXML private Button btnExportCsv;
    @FXML private Button btnExportXlsx;
    @FXML private Button btnPrint;
    @FXML private Button btnRefresh;
    @FXML private Button btnCancel;
    @FXML private Label metadataLabel;
    @FXML private TabPane tabPane;
    @FXML private Tab tabOverview;
    @FXML private Tab tabCategory;
    @FXML private Tab tabMember;
    @FXML private Tab tabStructure;
    @FXML private Tab tabAccount;
    @FXML private Tab tabBudget;
    @FXML private Tab tabAnnual;
    @FXML private Tab tabTradeOverview;
    @FXML private Tab tabTradeProfit;
    @FXML private Tab tabTradeAging;
    @FXML private Tab tabTradeVouchers;
    @FXML private Button btnTradeOverviewRefresh;
    @FXML private Button btnTradeOverviewExport;
    @FXML private Button btnTradeOverviewPrint;
    @FXML private Button btnTradeProfitRefresh;
    @FXML private Button btnTradeProfitExport;
    @FXML private Button btnTradeProfitPrint;
    @FXML private Button btnTradeAgingRefresh;
    @FXML private Button btnTradeAgingExport;
    @FXML private Button btnTradeAgingPrint;
    @FXML private Button btnTradeVouchersRefresh;
    @FXML private Button btnTradeVouchersTrace;
    @FXML private Button btnTradeVouchersExport;
    @FXML private Button btnTradeVouchersPrint;
    @FXML private Label tradeOverviewState;
    @FXML private Label tradeProfitState;
    @FXML private Label tradeAgingState;
    @FXML private Label tradeVouchersState;
    @FXML private TableView<TradeRow> tradeSummaryTable;
    @FXML private TableColumn<TradeRow, String> colTradeSummaryMetric;
    @FXML private TableColumn<TradeRow, String> colTradeSummaryValue;
    @FXML private TableView<TradeRow> tradeArApTable;
    @FXML private TableColumn<TradeRow, String> colTradeArApMetric;
    @FXML private TableColumn<TradeRow, String> colTradeArApValue;
    @FXML private TableView<TradeRow> tradeFundTable;
    @FXML private TableColumn<TradeRow, String> colTradeFundAccount;
    @FXML private TableColumn<TradeRow, String> colTradeFundType;
    @FXML private TableColumn<TradeRow, String> colTradeFundNet;
    @FXML private TableView<TradeRow> tradeProfitTable;
    @FXML private TableColumn<TradeRow, String> colTradeProfitMetric;
    @FXML private TableColumn<TradeRow, String> colTradeProfitValue;
    @FXML private TableView<TradeRow> tradeArInvoiceTable;
    @FXML private TableColumn<TradeRow, String> colTradeArInvoiceLabel;
    @FXML private TableColumn<TradeRow, String> colTradeArInvoiceAmount;
    @FXML private TableColumn<TradeRow, String> colTradeArInvoiceCount;
    @FXML private TableView<TradeRow> tradeArOverdueTable;
    @FXML private TableColumn<TradeRow, String> colTradeArOverdueLabel;
    @FXML private TableColumn<TradeRow, String> colTradeArOverdueAmount;
    @FXML private TableColumn<TradeRow, String> colTradeArOverdueCount;
    @FXML private TableView<TradeRow> tradeApOverdueTable;
    @FXML private TableColumn<TradeRow, String> colTradeApOverdueLabel;
    @FXML private TableColumn<TradeRow, String> colTradeApOverdueAmount;
    @FXML private TableColumn<TradeRow, String> colTradeApOverdueCount;
    @FXML private TableView<TradeVoucherRow> tradeVoucherTable;
    @FXML private TableColumn<TradeVoucherRow, String> colTradeVoucherNo;
    @FXML private TableColumn<TradeVoucherRow, String> colTradeVoucherDate;
    @FXML private TableColumn<TradeVoucherRow, String> colTradeVoucherPeriod;
    @FXML private TableColumn<TradeVoucherRow, String> colTradeVoucherDebit;
    @FXML private TableColumn<TradeVoucherRow, String> colTradeVoucherCredit;
    @FXML private TableColumn<TradeVoucherRow, String> colTradeVoucherStatus;
    @FXML private HBox summaryBox;
    @FXML private VBox overviewCard;
    @FXML private TableView<MetricRow> overviewTable;
    @FXML private TableColumn<MetricRow, String> colOverviewMetric;
    @FXML private TableColumn<MetricRow, String> colOverviewValue;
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
    @FXML private TableView<MemberCategoryRow> memberCategoryTable;
    @FXML private TableColumn<MemberCategoryRow, String> colMemberCategoryMember;
    @FXML private TableColumn<MemberCategoryRow, String> colMemberCategoryCategory;
    @FXML private TableColumn<MemberCategoryRow, String> colMemberCategoryAmount;
    @FXML private TableColumn<MemberCategoryRow, String> colMemberCategoryCount;
    @FXML private TableColumn<MemberCategoryRow, String> colMemberCategoryShare;
    @FXML private Label structureSummary;
    @FXML private Label savingsLabel;
    @FXML private Label structureNote;
    @FXML private TableView<FixedRow> fixedTable;
    @FXML private TableColumn<FixedRow, String> colFixedName;
    @FXML private TableColumn<FixedRow, String> colFixedCategory;
    @FXML private TableColumn<FixedRow, String> colFixedAmount;
    @FXML private TableColumn<FixedRow, String> colFixedCount;
    @FXML private Label timeNote;
    @FXML private TableView<TimeRow> timeTable;
    @FXML private TableColumn<TimeRow, String> colTimeDimension;
    @FXML private TableColumn<TimeRow, String> colTimeBucket;
    @FXML private TableColumn<TimeRow, String> colTimeAmount;
    @FXML private TableColumn<TimeRow, String> colTimeCount;
    @FXML private TableColumn<TimeRow, String> colTimeShare;
    @FXML private Label attributionNote;
    @FXML private TableView<AttributionRow> attributionTable;
    @FXML private TableColumn<AttributionRow, String> colAttributionBudget;
    @FXML private TableColumn<AttributionRow, String> colAttributionDimension;
    @FXML private TableColumn<AttributionRow, String> colAttributionName;
    @FXML private TableColumn<AttributionRow, String> colAttributionAmount;
    @FXML private TableColumn<AttributionRow, String> colAttributionShare;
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
    @FXML private TableView<CategoryRow> annualExpenseTable;
    @FXML private TableColumn<CategoryRow, String> colAnnualExpenseCategory;
    @FXML private TableColumn<CategoryRow, String> colAnnualExpenseAmount;
    @FXML private TableColumn<CategoryRow, String> colAnnualExpenseShare;
    @FXML private TableView<CategoryRow> annualIncomeTable;
    @FXML private TableColumn<CategoryRow, String> colAnnualIncomeCategory;
    @FXML private TableColumn<CategoryRow, String> colAnnualIncomeAmount;
    @FXML private TableColumn<CategoryRow, String> colAnnualIncomeShare;
    @FXML private TableView<AccountRow> annualAccountTable;
    @FXML private TableColumn<AccountRow, String> colAnnualAccountName;
    @FXML private TableColumn<AccountRow, String> colAnnualAccountIncome;
    @FXML private TableColumn<AccountRow, String> colAnnualAccountExpense;
    @FXML private TableColumn<AccountRow, String> colAnnualAccountCurrent;
    @FXML private Label annualBudgetSummary;
    @FXML private TableView<BudgetRow> annualBudgetTable;
    @FXML private TableColumn<BudgetRow, String> colAnnualBudgetName;
    @FXML private TableColumn<BudgetRow, String> colAnnualBudgetAmount;
    @FXML private TableColumn<BudgetRow, String> colAnnualBudgetUsed;
    @FXML private TableColumn<BudgetRow, String> colAnnualBudgetLevel;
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
    private Task<?> activeTask;
    private Task<?> sectionTask;
    private long requestTicket;
    private long sectionTicket;
    private AccessContext requestActor;
    private long requestGeneration;
    private com.billing.domain.AnalysisRevision loadedRevision;
    private AutoCloseable permissionGuard;
    private Timeline externalChangePoller;
    private boolean externalCheckInFlight;
    private boolean pageVisible;
    private DateRange currentRange;
    private com.billing.report.ReportPackage loadedPackage;
    private ReportPeriod currentPeriod = ReportPeriod.THIS_MONTH;
    private DateRange currentCustomRange;
    private ComparisonMode currentComparison = ComparisonMode.NONE;
    private int currentTopN;
    private final Set<String> loadedTabs = new HashSet<>();
    private ReportResult<ReportSummary> summaryResult;
    private ReportResult<CategoryReport> expenseResult;
    private ReportResult<CategoryReport> incomeResult;
    private ReportResult<MemberReport> memberResult;
    private ReportResult<com.billing.report.MemberCategoryReport> memberCategoryResult;
    private ReportResult<StructuralReport> structuralResult;
    private ReportResult<AccountFlowReport> accountResult;
    private ReportResult<BudgetVarianceReport> budgetResult;
    private ReportResult<AnnualReport> annualResult;

    @FXML
    private void initialize() {
        viewModel = new ReportCenterViewModel(AppContext.current().services().reportQueryService());
        configureSelectors();
        configureTables();
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);
        btnRefresh.setOnAction(event -> startLoad());
        btnExportCsv.setOnAction(event -> exportReport(false));
        btnExportXlsx.setOnAction(event -> exportReport(true));
        btnPrint.setOnAction(event -> printReport());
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
        tabPane.getSelectionModel().selectedItemProperty().addListener(
                (observable, old, tab) -> loadSelectedTab());
        configureTradeTabs();
    }

    @Override
    public void onShow() {
        pageVisible = true;
        startLoad();
        if (permissionGuard == null) {
            permissionGuard = AppContext.current().services().securitySession()
                    .onPermissionChanged(() -> javafx.application.Platform.runLater(() -> {
                        startLoad();
                        // 撤权/授权变化：商贸 Tab 缓存立即清除并按新权限重载。
                        Tab current = tabPane.getSelectionModel().getSelectedItem();
                        if (isTradeTab(current)) {
                            clearTradeTables(current);
                            loadTradeTab(current);
                        }
                    }));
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
        cancelActiveTask();
    }

    @Override
    public void onWindowFocused() {
        if (loading.get() || summaryResult == null || loadedRevision == null) {
            return;
        }
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            return;
        }
        try {
            if (!viewModel.analysisRevision(actor).equals(loadedRevision)) {
                startLoad();
            }
        } catch (RuntimeException unavailable) {
            // 焦点检查失败不弹窗；保留当前状态，用户可手动刷新。
        }
    }

    private void checkExternalChanges() {
        if (!pageVisible || externalCheckInFlight || loading.get()
                || summaryResult == null || loadedRevision == null) {
            return;
        }
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            return;
        }
        var expected = loadedRevision;
        externalCheckInFlight = true;
        FxBackgroundTasks.submit(
                () -> viewModel.analysisRevision(actor),
                current -> {
                    externalCheckInFlight = false;
                    if (!pageVisible) {
                        return;
                    }
                    var session = AppContext.current().services().securitySession().currentOrNull();
                    if (session == null || session.identityId() != actor.identityId()) {
                        return;
                    }
                    if (!current.equals(expected)) {
                        startLoad();
                    }
                },
                failure -> externalCheckInFlight = false);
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
        overviewTable.setItems(FXCollections.observableArrayList());
        colOverviewMetric.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().metric()));
        colOverviewValue.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().value()));
        expenseTable.setItems(FXCollections.observableArrayList());
        incomeTable.setItems(FXCollections.observableArrayList());
        memberTable.setItems(FXCollections.observableArrayList());
        memberCategoryTable.setItems(FXCollections.observableArrayList());
        fixedTable.setItems(FXCollections.observableArrayList());
        timeTable.setItems(FXCollections.observableArrayList());
        attributionTable.setItems(FXCollections.observableArrayList());
        accountTable.setItems(FXCollections.observableArrayList());
        budgetTable.setItems(FXCollections.observableArrayList());
        monthTable.setItems(FXCollections.observableArrayList());
        annualExpenseTable.setItems(FXCollections.observableArrayList());
        annualIncomeTable.setItems(FXCollections.observableArrayList());
        annualAccountTable.setItems(FXCollections.observableArrayList());
        annualBudgetTable.setItems(FXCollections.observableArrayList());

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
        colMemberCategoryMember.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().member()));
        colMemberCategoryCategory.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().category()));
        colMemberCategoryAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colMemberCategoryCount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().count()));
        colMemberCategoryShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colFixedName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colFixedCategory.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().category()));
        colFixedAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colFixedCount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().count()));
        colTimeDimension.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().dimension()));
        colTimeBucket.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().bucket()));
        colTimeAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colTimeCount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().count()));
        colTimeShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colAttributionBudget.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().budget()));
        colAttributionDimension.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().dimension()));
        colAttributionName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colAttributionAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colAttributionShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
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
        colAnnualExpenseCategory.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().path()));
        colAnnualExpenseAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colAnnualExpenseShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colAnnualIncomeCategory.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().path()));
        colAnnualIncomeAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().amount()));
        colAnnualIncomeShare.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().share()));
        colAnnualAccountName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colAnnualAccountIncome.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().income()));
        colAnnualAccountExpense.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().expense()));
        colAnnualAccountCurrent.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().current()));
        colAnnualBudgetName.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().name()));
        colAnnualBudgetAmount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().budget()));
        colAnnualBudgetUsed.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().used()));
        colAnnualBudgetLevel.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().level()));

        expenseTable.setPlaceholder(EmptyState.forTable("report", "当前范围没有支出", "调整日期或筛选后再看。"));
        overviewTable.setPlaceholder(EmptyState.forTable("report", "暂无汇总", "调整日期或筛选后再看。"));
        incomeTable.setPlaceholder(EmptyState.forTable("report", "当前范围没有收入", "调整日期或筛选后再看。"));
        memberTable.setPlaceholder(EmptyState.forTable("member", "没有成员数据", "当前范围没有可见的收支记录。"));
        memberCategoryTable.setPlaceholder(EmptyState.forTable("member", "没有成员分类数据",
                "当前范围没有可见支出，或没有分类信息。"));
        fixedTable.setPlaceholder(EmptyState.forTable("report", "没有固定支出",
                "当前范围没有已确认的固定账单期次。"));
        timeTable.setPlaceholder(EmptyState.forTable("report", "没有消费时间数据",
                "当前范围没有可见支出。"));
        attributionTable.setPlaceholder(EmptyState.forTable("budget", "没有预算超支",
                "当前范围没有超支预算，或预算周期不是完整自然月/年。"));
        accountTable.setPlaceholder(EmptyState.forTable("account", "没有可见账户", "当前身份没有可见账户。"));
        budgetTable.setPlaceholder(EmptyState.forTable("budget", "没有预算", "当前范围没有可见预算。"));
        monthTable.setPlaceholder(EmptyState.forTable("report", "没有年度数据", "当前年度没有可见收支。"));
        annualExpenseTable.setPlaceholder(EmptyState.forTable("report", "没有年度支出", "当前年度没有可见支出。"));
        annualIncomeTable.setPlaceholder(EmptyState.forTable("report", "没有年度收入", "当前年度没有可见收入。"));
        annualAccountTable.setPlaceholder(EmptyState.forTable("account", "没有年度账户", "当前年度没有可见账户。"));
        annualBudgetTable.setPlaceholder(EmptyState.forTable("budget", "没有年度预算", "当前年度没有可见预算。"));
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
            setBusy(false);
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
        clearData();
        final long ticket = ++requestTicket;
        sectionTicket++;
        requestActor = actor;
        requestGeneration = services.securitySession().generation();
        currentPeriod = period;
        currentCustomRange = custom;
        currentComparison = comparisonBox.getValue() == null
                ? ComparisonMode.NONE : comparisonBox.getValue();
        currentTopN = topNBox.getValue() == null ? 0 : topNBox.getValue();
        final DateRange range = custom;
        showState("", "", false);
        loading.set(true);
        setBusy(true);
        activeTask = FxBackgroundTasks.submitTask(
                () -> viewModel.loadSummary(actor, period, range, currentComparison, currentTopN),
                result -> {
                    if (!isCurrent(ticket, actor)) return;
                    summaryResult = result;
                    if (result.metadata() != null) {
                        applyMetadata(result.metadata());
                    }
                    applySummary(result);
                    loadedRevision = viewModel.analysisRevision(actor);
                    hideLoading(true);
                    setBusy(false);
                    if (result.status() == ReportStatus.NO_PERMISSION) {
                        clearData();
                        setBusy(false);
                        showState("无权限", "当前身份无权读取这份报表。", false);
                        return;
                    }
                    if (result.status() == ReportStatus.FAILED) {
                        clearData();
                        setBusy(false);
                        showState("报表读取失败", "账本数据没有被修改，请稍后重试。", true);
                        return;
                    }
                    loadedTabs.add(tabKey(tabOverview));
                    loadSelectedTab();
                },
                failure -> {
                    if (!isCurrent(ticket, actor)) return;
                    hideLoading(true);
                    clearData();
                    setBusy(false);
                    showState("报表加载失败", "账本数据没有被修改，请稍后重试。", true);
                });
    }

    /** 当前页签首次打开时才装载；已装载的页签直接从这次查询结果复用。 */
    private void loadSelectedTab() {
        if (tabPane == null) {
            return;
        }
        Tab selected = tabPane.getSelectionModel().getSelectedItem();
        if (isTradeTab(selected)) {
            // 商贸 Tab 独立加载，不依赖家庭报表包加载状态。
            loadTradeTab(selected);
            return;
        }
        if (summaryResult == null) {
            return;
        }
        Tab tab = tabPane.getSelectionModel().getSelectedItem();
        if (tab == null || tab == tabOverview) {
            return;
        }
        String key = tabKey(tab);
        if (loadedTabs.contains(key)) {
            AccessContext actor = AppContext.current().services().securitySession().currentOrNull();
            if (actor == null || loadedRevision == null
                    || !viewModel.analysisRevision(actor).equals(loadedRevision)) {
                // 权限/数据版本已变化：旧页签缓存不能再显示。
                startLoad();
                return;
            }
            applyCachedTab(tab);
            return;
        }
        if (sectionTask != null) {
            sectionTask.cancel(true);
            sectionTask = null;
            hideLoading(false);
            setBusy(false);
        }
        loadTab(tab, key);
    }

    private void loadTab(Tab tab, String key) {
        var services = AppContext.current().services();
        AccessContext actor = services.securitySession().currentOrNull();
        if (actor == null) {
            return;
        }
        final long ticket = ++sectionTicket;
        showState("", "", false);
        loading.set(true);
        setBusy(true);
        sectionTask = FxBackgroundTasks.submitTask(
                () -> switch (key) {
                    case "category" -> new CategoryBundle(
                            viewModel.loadCategories(actor, currentPeriod, currentCustomRange,
                                    currentComparison, com.billing.domain.CategoryType.EXPENSE,
                                    currentTopN),
                            viewModel.loadCategories(actor, currentPeriod, currentCustomRange,
                                    currentComparison, com.billing.domain.CategoryType.INCOME,
                                    currentTopN));
                    case "member" -> new MemberBundle(
                            viewModel.loadMembers(actor, currentPeriod, currentCustomRange,
                                    currentComparison, currentTopN),
                            viewModel.loadMemberCategories(actor, currentPeriod, currentCustomRange,
                                    currentComparison, currentTopN));
                    case "structure" -> viewModel.loadStructural(actor, currentPeriod,
                            currentCustomRange, currentTopN);
                    case "account" -> viewModel.loadAccounts(actor, currentPeriod,
                            currentCustomRange, currentTopN);
                    case "budget" -> viewModel.loadBudget(actor, currentPeriod,
                            currentCustomRange, currentTopN);
                    case "annual" -> viewModel.loadAnnual(actor, currentPeriod, currentCustomRange,
                            currentComparison, currentTopN);
                    default -> null;
                },
                result -> {
                    if (!isSectionCurrent(ticket, actor)) return;
                    storeSection(key, result);
                    loadedTabs.add(key);
                    applyCachedTab(tab);
                    hideLoading(true);
                    setBusy(false);
                },
                failure -> {
                    if (!isSectionCurrent(ticket, actor)) return;
                    hideLoading(true);
                    setBusy(false);
                    showState("报表加载失败", "账本数据没有被修改，请稍后重试。", true);
                });
    }

    @SuppressWarnings("unchecked")
    private void storeSection(String key, Object result) {
        switch (key) {
            case "category" -> {
                CategoryBundle bundle = (CategoryBundle) result;
                expenseResult = bundle.expense();
                incomeResult = bundle.income();
            }
            case "member" -> {
                MemberBundle bundle = (MemberBundle) result;
                memberResult = bundle.members();
                memberCategoryResult = bundle.memberCategories();
            }
            case "structure" -> structuralResult = (ReportResult<StructuralReport>) result;
            case "account" -> accountResult = (ReportResult<AccountFlowReport>) result;
            case "budget" -> budgetResult = (ReportResult<BudgetVarianceReport>) result;
            case "annual" -> annualResult = (ReportResult<AnnualReport>) result;
            default -> { }
        }
    }

    private void applyCachedTab(Tab tab) {
        if (tab == tabCategory && expenseResult != null && incomeResult != null) {
            applyCategories(expenseResult, expenseTable, true);
            applyCategories(incomeResult, incomeTable, false);
        } else if (tab == tabMember && memberResult != null && memberCategoryResult != null) {
            applyMembers(memberResult);
            applyMemberCategories(memberCategoryResult);
        } else if (tab == tabStructure && structuralResult != null) {
            applyStructural(structuralResult);
        } else if (tab == tabAccount && accountResult != null) {
            applyAccounts(accountResult);
        } else if (tab == tabBudget && budgetResult != null) {
            applyBudget(budgetResult);
        } else if (tab == tabAnnual && annualResult != null) {
            applyAnnual(annualResult);
        }
    }

    private String tabKey(Tab tab) {
        if (tab == null) return "";
        if (tab == tabOverview) return "overview";
        if (tab == tabCategory) return "category";
        if (tab == tabMember) return "member";
        if (tab == tabStructure) return "structure";
        if (tab == tabAccount) return "account";
        if (tab == tabBudget) return "budget";
        if (tab == tabAnnual) return "annual";
        return tab.getId() == null ? "" : tab.getId();
    }

    private void cancelLoad() {
        cancelActiveTask();
        sectionTicket++;
        hideLoading(true);
        clearData();
        setBusy(false);
        showState("已取消", "本次报表查询已取消。", true);
    }

    private void cancelActiveTask() {
        if (activeTask != null) {
            activeTask.cancel(true);
            activeTask = null;
        }
        if (sectionTask != null) {
            sectionTask.cancel(true);
            sectionTask = null;
        }
        requestTicket++;
        sectionTicket++;
    }

    private boolean isCurrent(long ticket, AccessContext actor) {
        var services = AppContext.current().services();
        return ticket == requestTicket
                && services.securitySession().generation() == requestGeneration
                && java.util.Objects.equals(services.securitySession().currentOrNull(), actor);
    }

    private boolean isSectionCurrent(long ticket, AccessContext actor) {
        return ticket == sectionTicket && isCurrent(requestTicket, actor);
    }

    private void applyMetadata(com.billing.report.ReportMetadata metadata) {
        currentRange = metadata.range();
        metadataLabel.setText(String.format("%s · %s%s", metadata.title(), metadata.range().label(),
                metadata.comparisonRange() == null ? "" : " · 对比 " + metadata.comparisonRange().label()));
        scopeLabel.setText(metadata.scopeNote());
        generatedLabel.setText("生成于 " + metadata.generatedAt());
    }

    private void apply(com.billing.report.ReportPackage bundle) {
        if (bundle.summary().status() == ReportStatus.NO_PERMISSION) {
            clearData();
            setBusy(false);
            showState("无权限", "当前身份无权读取这份报表。", false);
            return;
        }
        if (bundle.summary().status() == ReportStatus.FAILED) {
            clearData();
            setBusy(false);
            showState("报表读取失败", "账本数据没有被修改，请稍后重试。", true);
            return;
        }
        summaryResult = bundle.summary();
        if (bundle.summary().metadata() != null) {
            applyMetadata(bundle.summary().metadata());
        }
        applySummary(bundle.summary());
        applyCategories(bundle.expenseCategories(), expenseTable, true);
        applyCategories(bundle.incomeCategories(), incomeTable, false);
        applyMembers(bundle.members());
        applyMemberCategories(bundle.memberCategories());
        applyStructural(bundle.structural());
        applyAccounts(bundle.accounts());
        applyBudget(bundle.budget());
        applyAnnual(bundle.annual());
        loadedPackage = bundle;
    }

    private void exportReport(boolean xlsx) {
        var services = AppContext.current().services();
        AccessContext actor = services.securitySession().currentOrNull();
        ReportResult<ReportSummary> loadedSummary = summaryResult;
        if (loadedSummary == null || loadedSummary.metadata() == null) {
            showState("暂无可导出的报表", "请先刷新报表，再导出。", true);
            return;
        }
        if (actor == null || actor.identityId() != loadedSummary.metadata().actorIdentityId()) {
            showState("身份已变化", "请以当前身份重新加载报表后再导出。", true);
            return;
        }
        java.nio.file.Path directory = AppContext.current().paths().exportDir();
        final ReportPeriod period = currentPeriod;
        final DateRange customRange = currentCustomRange;
        final ComparisonMode comparison = currentComparison;
        final int topN = currentTopN;
        final DateRange detailRange = loadedSummary.metadata().range();
        final long generation = services.securitySession().generation();
        final com.billing.domain.AnalysisRevision exportRevision = viewModel.analysisRevision(actor);
        FxBackgroundTasks.submit(
                () -> {
                    com.billing.report.ReportPackage full = viewModel.load(actor, period,
                            customRange, comparison, topN);
                    if (!exportStillCurrent(actor, generation, exportRevision)) {
                        throw new com.billing.infra.BusinessException("权限或身份已变化，导出已取消。",
                                "文件没有被写出。请以当前身份重新加载报表后再导出。");
                    }
                    com.billing.service.ReportExportService.ExportResult exported;
                    if (!xlsx) {
                        exported = services.reportExportService().exportCsv(full, directory);
                    } else {
                        ReportResult<ReportDetailReport> detail = viewModel.loadDetails(actor,
                                ReportPeriod.CUSTOM, detailRange, 0);
                        if (detail.data() == null) {
                            throw new com.billing.infra.BusinessException("无法导出授权明细。",
                                    detail.message());
                        }
                        exported = services.reportExportService().exportXlsx(full, detail.data(), directory);
                    }
                    if (!exportStillCurrent(actor, generation, exportRevision)) {
                        try {
                            java.nio.file.Files.deleteIfExists(exported.file());
                        } catch (java.io.IOException ignored) {
                            // 删除失败也要拒绝交付；文件路径会在错误日志中由上层记录。
                        }
                        throw new com.billing.infra.BusinessException("权限或身份已变化，导出结果已作废。",
                                "请以当前身份重新加载报表后再导出。");
                    }
                    return exported;
                },
                result -> {
                    var current = services.securitySession().currentOrNull();
                    if (current == null || current.identityId() != actor.identityId()
                            || services.securitySession().generation() != generation
                            || !exportStillCurrent(actor, generation, exportRevision)) {
                        try {
                            java.nio.file.Files.deleteIfExists(result.file());
                        } catch (java.io.IOException ignored) {
                            // 交付被拒绝；删除失败不改变“结果未交付”的事实。
                        }
                        showState("身份已变化", "本次导出结果未交付，请以当前身份重新导出。", true);
                        return;
                    }
                    com.billing.ui.ToastCenter.show(result.describe());
                },
                failure -> com.billing.ui.UiErrors.show(window(), failure));
    }

    private boolean exportStillCurrent(AccessContext actor, long generation,
            com.billing.domain.AnalysisRevision revision) {
        var session = AppContext.current().services().securitySession();
        var current = session.currentOrNull();
        if (current == null || current.identityId() != actor.identityId()
                || session.generation() != generation) {
            return false;
        }
        try {
            return viewModel.analysisRevision(current).equals(revision);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private void printReport() {
        ReportResult<ReportSummary> loadedSummary = summaryResult;
        if (loadedSummary == null || loadedSummary.metadata() == null) {
            showState("暂无可打印的报表", "请先刷新报表，再打印。", true);
            return;
        }
        AccessContext actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null || actor.identityId() != loadedSummary.metadata().actorIdentityId()) {
            showState("身份已变化", "请以当前身份重新加载报表后再打印。", true);
            return;
        }
        ReportPrintService.PrintTab currentTab = currentPrintTab();
        ChoiceDialog<ReportPrintService.PrintTab> scopeDialog =
                new ChoiceDialog<>(currentTab, currentTab, ReportPrintService.PrintTab.FULL);
        scopeDialog.setTitle("打印报表");
        scopeDialog.setHeaderText("当前报表：" + currentTab.label());
        scopeDialog.setContentText("打印范围：");
        var scope = scopeDialog.showAndWait();
        if (scope.isEmpty()) {
            return;
        }
        final ReportPrintService.PrintTab printTab = scope.get();
        final ReportPeriod period = currentPeriod;
        final DateRange customRange = currentCustomRange;
        final ComparisonMode comparison = currentComparison;
        final int topN = currentTopN;
        final long generation = AppContext.current().services().securitySession().generation();
        FxBackgroundTasks.submit(
                () -> viewModel.load(actor, period, customRange, comparison, topN),
                full -> {
                    var current = AppContext.current().services().securitySession().currentOrNull();
                    if (current == null || current.identityId() != actor.identityId()
                            || AppContext.current().services().securitySession().generation() != generation) {
                        showState("身份已变化", "本次打印已取消，请以当前身份重新加载报表。", true);
                        return;
                    }
                    try {
                        ReportSummary expected = full.summary().data();
                        ReportPrintService.print(window(), full, printTab,
                                () -> printStillCurrent(actor, generation, period, customRange,
                                        comparison, topN, expected));
                    } catch (RuntimeException failure) {
                        com.billing.ui.UiErrors.show(window(), failure);
                    }
                },
                failure -> com.billing.ui.UiErrors.show(window(), failure));
    }

    /**
     * 点击打印时重新读取当前报表，而不是只看页面缓存版本。
     * 外部数据库修改/恢复/撤销不会推进本连接的 analysisRevision，必须用真实查询兜底。
     */
    private boolean printStillCurrent(AccessContext actor, long generation,
            ReportPeriod period, DateRange customRange, ComparisonMode comparison, int topN,
            ReportSummary expected) {
        var session = AppContext.current().services().securitySession();
        var current = session.currentOrNull();
        if (current == null || current.identityId() != actor.identityId()
                || session.generation() != generation) {
            return false;
        }
        if (expected == null) {
            return false;
        }
        try {
            ReportResult<ReportSummary> fresh = new com.billing.ui.viewmodel.ReportCenterViewModel(
                    AppContext.current().services().reportQueryService())
                    .loadSummary(actor, period, customRange, comparison, topN);
            return fresh.data() != null
                    && fresh.metadata() != null
                    && fresh.metadata().actorIdentityId() == actor.identityId()
                    && expected.totals().equals(fresh.data().totals());
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private ReportPrintService.PrintTab currentPrintTab() {
        int index = tabPane == null || tabPane.getSelectionModel() == null
                ? 0 : tabPane.getSelectionModel().getSelectedIndex();
        return switch (index) {
            case 1 -> ReportPrintService.PrintTab.CATEGORY;
            case 2 -> ReportPrintService.PrintTab.MEMBER;
            case 3 -> ReportPrintService.PrintTab.STRUCTURE;
            case 4 -> ReportPrintService.PrintTab.ACCOUNT;
            case 5 -> ReportPrintService.PrintTab.BUDGET;
            case 6 -> ReportPrintService.PrintTab.ANNUAL;
            default -> ReportPrintService.PrintTab.OVERVIEW;
        };
    }

    private void applySummary(ReportResult<ReportSummary> result) {
        summaryResult = result;
        summaryBox.getChildren().clear();
        overviewTable.getItems().clear();
        if (result.data() == null) {
            overviewCard.setVisible(false);
            overviewCard.setManaged(false);
            overviewTable.setVisible(false);
            overviewTable.setManaged(false);
            overviewTotals.setText("暂无汇总");
            overviewComparison.setText("");
            overviewMessage.setText(result.message());
            return;
        }
        overviewCard.setVisible(true);
        overviewCard.setManaged(true);
        if (result.status() == ReportStatus.EMPTY) {
            overviewTable.setVisible(false);
            overviewTable.setManaged(false);
            overviewTotals.setText("当前范围没有数据");
            overviewComparison.setText(comparisonText(result.data().comparison()));
            overviewMessage.setText("没有可展示的收支；空数据不会显示成 0。");
            return;
        }
        overviewTable.setVisible(true);
        overviewTable.setManaged(true);
        ReportSummary summary = result.data();
        PeriodTotals totals = summary.totals();
        overviewTable.setItems(FXCollections.observableArrayList(List.of(
                new MetricRow("收入", totals.income().format()),
                new MetricRow("支出", totals.expense().format()),
                new MetricRow("结余", totals.net().format()),
                new MetricRow("储蓄率", summary.savings().available()
                        ? percent(summary.savings().savingsRateBasisPoints()) : "—"),
                new MetricRow("收支笔数", String.valueOf(totals.totalCount())),
                new MetricRow("平均支出", summary.averageExpense().format()))));
        summaryBox.getChildren().addAll(
                card("收入", totals.income().format(), totals.incomeCount() + " 笔", "kpi-income"),
                card("支出", totals.expense().format(), totals.expenseCount() + " 笔", "kpi-expense"),
                card("结余", totals.net().format(), totals.netText(), "kpi-net"),
                card("储蓄率", summary.savings().available()
                                ? percent(summary.savings().savingsRateBasisPoints()) : "—",
                        summary.savings().available() ? "结余 / 收入" : "本期没有收入",
                        "kpi-normal"),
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

    private void applyMemberCategories(ReportResult<com.billing.report.MemberCategoryReport> result) {
        if (result.data() == null) {
            memberCategoryTable.getItems().clear();
            return;
        }
        memberCategoryTable.setItems(FXCollections.observableArrayList(result.data().rows().stream()
                .map(row -> new MemberCategoryRow(row.memberName(), row.categoryPath(),
                        row.amount().format(), row.count() + " 笔",
                        percent(row.shareBasisPoints()))).toList()));
    }

    private void applyStructural(ReportResult<StructuralReport> result) {
        if (result.data() == null) {
            fixedTable.getItems().clear();
            timeTable.getItems().clear();
            attributionTable.getItems().clear();
            structureSummary.setText(result.message());
            savingsLabel.setText("");
            structureNote.setText("");
            timeNote.setText("");
            attributionNote.setText("");
            return;
        }
        StructuralReport report = result.data();
        ExpenseStructureReport structure = report.expenseStructure();
        structureSummary.setText(String.format(
                "总支出 %s · 固定支出 %s（%d 笔，%s）· 弹性支出 %s（%d 笔，%s）",
                structure.totalExpense().format(), structure.fixedExpense().format(),
                structure.fixedCount(), percent(structure.fixedShareBasisPoints()),
                structure.variableExpense().format(), structure.variableCount(),
                percent(Money.shareBasisPoints(structure.variableExpense(),
                        structure.totalExpense()))));
        structureNote.setText(structure.note());
        fixedTable.setItems(FXCollections.observableArrayList(structure.fixedItems().stream()
                .map(row -> new FixedRow(row.ruleName(), row.categoryPath(),
                        row.amount().format(), row.count() + " 笔")).toList()));

        SavingsReport savings = report.savings();
        savingsLabel.setText(savings.available()
                ? String.format("储蓄率 %s · 结余 %s · 收入 %s",
                        percent(savings.savingsRateBasisPoints()), savings.savings().format(),
                        savings.income().format())
                : savings.note());

        TimeDistributionReport time = report.timeDistribution();
        List<TimeRow> timeRows = new ArrayList<>();
        time.byWeekday().forEach(bucket -> timeRows.add(new TimeRow("星期", bucket.label(),
                bucket.amount().format(), bucket.count() + " 笔", percent(bucket.shareBasisPoints()))));
        time.byHour().forEach(bucket -> timeRows.add(new TimeRow("小时", bucket.label(),
                bucket.amount().format(), bucket.count() + " 笔", percent(bucket.shareBasisPoints()))));
        time.byMonthDay().forEach(bucket -> timeRows.add(new TimeRow("月内日", bucket.label(),
                bucket.amount().format(), bucket.count() + " 笔", percent(bucket.shareBasisPoints()))));
        timeTable.setItems(FXCollections.observableArrayList(timeRows));
        timeNote.setText(String.format("样本 %d 笔 · 工作日 %s · 周末 %s。%s",
                time.sampleCount(), time.weekdayExpense().format(), time.weekendExpense().format(),
                time.note()));

        BudgetAttributionReport attribution = report.budgetAttribution();
        List<AttributionRow> attributionRows = new ArrayList<>();
        for (BudgetAttributionReport.Overrun overrun : attribution.rows()) {
            overrun.categories().forEach(contribution -> attributionRows.add(new AttributionRow(
                    overrun.name(), "分类", contribution.name(), contribution.spent().format(),
                    percent(contribution.shareBasisPoints()))));
            overrun.members().forEach(contribution -> attributionRows.add(new AttributionRow(
                    overrun.name(), "成员", contribution.name(), contribution.spent().format(),
                    percent(contribution.shareBasisPoints()))));
        }
        attributionTable.setItems(FXCollections.observableArrayList(attributionRows));
        attributionNote.setText(attribution.available()
                ? attribution.note() + " 超支合计 " + attribution.totalOverrun().format() + "。"
                : attribution.note());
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
            annualExpenseTable.getItems().clear();
            annualIncomeTable.getItems().clear();
            annualAccountTable.getItems().clear();
            annualBudgetTable.getItems().clear();
            annualSummary.setText(result.message());
            annualBudgetSummary.setText("");
            annualTrend.getData().clear();
            return;
        }
        AnnualReport report = result.data();
        annualSummary.setText(String.format("%d 年 · 收入 %s · 支出 %s · 结余 %s · 储蓄率 %s",
                report.year(), report.summary().totals().income().format(),
                report.summary().totals().expense().format(),
                report.summary().totals().net().format(),
                report.summary().savings().available()
                        ? percent(report.summary().savings().savingsRateBasisPoints()) : "—"));
        monthTable.setItems(FXCollections.observableArrayList(report.months().stream()
                .map(row -> new MonthRow(row.label(), row.totals().income().format(),
                        row.totals().expense().format(), row.totals().net().format())).toList()));
        annualExpenseTable.setItems(FXCollections.observableArrayList(report.expenseCategories().rows()
                .stream().map(row -> new CategoryRow(row.categoryId(), row.path(), row.amount().format(),
                        percent(row.shareBasisPoints()), row.count() + " 笔",
                        percent(row.changePercent()))).toList()));
        annualIncomeTable.setItems(FXCollections.observableArrayList(report.incomeCategories().rows()
                .stream().map(row -> new CategoryRow(row.categoryId(), row.path(), row.amount().format(),
                        percent(row.shareBasisPoints()), row.count() + " 笔",
                        percent(row.changePercent()))).toList()));
        annualAccountTable.setItems(FXCollections.observableArrayList(report.accountFlows().rows()
                .stream().map(row -> new AccountRow(row.accountId(), row.accountName(), row.typeLabel(),
                        row.income().format(), row.expense().format(), row.transferIn().format(),
                        row.transferOut().format(), row.adjustment().format(), row.txnCount() + " 笔",
                        row.currentBalance().format(),
                        row.periodComplete() ? "期间可见流水完整" : "仅可见流水，不可完整对账"))
                .toList()));
        annualBudgetTable.setItems(FXCollections.observableArrayList(report.annualBudget().rows().stream()
                .map(row -> new BudgetRow(row.name(), row.budget().format(), row.used().format(),
                        row.remaining().format(), percent(row.ratioBasisPoints()), row.level().label(),
                        row.variance().format())).toList()));
        annualBudgetSummary.setText(report.annualBudget().rows().isEmpty()
                ? "本年度未设置预算"
                : String.format("年度预算 %s · 已用 %s",
                        report.annualBudget().totalBudget().format(),
                        report.annualBudget().totalUsed().format()));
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
        // 停留在商贸 Tab 时，期间变化立即重载（毛利/账龄沿用本页期间）。
        Tab current = tabPane.getSelectionModel().getSelectedItem();
        if (isTradeTab(current)) {
            loadTradeTab(current);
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
        boolean hasSummary = summaryResult != null;
        btnRefresh.setDisable(busy);
        btnExportCsv.setDisable(busy || !hasSummary);
        btnExportXlsx.setDisable(busy || !hasSummary);
        btnPrint.setDisable(busy || !hasSummary);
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
        loadedPackage = null;
        summaryResult = null;
        loadedRevision = null;
        expenseResult = null;
        incomeResult = null;
        memberResult = null;
        memberCategoryResult = null;
        structuralResult = null;
        accountResult = null;
        budgetResult = null;
        annualResult = null;
        loadedTabs.clear();
        currentRange = null;
        summaryBox.getChildren().clear();
        overviewCard.setVisible(false);
        overviewCard.setManaged(false);
        overviewTable.getItems().clear();
        overviewTable.setVisible(false);
        overviewTable.setManaged(false);
        expenseTable.getItems().clear();
        incomeTable.getItems().clear();
        memberTable.getItems().clear();
        memberCategoryTable.getItems().clear();
        fixedTable.getItems().clear();
        timeTable.getItems().clear();
        attributionTable.getItems().clear();
        accountTable.getItems().clear();
        budgetTable.getItems().clear();
        monthTable.getItems().clear();
        annualExpenseTable.getItems().clear();
        annualIncomeTable.getItems().clear();
        annualAccountTable.getItems().clear();
        annualBudgetTable.getItems().clear();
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
        structureSummary.setText("");
        savingsLabel.setText("");
        structureNote.setText("");
        timeNote.setText("");
        attributionNote.setText("");
        annualSummary.setText("");
        annualBudgetSummary.setText("");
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
    public record MemberCategoryRow(String member, String category, String amount,
                                    String count, String share) { }
    public record MetricRow(String metric, String value) { }
    private record CategoryBundle(ReportResult<CategoryReport> expense,
                                  ReportResult<CategoryReport> income) { }
    private record MemberBundle(ReportResult<MemberReport> members,
                                ReportResult<com.billing.report.MemberCategoryReport> memberCategories) { }
    public record FixedRow(String name, String category, String amount, String count) { }
    public record TimeRow(String dimension, String bucket, String amount, String count,
                          String share) { }
    public record AttributionRow(String budget, String dimension, String name, String amount,
                                 String share) { }
    public record AccountRow(long accountId, String name, String type, String income, String expense,
                             String transferIn, String transferOut, String adjustment,
                             String count, String current, String complete) { }
    public record BudgetRow(String name, String budget, String used, String remaining,
                            String ratio, String level, String variance) { }
    public record MonthRow(String label, String income, String expense, String net) { }

    // ============================ 商贸经营报表（正式数据，复用本页期间/导出/打印框架） ============================

    /** 商贸报表通用行（最多三列）。 */
    public record TradeRow(String c1, String c2, String c3) { }

    /** 凭证查询行（id 供溯源，展示六列）。 */
    public record TradeVoucherRow(long voucherId, String no, String date, String period,
                                  String debit, String credit, String status) { }

    private TradeServices tradeServicesForReports;

    private boolean isTradeTab(Tab tab) {
        return tab == tabTradeOverview || tab == tabTradeProfit
                || tab == tabTradeAging || tab == tabTradeVouchers;
    }

    private void configureTradeTabs() {
        btnTradeOverviewRefresh.setOnAction(event -> loadTradeTab(tabTradeOverview));
        btnTradeProfitRefresh.setOnAction(event -> loadTradeTab(tabTradeProfit));
        btnTradeAgingRefresh.setOnAction(event -> loadTradeTab(tabTradeAging));
        btnTradeVouchersRefresh.setOnAction(event -> loadTradeTab(tabTradeVouchers));
        btnTradeVouchersTrace.setOnAction(event -> traceSelectedVoucher());
        btnTradeOverviewExport.setOnAction(event -> exportTradeTab(tabTradeOverview));
        btnTradeProfitExport.setOnAction(event -> exportTradeTab(tabTradeProfit));
        btnTradeAgingExport.setOnAction(event -> exportTradeTab(tabTradeAging));
        btnTradeVouchersExport.setOnAction(event -> exportTradeTab(tabTradeVouchers));
        btnTradeOverviewPrint.setOnAction(event -> printTradeTab(tabTradeOverview));
        btnTradeProfitPrint.setOnAction(event -> printTradeTab(tabTradeProfit));
        btnTradeAgingPrint.setOnAction(event -> printTradeTab(tabTradeAging));
        btnTradeVouchersPrint.setOnAction(event -> printTradeTab(tabTradeVouchers));
        bindTradeColumn(colTradeSummaryMetric, 0);
        bindTradeColumn(colTradeSummaryValue, 1);
        bindTradeColumn(colTradeArApMetric, 0);
        bindTradeColumn(colTradeArApValue, 1);
        bindTradeColumn(colTradeFundAccount, 0);
        bindTradeColumn(colTradeFundType, 1);
        bindTradeColumn(colTradeFundNet, 2);
        bindTradeColumn(colTradeProfitMetric, 0);
        bindTradeColumn(colTradeProfitValue, 1);
        bindTradeColumn(colTradeArInvoiceLabel, 0);
        bindTradeColumn(colTradeArInvoiceAmount, 1);
        bindTradeColumn(colTradeArInvoiceCount, 2);
        bindTradeColumn(colTradeArOverdueLabel, 0);
        bindTradeColumn(colTradeArOverdueAmount, 1);
        bindTradeColumn(colTradeArOverdueCount, 2);
        bindTradeColumn(colTradeApOverdueLabel, 0);
        bindTradeColumn(colTradeApOverdueAmount, 1);
        bindTradeColumn(colTradeApOverdueCount, 2);
        colTradeVoucherNo.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().no()));
        colTradeVoucherDate.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().date()));
        colTradeVoucherPeriod.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().period()));
        colTradeVoucherDebit.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().debit()));
        colTradeVoucherCredit.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().credit()));
        colTradeVoucherStatus.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().status()));
        tradeSummaryTable.setItems(FXCollections.observableArrayList());
        tradeArApTable.setItems(FXCollections.observableArrayList());
        tradeFundTable.setItems(FXCollections.observableArrayList());
        tradeProfitTable.setItems(FXCollections.observableArrayList());
        tradeArInvoiceTable.setItems(FXCollections.observableArrayList());
        tradeArOverdueTable.setItems(FXCollections.observableArrayList());
        tradeApOverdueTable.setItems(FXCollections.observableArrayList());
        tradeVoucherTable.setItems(FXCollections.observableArrayList());
    }

    private void bindTradeColumn(TableColumn<TradeRow, String> column, int index) {
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                switch (index) { case 0 -> data.getValue().c1(); case 1 -> data.getValue().c2();
                    default -> data.getValue().c3(); }));
    }

    /** 商贸报表取数身份：当前家庭会话绑定的商贸操作员；未绑定返回 null。 */
    private Long tradeOperatorId() {
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            return null;
        }
        if (tradeServicesForReports == null) {
            tradeServicesForReports = TradeServices.create(AppContext.current().database(),
                    AppContext.current().services());
        }
        return tradeServicesForReports.operators().findByIdentityId(actor.identityId())
                .filter(operator -> "ACTIVE".equals(operator.status()))
                .map(operator -> operator.id()).orElse(null);
    }

    /** 商贸报表期间：沿用本页顶部期间选择（自定义含起止）。 */
    private DateRange tradeRange() {
        LocalDate today = LocalDate.now();
        return switch (currentPeriod) {
            case LAST_MONTH -> DateRange.ofMonth(today.minusMonths(1));
            case THIS_YEAR -> DateRange.ofYear(today.getYear());
            case CUSTOM -> currentCustomRange != null ? currentCustomRange
                    : DateRange.ofMonth(today);
            default -> DateRange.ofMonth(today);
        };
    }

    private String tradeMoney(long minor) {
        return com.billing.domain.Money.ofMinor(minor).format();
    }

    private void setTradeState(Tab tab, String message) {
        Label state = tab == tabTradeOverview ? tradeOverviewState
                : tab == tabTradeProfit ? tradeProfitState
                : tab == tabTradeAging ? tradeAgingState : tradeVouchersState;
        if (state != null) {
            state.setText(message);
        }
    }

    private void clearTradeTables(Tab tab) {
        if (tab == tabTradeOverview) {
            tradeSummaryTable.getItems().clear();
            tradeArApTable.getItems().clear();
            tradeFundTable.getItems().clear();
        } else if (tab == tabTradeProfit) {
            tradeProfitTable.getItems().clear();
        } else if (tab == tabTradeAging) {
            tradeArInvoiceTable.getItems().clear();
            tradeArOverdueTable.getItems().clear();
            tradeApOverdueTable.getItems().clear();
        } else if (tab == tabTradeVouchers) {
            tradeVoucherTable.getItems().clear();
        }
    }

    private void loadTradeTab(Tab tab) {
        if (tab == null || !isTradeTab(tab)) {
            return;
        }
        Long operator = tradeOperatorId();
        if (operator == null) {
            setTradeState(tab, "请先在「商贸经营」页登录并绑定商贸身份后查看正式商贸报表。");
            clearTradeTables(tab);
            return;
        }
        try {
            switch (tab.getText()) {
                case "商贸经营" -> applyTradeOverview(operator);
                case "毛利与周转" -> applyTradeProfit(operator);
                case "往来账龄" -> applyTradeAging(operator);
                default -> applyTradeVouchers(operator);
            }
        } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
            clearTradeTables(tab);
            setTradeState(tab, "当前身份无权查看该报表：" + denied.getMessage());
        } catch (RuntimeException failure) {
            clearTradeTables(tab);
            setTradeState(tab, "商贸报表读取失败："
                    + (failure.getMessage() == null ? failure.getClass().getSimpleName()
                    : failure.getMessage()));
        }
    }

    private void applyTradeOverview(long operator) {
        var services = tradeServicesForReports;
        var read = services.workbenchReadService();
        List<TradeRow> summary = new ArrayList<>();
        var totals = read.summary(operator);
        summary.add(new TradeRow("采购订单（全量在途+完成，展示口径）",
                totals.purchases() == null ? "无权限" : tradeMoney(totals.purchases()), null));
        summary.add(new TradeRow("销售出库金额", totals.sales() == null ? "无权限"
                : tradeMoney(totals.sales()), null));
        summary.add(new TradeRow("当前库存数量（合计）", totals.quantity() == null ? "无权限"
                : totals.quantity().toString(), null));
        tradeSummaryTable.getItems().setAll(summary);
        List<TradeRow> arAp = new ArrayList<>();
        var receivableTotals = read.receivableTotals();
        arAp.add(new TradeRow("应收原始金额", tradeMoney(receivableTotals.originalMinor()), null));
        arAp.add(new TradeRow("应收未收余额", tradeMoney(receivableTotals.balanceMinor()), null));
        var payableTotals = read.payableTotals();
        arAp.add(new TradeRow("应付原始金额", tradeMoney(payableTotals.originalMinor()), null));
        arAp.add(new TradeRow("应付未付余额", tradeMoney(payableTotals.balanceMinor()), null));
        arAp.add(new TradeRow("未核销收款", tradeMoney(read.unallocatedReceipts()), null));
        arAp.add(new TradeRow("未核销付款", tradeMoney(read.unallocatedPayments()), null));
        tradeArApTable.getItems().setAll(arAp);
        List<TradeRow> funds = new ArrayList<>();
        for (var account : read.fundAccounts()) {
            funds.add(new TradeRow(account.code() + " " + account.name(), account.accountType(),
                    tradeMoney(read.fundNet(account.id()))));
        }
        tradeFundTable.getItems().setAll(funds);
        setTradeState(tabTradeOverview, "数据来源：正式商贸服务（RECEIVABLE_PAYABLE/仓库权限）。生成时间 "
                + java.time.LocalDateTime.now().withNano(0) + "。");
    }

    private void applyTradeProfit(long operator) {
        DateRange range = tradeRange();
        var report = tradeServicesForReports.grossProfitService().report(operator,
                range.from(), range.to());
        List<TradeRow> rows = new ArrayList<>();
        rows.add(new TradeRow("期间", range.from() + " ~ " + range.to() + "（"
                + report.days() + " 天）", null));
        rows.add(new TradeRow("净销售额（D-09=A，不含税）", tradeMoney(report.netSalesMinor()), null));
        rows.add(new TradeRow("销售退货（4101）", tradeMoney(report.returnsMinor()), null));
        rows.add(new TradeRow("销售成本（D-08=A，5001 期间净额）", tradeMoney(report.salesCostMinor()), null));
        rows.add(new TradeRow("毛利", tradeMoney(report.grossProfitMinor()), null));
        rows.add(new TradeRow("期初库存（D-10=A，含期初建账）", tradeMoney(report.inventoryOpeningMinor()), null));
        rows.add(new TradeRow("期末库存", tradeMoney(report.inventoryClosingMinor()), null));
        rows.add(new TradeRow("平均库存", report.averageInventory().toPlainString(), null));
        rows.add(new TradeRow("库存周转率", report.turnoverDefined()
                ? report.turnover().toPlainString() : "未定义（平均库存为 0）", null));
        rows.add(new TradeRow("库存周转天数", report.turnoverDefined()
                ? report.daysPerTurn().toPlainString() : "—", null));
        tradeProfitTable.getItems().setAll(rows);
        setTradeState(tabTradeProfit, "需要 COST 权限；成本不可见时本表整体拒绝，不做部分披露。"
                + report.policyNote());
    }

    private void applyTradeAging(long operator) {
        DateRange range = tradeRange();
        LocalDate cutoff = range.to();
        var ar = tradeServicesForReports.receivableAgingService().dualAging(operator, cutoff);
        List<TradeRow> invoice = new ArrayList<>();
        for (var row : ar.invoiceAging().rows()) {
            invoice.add(new TradeRow(row.label(), tradeMoney(row.amountMinor()),
                    Integer.toString(row.count())));
        }
        tradeArInvoiceTable.getItems().setAll(invoice);
        List<TradeRow> arOverdue = new ArrayList<>();
        for (var row : ar.overdueAging().rows()) {
            arOverdue.add(new TradeRow(row.label(), tradeMoney(row.amountMinor()),
                    Integer.toString(row.count())));
        }
        tradeArOverdueTable.getItems().setAll(arOverdue);
        var ap = tradeServicesForReports.payableAgingService().overdueAging(operator, cutoff);
        List<TradeRow> apOverdue = new ArrayList<>();
        for (var row : ap.rows()) {
            apOverdue.add(new TradeRow(row.label(), tradeMoney(row.amountMinor()),
                    Integer.toString(row.count())));
        }
        tradeApOverdueTable.getItems().setAll(apOverdue);
        setTradeState(tabTradeAging, "截至 " + cutoff + "：应收未结 " + tradeMoney(ar.totalRemainingMinor())
                + "（缺到期日 " + ar.overdueAging().missingDueDate() + " 笔单列），应付未结 "
                + tradeMoney(ap.totalRemainingMinor()) + "（缺到期日 " + ap.missingDueDate()
                + " 笔单列）。缺到期日绝不推断，不自动坏账。");
    }

    private void applyTradeVouchers(long operator) {
        List<TradeVoucherRow> rows = new ArrayList<>();
        for (var voucher : tradeServicesForReports.workbenchReadService().postedVouchers(200)) {
            rows.add(new TradeVoucherRow(voucher.id(), voucher.voucherNo(),
                    voucher.voucherDate().toString(), voucher.periodKey(),
                    tradeMoney(voucher.totalDebitMinor()), tradeMoney(voucher.totalCreditMinor()),
                    voucher.status()));
        }
        tradeVoucherTable.getItems().setAll(rows);
        setTradeState(tabTradeVouchers, "共 " + rows.size() + " 张已过账凭证（含期初凭证）。");
    }

    /** 凭证溯源：选中凭证 → 来源单据/事件 + 分录明细对话框（只读）。 */
    private void traceSelectedVoucher() {
        Long operator = tradeOperatorId();
        if (operator == null) {
            com.billing.ui.ToastCenter.show("请先绑定商贸身份。");
            return;
        }
        var selected = tradeVoucherTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            com.billing.ui.ToastCenter.show("请先在表格中选择一张凭证。");
            return;
        }
        try {
            var trace = tradeServicesForReports.voucherTraceService().trace(operator,
                    selected.voucherId());
            VBox detail = new VBox(8);
            detail.getChildren().addAll(
                    new Label("凭证：" + trace.voucherNo() + "（" + trace.status() + "）"),
                    new Label("来源：" + trace.sourceLabel()
                            + (trace.sourceDocumentNo() == null ? ""
                            : " · 单据号 " + trace.sourceDocumentNo()
                            + " · 状态 " + trace.sourceDocumentStatus())),
                    new Label("冲销关系："
                            + (trace.reversalOfVoucherId() == null && trace.reversedByVoucherId() == null
                            ? "无" : "冲销原凭证 #" + trace.reversalOfVoucherId()
                            + "；被凭证 #" + trace.reversedByVoucherId() + " 冲销")),
                    new Label("分录："));
            TableView<TradeRow> lineTable = new TableView<>();
            TableColumn<TradeRow, String> account = new TableColumn<>("科目");
            account.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().c1()));
            TableColumn<TradeRow, String> side = new TableColumn<>("方向");
            side.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().c2()));
            TableColumn<TradeRow, String> amount = new TableColumn<>("金额");
            amount.setCellValueFactory(d -> new ReadOnlyStringWrapper(d.getValue().c3()));
            lineTable.getColumns().setAll(account, side, amount);
            lineTable.setPrefHeight(Math.max(120, 24 * (trace.lines().size() + 1)));
            List<TradeRow> lineRows = new ArrayList<>();
            for (var line : trace.lines()) {
                lineRows.add(new TradeRow(line.accountCode(),
                        "DEBIT".equals(line.side()) ? "借" : "贷",
                        tradeMoney(line.amountMinor())
                                + (line.warehouseId() != null ? "（仓 #" + line.warehouseId() + "）" : "")
                                + (line.partyId() != null ? "（往来 #" + line.partyId() + "）" : "")));
            }
            lineTable.getItems().setAll(lineRows);
            detail.getChildren().add(lineTable);
            javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.INFORMATION);
            alert.setTitle("凭证溯源");
            alert.setHeaderText("凭证溯源（只读）");
            alert.getDialogPane().setContent(new ScrollPane(detail));
            com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 700, 420);
            alert.showAndWait();
        } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
            com.billing.ui.ToastCenter.show("当前身份无权溯源凭证。");
        } catch (RuntimeException failure) {
            com.billing.ui.ToastCenter.show("溯源失败：" + failure.getMessage());
        }
    }

    /** 商贸 Tab 通用 CSV 导出：当前表内容 + 公式中和 + UTF-8 BOM。 */
    private void exportTradeTab(Tab tab) {
        List<String> headers = new ArrayList<>();
        List<List<String>> rows = tradeTabRows(tab, headers);
        if (rows.isEmpty()) {
            com.billing.ui.ToastCenter.show("当前商贸报表没有可导出的数据，请先刷新。");
            return;
        }
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("导出商贸报表 CSV");
        chooser.setInitialFileName("trade-report-" + tab.getText() + "-"
                + LocalDate.now() + ".csv");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
        java.io.File target = chooser.showSaveDialog(window());
        if (target == null) {
            return;
        }
        try {
            StringBuilder csv = new StringBuilder("\uFEFF");
            csv.append(String.join(",", headers.stream().map(TradeReportCsv::cell).toList()))
                    .append('\n');
            for (List<String> row : rows) {
                csv.append(row.stream().map(TradeReportCsv::cell)
                        .reduce((a, b) -> a + "," + b).orElse("")).append('\n');
            }
            java.nio.file.Files.writeString(target.toPath(), csv.toString(),
                    java.nio.charset.StandardCharsets.UTF_8);
            com.billing.ui.ToastCenter.show("已导出 " + rows.size() + " 行商贸报表 CSV。");
        } catch (Exception failure) {
            com.billing.ui.ToastCenter.show("导出失败：" + failure.getMessage());
        }
    }

    /** 收集指定商贸 Tab 的表头与行；用于导出与打印。 */
    private List<List<String>> tradeTabRows(Tab tab, List<String> headers) {
        List<List<String>> rows = new ArrayList<>();
        if (tab == tabTradeOverview) {
            headers.addAll(List.of("指标", "补充", "值"));
            for (var row : tradeSummaryTable.getItems()) rows.add(List.of(row.c1(), "", row.c2()));
            for (var row : tradeArApTable.getItems()) rows.add(List.of(row.c1(), "", row.c2()));
            for (var row : tradeFundTable.getItems()) rows.add(List.of(row.c1(), row.c2(), row.c3()));
        } else if (tab == tabTradeProfit) {
            headers.addAll(List.of("指标", "值", ""));
            for (var row : tradeProfitTable.getItems()) rows.add(List.of(row.c1(), row.c2(), ""));
        } else if (tab == tabTradeAging) {
            headers.addAll(List.of("口径", "桶", "金额", "笔数"));
            for (var row : tradeArInvoiceTable.getItems()) rows.add(List.of("开票账龄", row.c1(), row.c2(), row.c3()));
            for (var row : tradeArOverdueTable.getItems()) rows.add(List.of("应收到期逾期", row.c1(), row.c2(), row.c3()));
            for (var row : tradeApOverdueTable.getItems()) rows.add(List.of("应付到期逾期", row.c1(), row.c2(), row.c3()));
        } else if (tab == tabTradeVouchers) {
            headers.addAll(List.of("凭证号", "日期", "期间", "借方", "贷方", "状态"));
            for (var row : tradeVoucherTable.getItems()) {
                rows.add(List.of(row.no(), row.date(), row.period(), row.debit(), row.credit(),
                        row.status()));
            }
        }
        return rows;
    }

    /** 商贸 Tab 打印：系统打印对话框（含预览）+ 页眉/页脚/分页，长表格跨页续打。 */
    private void printTradeTab(Tab tab) {
        List<String> headers = new ArrayList<>();
        List<List<String>> rows = tradeTabRows(tab, headers);
        if (rows.isEmpty()) {
            com.billing.ui.ToastCenter.show("当前商贸报表没有可打印输出。");
            return;
        }
        javafx.print.PrinterJob job = javafx.print.PrinterJob.createPrinterJob();
        if (job == null) {
            com.billing.ui.ToastCenter.show("没有可驱动打印机的环境。");
            return;
        }
        if (!job.showPrintDialog(window())) {
            job.cancelJob();
            return;
        }
        javafx.print.PageLayout layout = job.getJobSettings().getPageLayout();
        int perPage = Math.max(8, (int) (layout.getPrintableHeight() / 22));
        int totalPages = tradePrintPageCount(rows.size(), perPage);
        LocalDateTime generated = java.time.LocalDateTime.now().withNano(0);
        int printed = 0;
        for (int start = 0; start < rows.size(); start += perPage) {
            List<List<String>> chunk = rows.subList(start, Math.min(rows.size(), start + perPage));
            printed++;
            VBox page = buildTradePrintPage(tab.getText(), headers, chunk, generated,
                    printed, totalPages);
            if (!job.printPage(page)) {
                com.billing.ui.ToastCenter.show("打印第 " + printed + " 页失败，任务已取消。");
                job.cancelJob();
                return;
            }
        }
        job.endJob();
        com.billing.ui.ToastCenter.show("已发送打印任务：" + totalPages + " 页。");
    }

    /** 分页页数（纯计算，供打印与单元测试共用）。 */
    static int tradePrintPageCount(int rowCount, int rowsPerPage) {
        if (rowCount <= 0 || rowsPerPage <= 0) {
            return 0;
        }
        return (rowCount + rowsPerPage - 1) / rowsPerPage;
    }

    /** 构建单页节点：页眉（标题+时间+页码）+ 表格分块 + 页脚。 */
    private VBox buildTradePrintPage(String title, List<String> headers,
                                     List<List<String>> chunk, LocalDateTime generated,
                                     int pageIndex, int totalPages) {
        Label header = new Label(title + " · 第 " + pageIndex + " / " + totalPages
                + " 页 · " + generated);
        header.setStyle("-fx-font-size: 10px;");
        TableView<ObservableList<String>> table = new TableView<>();
        for (int i = 0; i < headers.size(); i++) {
            final int index = i;
            TableColumn<ObservableList<String>, String> tableColumn =
                    new TableColumn<>(headers.get(i));
            tableColumn.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                    index < data.getValue().size() ? data.getValue().get(index) : ""));
            table.getColumns().add(tableColumn);
            tableColumn.setPrefWidth(120);
        }
        for (List<String> row : chunk) {
            table.getItems().add(FXCollections.observableArrayList(row));
        }
        table.setPrefHeight(Math.max(180, 22 * (chunk.size() + 1)));
        Label footer = new Label("Billing · 本地离线 · 本页 " + chunk.size() + " 行");
        footer.setStyle("-fx-font-size: 9px;");
        return new VBox(6, header, table, footer);
    }

    /** CSV 单元格：引号包裹 + 公式中和（=+-@\t 前缀加撇号），与商贸 CSV 服务一致。 */
    private static final class TradeReportCsv {
        static String cell(String value) {
            String text = value == null ? "" : value;
            if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
                text = "'" + text;
            }
            return '"' + text.replace("\"", "\"\"") + '"';
        }
    }
}

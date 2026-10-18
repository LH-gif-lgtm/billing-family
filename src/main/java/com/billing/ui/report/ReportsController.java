package com.billing.ui.report;

import com.billing.app.AppContext;
import com.billing.domain.CategoryStat;
import com.billing.domain.Money;
import com.billing.domain.TrendPoint;
import com.billing.ui.PageController;
import com.billing.ui.control.EmptyState;
import com.billing.ui.control.ContentDrivenHeight;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.UiErrors;
import com.billing.ui.viewmodel.ReportViewModel;
import java.util.List;
import java.time.YearMonth;
import com.billing.domain.TxnType;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * 财务分析控制器（P-18）。
 *
 * <p>五个页签共用<strong>一个月份</strong>：切换月份时所有页签一起更新。
 * 让每个页签各记一个月份看起来更灵活，但用户看报表时的心智是"我在看 9 月"，
 * 不同页签显示不同月份只会让人算错账。
 *
 * <p>页签内容按需渲染：切到哪个页签才画哪个图——四张图一起画会让打开页面明显变慢，
 * 而用户一次只看一个。
 */
public class ReportsController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label periodLabel;
    @FXML private Label totalsLabel;
    @FXML private Label categorySummaryLabel;
    @FXML private Label yearLabel;
    @FXML private Button btnPrevious;
    @FXML private Button btnNext;
    @FXML private Button btnCurrent;
    @FXML private Button btnExportCsv;
    @FXML private Button btnExportXlsx;
    @FXML private TabPane tabPane;
    @FXML private Tab tabMonth;
    @FXML private Tab tabCategory;
    @FXML private Tab tabTrend;
    @FXML private Tab tabYear;
    @FXML private Tab tabAccount;

    @FXML private PieChart monthPie;
    @FXML private TableView<ReportViewModel.MemberRow> memberTable;
    @FXML private TableColumn<ReportViewModel.MemberRow, String> colMemberName;
    @FXML private TableColumn<ReportViewModel.MemberRow, String> colMemberIncome;
    @FXML private TableColumn<ReportViewModel.MemberRow, String> colMemberExpense;
    @FXML private TableColumn<ReportViewModel.MemberRow, String> colMemberNet;
    @FXML private TableColumn<ReportViewModel.MemberRow, String> colMemberShare;

    @FXML private TableView<ReportViewModel.CategoryRow> expenseTable;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colExpenseCategory;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colExpenseAmount;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colExpenseShare;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colExpenseCount;
    @FXML private TableView<ReportViewModel.CategoryRow> incomeTable;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colIncomeCategory;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colIncomeAmount;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colIncomeShare;
    @FXML private TableColumn<ReportViewModel.CategoryRow, String> colIncomeCount;

    @FXML private LineChart<String, Number> dayTrendChart;
    @FXML private CategoryAxis dayXAxis;
    @FXML private NumberAxis dayYAxis;

    @FXML private TableView<ReportViewModel.MonthRow> monthTable;
    @FXML private TableColumn<ReportViewModel.MonthRow, String> colMonthLabel;
    @FXML private TableColumn<ReportViewModel.MonthRow, String> colMonthIncome;
    @FXML private TableColumn<ReportViewModel.MonthRow, String> colMonthExpense;
    @FXML private TableColumn<ReportViewModel.MonthRow, String> colMonthNet;

    @FXML private TableView<ReportViewModel.AccountRow> accountTable;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountName;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountType;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountOpening;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountIncome;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountExpense;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountTransfer;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountAdjust;
    @FXML private TableColumn<ReportViewModel.AccountRow, String> colAccountClosing;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private ReportViewModel viewModel;

    @FXML
    private void initialize() {
        var services = AppContext.current().services();
        viewModel = new ReportViewModel(services.familyFinanceService(), services.categoryService(),
                services.securitySession());

        periodLabel.textProperty().bind(viewModel.periodTextProperty());
        totalsLabel.textProperty().bind(viewModel.totalsTextProperty());
        categorySummaryLabel.textProperty().bind(viewModel.categorySummaryProperty());
        yearLabel.textProperty().bind(viewModel.yearTextProperty());
        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);

        initMemberTable();
        initCategoryTables();
        initMonthTable();
        initAccountTable();

        btnPrevious.setOnAction(event -> runAction(viewModel::previousMonth));
        btnNext.setOnAction(event -> runAction(viewModel::nextMonth));
        btnCurrent.setOnAction(event -> runAction(viewModel::currentMonth));
        btnExportCsv.setOnAction(event -> exportMonth(false));
        btnExportXlsx.setOnAction(event -> exportMonth(true));
        monthPie.setOnMouseClicked(event -> openDrilldown(TxnType.EXPENSE, null, null));
        dayTrendChart.setOnMouseClicked(event -> openDrilldown(null, null, null));

        // 切到哪个页签才画哪张图：四张图一起画会让打开明显变慢
        tabPane.getSelectionModel().selectedItemProperty().addListener(
                (observable, was, now) -> renderCharts(now));
    }

    @Override
    public void onShow() {
        loading.set(true);
        try {
            viewModel.refresh();
            renderCharts(tabPane.getSelectionModel().getSelectedItem());
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
    }

    private void initMemberTable() {
        memberTable.setItems(viewModel.memberRows());
        ContentDrivenHeight.bindTable(memberTable, 7);
        colMemberName.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().name()));
        colMemberIncome.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().incomeText()));
        colMemberExpense.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().expenseText()));
        colMemberNet.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().netText()));
        colMemberShare.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().shareText()));
        colMemberName.setCellFactory(column -> new UnspecifiedDimCell());
        memberTable.setPlaceholder(EmptyState.forTable("member", "本月还没有账单",
                "这个月还没有任何收入或支出，因此没有成员数据。"));
    }

    private void initCategoryTables() {
        expenseTable.setItems(viewModel.expenseCategories());
        ContentDrivenHeight.bindTable(expenseTable, 7);
        colExpenseCategory.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().path()));
        colExpenseAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colExpenseShare.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().shareText()));
        colExpenseCount.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().count() + " 笔"));
        expenseTable.setPlaceholder(EmptyState.forTable("report", "本月还没有支出",
                "这个月还没有记过支出。"));
        expenseTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && expenseTable.getSelectionModel().getSelectedItem() != null) {
                openDrilldown(TxnType.EXPENSE,
                        expenseTable.getSelectionModel().getSelectedItem().categoryId(), null);
            }
        });

        incomeTable.setItems(viewModel.incomeCategories());
        ContentDrivenHeight.bindTable(incomeTable, 7);
        colIncomeCategory.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().path()));
        colIncomeAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colIncomeShare.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().shareText()));
        colIncomeCount.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().count() + " 笔"));
        incomeTable.setPlaceholder(EmptyState.forTable("report", "本月还没有收入",
                "这个月还没有记过收入。"));
        incomeTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && incomeTable.getSelectionModel().getSelectedItem() != null) {
                openDrilldown(TxnType.INCOME,
                        incomeTable.getSelectionModel().getSelectedItem().categoryId(), null);
            }
        });
    }

    private void initMonthTable() {
        monthTable.setItems(viewModel.monthRows());
        colMonthLabel.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().label()));
        colMonthIncome.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().incomeText()));
        colMonthExpense.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().expenseText()));
        colMonthNet.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().netText()));
    }

    private void initAccountTable() {
        accountTable.setItems(viewModel.accountRows());
        colAccountName.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().name()));
        colAccountType.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().typeLabel()));
        colAccountOpening.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().openingText()));
        colAccountIncome.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().incomeText()));
        colAccountExpense.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().expenseText()));
        colAccountTransfer.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().transferText()));
        colAccountAdjust.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().adjustmentText()));
        colAccountClosing.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().closingText()));
        colAccountClosing.setCellFactory(column -> new NegativeCell());
        accountTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && accountTable.getSelectionModel().getSelectedItem() != null) {
                openDrilldown(null, null, accountTable.getSelectionModel().getSelectedItem().accountId());
            }
        });
    }

    private void renderCharts(Tab selected) {
        if (selected == tabMonth) {
            renderMonthPie();
        } else if (selected == tabTrend) {
            renderDayTrend();
        }
    }

    private void renderMonthPie() {
        Money total = viewModel.expenseStats().stream()
                .map(CategoryStat::amount)
                .reduce(Money.ZERO, Money::add);
        List<PieChart.Data> data = viewModel.expenseStats().stream()
                .map(stat -> new PieChart.Data(
                        String.format("%s %s（%d%%）", stat.path(), stat.amount().format(),
                                stat.sharePercent(total)),
                        chartValue(stat.amount()).doubleValue()))
                .toList();
        monthPie.setData(FXCollections.observableArrayList(data));
        for (int i = 0; i < data.size(); i++) {
            PieChart.Data slice = data.get(i);
            long categoryId = viewModel.expenseStats().get(i).categoryId();
            if (slice.getNode() != null) {
                slice.getNode().setOnMouseClicked(event -> {
                    event.consume();
                    openDrilldown(TxnType.EXPENSE, categoryId, null);
                });
            }
            slice.nodeProperty().addListener((observable, oldNode, node) -> {
                if (node != null) node.setOnMouseClicked(event -> {
                    event.consume();
                    openDrilldown(TxnType.EXPENSE, categoryId, null);
                });
            });
        }
        // 标签关闭、图例打开：切片多时 JavaFX 的标签会互相重叠成一团（见 DashboardController 的说明）
        monthPie.setLabelsVisible(false);
        monthPie.setLegendVisible(true);
        monthPie.setLegendSide(javafx.geometry.Side.RIGHT);
        monthPie.setTitle(data.isEmpty() ? "本月还没有支出" : "");
    }

    private void renderDayTrend() {
        XYChart.Series<String, Number> income = series("收入", "series-income");
        XYChart.Series<String, Number> expense = series("支出", "series-expense");
        for (TrendPoint point : viewModel.monthTrend()) {
            income.getData().add(new XYChart.Data<>(point.label(), chartValue(point.income())));
            expense.getData().add(new XYChart.Data<>(point.label(), chartValue(point.expense())));
        }
        dayTrendChart.getData().setAll(List.of(income, expense));
    }

    private void openDrilldown(TxnType type, Long categoryId, Long accountId) {
        PageNavigator.openTxnDrilldown(new PageNavigator.TxnDrilldown(
                YearMonth.parse(viewModel.periodKey()), type, categoryId, accountId));
    }

    /**
     * 金额 → 图表数值。
     *
     * <p>返回 {@link Number} 而不是 {@code double}：折线图的数值轴接受任意 Number，
     * 因此可以把精确的十进制值直接交给图表，由 JavaFX 在画几何图形时自己转换——
     * 本项目的代码里就没有浮点金额这一说了（架构测试 T-Arch-01 强制）。
     * 饼图的构造函数只接受 double，因此那一处显式 {@code doubleValue()}，且只用于图形尺寸。
     */
    private static Number chartValue(Money amount) {
        return amount.toYuan();
    }

    /**
     * 导出当前月份（报表页的「导出本月」）。
     *
     * <p>导出的是<b>账单明细</b>而不是屏幕上的汇总表：汇总数字可以随时重算，
     * 而"这个月到底有哪些账"是用户拿出去对账时真正需要的东西。
     */
    private void exportMonth(boolean xlsx) {
        try {
            AppContext context = AppContext.current();
            var query = com.billing.service.ExportService.monthQuery(
                    com.billing.domain.BudgetPeriod.MONTH.startOf(viewModel.periodKey()), null, true);
            var actor = context.services().securitySession().requireCurrent();
            var result = xlsx
                    ? context.services().authorizedExportService().exportXlsx(actor, query,
                            context.paths().exportDir())
                    : context.services().authorizedExportService().exportCsv(actor, query,
                            context.paths().exportDir());
            com.billing.ui.ToastCenter.show(result.describe());
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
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

    private void runAction(Runnable action) {
        try {
            action.run();
            renderCharts(tabPane.getSelectionModel().getSelectedItem());
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private Window window() {
        return tabPane.getScene() == null ? null : tabPane.getScene().getWindow();
    }

    /** "未指定成员"那一行弱化显示：它是真实的账单，但不属于任何一个成员。 */
    private static final class UnspecifiedDimCell extends TableCell<ReportViewModel.MemberRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            getStyleClass().remove("row-inactive");
            ReportViewModel.MemberRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || row == null) {
                setText(null);
                return;
            }
            setText(text);
            if (row.unspecified()) {
                getStyleClass().add("row-inactive");
            }
        }
    }

    /** 负余额（例如信用卡欠款）标红：账户报表里这是需要用户注意的数字。 */
    private static final class NegativeCell extends TableCell<ReportViewModel.AccountRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            getStyleClass().remove("overdue-label");
            ReportViewModel.AccountRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || row == null) {
                setText(null);
                return;
            }
            setText(text);
            if (row.negative()) {
                getStyleClass().add("overdue-label");
            }
        }
    }
}

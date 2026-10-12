package com.billing.ui.dashboard;

import com.billing.app.AppContext;
import com.billing.domain.CategoryStat;
import com.billing.domain.Money;
import com.billing.domain.TrendPoint;
import com.billing.infra.Messages;
import com.billing.service.DashboardService;
import com.billing.ui.PageController;
import com.billing.ui.UiErrors;
import com.billing.ui.control.EmptyState;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.viewmodel.DashboardViewModel;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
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
    @FXML private HBox metricPane;
    @FXML private javafx.scene.layout.HBox attentionPane;
    @FXML private LineChart<String, Number> monthlyChart;
    @FXML private CategoryAxis monthlyXAxis;
    @FXML private NumberAxis monthlyYAxis;
    @FXML private PieChart categoryChart;
    @FXML private BarChart<String, Number> dailyChart;
    @FXML private CategoryAxis dailyXAxis;
    @FXML private NumberAxis dailyYAxis;
    @FXML private PieChart balanceChart;
    @FXML private TableView<DashboardViewModel.RecentRow> recentTable;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentTime;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentSummary;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentAmount;
    @FXML private TableColumn<DashboardViewModel.RecentRow, String> colRecentSource;
    @FXML private javafx.scene.control.Button btnRefresh;
    @FXML private javafx.scene.control.Button btnAllTxn;

    /**
     * 饼图最多画几个分类（其余合并为「其他」）。
     *
     * <p>取 4 而不是 5：真实账本的一个月支出按一级分类通常是 6~8 组，其中一半只占 1%~3%。
     * 4 项 + 「其他」= <b>5 片</b>，这是饼图仍然可读的上限；再多就会出现"看不见的细条"。
     */
    private static final int PIE_TOP_N = 4;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private DashboardViewModel viewModel;

    @FXML
    private void initialize() {
        var services = AppContext.current().services();
        viewModel = new DashboardViewModel(services.familyFinanceService(), services.categoryService(),
                services.securitySession());

        monthLabel.textProperty().bind(viewModel.monthLabelProperty());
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
        btnAllTxn.setOnAction(event -> PageNavigator.open(NavItem.TXN));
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
        loading.set(true);
        try {
            viewModel.reload();
            renderKpiCards();
            renderCharts();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
        }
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
    private VBox buildMetricCard(DashboardViewModel.KpiCard card, int count) {
        Label title = new Label(card.title());
        title.getStyleClass().add("metric-title");
        Label value = new Label(card.value());
        value.getStyleClass().addAll("metric-value", card.styleClass());
        Label hint = new Label(card.hint());
        hint.getStyleClass().add("metric-hint");
        hint.setWrapText(true);

        VBox box = new VBox(4, title, value, hint);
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

    /**
     * 「需要处理」卡：比主数字卡窄、可点击。
     *
     * <p>待确认账单与预算提醒都能直接点进对应页面处理，省得用户自己找——
     * "告诉你有事"却不给路的提示，等于把活推回给用户。
     */
    private VBox buildAttentionCard(DashboardViewModel.KpiCard card, int count) {
        Label title = new Label(card.title());
        title.getStyleClass().add("metric-title");
        Label value = new Label(card.value());
        value.getStyleClass().addAll("metric-value", card.styleClass());
        Label hint = new Label(card.hint());
        hint.getStyleClass().add("metric-hint");
        hint.setWrapText(true);

        VBox box = new VBox(4, title, value, hint);
        box.getStyleClass().addAll("metric-card", "attention-card");
        box.getStyleClass().add(card.title().startsWith("待确认")
                ? "attention-card-warn" : "attention-card-calm");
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
    }

    private void renderDailyTrend() {
        XYChart.Series<String, Number> expense = series("支出", "series-expense");
        for (TrendPoint point : viewModel.dailyTrend()) {
            expense.getData().add(new XYChart.Data<>(point.label(), chartValue(point.expense())));
        }
        dailyChart.getData().setAll(List.of(expense));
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
        applyPieStyle(categoryChart, data.isEmpty()
                ? "本月还没有支出"
                : "本月支出合计 " + total.format() + "（按分类，其余项已合并为「其他」）");
    }

    private void renderBalancePie() {
        List<PieChart.Data> data = viewModel.balanceShares().stream()
                .map(share -> new PieChart.Data(share.label(), chartValue(share.balance()).doubleValue()))
                .toList();
        balanceChart.setData(FXCollections.observableArrayList(data));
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

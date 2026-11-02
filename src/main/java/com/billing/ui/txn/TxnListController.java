package com.billing.ui.txn;

import com.billing.app.AppContext;
import com.billing.app.AppServices;
import com.billing.domain.Account;
import com.billing.domain.Category;
import com.billing.domain.Member;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.ui.PageController;
import com.billing.ui.FxBackgroundTasks;
import com.billing.ui.ToastCenter;
import com.billing.ui.UiErrors;
import com.billing.ui.confirm.ConfirmDialogs;
import com.billing.ui.control.EmptyState;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageNavigator;
import com.billing.ui.viewmodel.TxnListViewModel;
import com.billing.ui.viewmodel.QueryState;
import java.util.List;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import com.billing.ui.control.DateField;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * 账单列表控制器（P-04）。
 *
 * <p>三处刻意的界面决定：
 * <ol>
 *   <li><b>关键词需要回车或点「查询」</b>，其余筛选条件立即生效：逐字查询会让列表在输入过程中反复刷新，
 *       既费资源也让用户看不清；</li>
 *   <li><b>批量操作前显示影响面并生成快照</b>（G-31）：确认框里写明"将作废 N 笔、合计 ¥X"；</li>
 *   <li><b>危险按钮（作废/批量作废）用红色描边</b>，与普通按钮在形态上区分（§41）。</li>
 * </ol>
 */
public class TxnListController implements PageController {

    @FXML private VBox loadingOverlay;
    @FXML private Label summaryLabel;
    @FXML private TextField keywordField;
    @FXML private DateField dateFromPicker;
    @FXML private DateField dateToPicker;
    @FXML private ComboBox<TxnType> typeBox;
    @FXML private ComboBox<TxnListViewModel.StatusFilter> statusBox;
    @FXML private ComboBox<Account> accountBox;
    @FXML private ComboBox<Category> categoryBox;
    @FXML private ComboBox<Member> memberBox;
    @FXML private ComboBox<TxnListViewModel.SortOption> sortBox;
    @FXML private Button btnSearch;
    @FXML private Button btnClearFilters;
    @FXML private Button btnNewTxn;
    @FXML private TableView<TxnListViewModel.TxnRow> txnTable;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colTime;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colType;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colAccount;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colCategory;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colRemark;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colMember;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colAmount;
    @FXML private TableColumn<TxnListViewModel.TxnRow, String> colStatus;
    @FXML private Label footerLabel;
    @FXML private Label statsFooterLabel;
    @FXML private Label pageLabel;
    @FXML private Label selectionHintLabel;
    @FXML private Button btnPrevious;
    @FXML private Button btnNext;
    @FXML private Button btnDetail;
    @FXML private Button btnEdit;
    @FXML private Button btnVoid;
    @FXML private Button btnUnvoid;
    @FXML private Button btnBatchVoid;

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private TxnListViewModel viewModel;
    private boolean applyingDrilldown;
    private AutoCloseable permissionGuard;
    private com.billing.domain.AnalysisRevision lastRevision;
    private Timeline externalChangePoller;
    private boolean externalCheckInFlight;
    private boolean pageVisible;

    @FXML
    private void initialize() {
        AppServices services = AppContext.current().services();
        viewModel = new TxnListViewModel(services.transactionService(), services.accountService(),
                services.categoryService(), services.memberService(), services.familyFinanceService(),
                services.securitySession());

        configureFilters();
        configureTable();
        bindLabels();
        bindButtons();

        loadingOverlay.visibleProperty().bind(loading);
        loadingOverlay.managedProperty().bind(loading);
        txnTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        txnTable.getSelectionModel().getSelectedItems()
                .addListener((javafx.collections.ListChangeListener<TxnListViewModel.TxnRow>) change ->
                        refreshSelectionHint());
    }

    @Override
    public void onShow() {
        pageVisible = true;
        // 账户/分类/成员可能在别的页面被改过，每次显示都重新载入**选项**
        accountBox.getItems().setAll(viewModel.filterAccounts());
        categoryBox.getItems().setAll(viewModel.filterCategories());
        memberBox.getItems().setAll(viewModel.filterMembers());
        // 但**不重置用户已经选好的筛选**：原来无条件 setValue(null) 会把筛选条件连同
        // 视图模型里的 id 一起清掉（值变化的监听器顺手写了 null 进 VM），
        // 用户切出去看一眼再回来，筛选就白设了——而关键词输入框的文字却还留着，前后矛盾。
        // 现在按 id 重新对上：选项还在就保持选中，选项没了（被删/停用）才清空。
        reselectOrClear(accountBox, row -> row.id(),
                viewModel.accountIdProperty());
        reselectOrClear(categoryBox, row -> row.id(),
                viewModel.categoryIdProperty());
        reselectOrClear(memberBox, row -> row.id(),
                viewModel.memberIdProperty());
        // 重新载入数据，并**退回第一页**：筛选条件可能变了、数据可能少了，
        // 停在第 5 页而总共只有 3 页会看到一张空白表（"第 5/3 页"）。
        reloadFromFirstPage();
        updateEmptyState();
        if (permissionGuard == null) {
            permissionGuard = AppContext.current().services().securitySession()
                    .onPermissionChanged(() -> javafx.application.Platform.runLater(
                            () -> runLoading(() -> {
                                viewModel.invalidate();
                                viewModel.reloadFromFirstPage();
                            })));
        }
        if (externalChangePoller == null) {
            // 外部连接提交（CLI/恢复/其他工具）不会触发进程内监听器；
            // 页面可见时用 data_version 做轻量检查，只有版本变化才重查。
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

    /** 轻量检查外部提交；版本读取在后台线程，避免数据库忙时卡住 JavaFX 线程。 */
    private void checkExternalChanges() {
        if (!pageVisible || externalCheckInFlight || loading.get() || lastRevision == null) {
            return;
        }
        if (viewModel.state() == QueryState.ERROR
                || viewModel.state() == QueryState.CANCELLED
                || viewModel.state() == QueryState.STALE_SNAPSHOT) {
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
                        reloadFromFirstPage();
                        ToastCenter.show("检测到账本变化，账单已刷新");
                    }
                },
                failure -> externalCheckInFlight = false);
    }

    @Override
    public void onWindowFocused() {
        if (viewModel.state() == QueryState.ERROR
                || viewModel.state() == QueryState.CANCELLED
                || viewModel.state() == QueryState.STALE_SNAPSHOT
                || lastRevision == null) {
            return; // 错误态由用户点“重试”，不在焦点事件里自动重试
        }
        var actor = AppContext.current().services().securitySession().currentOrNull();
        if (actor == null) {
            return;
        }
        try {
            var current = AppContext.current().services().familyFinanceService()
                    .analysisRevision(actor);
            if (!current.equals(lastRevision)) {
                reloadFromFirstPage();
            }
        } catch (RuntimeException unavailable) {
            // 焦点检查本身失败不弹窗；保留当前状态，用户可手动查询。
        }
    }

    /** 按 id 把下拉框的选择恢复到视图模型里的筛选值；该选项已不存在时清空（两个都清）。 */
    private <T> void reselectOrClear(ComboBox<T> box, java.util.function.ToLongFunction<T> idOf,
                                    javafx.beans.property.ObjectProperty<Long> filterId) {
        Long wanted = filterId.get();
        if (wanted != null) {
            box.getItems().stream()
                    .filter(item -> idOf.applyAsLong(item) == wanted)
                    .findFirst()
                    .ifPresentOrElse(box::setValue, () -> {
                        box.setValue(null);
                        filterId.set(null);
                    });
            return;
        }
        box.setValue(null);
    }

    private void configureFilters() {
        // 关键词应当即时同步到视图模型：原来只挂了"回车/点查询时重查"，
        // 却从来没有把输入框的文字写进 viewModel.keywordProperty()——
        // 于是"搜索备注…"这个功能点下去永远是全量列表（实测：ViewModel 的关键词属性
        // 全项目只有测试在赋值）。查询条件与查询动作必须成对出现。
        keywordField.textProperty().addListener((observable, old, now) ->
                viewModel.keywordProperty().set(now == null ? "" : now.strip()));
        keywordField.setOnAction(event -> reloadFromFirstPage());
        btnSearch.setOnAction(event -> reloadFromFirstPage());
        btnClearFilters.setOnAction(event -> {
            clearInputs();
            viewModel.clearFilters();
            syncLabels();
        });

        typeBox.getItems().setAll(TxnType.values());
        typeBox.setConverter(enumConverter(TxnType::label));
        statusBox.getItems().setAll(TxnListViewModel.StatusFilter.values());
        sortBox.setItems(viewModel.sortOptions());
        sortBox.setValue(viewModel.sortOptions().get(0));

        // 除关键词外，筛选条件变化立即生效（关键词按回车/点查询）
        dateFromPicker.valueProperty().bindBidirectional(viewModel.dateFromProperty());
        dateToPicker.valueProperty().bindBidirectional(viewModel.dateToProperty());
        accountBox.valueProperty().addListener((observable, old, now) ->
                viewModel.accountIdProperty().set(now == null ? null : now.id()));
        categoryBox.valueProperty().addListener((observable, old, now) ->
                viewModel.categoryIdProperty().set(now == null ? null : now.id()));
        memberBox.valueProperty().addListener((observable, old, now) ->
                viewModel.memberIdProperty().set(now == null ? null : now.id()));
        typeBox.valueProperty().bindBidirectional(viewModel.typeFilterProperty());
        statusBox.valueProperty().bindBidirectional(viewModel.statusFilterProperty());
        sortBox.valueProperty().bindBidirectional(viewModel.sortOptionProperty());

        for (var property : List.of(dateFromPicker.valueProperty(), dateToPicker.valueProperty(),
                typeBox.valueProperty(), statusBox.valueProperty(), sortBox.valueProperty(),
                accountBox.valueProperty(), categoryBox.valueProperty(), memberBox.valueProperty())) {
            property.addListener((observable, old, now) -> {
                if (!applyingDrilldown) reloadFromFirstPage();
            });
        }

        accountBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Account account) {
                return account == null ? "全部账户" : account.name();
            }

            @Override
            public Account fromString(String text) {
                return null;
            }
        });
        categoryBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Category category) {
                return category == null ? "全部分类" : category.name();
            }

            @Override
            public Category fromString(String text) {
                return null;
            }
        });
        memberBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Member member) {
                return member == null ? "全部成员" : member.name();
            }

            @Override
            public Member fromString(String text) {
                return null;
            }
        });
    }

    private <E extends Enum<E>> StringConverter<E> enumConverter(java.util.function.Function<E, String> label) {
        return new StringConverter<>() {
            @Override
            public String toString(E value) {
                return value == null ? "全部类型" : label.apply(value);
            }

            @Override
            public E fromString(String text) {
                return null;
            }
        };
    }

    private void configureTable() {
        txnTable.setItems(viewModel.rows());
        colTime.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().timeText()));
        colType.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().typeLabel()));
        colAccount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().accountPath()));
        colAccount.setCellFactory(column -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                setTooltip(empty || value == null ? null : new javafx.scene.control.Tooltip(value));
            }
        });
        colCategory.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().categoryPath().isEmpty() ? "—" : data.getValue().categoryPath()));
        colRemark.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().remarkText()));
        colMember.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().memberText()));
        colAmount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amountText()));
        colAmount.setCellFactory(column -> new AmountCell());
        // 单元格右对齐了，表头也必须右对齐，否则表头与数字错开一列宽
        com.billing.ui.control.Tables.rightAlignedHeader(colAmount, "金额");
        colStatus.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().statusLabel()));
        installEmptyState();
        txnTable.setRowFactory(table -> new javafx.scene.control.TableRow<>() {
            @Override
            protected void updateItem(TxnListViewModel.TxnRow row, boolean empty) {
                super.updateItem(row, empty);
                // 已作废的账单以弱化样式显示，避免被误当成正常账单
                getStyleClass().remove("voided-row");
                if (!empty && row != null && row.voided()) {
                    getStyleClass().add("voided-row");
                }
            }
        });
        txnTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                showDetail();
            }
        });
    }

    /**
     * 没有结果时的占位内容。
     *
     * <p>区分两种情况：还没记账（引导去记一笔）与筛选筛没了（引导去清空筛选）。
     * V1 只有第二种情况的一句话提示，于是"空账本第一次打开账单页"看到的是
     * "没有符合条件的账单，可以清空筛选条件看看"——而用户根本没有筛过任何东西。
     */
    private void installEmptyState() {
        EmptyState empty = EmptyState.forTable("txn", "还没有账单",
                "记下第一笔之后，账单会按时间倒序列在这里。");
        empty.setAction("记一笔", () -> PageNavigator.open(NavItem.NEW_TXN));
        txnTable.setPlaceholder(empty);
    }

    /** 有筛选条件时把占位内容换成"筛没了"的说明（同一个空状态，两种说法）。 */
    private void updateEmptyState() {
        if (!(txnTable.getPlaceholder() instanceof EmptyState empty)) {
            return;
        }
        if (viewModel.state() == QueryState.ERROR
                || viewModel.state() == QueryState.STALE_SNAPSHOT
                || viewModel.state() == QueryState.CANCELLED) {
            showErrorEmptyState();
            return;
        }
        if (viewModelHasFilters()) {
            empty.setText("没有符合条件的账单", "换个条件试试，或者清空筛选条件看看全部账单。");
            empty.setAction("清空筛选", () -> {
                clearInputs();
                viewModel.clearFilters();
                syncLabels();
                reloadFromFirstPage();
            });
        } else {
            empty.setText("还没有账单", "记下第一笔之后，账单会按时间倒序列在这里。");
            empty.setAction("记一笔", () -> PageNavigator.open(NavItem.NEW_TXN));
        }
    }

    /** 是否设置了任意筛选条件（用于决定空状态该说哪句话）。 */
    private boolean viewModelHasFilters() {
        return !keywordField.getText().isBlank()
                || dateFromPicker.getValue() != null
                || dateToPicker.getValue() != null
                || typeBox.getValue() != null
                || accountBox.getValue() != null
                || categoryBox.getValue() != null
                || memberBox.getValue() != null;
    }

    /**
     * 金额列：右对齐 + 按方向着色。
     *
     * <p>一屏账单里最常做的判断是"这是进还是出"。V1 只显示带正负号的数字，
     * 用户得逐行读符号；颜色把这件事变成"扫一眼"。颜色仍然只是<b>辅助</b>——
     * 符号与文字（类型列）都在，色觉障碍用户不会因此丢失信息。
     *
     * <p>已作废的行不加方向色：一行灰掉的记录不该还在用收入绿吸引注意力。
     */
    private static final class AmountCell extends javafx.scene.control.TableCell<
            TxnListViewModel.TxnRow, String> {

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            getStyleClass().removeAll("money-in", "money-out", "money-transfer");
            TxnListViewModel.TxnRow row = getTableRow() == null ? null : getTableRow().getItem();
            if (empty || text == null || row == null) {
                setText(null);
                return;
            }
            setText(text);
            setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
            if (row.voided()) {
                return;
            }
            getStyleClass().add(row.transfer() ? "money-transfer"
                    : row.income() ? "money-in" : "money-out");
        }
    }

    private void bindLabels() {
        footerLabel.textProperty().bind(viewModel.footerTextProperty());
        statsFooterLabel.textProperty().bind(viewModel.statsFooterTextProperty());
        pageLabel.textProperty().bind(viewModel.pageTextProperty());
        summaryLabel.textProperty().bind(viewModel.rangeTextProperty());
    }

    private void bindButtons() {
        btnNewTxn.setOnAction(event -> PageNavigator.openNewTxn());
        btnPrevious.setOnAction(event -> {
            viewModel.previousPage();
            syncLabels();
        });
        btnNext.setOnAction(event -> {
            viewModel.nextPage();
            syncLabels();
        });
        btnPrevious.disableProperty().bind(Bindings.createBooleanBinding(
                () -> viewModel.page() <= 1, viewModel.pageTextProperty()));
        btnNext.disableProperty().bind(Bindings.createBooleanBinding(
                () -> viewModel.page() >= viewModel.totalPages(), viewModel.pageTextProperty()));

        btnDetail.setOnAction(event -> showDetail());
        btnEdit.setOnAction(event -> editSelected());
        btnVoid.setOnAction(event -> voidSelectedOne());
        btnUnvoid.setOnAction(event -> unvoidSelectedOne());
        btnBatchVoid.setOnAction(event -> voidSelectedMany());

        var selection = txnTable.getSelectionModel().getSelectedItems();
        var selectedRow = txnTable.getSelectionModel().selectedItemProperty();
        btnDetail.disableProperty().bind(Bindings.isEmpty(selection));
        btnEdit.disableProperty().bind(Bindings.size(selection).isNotEqualTo(1));
        // 必须以 selectedItemProperty 为依赖：列表变更事件可能早于 selectedItem 更新，
        // 只监听 getSelectedItems() 会让「作废」在选中正常账单后仍停留在禁用状态。
        btnVoid.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selectedRow.get() == null || selectedRow.get().voided(), selectedRow));
        btnUnvoid.disableProperty().bind(Bindings.createBooleanBinding(
                () -> selectedRow.get() == null || !selectedRow.get().voided(), selectedRow));
        btnBatchVoid.disableProperty().bind(Bindings.size(selection).lessThan(1));
    }

    private void clearInputs() {
        keywordField.setText("");
        accountBox.setValue(null);
        categoryBox.setValue(null);
        memberBox.setValue(null);
    }

    /** 图表导航仅设置现有筛选；真实记录仍由授权查询重新取得。 */
    public void applyDrilldown(PageNavigator.TxnDrilldown context) {
        Account account = context.accountId() == null ? null : accountBox.getItems().stream()
                .filter(row -> row.id() == context.accountId()).findFirst().orElse(null);
        Category category = context.categoryId() == null ? null : categoryBox.getItems().stream()
                .filter(row -> row.id() == context.categoryId()).findFirst().orElse(null);
        if ((context.accountId() != null && account == null)
                || (context.categoryId() != null && category == null)) {
            ToastCenter.show("当前成员无权使用所选账户或分类筛选");
            return;
        }
        applyingDrilldown = true;
        try {
            keywordField.clear();
            memberBox.setValue(null);
            statusBox.setValue(TxnListViewModel.StatusFilter.NORMAL);
            dateFromPicker.setValue(context.month().atDay(1));
            dateToPicker.setValue(context.month().atEndOfMonth());
            typeBox.setValue(context.type());
            accountBox.setValue(account);
            categoryBox.setValue(category);
            sortBox.setValue(viewModel.sortOptions().get(0));
        } finally {
            applyingDrilldown = false;
        }
        reloadFromFirstPage();
    }

    private void reloadFromFirstPage() {
        if (viewModel.validateFilters().isValid()) {
            keywordField.getStyleClass().remove("field-error");
        } else {
            keywordField.getStyleClass().add("field-error");
            ToastCenter.show(viewModel.validateFilters().errors().get(0).message());
            return;
        }
        runLoading(() -> viewModel.reloadFromFirstPage());
        updateEmptyState();
    }

    private void reload() {
        runLoading(() -> {
            viewModel.reload();
            syncLabels();
        });
    }

    private void syncLabels() {
        // 标签通过绑定自动更新；这里只刷新依赖动作的提示文字
        refreshSelectionHint();
    }

    private void runLoading(Runnable action) {
        loading.set(true);
        try {
            action.run();
            updateEmptyState();
            captureRevision();
        } catch (RuntimeException e) {
            viewModel.clearForError();
            showErrorEmptyState();
            UiErrors.show(window(), e);
        } finally {
            loading.set(false);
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

    /** 查询失败时的占位内容：不能说“还没有账单”，否则用户会以为账本真的空了。 */
    private void showErrorEmptyState() {
        if (txnTable.getPlaceholder() instanceof EmptyState empty) {
            empty.setText("暂时无法读取账单",
                    "本次查询失败，上次的结果已隐藏，避免把旧数据当成最新结果。请检查数据库后重试。");
            empty.setAction("重试", () -> {
                reloadFromFirstPage();
            });
        }
    }

    // ================= 动作 =================

    private TxnListViewModel.TxnRow singleSelected() {
        return txnTable.getSelectionModel().getSelectedItem();
    }

    private List<Long> selectedIds() {
        return txnTable.getSelectionModel().getSelectedItems().stream()
                .map(TxnListViewModel.TxnRow::id).toList();
    }

    private void refreshSelectionHint() {
        List<Long> ids = selectedIds();
        if (ids.isEmpty()) {
            selectionHintLabel.setText("提示：双击一行查看详情；按住 Ctrl/Shift 可多选后批量作废。");
            return;
        }
        selectionHintLabel.setText(viewModel.describeSelection(ids));
    }

    private void showDetail() {
        TxnListViewModel.TxnRow row = singleSelected();
        if (row == null) {
            return;
        }
        try {
            var services = AppContext.current().services();
            new TxnDetailDialog(window(), services.transactionService(), services.familyFinanceService(),
                    services.securitySession(), row.id()).showAndWait();
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void editSelected() {
        TxnListViewModel.TxnRow row = singleSelected();
        if (row == null) {
            return;
        }
        try {
            com.billing.ui.shell.PageNavigator.openEditTxn(row.id());
        } catch (RuntimeException e) {
            UiErrors.show(window(), e);
        }
    }

    private void voidSelectedOne() {
        TxnListViewModel.TxnRow row = singleSelected();
        if (row == null) {
            return;
        }
        new VoidReasonDialog(window(), 1, row.amountText().replace("+", "").replace("-", ""))
                .showAndWait()
                .flatMap(VoidReasonDialog::normalize)
                .ifPresent(reason -> runLoading(() -> {
                    ToastCenter.show(viewModel.voidOne(row.id(), reason));
                    syncLabels();
                }));
    }

    private void unvoidSelectedOne() {
        TxnListViewModel.TxnRow row = singleSelected();
        if (row == null) {
            return;
        }
        if (!ConfirmDialogs.confirm(window(), "撤销作废",
                String.format("是否撤销作废这笔 %s 的账单？",
                        row.amountText().replace("+", "").replace("-", "")),
                "撤销后它会重新计入余额与统计。")) {
            return;
        }
        runLoading(() -> ToastCenter.show(viewModel.unvoidOne(row.id())));
    }

    private void voidSelectedMany() {
        List<Long> ids = selectedIds();
        if (ids.isEmpty()) {
            return;
        }
        // 影响面由视图模型算好（笔数 + 金额合计），确认框里直接展示（G-31）
        String impact = viewModel.describeSelection(ids);
        new VoidReasonDialog(window(), ids.size(), impact)
                .showAndWait()
                .flatMap(VoidReasonDialog::normalize)
                .ifPresent(reason -> runLoading(() -> {
                    ToastCenter.show(viewModel.voidSelected(ids, reason));
                    txnTable.getSelectionModel().clearSelection();
                    syncLabels();
                }));
    }

    private Window window() {
        return txnTable.getScene() == null ? null : txnTable.getScene().getWindow();
    }
}

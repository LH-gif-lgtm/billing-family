package com.billing.ui.trade;

import com.billing.app.AppContext;
import com.billing.app.TradeServices;
import com.billing.domain.Money;
import com.billing.trade.audit.TradeAuditEvent;
import com.billing.trade.cost.CostMath;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradeQualityRepository;
import com.billing.trade.repository.TradeRefundPaymentRepository;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeIdentityService;
import com.billing.trade.security.TradeOperator;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.service.TradeFinancialReportService.InventoryValuation;
import com.billing.trade.service.TradeQualityService;
import com.billing.trade.service.TradeReceivableAgingService;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * P4 商贸工作台：基础资料、采购草稿、审核、分批入库、库存/成本/应付核对。
 *
 * <p>本页只编排交互；所有写入经 {@link TradeServices} 的 Service，所有查询经 Repository。
 * 审核人来自当前 Billing 登录身份绑定的商贸操作员，页面不能指定审核人。
 */
public final class TradeWorkbenchController implements PageController {

    private static final int PAGE_SIZE = 20;

    @FXML private Label statusLabel;
    @FXML private Button refreshButton;
    @FXML private Button bindButton;
    @FXML private FlowPane statPane;
    @FXML private TabPane tabs;
    @FXML private Tab workbenchTab;
    @FXML private Tab masterTab;
    @FXML private Tab purchaseTab;
    @FXML private Tab approvalTab;
    @FXML private Tab receivingTab;
    @FXML private Tab salesTab;
    @FXML private Tab returnsTab;
    @FXML private Tab inventoryTab;
    @FXML private Tab fundTab;
    @FXML private Tab accountingTab;
    @FXML private Tab openingTab;

    private TradeServices trade;
    private TradeIdentityService identity;
    private AutoCloseable permissionGuard;
    private AutoCloseable identityGuard;
    private boolean showing;

    private String goodsSearch = "";
    private String skuSearch = "";
    private String partySearch = "";
    private String warehouseSearch = "";
    private String unitSearch = "";

    private final TextField purchaseNoFilter = new TextField();
    private final ComboBox<Party> purchaseSupplierFilter = new ComboBox<>();
    private final ComboBox<String> purchaseStatusFilter = new ComboBox<>();
    private final DatePicker purchaseFrom = new DatePicker();
    private final DatePicker purchaseTo = new DatePicker();
    private int purchasePage;

    private final TextField salesNoFilter = new TextField();
    private final ComboBox<Party> salesCustomerFilter = new ComboBox<>();
    private final ComboBox<String> salesStatusFilter = new ComboBox<>();
    private final DatePicker salesFrom = new DatePicker();
    private final DatePicker salesTo = new DatePicker();
    private int salesPage;

    private final TextField arOrderFilter = new TextField();
    private final ComboBox<Party> arCustomerFilter = new ComboBox<>();
    private final ComboBox<String> arStatusFilter = new ComboBox<>();
    private final TextField arMinBalanceFilter = new TextField();
    private final TextField arMaxBalanceFilter = new TextField();
    private final DatePicker arFrom = new DatePicker();
    private final DatePicker arTo = new DatePicker();
    private int arPage;

    private final ComboBox<Party> receiptCustomerFilter = new ComboBox<>();
    private final DatePicker receiptFrom = new DatePicker();
    private final DatePicker receiptTo = new DatePicker();

    private final ComboBox<Party> apSupplierFilter = new ComboBox<>();
    private final TextField apOrderFilter = new TextField();
    private final ComboBox<String> apStatusFilter = new ComboBox<>();
    private final DatePicker apFrom = new DatePicker();
    private final DatePicker apTo = new DatePicker();
    private int apPage;

    private final ComboBox<Party> disbursementSupplierFilter = new ComboBox<>();
    private final ComboBox<FundAccount> disbursementAccountFilter = new ComboBox<>();
    private final ComboBox<String> disbursementStatusFilter = new ComboBox<>();
    private final DatePicker disbursementFrom = new DatePicker();
    private final DatePicker disbursementTo = new DatePicker();
    private int disbursementPage;

    private final ComboBox<FundAccount> fundFlowAccountFilter = new ComboBox<>();
    private final ComboBox<String> fundFlowTypeFilter = new ComboBox<>();
    private final DatePicker fundFlowFrom = new DatePicker();
    private final DatePicker fundFlowTo = new DatePicker();
    private int fundFlowPage;

    private final ComboBox<Party> partyCenterFilter = new ComboBox<>();

    @FXML
    private void initialize() {
        purchaseNoFilter.setId("purchaseNoFilter");
        purchaseNoFilter.setPromptText("订单编号");
        purchaseSupplierFilter.setId("purchaseSupplierFilter");
        purchaseSupplierFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部供应商" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        purchaseStatusFilter.setId("purchaseStatusFilter");
        purchaseStatusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : statusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        purchaseFrom.setPromptText("起始日期");
        purchaseTo.setPromptText("截止日期");
        salesNoFilter.setId("salesNoFilter");
        salesNoFilter.setPromptText("销售订单编号");
        salesCustomerFilter.setId("salesCustomerFilter");
        salesCustomerFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部客户" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        salesStatusFilter.setId("salesStatusFilter");
        salesStatusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : statusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        salesFrom.setPromptText("起始日期");
        salesTo.setPromptText("截止日期");
        arOrderFilter.setId("arOrderFilter");
        arOrderFilter.setPromptText("销售订单号");
        arCustomerFilter.setId("arCustomerFilter");
        arCustomerFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部客户" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        arStatusFilter.setId("arStatusFilter");
        arStatusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : arStatusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        arMinBalanceFilter.setId("arMinBalanceFilter");
        arMinBalanceFilter.setPromptText("未收≥");
        arMaxBalanceFilter.setId("arMaxBalanceFilter");
        arMaxBalanceFilter.setPromptText("未收≤");
        arFrom.setPromptText("起始日期");
        arTo.setPromptText("截止日期");
        receiptCustomerFilter.setId("receiptCustomerFilter");
        receiptCustomerFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部客户" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        receiptFrom.setPromptText("起始日期");
        receiptTo.setPromptText("截止日期");
        apSupplierFilter.setId("apSupplierFilter");
        apSupplierFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部供应商" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        apOrderFilter.setId("apOrderFilter");
        apOrderFilter.setPromptText("采购订单号");
        apStatusFilter.setId("apStatusFilter");
        apStatusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : payableStatusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        apFrom.setPromptText("起始日期");
        apTo.setPromptText("截止日期");
        disbursementSupplierFilter.setId("disbursementSupplierFilter");
        disbursementSupplierFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部供应商" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        disbursementAccountFilter.setId("disbursementAccountFilter");
        disbursementAccountFilter.setConverter(new StringConverter<>() {
            @Override public String toString(FundAccount value) {
                return value == null ? "全部账户" : value.code() + " " + value.name();
            }
            @Override public FundAccount fromString(String value) { return null; }
        });
        disbursementStatusFilter.setId("disbursementStatusFilter");
        disbursementStatusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : paymentStatusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        disbursementFrom.setPromptText("起始日期");
        disbursementTo.setPromptText("截止日期");
        fundFlowAccountFilter.setId("fundFlowAccountFilter");
        fundFlowAccountFilter.setConverter(new StringConverter<>() {
            @Override public String toString(FundAccount value) {
                return value == null ? "全部账户" : value.code() + " " + value.name();
            }
            @Override public FundAccount fromString(String value) { return null; }
        });
        fundFlowTypeFilter.setId("fundFlowTypeFilter");
        fundFlowTypeFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部类型" : fundTypeLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        fundFlowFrom.setPromptText("起始日期");
        fundFlowTo.setPromptText("截止日期");
        partyCenterFilter.setId("partyCenterFilter");
        partyCenterFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "选择往来单位" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        refreshButton.setOnAction(event -> reload());
        bindButton.setOnAction(event -> bindCurrentIdentity());
    }

    @Override
    public void onShow() {
        showing = true;
        if (permissionGuard == null) {
            var session = AppContext.current().services().securitySession();
            permissionGuard = session.onPermissionChanged(() -> invalidate(true));
            identityGuard = session.onClearSensitiveState(() -> invalidate(false));
        }
        reload();
    }

    @Override
    public void onHide() {
        showing = false;
        closeGuard(permissionGuard);
        closeGuard(identityGuard);
        permissionGuard = null;
        identityGuard = null;
        clearProtectedView();
    }

    private static void closeGuard(AutoCloseable guard) {
        if (guard != null) {
            try {
                guard.close();
            } catch (Exception failure) {
                throw new IllegalStateException("无法注销商贸页面授权监听。", failure);
            }
        }
    }

    private void invalidate(boolean refresh) {
        Runnable refreshView = () -> {
            if (!showing) return;
            clearProtectedView();
            if (refresh) reload();
        };
        if (Platform.isFxApplicationThread()) refreshView.run();
        else Platform.runLater(refreshView);
    }

    private void clearProtectedView() {
        statPane.getChildren().clear();
        tabs.getTabs().forEach(tab -> tab.setContent(null));
    }

    private void reload() {
        try {
            ensureServices();
            render();
            statusLabel.setText("本地数据已刷新 · " + java.time.LocalDateTime.now().withNano(0)
                    + " · " + identityDescription());
        } catch (RuntimeException failure) {
            clearProtectedView();
            statusLabel.setText("商贸数据读取失败：" + rootMessage(failure));
            ToastCenter.show("商贸工作台：" + rootMessage(failure));
        }
    }

    private void ensureServices() {
        if (trade == null) {
            trade = TradeServices.create(AppContext.current().database(), AppContext.current().services());
            identity = new TradeIdentityService(trade.operators(), trade.authorization(),
                    AppContext.current().database().transactions(), trade.audit(),
                    AppContext.current().services().securitySession()::requireCurrent,
                    trade.inventoryAccessService());
        }
    }

    private void render() {
        Long operator = operatorId();
        bindButton.setText(operator == null ? "绑定当前身份" : "商贸身份已绑定");
        bindButton.setDisable(operator != null);
        if (operator == null) {
            clearProtectedView();
            tabs.getTabs().forEach(tab -> tab.setContent(deniedView()));
            return;
        }
        var summary = trade.workbenchReadService().summary(operator);
        boolean master = canBrowse(TradeModule.MASTER_DATA);
        boolean purchases = canBrowse(TradeModule.PURCHASE);
        boolean sales = canBrowse(TradeModule.SALES);
        boolean finance = canBrowse(TradeModule.RECEIVABLE_PAYABLE);
        boolean fund = canBrowse(TradeModule.FUND);
        boolean inventory = canBrowse(TradeModule.INVENTORY)
                || trade.inventoryAccessService().can(operator, InventoryAction.DETAIL)
                || trade.inventoryAccessService().can(operator, InventoryAction.COST);
        List<Goods> goods = master || inventory ? trade.masterData().listGoods() : List.of();
        List<Sku> skus = master || inventory ? trade.masterData().listSkus() : List.of();
        List<Party> parties = master || purchases || sales || finance || fund
                ? trade.masterData().listParties() : List.of();
        List<Unit> units = master ? trade.masterData().listUnits() : List.of();
        List<Warehouse> warehouses = master || inventory ? trade.masterData().listWarehouses() : List.of();
        List<FundAccount> accounts = fund ? trade.workbenchReadService().fundAccounts() : List.of();

        renderStats(master ? (long) goods.size() : null, master ? (long) parties.size() : null,
                summary.purchases(), summary.sales(), summary.quantity(), summary.receivable(), summary.payable());
        workbenchTab.setContent(workbench(summary.recentOrders(), parties));
        masterTab.setContent(master ? masterView(goods, skus, parties, units, warehouses) : deniedView());
        purchaseTab.setContent(purchases ? purchaseView(parties) : deniedView());
        approvalTab.setContent(purchases ? approvalView("PURCHASE", parties, true) : deniedView());
        receivingTab.setContent(purchases ? receivingView("PURCHASE", parties, true) : deniedView());
        salesTab.setContent(sales ? salesView(parties) : deniedView());
        returnsTab.setContent(returnCenterView(parties));
        inventoryTab.setContent(inventory ? inventoryView(goods, skus, parties, warehouses) : deniedView());
        fundTab.setContent(finance || fund
                ? fundView(accounts, summary.receivable(), summary.payable(), parties) : deniedView());
        accountingTab.setContent(canBrowse(TradeModule.REPORT_FINANCE) ? accounting() : deniedView());
        openingTab.setContent(master || finance || fund || inventory
                ? openingView() : deniedView());
    }

    private boolean canBrowse(TradeModule module) {
        Long operator = operatorId();
        return operator != null && trade.workbenchReadService().canBrowse(operator, module);
    }

    /** 期初建账页：空白账套一次录入库存/往来/资金；录错可整张冲销后重新建账。 */
    private VBox openingView() {
        VBox box = new VBox(12);
        Label intro = new Label("空白账套期初建账：库存/应收/应付/资金一次录入，生成期初单据、"
                + "往来子账、资金净额与总账凭证（借资产 / 贷 3001 期初权益）。"
                + "录错时可整张冲销并重新建账；期初之后已有业务则禁止冲销。");
        intro.setWrapText(true);
        intro.setStyle("-fx-font-size: 12px;");
        Button initialize = new Button("期初建账…");
        initialize.setId("openingBalanceButton");
        initialize.setOnAction(event -> TradeActionDialogs.openingBalance(trade, identity,
                this::reload));
        Button reverse = new Button("冲销期初…");
        reverse.setId("openingReverseButton");
        reverse.setOnAction(event -> TradeActionDialogs.reverseOpening(trade, identity,
                this::reload));
        HBox actions = new HBox(10, initialize, reverse);
        box.getChildren().addAll(intro, actions);
        return box;
    }

    private static Label deniedView() {
        return new Label("当前身份没有此项查看权限。");
    }

    private Tab browseTab(String title, TradeModule module, Supplier<Tab> create) {
        return canBrowse(module) ? create.get() : new Tab(title, deniedView());
    }

    private static String statValue(Long value, java.util.function.LongFunction<String> format) {
        return value == null ? "无查看权限" : format.apply(value);
    }

    private void renderStats(Long goods, Long parties, Long purchases, Long sales,
                             Long stockQty, Long ar, Long ap) {
        statPane.getChildren().setAll(
                stat("商品", statValue(goods, Long::toString), "SKU 主数据"),
                stat("往来单位", statValue(parties, Long::toString), "客户 + 供应商"),
                stat("采购订单", statValue(purchases, Long::toString), "最近 200 张授权订单"),
                stat("销售订单", statValue(sales, Long::toString), "最近 200 张授权订单"),
                stat("库存数量", statValue(stockQty, this::qty), "授权仓库合计"),
                stat("应收余额", statValue(ar, this::money), "未核销"),
                stat("应付余额", statValue(ap, this::money), "未核销"));
    }

    private void bindCurrentIdentity() {
        try {
            ensureServices();
            var context = AppContext.current().services().securitySession().requireCurrent();
            identity.bindCurrent("TRADE-" + context.identityId(),
                    "商贸用户 " + context.memberId(), true);
            ToastCenter.show("当前 Billing 身份已绑定为商贸操作员。");
            reload();
        } catch (RuntimeException failure) {
            ToastCenter.show("绑定失败：" + rootMessage(failure));
            statusLabel.setText("绑定失败：" + rootMessage(failure));
        }
    }

    private VBox stat(String title, String value, String hint) {
        Label t = new Label(title); t.getStyleClass().add("card-label"); t.setWrapText(true);
        Label v = new Label(value); v.getStyleClass().add("card-value"); v.setWrapText(true);
        Label h = new Label(hint); h.getStyleClass().add("card-hint"); h.setWrapText(true);
        VBox box = new VBox(4, t, v, h);
        box.getStyleClass().add("card");
        box.setMinWidth(128);
        box.setPrefWidth(150);
        return box;
    }

    private VBox workbench(List<TradeOrderRepository.Order> orders, List<Party> parties) {
        Map<Long, String> partyNames = new HashMap<>();
        for (Party p : parties) {
            partyNames.put(p.id(), p.name());
        }
        List<Row> rows = new ArrayList<>();
        for (TradeOrderRepository.Order o : orders) {
            rows.add(new Row(o.orderNo(), o.orderType(), o.orderDate().toString(),
                    partyNames.getOrDefault(o.partyId(), Long.toString(o.partyId())),
                    money(o.totalAmountMinor()), statusLabel(o.status())));
        }
        Label title = new Label("最近业务");
        title.getStyleClass().add("section-title");
        VBox box = new VBox(10, title, table(rows,
                "单号", "类型", "日期", "往来单位", "金额", "状态"));
        box.getStyleClass().add("card");
        return box;
    }

    // =====================================================================
    // 基础资料
    // =====================================================================

    private VBox masterView(List<Goods> goods, List<Sku> skus, List<Party> parties,
                            List<Unit> units, List<Warehouse> warehouses) {
        TabPane pane = new TabPane(goodsTab(goods, units), skuTab(skus, goods), partyTab(parties),
                warehouseTab(warehouses), unitTab(units));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.setPrefHeight(600);
        pane.setMinHeight(460);
        Label hint = new Label("基础资料只允许新增、编辑和停用；停用不删除历史数据，也不能用于新采购。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private Tab goodsTab(List<Goods> goods, List<Unit> units) {
        Map<Long, Unit> unitMap = new HashMap<>();
        for (Unit unit : units) unitMap.put(unit.id(), unit);
        TableView<Goods> table = new TableView<>();
        table.getColumns().add(column("编码", Goods::code));
        table.getColumns().add(column("名称", Goods::name));
        table.getColumns().add(column("单位", g -> {
            Unit u = unitMap.get(g.baseUnitId());
            return u == null ? Long.toString(g.baseUnitId()) : u.name();
        }));
        table.getColumns().add(column("税率", g -> percent(g.taxRateBp()) + "%"));
        table.getColumns().add(column("状态", g -> statusLabel(g.status())));
        FilteredList<Goods> filtered = new FilteredList<>(
                FXCollections.observableArrayList(goods), this::goodsMatches);
        table.setItems(filtered);
        prepare(table, "暂无商品；请先新增商品和 SKU。");
        TextField search = new TextField(goodsSearch);
        search.setPromptText("搜索编码/名称");
        search.textProperty().addListener((observable, old, value) -> {
            goodsSearch = value == null ? "" : value;
            filtered.setPredicate(this::goodsMatches);
        });
        Button add = primary("新增商品", e -> TradeActionDialogs.newGoods(trade, identity,
                this::reload));
        Button edit = button("编辑", e -> {
            Goods selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择商品。"); return; }
            TradeActionDialogs.editGoods(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            Goods selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择商品。"); return; }
            TradeActionDialogs.showGoods(trade, selected);
        });
        Button status = button("启用/停用", e -> {
            Goods selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择商品。"); return; }
            TradeActionDialogs.setGoodsStatus(trade, identity, selected, this::reload);
        });
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<Goods> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    TradeActionDialogs.showGoods(trade, row.getItem());
                }
            });
            return row;
        });
        return new Tab("商品", toolbar(search, table, add, edit, detail, status));
    }

    private Tab skuTab(List<Sku> skus, List<Goods> goods) {
        Map<Long, Goods> goodsMap = new HashMap<>();
        for (Goods g : goods) goodsMap.put(g.id(), g);
        TableView<Sku> table = new TableView<>();
        table.getColumns().add(column("SKU 编码", Sku::skuCode));
        table.getColumns().add(column("商品", s -> {
            Goods g = goodsMap.get(s.goodsId());
            return g == null ? Long.toString(s.goodsId()) : g.code() + " " + g.name();
        }));
        table.getColumns().add(column("规格", s -> s.spec() == null ? "" : s.spec()));
        table.getColumns().add(column("状态", s -> statusLabel(s.status())));
        FilteredList<Sku> filtered = new FilteredList<>(FXCollections.observableArrayList(skus),
                s -> skuMatches(s, goodsMap.get(s.goodsId())));
        table.setItems(filtered);
        prepare(table, "暂无 SKU。");
        TextField search = new TextField(skuSearch);
        search.setPromptText("搜索 SKU/商品/规格");
        search.textProperty().addListener((observable, old, value) -> {
            skuSearch = value == null ? "" : value;
            filtered.setPredicate(s -> skuMatches(s, goodsMap.get(s.goodsId())));
        });
        Button edit = button("编辑", e -> {
            Sku selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择 SKU。"); return; }
            TradeActionDialogs.editSku(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            Sku selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择 SKU。"); return; }
            TradeActionDialogs.showSku(trade, selected);
        });
        Button status = button("启用/停用", e -> {
            Sku selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择 SKU。"); return; }
            TradeActionDialogs.setSkuStatus(trade, identity, selected, this::reload);
        });
        VBox tools = toolbar(search, table, edit, detail, status);
        return new Tab("SKU", tools);
    }

    private Tab partyTab(List<Party> parties) {
        Map<Long, String> roles = new HashMap<>();
        for (Party p : parties) {
            roles.put(p.id(), String.join(" / ", trade.masterData().partyRoles(p.id())));
        }
        TableView<Party> table = new TableView<>();
        table.getColumns().add(column("编码", Party::code));
        table.getColumns().add(column("名称", Party::name));
        table.getColumns().add(column("角色", p -> roles.getOrDefault(p.id(), "")));
        table.getColumns().add(column("电话", p -> p.phone() == null ? "" : p.phone()));
        table.getColumns().add(column("状态", p -> statusLabel(p.status())));
        FilteredList<Party> filtered = new FilteredList<>(FXCollections.observableArrayList(parties),
                p -> partyMatches(p, roles.get(p.id())));
        table.setItems(filtered);
        prepare(table, "暂无往来单位。");
        TextField search = new TextField(partySearch);
        search.setPromptText("搜索编码/名称/电话/角色");
        search.textProperty().addListener((observable, old, value) -> {
            partySearch = value == null ? "" : value;
            filtered.setPredicate(p -> partyMatches(p, roles.get(p.id())));
        });
        Button add = primary("新增供应商/客户", e -> TradeActionDialogs.newParty(trade, identity,
                this::reload));
        Button edit = button("编辑", e -> {
            Party selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择往来单位。"); return; }
            TradeActionDialogs.editParty(trade, identity, selected, this::reload);
        });
        Button detail = button("详情/历史采购", e -> {
            Party selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择往来单位。"); return; }
            TradeActionDialogs.showParty(trade, selected);
        });
        Button status = button("启用/停用", e -> {
            Party selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择往来单位。"); return; }
            TradeActionDialogs.setPartyStatus(trade, identity, selected, this::reload);
        });
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<Party> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    TradeActionDialogs.showParty(trade, row.getItem());
                }
            });
            return row;
        });
        return new Tab("供应商/客户", toolbar(search, table, add, edit, detail, status));
    }

    private Tab warehouseTab(List<Warehouse> warehouses) {
        TableView<Warehouse> table = new TableView<>();
        table.getColumns().add(column("编码", Warehouse::code));
        table.getColumns().add(column("名称", Warehouse::name));
        table.getColumns().add(column("地址", w -> w.address() == null ? "" : w.address()));
        table.getColumns().add(column("默认仓", w -> w.defaultWarehouse() ? "是" : ""));
        table.getColumns().add(column("状态", w -> statusLabel(w.status())));
        FilteredList<Warehouse> filtered = new FilteredList<>(
                FXCollections.observableArrayList(warehouses), this::warehouseMatches);
        table.setItems(filtered);
        prepare(table, "暂无仓库。");
        TextField search = new TextField(warehouseSearch);
        search.setPromptText("搜索编码/名称/地址");
        search.textProperty().addListener((observable, old, value) -> {
            warehouseSearch = value == null ? "" : value;
            filtered.setPredicate(this::warehouseMatches);
        });
        Button add = primary("新增仓库", e -> TradeActionDialogs.newWarehouse(trade, identity,
                this::reload));
        Button edit = button("编辑", e -> {
            Warehouse selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择仓库。"); return; }
            TradeActionDialogs.editWarehouse(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            Warehouse selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择仓库。"); return; }
            TradeActionDialogs.showWarehouse(trade, selected);
        });
        Button status = button("启用/停用", e -> {
            Warehouse selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择仓库。"); return; }
            TradeActionDialogs.setWarehouseStatus(trade, identity, selected, this::reload);
        });
        return new Tab("仓库", toolbar(search, table, add, edit, detail, status));
    }

    private Tab unitTab(List<Unit> units) {
        TableView<Unit> table = new TableView<>();
        table.getColumns().add(column("编码", Unit::code));
        table.getColumns().add(column("名称", Unit::name));
        table.getColumns().add(column("小数位", u -> Integer.toString(u.decimalPlaces())));
        table.getColumns().add(column("状态", u -> statusLabel(u.status())));
        FilteredList<Unit> filtered = new FilteredList<>(FXCollections.observableArrayList(units),
                this::unitMatches);
        table.setItems(filtered);
        prepare(table, "暂无计量单位。");
        TextField search = new TextField(unitSearch);
        search.setPromptText("搜索编码/名称");
        search.textProperty().addListener((observable, old, value) -> {
            unitSearch = value == null ? "" : value;
            filtered.setPredicate(this::unitMatches);
        });
        Button add = primary("新增单位", e -> TradeActionDialogs.newUnit(trade, identity,
                this::reload));
        Button edit = button("编辑", e -> {
            Unit selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择计量单位。"); return; }
            TradeActionDialogs.editUnit(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            Unit selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择计量单位。"); return; }
            TradeActionDialogs.showUnit(trade, selected);
        });
        Button status = button("启用/停用", e -> {
            Unit selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择计量单位。"); return; }
            TradeActionDialogs.setUnitStatus(trade, identity, selected, this::reload);
        });
        return new Tab("计量单位", toolbar(search, table, add, edit, detail, status));
    }

    private VBox toolbar(TextField search, TableView<?> table, Button... buttons) {
        HBox tools = new HBox(8);
        tools.getChildren().add(new Label("搜索"));
        tools.getChildren().add(search);
        HBox.setHgrow(search, Priority.ALWAYS);
        tools.getChildren().addAll(buttons);
        VBox box = new VBox(8, tools, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return box;
    }

    // =====================================================================
    // 采购订单
    // =====================================================================

    private VBox purchaseView(List<Party> allParties) {
        List<Party> suppliers = allParties.stream()
                .filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("SUPPLIER"))
                .toList();
        Long selectedPartyId = purchaseSupplierFilter.getValue() == null
                ? null : purchaseSupplierFilter.getValue().id();
        List<Party> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(suppliers);
        purchaseSupplierFilter.getItems().setAll(choices);
        if (selectedPartyId == null) {
            purchaseSupplierFilter.getSelectionModel().select(null);
        } else {
            suppliers.stream().filter(p -> p.id() == selectedPartyId).findFirst()
                    .ifPresentOrElse(purchaseSupplierFilter.getSelectionModel()::select,
                            () -> purchaseSupplierFilter.getSelectionModel().select(null));
        }
        List<String> statuses = List.of("全部", "DRAFT", "APPROVED", "PARTIAL",
                "COMPLETED", "CANCELLED", "CLOSED");
        String selectedStatus = purchaseStatusFilter.getValue();
        purchaseStatusFilter.getItems().setAll(statuses);
        purchaseStatusFilter.getSelectionModel().select(
                selectedStatus == null || !statuses.contains(selectedStatus)
                        ? "全部" : selectedStatus);
        Party party = purchaseSupplierFilter.getValue();
        String status = purchaseStatusFilter.getValue();
        String no = purchaseNoFilter.getText();
        LocalDate from = purchaseFrom.getValue();
        LocalDate to = purchaseTo.getValue();
        long total = trade.orderService().countSearch("PURCHASE", no, party == null ? null : party.id(),
                "全部".equals(status) ? null : status, from, to, null, null);
        int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
        if (purchasePage >= pages) purchasePage = pages - 1;
        if (purchasePage < 0) purchasePage = 0;
        List<TradeOrderRepository.Order> orders = trade.orderService().search("PURCHASE", no,
                party == null ? null : party.id(), "全部".equals(status) ? null : status,
                from, to, null, null, purchasePage * PAGE_SIZE, PAGE_SIZE);
        TableView<TradeOrderRepository.Order> table = orderTable(orders, allParties, true, "供应商");
        Button create = primary("新建采购订单", e -> TradeActionDialogs.newPurchase(trade, identity,
                this::reload));
        Button edit = button("编辑草稿", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择采购订单。"); return; }
            TradeActionDialogs.editPurchase(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择采购订单。"); return; }
            TradeActionDialogs.orderDetail(trade, selected);
        });
        Button submit = button("提交审核", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择采购订单。"); return; }
            TradeActionDialogs.submit(trade, identity, selected, this::reload);
        });
        Button search = primary("查询", e -> {
            purchasePage = 0;
            purchaseTab.setContent(purchaseView(allParties));
        });
        Button reset = button("重置", e -> {
            purchaseNoFilter.clear();
            purchaseSupplierFilter.getSelectionModel().select(null);
            purchaseStatusFilter.getSelectionModel().select("全部");
            purchaseFrom.setValue(null);
            purchaseTo.setValue(null);
            purchasePage = 0;
            purchaseTab.setContent(purchaseView(allParties));
        });
        Button previous = button("上一页", e -> {
            purchasePage = Math.max(0, purchasePage - 1);
            purchaseTab.setContent(purchaseView(allParties));
        });
        Button next = button("下一页", e -> {
            purchasePage = Math.min(pages - 1, purchasePage + 1);
            purchaseTab.setContent(purchaseView(allParties));
        });
        previous.setDisable(purchasePage <= 0);
        next.setDisable(purchasePage >= pages - 1);
        Label page = new Label(String.format("第 %d / %d 页 · 共 %d 张",
                purchasePage + 1, pages, total));
        HBox dateRange = new HBox(6, purchaseFrom, new Label("至"), purchaseTo);
        FlowPane filters = new FlowPane(8, 8, new Label("单号"), purchaseNoFilter,
                new Label("供应商"), purchaseSupplierFilter,
                new Label("状态"), purchaseStatusFilter,
                new Label("日期"), dateRange, search, reset);
        FlowPane actions = new FlowPane(8, 8, create, edit, detail, submit,
                previous, next, page);
        VBox box = new VBox(10, filters, actions, table);
        box.getStyleClass().add("card");
        VBox.setVgrow(table, Priority.ALWAYS);
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<TradeOrderRepository.Order> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    TradeActionDialogs.orderDetail(trade, row.getItem());
                }
            });
            return row;
        });
        return box;
    }

    private VBox salesView(List<Party> allParties) {
        TabPane pane = new TabPane(
                new Tab("销售订单", salesOrdersView(allParties)),
                new Tab("销售审核", approvalView("SALES", allParties, false)),
                new Tab("销售出库", receivingView("SALES", allParties, false)));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.setPrefHeight(620);
        pane.setMinHeight(480);
        VBox box = new VBox(8, new Label("销售订单、独立审核与分批出库；应收在出库过账时形成。"), pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private VBox salesOrdersView(List<Party> allParties) {
        List<Party> customers = allParties.stream()
                .filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("CUSTOMER"))
                .toList();
        Long selectedCustomerId = salesCustomerFilter.getValue() == null
                ? null : salesCustomerFilter.getValue().id();
        List<Party> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(customers);
        salesCustomerFilter.getItems().setAll(choices);
        if (selectedCustomerId == null) {
            salesCustomerFilter.getSelectionModel().select(null);
        } else {
            customers.stream().filter(p -> p.id() == selectedCustomerId).findFirst()
                    .ifPresentOrElse(salesCustomerFilter.getSelectionModel()::select,
                            () -> salesCustomerFilter.getSelectionModel().select(null));
        }
        List<String> statuses = List.of("全部", "DRAFT", "APPROVED", "PARTIAL",
                "COMPLETED", "CANCELLED", "CLOSED");
        String selectedStatus = salesStatusFilter.getValue();
        salesStatusFilter.getItems().setAll(statuses);
        salesStatusFilter.getSelectionModel().select(
                selectedStatus == null || !statuses.contains(selectedStatus)
                        ? "全部" : selectedStatus);
        Party customer = salesCustomerFilter.getValue();
        String status = salesStatusFilter.getValue();
        String no = salesNoFilter.getText();
        LocalDate from = salesFrom.getValue();
        LocalDate to = salesTo.getValue();
        long total = trade.orderService().countSearch("SALES", no,
                customer == null ? null : customer.id(),
                "全部".equals(status) ? null : status, from, to, null, null);
        int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
        if (salesPage >= pages) salesPage = pages - 1;
        if (salesPage < 0) salesPage = 0;
        List<TradeOrderRepository.Order> orders = trade.orderService().search("SALES", no,
                customer == null ? null : customer.id(),
                "全部".equals(status) ? null : status, from, to, null, null,
                salesPage * PAGE_SIZE, PAGE_SIZE);
        TableView<TradeOrderRepository.Order> table = orderTable(orders, allParties, true, "客户");
        Button create = primary("新建销售订单", e -> TradeActionDialogs.newSale(trade, identity,
                this::reload));
        Button edit = button("编辑草稿", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择销售订单。"); return; }
            TradeActionDialogs.editSale(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择销售订单。"); return; }
            TradeActionDialogs.saleDetail(trade, selected);
        });
        Button submit = button("提交审核", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择销售订单。"); return; }
            TradeActionDialogs.submit(trade, identity, selected, this::reload);
        });
        Button search = primary("查询", e -> {
            salesPage = 0;
            salesTab.setContent(salesView(allParties));
        });
        Button reset = button("重置", e -> {
            salesNoFilter.clear();
            salesCustomerFilter.getSelectionModel().select(null);
            salesStatusFilter.getSelectionModel().select("全部");
            salesFrom.setValue(null);
            salesTo.setValue(null);
            salesPage = 0;
            salesTab.setContent(salesView(allParties));
        });
        Button previous = button("上一页", e -> {
            salesPage = Math.max(0, salesPage - 1);
            salesTab.setContent(salesView(allParties));
        });
        Button next = button("下一页", e -> {
            salesPage = Math.min(pages - 1, salesPage + 1);
            salesTab.setContent(salesView(allParties));
        });
        previous.setDisable(salesPage <= 0);
        next.setDisable(salesPage >= pages - 1);
        Label page = new Label(String.format("第 %d / %d 页 · 共 %d 张",
                salesPage + 1, pages, total));
        HBox dateRange = new HBox(6, salesFrom, new Label("至"), salesTo);
        FlowPane filters = new FlowPane(8, 8, new Label("单号"), salesNoFilter,
                new Label("客户"), salesCustomerFilter,
                new Label("状态"), salesStatusFilter,
                new Label("日期"), dateRange, search, reset);
        FlowPane actions = new FlowPane(8, 8, create, edit, detail, submit,
                previous, next, page);
        VBox box = new VBox(10, filters, actions, table);
        box.getStyleClass().add("card");
        VBox.setVgrow(table, Priority.ALWAYS);
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<TradeOrderRepository.Order> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    TradeActionDialogs.saleDetail(trade, row.getItem());
                }
            });
            return row;
        });
        return box;
    }

    private VBox approvalView(String orderType, List<Party> parties, boolean purchase) {
        List<TradeOrderRepository.Order> pending = trade.orderService().pendingApproval(orderType);
        TableView<TradeOrderRepository.Order> table = orderTable(pending, parties, false,
                purchase ? "供应商" : "客户");
        Map<Long, String> operatorNames = operatorNames();
        table.getColumns().add(column("提交时间", o -> o.submittedAt() == null ? "" : o.submittedAt()));
        Button detail = button("查看详情", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择待审核订单。"); return; }
            if (purchase) {
                TradeActionDialogs.orderDetail(trade, selected);
            } else {
                TradeActionDialogs.saleDetail(trade, selected);
            }
        });
        Button approve = primary("审核通过", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择待审核订单。"); return; }
            TradeActionDialogs.approve(trade, identity, selected, this::reload);
        });
        Button returned = button("退回修改", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择待审核订单。"); return; }
            TradeActionDialogs.returnOrder(trade, identity, selected, this::reload);
        });
        Long me = operatorId();
        Label hint = new Label(me == null
                ? "当前 Billing 身份未绑定商贸操作员，不能审核。"
                : "当前审核人：" + operatorNames.getOrDefault(me, Long.toString(me))
                        + "。制单人/提交人不能审核自己的订单。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(10, hint, new HBox(8, detail, approve, returned), table);
        box.getStyleClass().add("card");
        return box;
    }

    private VBox receivingView(String orderType, List<Party> parties, boolean purchase) {
        String label = purchase ? "采购" : "销售";
        String action = purchase ? "入库" : "出库";
        List<TradeOrderRepository.Order> approved = trade.orderService().search(orderType, null,
                null, "APPROVED", null, null, null, null, 0, 200);
        List<TradeOrderRepository.Order> partial = trade.orderService().search(orderType, null,
                null, "PARTIAL", null, null, null, null, 0, 200);
        Map<Long, TradeOrderRepository.Order> distinct = new LinkedHashMap<>();
        approved.forEach(o -> distinct.put(o.id(), o));
        partial.forEach(o -> distinct.put(o.id(), o));
        List<TradeOrderRepository.Order> rows = new ArrayList<>(distinct.values());
        rows.sort((a, b) -> {
            int byDate = b.orderDate().compareTo(a.orderDate());
            return byDate != 0 ? byDate : Long.compare(b.id(), a.id());
        });
        TableView<TradeOrderRepository.Order> table = orderTable(rows, parties, true,
                purchase ? "供应商" : "客户");
        table.getColumns().add(column("明细行数", o -> Integer.toString(
                trade.orderService().lines(o.id()).size())));
        Button detail = button("查看详情", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择" + label + "订单。"); return; }
            if (purchase) {
                TradeActionDialogs.orderDetail(trade, selected);
            } else {
                TradeActionDialogs.saleDetail(trade, selected);
            }
        });
        Button receive = primary("分批" + action, e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择" + label + "订单。"); return; }
            if (purchase) {
                TradeActionDialogs.receive(trade, identity, selected, this::reload);
            } else {
                TradeActionDialogs.ship(trade, identity, selected, this::reload);
            }
        });
        Label hint = new Label("只列出已审核或部分履约的" + label + "订单；每次" + action
                + "生成独立" + action + "单，过账后库存、成本与"
                + (purchase ? "应付" : "应收") + "同步更新。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(10, hint, new HBox(8, detail, receive), table);
        box.getStyleClass().add("card");
        return box;
    }

    private VBox orderReadOnlyView(List<TradeOrderRepository.Order> orders, List<Party> parties) {
        TableView<TradeOrderRepository.Order> table = orderTable(orders, parties, true, "往来单位");
        Label hint = new Label("销售订单在本轮只读展示；销售出库、收款与退款不在 P4-R1-CLOSURE-R2 范围内。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(10, hint, table);
        box.getStyleClass().add("card");
        return box;
    }

    private TableView<TradeOrderRepository.Order> orderTable(List<TradeOrderRepository.Order> orders,
                                                              List<Party> parties,
                                                              boolean includeAmount,
                                                              String partyHeader) {
        Map<Long, Party> partyMap = new HashMap<>();
        for (Party p : parties) partyMap.put(p.id(), p);
        Map<Long, String> operators = operatorNames();
        TableView<TradeOrderRepository.Order> table = new TableView<>(
                FXCollections.observableArrayList(orders));
        table.getColumns().add(column("单号", TradeOrderRepository.Order::orderNo));
        table.getColumns().add(column("日期", o -> o.orderDate().toString()));
        table.getColumns().add(column(partyHeader, o -> {
            Party p = partyMap.get(o.partyId());
            return p == null ? Long.toString(o.partyId()) : p.code() + " " + p.name();
        }));
        if (includeAmount) {
            table.getColumns().add(column("金额", o -> money(o.totalAmountMinor())));
        }
        table.getColumns().add(column("状态", o -> statusLabel(o.status())));
        table.getColumns().add(column("制单人", o -> operators.getOrDefault(o.operatorId(),
                Long.toString(o.operatorId()))));
        table.getColumns().add(column("提交人", o -> o.submittedBy() == null ? ""
                : operators.getOrDefault(o.submittedBy(), Long.toString(o.submittedBy()))));
        table.getColumns().add(column("审核人", o -> o.approvedBy() == null ? ""
                : operators.getOrDefault(o.approvedBy(), Long.toString(o.approvedBy()))));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(420);
        table.setPlaceholder(new Label("暂无订单"));
        return table;
    }

    private Tab permissionTab(List<Warehouse> warehouses) {
        Long actor = operatorId();
        if (actor == null || !canBrowse(TradeModule.SYSTEM)
                || AppContext.current().services().securitySession().requireCurrent().role()
                        != com.billing.domain.FamilyRole.ADMIN) {
            return new Tab("权限", deniedView());
        }
        List<TradeOperator> operators = trade.operators().listAll().stream()
                .filter(value -> value.identityId() != null && "ACTIVE".equals(value.status()))
                .toList();
        ComboBox<TradeOperator> operator = new ComboBox<>(FXCollections.observableArrayList(operators));
        operator.setId("inventoryPermissionOperator");
        operator.setConverter(new StringConverter<>() {
            @Override public String toString(TradeOperator value) {
                return value == null ? "选择操作员" : value.code() + " " + value.name();
            }
            @Override public TradeOperator fromString(String value) { return null; }
        });
        if (!operators.isEmpty()) operator.getSelectionModel().selectFirst();
        ComboBox<com.billing.trade.security.InventoryAction> action = new ComboBox<>(
                FXCollections.observableArrayList(
                        com.billing.trade.security.InventoryAction.values()));
        action.setId("inventoryPermissionAction");
        action.getSelectionModel().selectFirst();
        List<Warehouse> scopes = warehouses.stream()
                .filter(w -> !"SYS-TRANSIT".equals(w.code())).toList();
        ComboBox<Warehouse> warehouse = new ComboBox<>(FXCollections.observableArrayList(scopes));
        warehouse.setId("inventoryPermissionWarehouse");
        warehouse.setConverter(new StringConverter<>() {
            @Override public String toString(Warehouse value) {
                return value == null ? "选择仓库" : value.code() + " " + value.name();
            }
            @Override public Warehouse fromString(String value) { return null; }
        });
        if (!scopes.isEmpty()) warehouse.getSelectionModel().selectFirst();
        javafx.scene.control.CheckBox allowed = new javafx.scene.control.CheckBox("允许");
        allowed.setId("inventoryPermissionAllowed");
        allowed.setSelected(true);
        Button function = button("保存功能权限", e -> {
            // 权限变更要求 5 分钟内验证过身份。旧实现直接调用 Service，
            // 登录超过 5 分钟后只会得到一条 Toast「需要再次验证」，用户往往误以为按钮坏了。
            if (!ensureRecentVerification()) return;
            if (operator.getValue() == null) {
                ToastCenter.show("请先选择操作员。");
                return;
            }
            try {
                trade.inventoryAccessService().setAction(actor, operator.getValue().id(),
                        action.getValue(), allowed.isSelected());
                ToastCenter.show("库存功能权限已更新。");
            } catch (RuntimeException ex) { ToastCenter.show("权限更新失败：" + ex.getMessage()); }
        });
        Button scope = button("保存仓权限", e -> {
            if (!ensureRecentVerification()) return;
            if (operator.getValue() == null) {
                ToastCenter.show("请先选择操作员。");
                return;
            }
            if (warehouse.getValue() == null) {
                ToastCenter.show("请先选择仓库。");
                return;
            }
            try {
                trade.inventoryAccessService().setWarehouse(actor, operator.getValue().id(),
                        warehouse.getValue().id(), action.getValue(), allowed.isSelected());
                ToastCenter.show("库存仓权限已更新。");
            } catch (RuntimeException ex) { ToastCenter.show("权限更新失败：" + ex.getMessage()); }
        });
        Label hint = new Label("默认拒绝：功能权限与仓权限分别保存；成本 COST 和导出 EXPORT "
                + "不会从查看权限自动派生，SYS-TRANSIT 不能直接授权。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(10, hint,
                new FlowPane(8, 8, new Label("操作员"), operator, new Label("动作"), action,
                        allowed, function),
                new FlowPane(8, 8, new Label("仓库"), warehouse, scope),
                new Label("授权变更立即生效；当前页面可重新打开以刷新可见范围。"));
        return new Tab("权限", box);
    }

    // =====================================================================
    // 库存、成本、应付
    // =====================================================================

    private VBox inventoryView(List<Goods> goods, List<Sku> skus, List<Party> parties,
                               List<Warehouse> warehouses) {
        Map<Long, Sku> skuMap = new HashMap<>();
        for (Sku sku : skus) skuMap.put(sku.id(), sku);
        Map<Long, Goods> goodsMap = new HashMap<>();
        for (Goods g : goods) goodsMap.put(g.id(), g);
        Map<Long, Warehouse> warehouseMap = new HashMap<>();
        for (Warehouse w : warehouses) warehouseMap.put(w.id(), w);
        Map<Long, Party> partyMap = new HashMap<>();
        for (Party p : parties) partyMap.put(p.id(), p);
        Long operator = operatorId();
        List<Long> visible = operator != null
                && trade.inventoryAccessService().can(operator, InventoryAction.DETAIL)
                ? trade.inventoryAccessService().visibleWarehouseIds(operator, InventoryAction.DETAIL)
                : List.of();
        List<Warehouse> permittedWarehouses = warehouses.stream()
                .filter(warehouse -> visible.contains(warehouse.id())).toList();
        TabPane pane = new TabPane(stockTab(skuMap, goodsMap, warehouseMap),
                costTab(skuMap, goodsMap, warehouseMap),
                visible.isEmpty() ? new Tab("调拨", deniedView()) : transferTab(permittedWarehouses, skus),
                visible.isEmpty() ? new Tab("盘点", deniedView()) : stocktakeTab(permittedWarehouses, skus),
                visible.isEmpty() ? new Tab("报损", deniedView()) : scrapTab(permittedWarehouses, skus),
                visible.isEmpty() ? new Tab("领料", deniedView()) : materialTab(permittedWarehouses, skus),
                browseTab("应付", TradeModule.RECEIVABLE_PAYABLE, () -> payableTab(partyMap)),
                permissionTab(warehouses));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.setPrefHeight(600);
        VBox box = new VBox(8, new Label("库存、成本与应付均由采购入库过账事务生成；本页只读。"),
                pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private Tab stockTab(Map<Long, Sku> skus, Map<Long, Goods> goods,
                         Map<Long, Warehouse> warehouses) {
        Long op = operatorId();
        if (op == null) {
            return new Tab("库存", new Label("请先绑定当前 Billing 身份为商贸操作员。"));
        }
        if (!trade.inventoryAccessService().can(op, InventoryAction.DETAIL)) {
            return new Tab("库存", deniedView());
        }
        List<Long> visible = trade.inventoryAccessService().visibleWarehouseIds(op, InventoryAction.DETAIL);
        List<Long> costScope = trade.inventoryAccessService().can(op, InventoryAction.COST)
                ? trade.inventoryAccessService().visibleWarehouseIds(op, InventoryAction.COST)
                : List.of();
        TextField keyword = new TextField();
        keyword.setId("inventoryKeyword");
        keyword.setPromptText("SKU / 商品编码 / 商品名称 / 条码");
        ComboBox<Warehouse> warehouse = new ComboBox<>();
        warehouse.setId("inventoryWarehouseFilter");
        List<Warehouse> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(warehouses.values().stream()
                .filter(w -> visible.contains(w.id())).toList());
        warehouse.getItems().setAll(choices);
        warehouse.setConverter(new StringConverter<>() {
            @Override public String toString(Warehouse value) {
                return value == null ? "全部仓库" : value.code() + " " + value.name();
            }
            @Override public Warehouse fromString(String value) { return null; }
        });
        warehouse.getSelectionModel().select(null);
        ComboBox<com.billing.trade.repository.TradeInventoryLedgerRepository.CategoryRow> category =
                new ComboBox<>();
        category.setId("inventoryCategoryFilter");
        List<com.billing.trade.repository.TradeInventoryLedgerRepository.CategoryRow> categories =
                new ArrayList<>();
        categories.add(null);
        try {
            categories.addAll(trade.inventoryLedgerService().categories(op));
        } catch (RuntimeException ignored) {
            // The service already recorded the denial; the empty filter remains usable.
        }
        category.getItems().setAll(categories);
        category.setConverter(new StringConverter<>() {
            @Override public String toString(
                    com.billing.trade.repository.TradeInventoryLedgerRepository.CategoryRow value) {
                return value == null ? "全部分类" : value.code() + " " + value.name();
            }
            @Override public com.billing.trade.repository.TradeInventoryLedgerRepository.CategoryRow
                    fromString(String value) { return null; }
        });
        category.getSelectionModel().select(null);
        ComboBox<String> status = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "IN_STOCK", "ZERO", "TRANSIT"));
        if (!costScope.isEmpty()) {
            status.getItems().addAll("COST_MISSING", "COST_MISMATCH", "ANOMALY");
        }
        status.setId("inventoryStatusFilter");
        status.getSelectionModel().select("全部");
        TextField minQty = new TextField(); minQty.setId("inventoryMinQty");
        minQty.setPromptText("数量≥");
        TextField maxQty = new TextField(); maxQty.setId("inventoryMaxQty");
        maxQty.setPromptText("数量≤");
        TextField minAmount = new TextField(); minAmount.setId("inventoryMinAmount");
        minAmount.setPromptText("金额≥");
        minAmount.setDisable(costScope.isEmpty());
        TextField maxAmount = new TextField(); maxAmount.setId("inventoryMaxAmount");
        maxAmount.setPromptText("金额≤");
        maxAmount.setDisable(costScope.isEmpty());
        javafx.scene.control.CheckBox includeZero =
                new javafx.scene.control.CheckBox("含零库存");
        includeZero.setId("inventoryIncludeZero");
        includeZero.setSelected(true);
        ComboBox<Integer> sizes = new ComboBox<>(FXCollections.observableArrayList(20, 50, 100));
        sizes.getStyleClass().add("page-size");
        sizes.getSelectionModel().select(Integer.valueOf(20));

        TableView<com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow> table =
                new TableView<>();
        table.setId("inventoryLedgerTable");
        table.getColumns().add(column("SKU", r -> r.skuCode()));
        table.getColumns().add(column("商品", r -> r.goodsCode() + " " + r.goodsName()));
        table.getColumns().add(column("规格", r -> r.spec() == null ? "" : r.spec()));
        table.getColumns().add(column("分类", r -> r.categoryName() == null ? "" : r.categoryName()));
        table.getColumns().add(column("条码", r -> r.barcode() == null ? "" : r.barcode()));
        table.getColumns().add(column("仓库", r -> r.warehouseCode() + " " + r.warehouseName()));
        table.getColumns().add(column("账面", r -> qty(r.onHandScaled())));
        table.getColumns().add(column("可用", r -> qty(r.availableScaled())));
        table.getColumns().add(column("在途", r -> qty(r.inTransitScaled())));
        table.getColumns().add(column("待检", r -> qty(r.pendingInspectionScaled())));
        table.getColumns().add(column("破损", r -> qty(r.damagedScaled())));
        table.getColumns().add(column("不可售", r -> qty(r.unsaleableScaled())));
        if (!costScope.isEmpty()) {
            table.getColumns().add(column("单位成本", r -> costScope.contains(r.warehouseId())
                    ? price(r.unitCostScaled()) : ""));
            table.getColumns().add(column("金额", r -> costScope.contains(r.warehouseId())
                    ? money(r.costAmountMinor()) : ""));
        }
        table.getColumns().add(column("状态", r -> inventoryStatusLabel(r.status())));
        prepare(table, "暂无库存台账。");
        table.setPrefHeight(420);

        Label pageLabel = new Label();
        Label summary = new Label();
        summary.getStyleClass().add("page-body");
        int[] page = {0};
        int[] pageSize = {20};
        Runnable refresh = () -> {
            try {
                com.billing.trade.repository.TradeInventoryLedgerRepository.Filter filter =
                        new com.billing.trade.repository.TradeInventoryLedgerRepository.Filter(
                                keyword.getText(), warehouse.getValue() == null ? null
                                        : warehouse.getValue().id(),
                                category.getValue() == null ? null : category.getValue().code(),
                                status.getValue(),
                                minQty.getText().isBlank() ? null : Quantity.of(minQty.getText()).toScaled(),
                                maxQty.getText().isBlank() ? null : Quantity.of(maxQty.getText()).toScaled(),
                                minAmount.getText().isBlank() ? null
                                        : com.billing.trade.domain.TradeAmount.ofYuan(
                                                minAmount.getText()).toMinor(),
                                maxAmount.getText().isBlank() ? null
                                        : com.billing.trade.domain.TradeAmount.ofYuan(
                                                maxAmount.getText()).toMinor(),
                                includeZero.isSelected());
                var result = trade.inventoryLedgerService().overview(op, filter,
                        page[0] * pageSize[0], pageSize[0]);
                table.setItems(FXCollections.observableArrayList(result.rows()));
                int pages = Math.max(1, (int) ((result.total() + pageSize[0] - 1) / pageSize[0]));
                if (page[0] >= pages) {
                    page[0] = pages - 1;
                    result = trade.inventoryLedgerService().overview(op, filter,
                            page[0] * pageSize[0], pageSize[0]);
                    table.setItems(FXCollections.observableArrayList(result.rows()));
                }
                pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 "
                        + result.total() + " 条");
                summary.setText("口径：账面=库存结存；可用=账面-预留（当前无预留单据，预留=0）；"
                        + "在途按可查看的调拨来源仓统计；待检/破损/不可售来自质量记录剩余量。"
                        + "成本列按仓独立授权。");
            } catch (RuntimeException ex) {
                table.getItems().clear();
                pageLabel.setText("无可显示的授权记录");
                ToastCenter.show("库存台账查询失败：" + ex.getMessage());
            }
        };
        Runnable reset = () -> {
            keyword.clear();
            warehouse.getSelectionModel().select(null);
            category.getSelectionModel().select(null);
            status.getSelectionModel().select("全部");
            minQty.clear(); maxQty.clear(); minAmount.clear(); maxAmount.clear();
            includeZero.setSelected(true);
            page[0] = 0;
            refresh.run();
        };
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button clear = button("清空筛选", e -> reset.run());
        Button previous = button("上一页", e -> {
            page[0] = Math.max(0, page[0] - 1);
            refresh.run();
        });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        TextField jump = new TextField();
        jump.getStyleClass().add("page-jump");
        jump.setPrefWidth(56);
        jump.setPromptText("页码");
        Button go = button("跳转", e -> {
            try {
                page[0] = Math.max(0, Integer.parseInt(jump.getText().trim()) - 1);
                refresh.run();
            } catch (NumberFormatException ex) {
                ToastCenter.show("请输入有效页码。");
            }
        });
        Button card = primary("SKU 卡片", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.inventoryCard(trade, identity, selected);
        });
        Button ledger = button("库存流水", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.inventoryLedger(trade, identity, selected, null);
        });
        Button reconcile = button("独立复算", e ->
                TradeActionDialogs.inventoryReconcile(trade, identity));
        Button export = button("导出 CSV", e -> {
            Long currentOperator = operatorId();
            if (currentOperator == null || !trade.inventoryAccessService().can(currentOperator,
                    InventoryAction.EXPORT)) {
                ToastCenter.show("当前身份没有库存导出权限。");
                return;
            }
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle("导出库存台账");
            chooser.setInitialFileName("inventory-ledger.csv");
            chooser.getExtensionFilters().add(
                    new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
            java.io.File target = chooser.showSaveDialog(
                    table.getScene() == null ? null : table.getScene().getWindow());
            if (target == null) {
                return;
            }
            try {
                com.billing.trade.repository.TradeInventoryLedgerRepository.Filter filter =
                        new com.billing.trade.repository.TradeInventoryLedgerRepository.Filter(
                                keyword.getText(), warehouse.getValue() == null ? null
                                        : warehouse.getValue().id(),
                                category.getValue() == null ? null : category.getValue().code(),
                                status.getValue(),
                                minQty.getText().isBlank() ? null : Quantity.of(minQty.getText()).toScaled(),
                                maxQty.getText().isBlank() ? null : Quantity.of(maxQty.getText()).toScaled(),
                                minAmount.getText().isBlank() ? null
                                        : com.billing.trade.domain.TradeAmount.ofYuan(
                                                minAmount.getText()).toMinor(),
                                maxAmount.getText().isBlank() ? null
                                        : com.billing.trade.domain.TradeAmount.ofYuan(
                                                maxAmount.getText()).toMinor(),
                                includeZero.isSelected());
                long rows = trade.inventoryLedgerService().exportCsv(op, filter, target.toPath());
                ToastCenter.show("已导出 " + rows + " 行库存台账。");
            } catch (RuntimeException ex) {
                ToastCenter.show("导出失败：" + ex.getMessage());
            }
        });
        export.setDisable(!trade.inventoryAccessService().can(op, InventoryAction.EXPORT)
                || trade.inventoryAccessService().visibleWarehouseIds(op, InventoryAction.EXPORT)
                        .stream().noneMatch(visible::contains));
        sizes.valueProperty().addListener((observable, old, value) -> {
            if (value != null) {
                pageSize[0] = value;
                page[0] = 0;
                refresh.run();
            }
        });
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<
                    com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    TradeActionDialogs.inventoryCard(trade, identity, row.getItem());
                }
            });
            return row;
        });
        refresh.run();
        FlowPane filters = new FlowPane(8, 8, new Label("搜索"), keyword,
                new Label("仓库"), warehouse, new Label("分类"), category,
                new Label("状态"), status, new Label("数量"), minQty, maxQty,
                new Label("金额"), minAmount, maxAmount, includeZero, query, clear);
        FlowPane actions = new FlowPane(8, 8, card, ledger, reconcile, export,
                previous, next, pageLabel, new Label("页码"), jump, go, new Label("每页"), sizes);
        VBox box = new VBox(8, summary, filters, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("库存", box);
    }

    private static String inventoryStatusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "ZERO" -> "零库存";
            case "COST_MISSING" -> "缺成本";
            case "COST_MISMATCH" -> "成本不符";
            case "NORMAL" -> "正常";
            default -> status == null ? "" : status;
        };
    }

    private Tab costTab(Map<Long, Sku> skus, Map<Long, Goods> goods,
                        Map<Long, Warehouse> warehouses) {
        Long operator = operatorId();
        if (operator == null || !trade.inventoryAccessService().can(operator, InventoryAction.COST)) {
            return new Tab("成本", new Label("当前身份没有成本查看权限。"));
        }
        List<InventoryValuation> visiblePools;
        List<TradeCostRepository.Entry> entries;
        try {
            visiblePools = trade.financialReportService().inventoryValuation(operator);
            entries = trade.financialReportService().recentCostEntries(operator, 80);
        } catch (TradeAccessDeniedException denied) {
            return new Tab("成本", new Label("当前身份没有成本查看权限。"));
        }
        TableView<InventoryValuation> pools = new TableView<>();
        pools.getColumns().add(column("SKU", p -> skuLabel(skus.get(p.skuId()),
                goods.get(skus.get(p.skuId()) == null ? -1 : skus.get(p.skuId()).goodsId()))));
        pools.getColumns().add(column("仓库", p -> warehouseLabel(warehouses.get(p.warehouseId()))));
        pools.getColumns().add(column("成本方法", p -> algorithmLabel(p.algorithm())));
        pools.getColumns().add(column("成本数量", p -> qty(p.quantityScaled())));
        pools.getColumns().add(column("成本金额", p -> money(p.amountMinor())));
        pools.getColumns().add(column("单位成本", p -> p.quantityScaled() <= 0 ? ""
                : price(CostMath.unitCostScaled(p.amountMinor(), p.quantityScaled()))));
        pools.setItems(FXCollections.observableArrayList(visiblePools));
        prepare(pools, "暂无成本池。");

        TableView<TradeCostRepository.Entry> entryTable = new TableView<>();
        entryTable.getColumns().add(column("入库单", e -> documentNo(e.documentId())));
        entryTable.getColumns().add(column("方向", e -> "IN".equals(e.direction()) ? "入库" : "出库"));
        entryTable.getColumns().add(column("数量", e -> qty(e.quantityScaled())));
        entryTable.getColumns().add(column("金额", e -> money(e.amountMinor())));
        entryTable.getColumns().add(column("单位成本", e -> price(e.unitCostScaled())));
        entryTable.getColumns().add(column("算法", e -> algorithmLabel(e.algorithm())));
        entryTable.getColumns().add(column("状态", e -> entryStatusLabel(e.status())));
        entryTable.setItems(FXCollections.observableArrayList(entries));
        prepare(entryTable, "暂无成本分录。");
        Label hint = new Label("成本池数量/金额应与库存余额及成本分录净额一致；"
                + "单位成本由既有成本引擎计算，页面不自行计算 MAVG/FIFO。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, pools, new Label("最近成本分录（80 条）"), entryTable);
        return new Tab("成本", box);
    }

    private Tab transferTab(List<Warehouse> warehouses, List<Sku> skus) {
        TableView<TradeDocument> table = new TableView<>();
        table.getColumns().add(column("调拨单号", TradeDocument::documentNo));
        table.getColumns().add(column("日期", d -> d.documentDate().toString()));
        table.getColumns().add(column("来源仓", d -> warehouseLabel(findWarehouse(warehouses,
                d.warehouseId()))));
        table.getColumns().add(column("数量", d -> qty(d.totalQuantityScaled())));
        table.getColumns().add(column("状态", d -> statusLabel(d.status().name())));
        prepare(table, "暂无调拨单。");
        TableView<TradeDocumentLine> lineTable = new TableView<>();
        lineTable.getColumns().add(column("SKU", l -> Long.toString(l.skuId())));
        lineTable.getColumns().add(column("数量", l -> qty(l.quantityScaled())));
        table.getSelectionModel().selectedItemProperty().addListener((o, old, value) -> {
            lineTable.getItems().clear();
            Long operator = operatorId();
            if (value != null && operator != null) {
                try {
                    lineTable.getItems().setAll(trade.inventoryOperationService()
                            .visibleLines(operator, value.id()));
                } catch (TradeAccessDeniedException denied) {
                    ToastCenter.show(denied.getMessage());
                }
            }
        });
        int[] page = {0};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            table.setItems(FXCollections.observableArrayList(trade.inventoryOperationService()
                    .search(op, TradeDocumentType.TRANSFER, null, true,
                            page[0] * PAGE_SIZE, PAGE_SIZE)));
        };
        refresh.run();
        Button create = primary("新建调拨", e -> TradeActionDialogs.newTransfer(
                trade, identity, warehouses, skus, this::reload));
        Button submit = button("提交", e -> transitionInventory(table, "submit"));
        Button approve = button("审核", e -> transitionInventory(table, "approve"));
        Button ship = primary("调出", e -> TradeActionDialogs.moveTransfer(trade, identity,
                table.getSelectionModel().getSelectedItem(), true, this::reload));
        Button receive = primary("调入", e -> TradeActionDialogs.moveTransfer(trade, identity,
                table.getSelectionModel().getSelectedItem(), false, this::reload));
        Button reverse = button("冲正", e -> TradeActionDialogs.reverseTransfer(trade, identity,
                table.getSelectionModel().getSelectedItem(), this::reload));
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        return new Tab("调拨", new VBox(8,
                new FlowPane(8, 8, create, submit, approve, ship, receive, reverse, query,
                        previous, next),
                table, new Label("调拨明细"), lineTable));
    }

    private Tab stocktakeTab(List<Warehouse> warehouses, List<Sku> skus) {
        return simpleInventoryTab("盘点", TradeDocumentType.STOCKTAKE,
                () -> TradeActionDialogs.newStocktake(trade, identity, warehouses, skus,
                        this::reload), true, false);
    }

    private Tab scrapTab(List<Warehouse> warehouses, List<Sku> skus) {
        return simpleInventoryTab("报损", TradeDocumentType.DAMAGE,
                () -> TradeActionDialogs.newScrap(trade, identity, warehouses, skus,
                        this::reload), true, true);
    }

    private Tab materialTab(List<Warehouse> warehouses, List<Sku> skus) {
        return simpleInventoryTab("领料", TradeDocumentType.MATERIAL_ISSUE,
                () -> TradeActionDialogs.newMaterialRequest(trade, identity, warehouses, skus,
                        this::reload), true, false);
    }

    private Tab simpleInventoryTab(String title, TradeDocumentType type, Runnable createAction,
                                   boolean submitApprove, boolean scrap) {
        TableView<TradeDocument> table = new TableView<>();
        table.getColumns().add(column("单号", TradeDocument::documentNo));
        table.getColumns().add(column("日期", d -> d.documentDate().toString()));
        table.getColumns().add(column("仓库", d -> d.warehouseId() == null ? ""
                : Long.toString(d.warehouseId())));
        table.getColumns().add(column("数量", d -> qty(d.totalQuantityScaled())));
        table.getColumns().add(column("状态", d -> statusLabel(d.status().name())));
        table.getColumns().add(column("备注", d -> d.remark() == null ? "" : d.remark()));
        prepare(table, "暂无" + title + "单。");
        int[] page = {0};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            table.setItems(FXCollections.observableArrayList(trade.inventoryOperationService()
                    .search(op, type, null, false, page[0] * PAGE_SIZE, PAGE_SIZE)));
        };
        refresh.run();
        Button create = primary("新建" + title, e -> createAction.run());
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        FlowPane actions = new FlowPane(8, 8, create, query, previous, next);
        if (submitApprove) {
            actions.getChildren().addAll(button("提交", e -> transitionInventory(table, "submit")),
                    button("审核", e -> transitionInventory(table, "approve")));
            if (type == TradeDocumentType.STOCKTAKE) {
                actions.getChildren().add(button("过账", e -> transitionInventory(table, "post")));
            } else if (scrap) {
                actions.getChildren().add(button("过账", e -> postScrap(table)));
                actions.getChildren().add(button("冲正", e ->
                        TradeActionDialogs.reverseScrap(trade, identity,
                                table.getSelectionModel().getSelectedItem(), this::reload)));
            } else {
                actions.getChildren().addAll(
                        button("发料", e -> TradeActionDialogs.moveMaterial(trade, identity,
                                table.getSelectionModel().getSelectedItem(), true, this::reload)),
                        button("退料", e -> TradeActionDialogs.moveMaterial(trade, identity,
                                table.getSelectionModel().getSelectedItem(), false, this::reload)));
            }
        }
        return new Tab(title, new VBox(8, actions, table));
    }

    private void transitionInventory(TableView<TradeDocument> table, String action) {
        TradeDocument doc = table.getSelectionModel().getSelectedItem();
        Long op = operatorId();
        if (doc == null || op == null) { ToastCenter.show("请选择单据。"); return; }
        try {
            String key = "P4R5-UI-INV-" + action + "-" + java.util.UUID.randomUUID();
            switch (action) {
                case "submit" -> {
                    switch (doc.documentType()) {
                        case TRANSFER -> trade.inventoryOperationService().submitTransfer(doc.id(), op, key);
                        case MATERIAL_ISSUE -> trade.inventoryOperationService().submitMaterial(doc.id(), op, key);
                        case DAMAGE -> trade.inventoryOperationService().submitScrap(doc.id(), op, key);
                        case STOCKTAKE -> trade.inventoryOperationService().submitStocktake(doc.id(), op, key);
                        default -> trade.documentService().submit(doc.id(), op, key);
                    }
                }
                case "approve" -> trade.inventoryOperationService().approveOperation(doc.id(), op, key);
                case "post" -> {
                    if (doc.documentType() == TradeDocumentType.STOCKTAKE) {
                        trade.inventoryOperationService().postStocktake(doc.id(), op, key);
                    } else {
                        trade.documentService().post(doc.id(), op, key);
                    }
                }
                default -> throw new IllegalStateException("未知动作");
            }
            ToastCenter.show("操作成功。");
            reload();
        } catch (RuntimeException ex) { ToastCenter.show("操作失败：" + ex.getMessage()); }
    }

    private void postScrap(TableView<TradeDocument> table) {
        TradeDocument doc = table.getSelectionModel().getSelectedItem();
        Long op = operatorId();
        if (doc == null || op == null) { ToastCenter.show("请选择报损单。"); return; }
        try {
            trade.inventoryOperationService().postScrap(doc.id(), op,
                    trade.inventoryOperationService().visibleSourceQualityId(
                            trade.workbenchReadService().currentOperatorId(), doc.id()),
                    "P4R5-UI-SCRAP-" + java.util.UUID.randomUUID());
            ToastCenter.show("报损已过账。");
            reload();
        } catch (RuntimeException ex) { ToastCenter.show("报损失败：" + ex.getMessage()); }
    }

    private static Warehouse findWarehouse(List<Warehouse> warehouses, Long id) {
        if (id == null) return null;
        return warehouses.stream().filter(w -> w.id() == id).findFirst().orElse(null);
    }

    private Tab payableTab(Map<Long, Party> parties) {
        TableView<TradePayableRepository.Payable> table = new TableView<>();
        table.getColumns().add(column("供应商", p -> {
            Party party = parties.get(p.partyId());
            return party == null ? Long.toString(p.partyId()) : party.code() + " " + party.name();
        }));
        table.getColumns().add(column("来源入库单", p -> documentNo(p.documentId())));
        table.getColumns().add(column("应付金额", p -> money(p.originalAmountMinor())));
        table.getColumns().add(column("已付款", p -> money(p.paidMinor())));
        table.getColumns().add(column("已退回", p -> money(p.returnedMinor())));
        table.getColumns().add(column("已核销", p -> money(p.offsetMinor())));
        table.getColumns().add(column("未付款", p -> money(p.balanceMinor())));
        table.getColumns().add(column("状态", p -> payableStatusLabel(p.status())));
        table.setItems(FXCollections.observableArrayList(trade.workbenchReadService().recentPayables(200)));
        prepare(table, "暂无应付。采购入库过账时才生成应付。");
        Label hint = new Label("应付生成时点：采购入库单过账成功时，按入库单金额生成应付；"
                + "订单创建/审核本身不生成应付。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, table);
        return new Tab("应付", box);
    }

    private VBox fund(List<FundAccount> accounts, long ar, long ap) {
        List<Row> rows = new ArrayList<>();
        for (FundAccount a : accounts) {
            rows.add(new Row(a.code(), a.name(), a.accountType(), a.currency(), a.status()));
        }
        Label t = new Label("资金账户");
        t.getStyleClass().add("section-title");
        VBox box = new VBox(10, t, table(rows, "编码", "名称", "类型", "币种", "状态"));
        box.getStyleClass().add("card");
        Label summary = new Label("应收未核销 " + money(ar) + "　应付未核销 " + money(ap));
        summary.getStyleClass().add("page-body");
        return new VBox(10, summary, box);
    }

    private VBox fundView(List<FundAccount> accounts, Long ar, Long ap, List<Party> parties) {
        TabPane pane = new TabPane();
        boolean finance = canBrowse(TradeModule.RECEIVABLE_PAYABLE);
        boolean fund = canBrowse(TradeModule.FUND);
        pane.getTabs().addAll(
                finance ? receivableTab(parties) : new Tab("应收", deniedView()),
                finance && fund ? receiptTab(parties) : new Tab("收款/核销", deniedView()),
                finance ? payableCenterTab(parties) : new Tab("应付", deniedView()),
                finance && fund ? disbursementTab(accounts, parties) : new Tab("付款/核销", deniedView()),
                fund ? fundFlowTab(accounts, parties) : new Tab("资金流水", deniedView()),
                fund ? fundAccountTab(accounts) : new Tab("资金账户", deniedView()),
                finance && canBrowse(TradeModule.PURCHASE) && canBrowse(TradeModule.SALES)
                        ? partyCenterTab(parties) : new Tab("往来中心", deniedView()),
                finance && fund ? reconciliationTab(accounts) : new Tab("对账", deniedView()));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.setPrefHeight(610);
        Label summary = new Label("应收未核销 " + statValue(ar, this::money)
                + "　应付未核销 " + statValue(ap, this::money));
        summary.getStyleClass().add("page-body");
        VBox box = new VBox(8, summary, pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private Tab receivableTab(List<Party> parties) {
        arCustomerFilter.getItems().setAll(customerChoices(parties));
        if (arCustomerFilter.getValue() == null) {
            arCustomerFilter.getSelectionModel().select(null);
        }
        List<String> arStatuses = List.of("全部", "OPEN", "PARTIAL", "CLOSED", "VOID");
        String arSelected = arStatusFilter.getValue();
        arStatusFilter.getItems().setAll(arStatuses);
        arStatusFilter.getSelectionModel().select(
                arSelected == null || !arStatuses.contains(arSelected) ? "全部" : arSelected);
        TableView<TradeSettlementRepository.Receivable> table = new TableView<>();
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) {
            partiesById.put(party.id(), party);
        }
        table.getColumns().add(column("客户", r -> nameOf(partiesById.get(r.partyId()))));
        table.getColumns().add(column("来源出库单", r -> documentNo(r.documentId())));
        table.getColumns().add(column("来源销售订单", r -> orderNoForDocument(r.documentId())));
        table.getColumns().add(column("应收金额", r -> money(r.originalAmountMinor())));
        table.getColumns().add(column("已收款", r -> money(r.receivedMinor())));
        table.getColumns().add(column("已退回", r -> money(r.returnedMinor())));
        table.getColumns().add(column("已核销抵销", r -> money(r.offsetMinor())));
        table.getColumns().add(column("未收金额", r -> money(r.balanceMinor())));
        table.getColumns().add(column("到期日", r -> r.dueDate() == null ? "" : r.dueDate().toString()));
        table.getColumns().add(column("状态", r -> arStatusLabel(r.status())));
        Long op = operatorId();
        Party customer = arCustomerFilter.getValue();
        String status = arStatusFilter.getValue();
        Long minBalance = optionalMinor(arMinBalanceFilter);
        Long maxBalance = optionalMinor(arMaxBalanceFilter);
        long total = op == null ? 0 : trade.settlementService().countReceivables(op,
                customer == null ? null : customer.id(), arOrderFilter.getText(),
                "全部".equals(status) ? null : status, arFrom.getValue(), arTo.getValue(),
                minBalance, maxBalance);
        int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
        if (arPage >= pages) arPage = pages - 1;
        if (arPage < 0) arPage = 0;
        List<TradeSettlementRepository.Receivable> rows = op == null ? List.of()
                : trade.settlementService().searchReceivables(op,
                customer == null ? null : customer.id(), arOrderFilter.getText(),
                "全部".equals(status) ? null : status, arFrom.getValue(), arTo.getValue(),
                minBalance, maxBalance, arPage * PAGE_SIZE, PAGE_SIZE);
        table.setItems(FXCollections.observableArrayList(rows));
        prepare(table, "暂无应收。应收在销售出库过账时生成。");
        table.setPrefHeight(390);
        Button detail = button("查看详情", e -> {
            TradeSettlementRepository.Receivable selected =
                    table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择应收。"); return; }
            TradeActionDialogs.receivableDetail(trade, selected);
        });
        Button query = primary("查询", e -> {
            arPage = 0;
            refreshFund(parties);
        });
        Button reset = button("重置", e -> {
            arOrderFilter.clear();
            arCustomerFilter.getSelectionModel().select(null);
            arStatusFilter.getSelectionModel().select("全部");
            arMinBalanceFilter.clear();
            arMaxBalanceFilter.clear();
            arFrom.setValue(null);
            arTo.setValue(null);
            arPage = 0;
            refreshFund(parties);
        });
        Button previous = button("上一页", e -> {
            arPage = Math.max(0, arPage - 1);
            refreshFund(parties);
        });
        Button next = button("下一页", e -> {
            arPage = Math.min(pages - 1, arPage + 1);
            refreshFund(parties);
        });
        previous.setDisable(arPage <= 0);
        next.setDisable(arPage >= pages - 1);
        Label page = new Label(String.format("第 %d / %d 页 · 共 %d 张",
                arPage + 1, pages, total));
        Label hint = new Label("应收生成时点：销售出库单过账成功时，按出库单金额生成应收；"
                + "订单创建/审核本身不生成应收。");
        hint.getStyleClass().add("page-body");
        HBox dateRange = new HBox(6, arFrom, new Label("至"), arTo);
        FlowPane filters = new FlowPane(8, 8, new Label("订单"), arOrderFilter,
                new Label("客户"), arCustomerFilter,
                new Label("状态"), arStatusFilter, new Label("日期"), dateRange,
                new Label("未收≥"), arMinBalanceFilter, new Label("≤"), arMaxBalanceFilter,
                query, reset);
        FlowPane actions = new FlowPane(8, 8, detail, previous, next, page);
        VBox box = new VBox(8, hint, filters, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("应收", box);
    }

    private static Long optionalMinor(TextField field) {
        if (field.getText() == null || field.getText().isBlank()) return null;
        return Money.parse(field.getText()).toMinor();
    }

    private Tab receiptTab(List<Party> parties) {
        receiptCustomerFilter.getItems().setAll(customerChoices(parties));
        if (receiptCustomerFilter.getValue() == null) {
            receiptCustomerFilter.getSelectionModel().select(null);
        }
        TableView<TradeSettlementRepository.Payment> table = new TableView<>();
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) {
            partiesById.put(party.id(), party);
        }
        Map<Long, com.billing.trade.domain.FundAccount> accounts = new HashMap<>();
        for (var account : trade.workbenchReadService().fundAccounts()) {
            accounts.put(account.id(), account);
        }
        table.getColumns().add(column("收款单号", TradeSettlementRepository.Payment::paymentNo));
        table.getColumns().add(column("客户", p -> nameOf(partiesById.get(p.partyId()))));
        table.getColumns().add(column("资金账户", p -> {
            var account = accounts.get(p.fundAccountId());
            return account == null ? Long.toString(p.fundAccountId())
                    : account.code() + " " + account.name();
        }));
        table.getColumns().add(column("收款方式", p -> {
            var account = accounts.get(p.fundAccountId());
            return account == null ? "" : account.accountType();
        }));
        table.getColumns().add(column("日期", p -> p.paymentDate().toString()));
        table.getColumns().add(column("收款金额", p -> money(p.amountMinor())));
        table.getColumns().add(column("已分配", p -> money(p.allocatedMinor())));
        table.getColumns().add(column("未分配", p -> money(p.amountMinor() - p.allocatedMinor())));
        table.getColumns().add(column("状态", p -> paymentStatusLabel(p.status())));
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "OPEN", "PARTIAL", "ALLOCATED", "VOID"));
        statusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : paymentStatusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        statusFilter.getSelectionModel().select("全部");
        int[] page = {0};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            Party customer = receiptCustomerFilter.getValue();
            String status = statusFilter.getValue();
            table.setItems(FXCollections.observableArrayList(
                    trade.settlementService().searchPayments(op,
                            customer == null ? null : customer.id(), null,
                            "全部".equals(status) ? null : status,
                            receiptFrom.getValue(), receiptTo.getValue(),
                            page[0] * PAGE_SIZE, PAGE_SIZE)));
        };
        refresh.run();
        prepare(table, "暂无收款。");
        table.setPrefHeight(390);
        Button create = primary("新增收款", e -> TradeActionDialogs.newReceipt(trade, identity,
                () -> refreshFund(parties)));
        Button allocate = button("核销", e -> {
            TradeSettlementRepository.Payment selected =
                    table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择收款单。"); return; }
            TradeActionDialogs.allocate(trade, identity, selected,
                    () -> refreshFund(parties));
        });
        Button detail = button("详情", e -> {
            TradeSettlementRepository.Payment selected =
                    table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择收款单。"); return; }
            TradeActionDialogs.paymentDetail(trade, selected);
        });
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        Label pageLabel = new Label();
        Runnable updatePage = () -> {
            Long op = operatorId();
            Party customer = receiptCustomerFilter.getValue();
            String status = statusFilter.getValue();
            long total = op == null ? 0 : trade.settlementService().countPayments(op,
                    customer == null ? null : customer.id(), null,
                    "全部".equals(status) ? null : status,
                    receiptFrom.getValue(), receiptTo.getValue());
            int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
            pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 " + total + " 张");
            previous.setDisable(page[0] <= 0);
            next.setDisable(page[0] >= pages - 1);
        };
        query.setOnAction(e -> { page[0] = 0; refresh.run(); updatePage.run(); });
        previous.setOnAction(e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); updatePage.run(); });
        next.setOnAction(e -> { page[0]++; refresh.run(); updatePage.run(); });
        updatePage.run();
        HBox dateRange = new HBox(6, receiptFrom, new Label("至"), receiptTo);
        FlowPane filters = new FlowPane(8, 8, new Label("客户"), receiptCustomerFilter,
                new Label("状态"), statusFilter, new Label("日期"), dateRange, query);
        FlowPane actions = new FlowPane(8, 8, create, allocate, detail, previous, next, pageLabel);
        VBox box = new VBox(8, filters, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("收款/核销", box);
    }

    private Tab payableCenterTab(List<Party> parties) {
        List<Party> suppliers = parties.stream()
                .filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("SUPPLIER"))
                .toList();
        Long selectedSupplier = apSupplierFilter.getValue() == null
                ? null : apSupplierFilter.getValue().id();
        List<Party> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(suppliers);
        apSupplierFilter.getItems().setAll(choices);
        if (selectedSupplier == null) {
            apSupplierFilter.getSelectionModel().select(null);
        } else {
            suppliers.stream().filter(p -> p.id() == selectedSupplier).findFirst()
                    .ifPresentOrElse(apSupplierFilter.getSelectionModel()::select,
                            () -> apSupplierFilter.getSelectionModel().select(null));
        }
        List<String> statuses = List.of("全部", "OPEN", "PARTIAL", "CLOSED", "VOID");
        String selectedStatus = apStatusFilter.getValue();
        apStatusFilter.getItems().setAll(statuses);
        apStatusFilter.getSelectionModel().select(selectedStatus == null
                || !statuses.contains(selectedStatus) ? "全部" : selectedStatus);

        Long op = operatorId();
        Party supplier = apSupplierFilter.getValue();
        String status = apStatusFilter.getValue();
        long total = op == null ? 0 : trade.payableService().countPayables(op,
                supplier == null ? null : supplier.id(), apOrderFilter.getText(),
                "全部".equals(status) ? null : status, apFrom.getValue(), apTo.getValue());
        int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
        if (apPage >= pages) apPage = pages - 1;
        if (apPage < 0) apPage = 0;
        List<TradePayableRepository.Payable> rows = op == null ? List.of()
                : trade.payableService().payables(op,
                supplier == null ? null : supplier.id(), apOrderFilter.getText(),
                "全部".equals(status) ? null : status, apFrom.getValue(), apTo.getValue(),
                apPage * PAGE_SIZE, PAGE_SIZE);
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) partiesById.put(party.id(), party);
        TableView<TradePayableRepository.Payable> table = new TableView<>();
        table.getColumns().add(column("供应商", p -> nameOf(partiesById.get(p.partyId()))));
        table.getColumns().add(column("来源采购订单", p -> orderNoForDocument(p.documentId())));
        table.getColumns().add(column("来源入库单", p -> documentNo(p.documentId())));
        table.getColumns().add(column("应付原额", p -> money(p.originalAmountMinor())));
        table.getColumns().add(column("已退货", p -> money(p.returnedMinor())));
        table.getColumns().add(column("已抵销", p -> money(p.offsetMinor())));
        table.getColumns().add(column("已付款", p -> money(p.paidMinor())));
        table.getColumns().add(column("未付", p -> money(p.balanceMinor())));
        table.getColumns().add(column("状态", p -> payableStatusLabel(p.status())));
        table.getColumns().add(column("发生日期", p -> p.createdAt().toLocalDate().toString()));
        table.setItems(FXCollections.observableArrayList(rows));
        prepare(table, "暂无应付。采购入库过账时生成应付。");
        table.setPrefHeight(390);
        Button detail = button("详情/核销历史", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择应付。"); return; }
            TradeActionDialogs.payableDetail(trade, selected);
        });
        Button refresh = primary("查询", e -> {
            apPage = 0;
            refreshFund(parties);
        });
        Button reset = button("重置", e -> {
            apOrderFilter.clear();
            apSupplierFilter.getSelectionModel().select(null);
            apStatusFilter.getSelectionModel().select("全部");
            apFrom.setValue(null);
            apTo.setValue(null);
            apPage = 0;
            refreshFund(parties);
        });
        Button previous = button("上一页", e -> {
            apPage = Math.max(0, apPage - 1);
            refreshFund(parties);
        });
        Button next = button("下一页", e -> {
            apPage = Math.min(pages - 1, apPage + 1);
            refreshFund(parties);
        });
        previous.setDisable(apPage <= 0);
        next.setDisable(apPage >= pages - 1);
        Label page = new Label(String.format("第 %d / %d 页 · 共 %d 张",
                apPage + 1, pages, total));
        HBox dateRange = new HBox(6, apFrom, new Label("至"), apTo);
        FlowPane filters = new FlowPane(8, 8, new Label("订单"), apOrderFilter,
                new Label("供应商"), apSupplierFilter, new Label("状态"), apStatusFilter,
                new Label("日期"), dateRange, refresh, reset);
        FlowPane actions = new FlowPane(8, 8, detail, previous, next, page);
        Label hint = new Label("应付生成时点：采购入库单过账成功时；订单创建/审核不生成应付。"
                + "未付金额 = 原额 - 已退货 - 已抵销 - 已付款。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, filters, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("应付", box);
    }

    private Tab disbursementTab(List<FundAccount> accounts, List<Party> parties) {
        List<Party> suppliers = parties.stream()
                .filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("SUPPLIER"))
                .toList();
        Long selectedSupplier = disbursementSupplierFilter.getValue() == null
                ? null : disbursementSupplierFilter.getValue().id();
        List<Party> supplierChoices = new ArrayList<>();
        supplierChoices.add(null);
        supplierChoices.addAll(suppliers);
        disbursementSupplierFilter.getItems().setAll(supplierChoices);
        if (selectedSupplier == null) {
            disbursementSupplierFilter.getSelectionModel().select(null);
        } else {
            suppliers.stream().filter(p -> p.id() == selectedSupplier).findFirst()
                    .ifPresentOrElse(disbursementSupplierFilter.getSelectionModel()::select,
                            () -> disbursementSupplierFilter.getSelectionModel().select(null));
        }
        Long selectedAccount = disbursementAccountFilter.getValue() == null
                ? null : disbursementAccountFilter.getValue().id();
        List<FundAccount> accountChoices = new ArrayList<>();
        accountChoices.add(null);
        accountChoices.addAll(accounts);
        disbursementAccountFilter.getItems().setAll(accountChoices);
        if (selectedAccount == null) {
            disbursementAccountFilter.getSelectionModel().select(null);
        } else {
            accounts.stream().filter(a -> a.id() == selectedAccount).findFirst()
                    .ifPresentOrElse(disbursementAccountFilter.getSelectionModel()::select,
                            () -> disbursementAccountFilter.getSelectionModel().select(null));
        }
        List<String> statuses = List.of("全部", "OPEN", "PARTIAL", "ALLOCATED", "VOID");
        String selectedStatus = disbursementStatusFilter.getValue();
        disbursementStatusFilter.getItems().setAll(statuses);
        disbursementStatusFilter.getSelectionModel().select(selectedStatus == null
                || !statuses.contains(selectedStatus) ? "全部" : selectedStatus);

        Long op = operatorId();
        Party supplier = disbursementSupplierFilter.getValue();
        FundAccount account = disbursementAccountFilter.getValue();
        String status = disbursementStatusFilter.getValue();
        long total = op == null ? 0 : trade.payableService().countDisbursements(op,
                supplier == null ? null : supplier.id(),
                account == null ? null : account.id(),
                "全部".equals(status) ? null : status,
                disbursementFrom.getValue(), disbursementTo.getValue());
        int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
        if (disbursementPage >= pages) disbursementPage = pages - 1;
        if (disbursementPage < 0) disbursementPage = 0;
        List<TradePayableRepository.Disbursement> rows = op == null ? List.of()
                : trade.payableService().disbursements(op,
                supplier == null ? null : supplier.id(),
                account == null ? null : account.id(),
                "全部".equals(status) ? null : status,
                disbursementFrom.getValue(), disbursementTo.getValue(),
                disbursementPage * PAGE_SIZE, PAGE_SIZE);
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) partiesById.put(party.id(), party);
        Map<Long, FundAccount> accountsById = new HashMap<>();
        for (FundAccount a : accounts) accountsById.put(a.id(), a);
        TableView<TradePayableRepository.Disbursement> table = new TableView<>();
        table.getColumns().add(column("付款单号", TradePayableRepository.Disbursement::disbursementNo));
        table.getColumns().add(column("供应商", p -> nameOf(partiesById.get(p.partyId()))));
        table.getColumns().add(column("资金账户", p -> {
            FundAccount a = accountsById.get(p.fundAccountId());
            return a == null ? Long.toString(p.fundAccountId()) : a.code() + " " + a.name();
        }));
        table.getColumns().add(column("日期", p -> p.paymentDate().toString()));
        table.getColumns().add(column("付款金额", p -> money(p.amountMinor())));
        table.getColumns().add(column("已分配", p -> money(p.allocatedMinor())));
        table.getColumns().add(column("未分配", p -> money(p.amountMinor() - p.allocatedMinor())));
        table.getColumns().add(column("状态", p -> paymentStatusLabel(p.status())));
        table.setItems(FXCollections.observableArrayList(rows));
        prepare(table, "暂无供应商付款。");
        table.setPrefHeight(390);
        Button create = primary("新增付款", e -> TradeActionDialogs.newPayment(trade, identity,
                () -> refreshFund(parties)));
        Button allocate = button("核销应付", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择付款单。"); return; }
            TradeActionDialogs.allocatePayable(trade, identity, selected,
                    () -> refreshFund(parties));
        });
        Button detail = button("详情", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择付款单。"); return; }
            TradeActionDialogs.disbursementDetail(trade, selected);
        });
        Button refresh = primary("查询", e -> {
            disbursementPage = 0;
            refreshFund(parties);
        });
        Button previous = button("上一页", e -> {
            disbursementPage = Math.max(0, disbursementPage - 1);
            refreshFund(parties);
        });
        Button next = button("下一页", e -> {
            disbursementPage = Math.min(pages - 1, disbursementPage + 1);
            refreshFund(parties);
        });
        previous.setDisable(disbursementPage <= 0);
        next.setDisable(disbursementPage >= pages - 1);
        Label page = new Label(String.format("第 %d / %d 页 · 共 %d 张",
                disbursementPage + 1, pages, total));
        HBox dateRange = new HBox(6, disbursementFrom, new Label("至"), disbursementTo);
        FlowPane filters = new FlowPane(8, 8, new Label("供应商"), disbursementSupplierFilter,
                new Label("账户"), disbursementAccountFilter,
                new Label("状态"), disbursementStatusFilter,
                new Label("日期"), dateRange, refresh);
        FlowPane actions = new FlowPane(8, 8, create, allocate, detail, previous, next, page);
        VBox box = new VBox(8, filters, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("付款/核销", box);
    }

    private Tab fundFlowTab(List<FundAccount> accounts, List<Party> parties) {
        Long selectedAccount = fundFlowAccountFilter.getValue() == null
                ? null : fundFlowAccountFilter.getValue().id();
        List<FundAccount> accountChoices = new ArrayList<>();
        accountChoices.add(null);
        accountChoices.addAll(accounts);
        fundFlowAccountFilter.getItems().setAll(accountChoices);
        if (selectedAccount == null) {
            fundFlowAccountFilter.getSelectionModel().select(null);
        } else {
            accounts.stream().filter(a -> a.id() == selectedAccount).findFirst()
                    .ifPresentOrElse(fundFlowAccountFilter.getSelectionModel()::select,
                            () -> fundFlowAccountFilter.getSelectionModel().select(null));
        }
        List<String> types = List.of("全部", "CUSTOMER_RECEIPT", "SUPPLIER_PAYMENT",
                "INTERNAL_TRANSFER", "REFUND", "REFUND_PAYMENT", "REFUND_PAYMENT_REVERSAL",
                "REVERSAL");
        String selectedType = fundFlowTypeFilter.getValue();
        fundFlowTypeFilter.getItems().setAll(types);
        fundFlowTypeFilter.getSelectionModel().select(selectedType == null
                || !types.contains(selectedType) ? "全部" : selectedType);
        FundAccount account = fundFlowAccountFilter.getValue();
        String type = fundFlowTypeFilter.getValue();
        List<com.billing.trade.repository.TradeFundLedgerRepository.FundEntry> entries =
                trade.workbenchReadService().fundEntries(
                        account == null ? null : account.id(),
                        "全部".equals(type) ? null : type,
                        fundFlowFrom.getValue(), fundFlowTo.getValue(),
                        fundFlowPage * PAGE_SIZE, PAGE_SIZE);
        Map<Long, FundAccount> accountsById = new HashMap<>();
        for (FundAccount a : accounts) accountsById.put(a.id(), a);
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party p : parties) partiesById.put(p.id(), p);
        TableView<com.billing.trade.repository.TradeFundLedgerRepository.FundEntry> table =
                new TableView<>();
        table.getColumns().add(column("时间", e -> e.occurredAt()));
        table.getColumns().add(column("资金账户", e -> {
            FundAccount a = accountsById.get(e.fundAccountId());
            return a == null ? Long.toString(e.fundAccountId()) : a.code() + " " + a.name();
        }));
        table.getColumns().add(column("类型", e -> fundTypeLabel(e.entryType())));
        table.getColumns().add(column("方向", e -> "IN".equals(e.direction()) ? "收入" : "支出"));
        table.getColumns().add(column("金额", e -> money(e.amountMinor())));
        table.getColumns().add(column("来源单号", e -> e.sourceNo() == null ? "" : e.sourceNo()));
        table.getColumns().add(column("往来单位", e -> e.partyId() == null ? ""
                : nameOf(partiesById.get(e.partyId()))));
        table.setItems(FXCollections.observableArrayList(entries));
        prepare(table, "暂无资金流水。");
        table.setPrefHeight(410);
        Button refresh = primary("查询", e -> {
            fundFlowPage = 0;
            refreshFund(parties);
        });
        Button previous = button("上一页", e -> {
            fundFlowPage = Math.max(0, fundFlowPage - 1);
            refreshFund(parties);
        });
        Button next = button("下一页", e -> {
            fundFlowPage++;
            refreshFund(parties);
        });
        previous.setDisable(fundFlowPage <= 0);
        next.setDisable(entries.size() < PAGE_SIZE);
        Label page = new Label("第 " + (fundFlowPage + 1) + " 页 · 本页 " + entries.size() + " 条");
        HBox dateRange = new HBox(6, fundFlowFrom, new Label("至"), fundFlowTo);
        FlowPane filters = new FlowPane(8, 8, new Label("账户"), fundFlowAccountFilter,
                new Label("类型"), fundFlowTypeFilter, new Label("日期"), dateRange, refresh);
        Label hint = new Label("统一资金流水：客户收款、供应商付款、内部转账、退款、资金冲正分别保留类型与来源，"
                + "不合并为简单收支。期初余额状态：" + "OPENING_BALANCE_UNCONFIRMED");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, filters, new HBox(8, previous, next, page), table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("资金流水", box);
    }

    private Tab partyCenterTab(List<Party> parties) {
        partyCenterFilter.getItems().setAll(parties);
        if (partyCenterFilter.getValue() == null && !parties.isEmpty()) {
            partyCenterFilter.getSelectionModel().selectFirst();
        }
        VBox body = new VBox(10);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(470);
        Runnable refresh = () -> body.getChildren().setAll(
                partyCenterBody(partyCenterFilter.getValue()));
        partyCenterFilter.valueProperty().addListener((observable, old, value) -> refresh.run());
        refresh.run();
        HBox filters = new HBox(8, new Label("往来单位"), partyCenterFilter);
        VBox box = new VBox(8, filters, scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        return new Tab("往来中心", box);
    }

    private VBox partyCenterBody(Party party) {
        if (party == null) return new VBox(new Label("请选择客户或供应商。"));
        List<Row> orders = new ArrayList<>();
        for (var order : trade.orderService().search("PURCHASE", null, party.id(), null,
                null, null, null, null, 0, 10)) {
            orders.add(new Row("采购", order.orderNo(), order.orderDate().toString(),
                    money(order.totalAmountMinor()), statusLabel(order.status())));
        }
        for (var order : trade.orderService().search("SALES", null, party.id(), null,
                null, null, null, null, 0, 10)) {
            orders.add(new Row("销售", order.orderNo(), order.orderDate().toString(),
                    money(order.totalAmountMinor()), statusLabel(order.status())));
        }
        List<Row> ar = new ArrayList<>();
        List<Row> ap = new ArrayList<>();
        List<Row> receipts = new ArrayList<>();
        List<Row> payments = new ArrayList<>();
        long arBalance = 0;
        long apBalance = 0;
        Long op = operatorId();
        if (op != null) {
            for (var r : trade.settlementService().openReceivables(op, party.id())) {
                arBalance += r.balanceMinor();
                ar.add(new Row(documentNo(r.documentId()), money(r.originalAmountMinor()),
                        money(r.receivedMinor()), money(r.balanceMinor())));
            }
            for (var p : trade.payableService().openPayables(op, party.id())) {
                apBalance += p.balanceMinor();
                ap.add(new Row(documentNo(p.documentId()), money(p.originalAmountMinor()),
                        money(p.paidMinor()), money(p.balanceMinor())));
            }
            for (var p : trade.settlementService().payments(op, party.id(), null, null, 5)) {
                receipts.add(new Row(p.paymentNo(), p.paymentDate().toString(),
                        money(p.amountMinor()), money(p.amountMinor() - p.allocatedMinor())));
            }
            for (var d : trade.payableService().disbursements(op, party.id(), null, null,
                    null, null, 0, 5)) {
                payments.add(new Row(d.disbursementNo(), d.paymentDate().toString(),
                        money(d.amountMinor()), money(d.amountMinor() - d.allocatedMinor())));
            }
        }
        Label roles = new Label("角色：" + String.join(" / ",
                trade.masterData().partyRoles(party.id()))
                + "　状态：" + statusLabel(party.status())
                + "　应收未收：" + money(arBalance)
                + "　应付未付：" + money(apBalance));
        return new VBox(10,
                infoGrid(new String[][]{
                        {"编码", party.code()}, {"名称", party.name()},
                        {"角色", String.join(" / ", trade.masterData().partyRoles(party.id()))},
                        {"电话", party.phone() == null ? "" : party.phone()},
                        {"状态", statusLabel(party.status())}}),
                title("最近业务单据"), table(orders, "类型", "单号", "日期", "金额", "状态"),
                title("未收应收"), table(ar, "出库单", "应收", "已收", "未收"),
                title("未付应付"), table(ap, "入库单", "应付", "已付", "未付"),
                title("收款"), table(receipts, "收款单", "日期", "金额", "未分配"),
                title("付款"), table(payments, "付款单", "日期", "金额", "未分配"));
    }

    private Tab reconciliationTab(List<FundAccount> accounts) {
        var ar = trade.workbenchReadService().receivableTotals();
        var ap = trade.workbenchReadService().payableTotals();
        long unallocatedReceipts = trade.workbenchReadService().unallocatedReceipts();
        long unallocatedPayments = trade.workbenchReadService().unallocatedPayments();
        long fundNet = trade.workbenchReadService().fundNet(null);
        long accountNet = accounts.stream().mapToLong(
                a -> trade.workbenchReadService().fundNet(a.id())).sum();
        long arGross = ar.originalMinor() + ar.returnedMinor() + ar.offsetMinor();
        long apGross = ap.originalMinor() + ap.returnedMinor() + ap.offsetMinor();
        long arExpected = arGross - ar.receivedMinor() - ar.returnedMinor()
                - ar.offsetMinor();
        long apExpected = apGross - ap.paidMinor() - ap.returnedMinor()
                - ap.offsetMinor();
        Label state = new Label("TEST_POLICY_V1 / TEST · 期初余额：OPENING_BALANCE_UNCONFIRMED");
        state.getStyleClass().add("page-body");
        Label arDiff = new Label("应收差异：" + money(ar.balanceMinor() - arExpected)
                + "（余额 - (原始总额-已收-已退-已抵销)）");
        Label apDiff = new Label("应付差异：" + money(ap.balanceMinor() - apExpected)
                + "（余额 - (原始总额-已付-已退-已抵销)）");
        Label fundDiff = new Label("资金账户净额合计：" + money(accountNet)
                + "　统一资金流水净额：" + money(fundNet)
                + "　差异：" + money(accountNet - fundNet));
        VBox box = new VBox(10, state,
                infoGrid(new String[][]{
                        {"应收原始总额", money(arGross)},
                        {"应收净原额", money(ar.originalMinor())},
                        {"应收已收", money(ar.receivedMinor())},
                        {"应收已退", money(ar.returnedMinor())},
                        {"应收已抵销", money(ar.offsetMinor())},
                        {"应收未收余额", money(ar.balanceMinor())},
                        {"未分配收款", money(unallocatedReceipts)},
                        {"应付原始总额", money(apGross)},
                        {"应付净原额", money(ap.originalMinor())},
                        {"应付已付", money(ap.paidMinor())},
                        {"应付已退", money(ap.returnedMinor())},
                        {"应付已抵销", money(ap.offsetMinor())},
                        {"应付未付余额", money(ap.balanceMinor())},
                        {"未分配付款", money(unallocatedPayments)},
                        {"资金净额", money(fundNet)}}),
                arDiff, apDiff, fundDiff,
                new Label("对账只显示差异，不自动修平、不生成调整凭证。"));
        box.getStyleClass().add("card");
        return new Tab("对账", box);
    }

    private VBox returnCenterView(List<Party> parties) {
        TabPane pane = new TabPane();
        Long operator = operatorId();
        pane.getTabs().addAll(
                browseTab("采购退货", TradeModule.PURCHASE, () -> returnTab(parties, true)),
                browseTab("销售退货", TradeModule.SALES, () -> returnTab(parties, false)),
                browseTab("退款", TradeModule.RECEIVABLE_PAYABLE, () -> refundTab(parties)),
                browseTab("退款单", TradeModule.RECEIVABLE_PAYABLE, () -> refundPaymentTab(parties)),
                operator != null && trade.inventoryAccessService().can(operator, InventoryAction.DETAIL)
                        ? browseTab("质量处置", TradeModule.INVENTORY, () -> qualityTab(parties))
                        : new Tab("质量处置", deniedView()));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.setPrefHeight(670);
        Label hint = new Label("退货必须关联已过账来源单据；退货审核人不能是制单人/提交人；"
                + "退款义务与实际资金流分开。TEST_POLICY_V1 / TEST。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private Tab returnTab(List<Party> parties, boolean purchase) {
        String label = purchase ? "采购退货" : "销售退货";
        TableView<TradeDocument> table = new TableView<>();
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) partiesById.put(party.id(), party);
        table.getColumns().add(column("退货单号", TradeDocument::documentNo));
        table.getColumns().add(column("日期", d -> d.documentDate().toString()));
        table.getColumns().add(column(purchase ? "供应商" : "客户",
                d -> nameOf(partiesById.get(d.partyId()))));
        table.getColumns().add(column("来源单据", d -> d.sourceDocumentId() == null ? ""
                : documentNo(d.sourceDocumentId())));
        table.getColumns().add(moneyColumn("金额", d -> money(d.totalAmountMinor())));
        table.getColumns().add(column("状态", d -> statusLabel(d.status().name())));
        table.getColumns().add(column("原因", d -> d.remark() == null ? "" : d.remark()));
        prepare(table, "暂无" + label + "单。");
        table.setPrefHeight(380);
        ComboBox<Party> partyFilter = new ComboBox<>();
        partyFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部" + (purchase ? "供应商" : "客户")
                        : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        List<Party> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(parties.stream()
                .filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id())
                        .contains(purchase ? "SUPPLIER" : "CUSTOMER"))
                .toList());
        partyFilter.getItems().setAll(choices);
        partyFilter.getSelectionModel().select(null);
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "DRAFT", "SUBMITTED", "APPROVED", "POSTED", "VOIDED"));
        statusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态" : statusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        statusFilter.getSelectionModel().select("全部");
        DatePicker from = new DatePicker();
        DatePicker to = new DatePicker();
        int[] page = {0};
        int[] pageSize = {PAGE_SIZE};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            Party party = partyFilter.getValue();
            String status = statusFilter.getValue();
            long total = trade.returnService().countReturns(op, purchase,
                    party == null ? null : party.id(),
                    "全部".equals(status) ? null : status, from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            if (page[0] >= pages) page[0] = pages - 1;
            if (page[0] < 0) page[0] = 0;
            table.setItems(FXCollections.observableArrayList(
                    trade.returnService().searchReturns(op, purchase,
                            party == null ? null : party.id(),
                            "全部".equals(status) ? null : status,
                            from.getValue(), to.getValue(), page[0] * pageSize[0], pageSize[0])));
        };
        refresh.run();
        Button create = primary("新建" + label, e -> TradeActionDialogs.newReturn(
                trade, identity, purchase, this::reload));
        Button detail = button("详情", e -> {
            TradeDocument selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择" + label + "单。"); return; }
            TradeActionDialogs.returnDetail(trade, selected, purchase);
        });
        Button submit = button("提交", e -> {
            TradeDocument selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.submitReturn(trade, identity, selected, this::reload);
        });
        Button approve = button("审核", e -> {
            TradeDocument selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.approveReturn(trade, identity, selected, this::reload);
        });
        Button post = primary("过账", e -> {
            TradeDocument selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.postReturn(trade, identity, selected, this::reload);
        });
        Button voidIt = button("冲正", e -> {
            TradeDocument selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.voidReturn(trade, identity, selected, this::reload);
        });
        Runnable updateReturnActions = () -> {
            TradeDocument selected = table.getSelectionModel().getSelectedItem();
            detail.setDisable(selected == null);
            submit.setDisable(selected == null || selected.status()
                    != com.billing.trade.domain.TradeDocumentStatus.DRAFT);
            approve.setDisable(selected == null || selected.status()
                    != com.billing.trade.domain.TradeDocumentStatus.SUBMITTED);
            post.setDisable(selected == null || selected.status()
                    != com.billing.trade.domain.TradeDocumentStatus.APPROVED);
            boolean qualityBlocked = selected != null && !purchase
                    && !trade.qualities().isReturnReversible(selected.id());
            boolean refundExecuted = selected != null
                    && trade.workbenchReadService().canBrowse(TradeModule.RECEIVABLE_PAYABLE)
                    && trade.refundService().refundForReturn(
                            trade.workbenchReadService().currentOperatorId(), selected.id())
                    .filter(refund -> refund.refundedMinor() > 0).isPresent();
            voidIt.setDisable(selected == null || selected.status()
                    != com.billing.trade.domain.TradeDocumentStatus.POSTED
                    || qualityBlocked || refundExecuted);
        };
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, old, value) -> updateReturnActions.run());
        updateReturnActions.run();
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        TextField jump = new TextField(); jump.getStyleClass().add("page-jump");
        jump.setPrefWidth(56); jump.setPromptText("页码");
        Button go = button("跳转", e -> { });
        ComboBox<Integer> sizes = new ComboBox<>(FXCollections.observableArrayList(20, 50, 100));
        sizes.getStyleClass().add("page-size");
        sizes.getSelectionModel().select(Integer.valueOf(pageSize[0]));
        Button clear = button("清空筛选", e -> { });
        Label pageLabel = new Label();
        Runnable updatePage = () -> {
            Long op = operatorId();
            Party party = partyFilter.getValue();
            String status = statusFilter.getValue();
            long total = op == null ? 0 : trade.returnService().countReturns(op, purchase,
                    party == null ? null : party.id(),
                    "全部".equals(status) ? null : status, from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 " + total + " 张");
            previous.setDisable(page[0] <= 0);
            next.setDisable(page[0] >= pages - 1);
        };
        Button finalQuery = query;
        Runnable combined = () -> { refresh.run(); updatePage.run(); };
        query.setOnAction(e -> { page[0] = 0; combined.run(); });
        previous.setOnAction(e -> { page[0] = Math.max(0, page[0] - 1); combined.run(); });
        next.setOnAction(e -> { page[0]++; combined.run(); });
        go.setOnAction(e -> {
            try {
                page[0] = Math.max(0, Integer.parseInt(jump.getText().trim()) - 1);
                combined.run();
            } catch (NumberFormatException ex) {
                ToastCenter.show("请输入有效页码。");
            }
        });
        sizes.valueProperty().addListener((observable, old, value) -> {
            if (value != null) { pageSize[0] = value; page[0] = 0; combined.run(); }
        });
        clear.setOnAction(e -> {
            partyFilter.getSelectionModel().select(null);
            statusFilter.getSelectionModel().select("全部");
            from.setValue(null); to.setValue(null); page[0] = 0; combined.run();
        });
        updatePage.run();
        HBox dateRange = new HBox(6, from, new Label("至"), to);
        FlowPane filters = new FlowPane(8, 8, new Label("往来单位"), partyFilter,
                new Label("状态"), statusFilter, new Label("日期"), dateRange, query, clear);
        FlowPane actions = new FlowPane(8, 8, create, detail, submit, approve, post, voidIt);
        FlowPane pager = new FlowPane(8, 8, previous, next, pageLabel, new Label("页码"),
                jump, go, new Label("每页"), sizes);
        VBox box = new VBox(8, filters, actions, pager, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab(label, box);
    }

    private Tab refundTab(List<Party> parties) {
        TableView<TradeRefundRepository.Refund> table = new TableView<>();
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) partiesById.put(party.id(), party);
        table.getColumns().add(column("退款类型", r -> "SUPPLIER".equals(r.refundType())
                ? "供应商退款" : "客户退款"));
        table.getColumns().add(column("资金方向",
                r -> "IN".equals(r.refundDirection()) ? "流入" : "流出"));
        table.getColumns().add(column("往来单位", r -> nameOf(partiesById.get(r.partyId()))));
        table.getColumns().add(column("来源退货单", r -> documentNo(r.returnDocumentId())));
        table.getColumns().add(moneyColumn("退款义务", r -> money(r.amountMinor())));
        table.getColumns().add(moneyColumn("已退款", r -> money(r.refundedMinor())));
        table.getColumns().add(moneyColumn("未退款",
                r -> money(r.amountMinor() - r.refundedMinor())));
        table.getColumns().add(column("状态", r -> refundStatusLabel(r.status())));
        prepare(table, "暂无退款义务。采购/销售退货形成多收/多付时才会产生。");
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setPrefHeight(390);
        ComboBox<Party> partyFilter = new ComboBox<>();
        partyFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部往来单位" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        List<Party> partyChoices = new ArrayList<>();
        partyChoices.add(null);
        partyChoices.addAll(parties.stream().filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("CUSTOMER")
                        || trade.masterData().partyRoles(p.id()).contains("SUPPLIER"))
                .toList());
        partyFilter.getItems().setAll(partyChoices);
        partyFilter.getSelectionModel().select(null);
        ComboBox<String> typeFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "SUPPLIER", "CUSTOMER"));
        typeFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部类型"
                        : "SUPPLIER".equals(value) ? "供应商退款" : "客户退款";
            }
            @Override public String fromString(String value) { return null; }
        });
        typeFilter.getSelectionModel().select("全部");
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "PENDING", "PARTIAL", "POSTED", "CANCELLED"));
        statusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态"
                        : refundStatusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        statusFilter.getSelectionModel().select("全部");
        DatePicker from = new DatePicker();
        DatePicker to = new DatePicker();
        int[] page = {0};
        int[] pageSize = {PAGE_SIZE};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            String type = typeFilter.getValue();
            String status = statusFilter.getValue();
            Party party = partyFilter.getValue();
            long total = trade.refundService().countRefunds(op,
                    party == null ? null : party.id(),
                    "全部".equals(type) ? null : type,
                    "全部".equals(status) ? null : status,
                    from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            if (page[0] >= pages) page[0] = pages - 1;
            if (page[0] < 0) page[0] = 0;
            table.setItems(FXCollections.observableArrayList(
                    trade.refundService().refunds(op, party == null ? null : party.id(),
                            "全部".equals(type) ? null : type,
                            "全部".equals(status) ? null : status,
                            from.getValue(), to.getValue(), page[0] * pageSize[0], pageSize[0])));
        };
        refresh.run();
        Button execute = primary("执行退款", e -> {
            TradeRefundRepository.Refund selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.executeRefund(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            TradeRefundRepository.Refund selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.refundDetail(trade, selected);
        });
        Button reverse = button("冲正退款", e -> {
            TradeRefundRepository.Refund selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.reverseRefund(trade, identity, selected, this::reload);
        });
        Button merge = primary("合并退款", e -> TradeActionDialogs.mergedRefund(trade, identity,
                new ArrayList<>(table.getSelectionModel().getSelectedItems()), this::reload));
        Runnable updateRefundActions = () -> {
            TradeRefundRepository.Refund selected = table.getSelectionModel().getSelectedItem();
            boolean payable = selected != null && ("PENDING".equals(selected.status())
                    || "PARTIAL".equals(selected.status()));
            boolean merged = selected != null && trade.refundService().hasMergedAllocation(
                    trade.workbenchReadService().currentOperatorId(), selected.id());
            execute.setDisable(!payable || merged);
            reverse.setDisable(selected == null || selected.refundedMinor() <= 0 || merged);
        };
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, old, value) -> updateRefundActions.run());
        updateRefundActions.run();
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        TextField jump = new TextField(); jump.getStyleClass().add("page-jump");
        jump.setPrefWidth(56); jump.setPromptText("页码");
        Button go = button("跳转", e -> { });
        ComboBox<Integer> sizes = new ComboBox<>(FXCollections.observableArrayList(20, 50, 100));
        sizes.getStyleClass().add("page-size");
        sizes.getSelectionModel().select(Integer.valueOf(pageSize[0]));
        Button clear = button("清空筛选", e -> { });
        Label pageLabel = new Label();
        Runnable updatePage = () -> {
            Long op = operatorId();
            String type = typeFilter.getValue();
            String status = statusFilter.getValue();
            Party party = partyFilter.getValue();
            long total = op == null ? 0 : trade.refundService().countRefunds(op,
                    party == null ? null : party.id(),
                    "全部".equals(type) ? null : type,
                    "全部".equals(status) ? null : status, from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 " + total + " 条");
            previous.setDisable(page[0] <= 0);
            next.setDisable(page[0] >= pages - 1);
        };
        Runnable combined = () -> { refresh.run(); updatePage.run(); };
        query.setOnAction(e -> { page[0] = 0; combined.run(); });
        previous.setOnAction(e -> { page[0] = Math.max(0, page[0] - 1); combined.run(); });
        next.setOnAction(e -> { page[0]++; combined.run(); });
        go.setOnAction(e -> {
            try {
                page[0] = Math.max(0, Integer.parseInt(jump.getText().trim()) - 1);
                combined.run();
            } catch (NumberFormatException ex) {
                ToastCenter.show("请输入有效页码。");
            }
        });
        sizes.valueProperty().addListener((observable, old, value) -> {
            if (value != null) { pageSize[0] = value; page[0] = 0; combined.run(); }
        });
        clear.setOnAction(e -> {
            partyFilter.getSelectionModel().select(null);
            typeFilter.getSelectionModel().select("全部");
            statusFilter.getSelectionModel().select("全部");
            from.setValue(null); to.setValue(null); page[0] = 0; combined.run();
        });
        updatePage.run();
        HBox dateRange = new HBox(6, from, new Label("至"), to);
        FlowPane filters = new FlowPane(8, 8, new Label("往来单位"), partyFilter,
                new Label("类型"), typeFilter, new Label("状态"), statusFilter,
                new Label("日期"), dateRange, query, clear);
        FlowPane actions = new FlowPane(8, 8, execute, merge, detail, reverse);
        FlowPane pager = new FlowPane(8, 8, previous, next, pageLabel, new Label("页码"),
                jump, go, new Label("每页"), sizes);
        VBox box = new VBox(8, filters, actions, pager, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("退款", box);
    }

    private Tab refundPaymentTab(List<Party> parties) {
        TableView<TradeRefundPaymentRepository.RefundPayment> table = new TableView<>();
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) partiesById.put(party.id(), party);
        table.getColumns().add(column("退款单号", TradeRefundPaymentRepository.RefundPayment::refundNo));
        table.getColumns().add(column("退款类型", p -> "SUPPLIER".equals(p.refundType())
                ? "供应商退款" : "客户退款"));
        table.getColumns().add(column("方向", p -> "IN".equals(p.refundDirection())
                ? "流入" : "流出"));
        table.getColumns().add(column("往来单位", p -> nameOf(partiesById.get(p.partyId()))));
        table.getColumns().add(column("退款日期", p -> p.refundDate().toString()));
        table.getColumns().add(moneyColumn("退款总额", p -> money(p.totalAmountMinor())));
        table.getColumns().add(moneyColumn("已分配", p -> money(p.allocatedMinor())));
        table.getColumns().add(moneyColumn("未分配", p -> money(p.unallocatedMinor())));
        table.getColumns().add(column("状态", p -> "VOID".equals(p.status()) ? "已冲正" : "已退款"));
        prepare(table, "暂无合并退款单。");
        table.setPrefHeight(390);
        ComboBox<Party> partyFilter = new ComboBox<>();
        partyFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部往来单位" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        List<Party> partyChoices = new ArrayList<>();
        partyChoices.add(null);
        partyChoices.addAll(parties.stream().filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("CUSTOMER")
                        || trade.masterData().partyRoles(p.id()).contains("SUPPLIER"))
                .toList());
        partyFilter.getItems().setAll(partyChoices);
        partyFilter.getSelectionModel().select(null);
        ComboBox<String> typeFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "SUPPLIER", "CUSTOMER"));
        typeFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部类型"
                        : "SUPPLIER".equals(value) ? "供应商退款" : "客户退款";
            }
            @Override public String fromString(String value) { return null; }
        });
        typeFilter.getSelectionModel().select("全部");
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "POSTED", "VOID"));
        statusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态"
                        : "VOID".equals(value) ? "已冲正" : "已退款";
            }
            @Override public String fromString(String value) { return null; }
        });
        statusFilter.getSelectionModel().select("全部");
        DatePicker from = new DatePicker();
        DatePicker to = new DatePicker();
        int[] page = {0};
        int[] pageSize = {PAGE_SIZE};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            String type = typeFilter.getValue();
            String status = statusFilter.getValue();
            Party party = partyFilter.getValue();
            long total = trade.refundService().countPayments(op,
                    party == null ? null : party.id(),
                    "全部".equals(type) ? null : type,
                    "全部".equals(status) ? null : status,
                    from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            if (page[0] >= pages) page[0] = pages - 1;
            if (page[0] < 0) page[0] = 0;
            table.setItems(FXCollections.observableArrayList(
                    trade.refundService().payments(op, party == null ? null : party.id(),
                            "全部".equals(type) ? null : type,
                            "全部".equals(status) ? null : status,
                            from.getValue(), to.getValue(), page[0] * pageSize[0], pageSize[0])));
        };
        refresh.run();
        Button detail = button("详情", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.refundPaymentDetail(trade, identity, selected);
        });
        Button reverse = button("冲正退款单", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.reverseRefundPayment(trade, identity, selected, this::reload);
        });
        Runnable updatePaymentActions = () -> {
            var selected = table.getSelectionModel().getSelectedItem();
            reverse.setDisable(selected == null || !"POSTED".equals(selected.status()));
            detail.setDisable(selected == null);
        };
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, old, value) -> updatePaymentActions.run());
        updatePaymentActions.run();
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        TextField jump = new TextField(); jump.getStyleClass().add("page-jump");
        jump.setPrefWidth(56); jump.setPromptText("页码");
        Button go = button("跳转", e -> { });
        ComboBox<Integer> sizes = new ComboBox<>(FXCollections.observableArrayList(20, 50, 100));
        sizes.getStyleClass().add("page-size");
        sizes.getSelectionModel().select(Integer.valueOf(pageSize[0]));
        Button clear = button("清空筛选", e -> { });
        Label pageLabel = new Label();
        Runnable updatePage = () -> {
            Long op = operatorId();
            String type = typeFilter.getValue();
            String status = statusFilter.getValue();
            Party party = partyFilter.getValue();
            long total = op == null ? 0 : trade.refundService().countPayments(op,
                    party == null ? null : party.id(),
                    "全部".equals(type) ? null : type,
                    "全部".equals(status) ? null : status, from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 " + total + " 张");
            previous.setDisable(page[0] <= 0);
            next.setDisable(page[0] >= pages - 1);
        };
        Runnable combined = () -> { refresh.run(); updatePage.run(); };
        query.setOnAction(e -> { page[0] = 0; combined.run(); });
        previous.setOnAction(e -> { page[0] = Math.max(0, page[0] - 1); combined.run(); });
        next.setOnAction(e -> { page[0]++; combined.run(); });
        go.setOnAction(e -> {
            try {
                page[0] = Math.max(0, Integer.parseInt(jump.getText().trim()) - 1);
                combined.run();
            } catch (NumberFormatException ex) {
                ToastCenter.show("请输入有效页码。");
            }
        });
        sizes.valueProperty().addListener((observable, old, value) -> {
            if (value != null) { pageSize[0] = value; page[0] = 0; combined.run(); }
        });
        clear.setOnAction(e -> {
            partyFilter.getSelectionModel().select(null);
            typeFilter.getSelectionModel().select("全部");
            statusFilter.getSelectionModel().select("全部");
            from.setValue(null); to.setValue(null); page[0] = 0; combined.run();
        });
        updatePage.run();
        HBox dateRange = new HBox(6, from, new Label("至"), to);
        FlowPane filters = new FlowPane(8, 8, new Label("往来单位"), partyFilter,
                new Label("类型"), typeFilter, new Label("状态"), statusFilter,
                new Label("日期"), dateRange, query, clear);
        FlowPane actions = new FlowPane(8, 8, detail, reverse);
        FlowPane pager = new FlowPane(8, 8, previous, next, pageLabel, new Label("页码"),
                jump, go, new Label("每页"), sizes);
        VBox box = new VBox(8, filters, actions, pager, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("退款单", box);
    }

    private Tab qualityTab(List<Party> parties) {
        TableView<TradeQualityRepository.Quality> table = new TableView<>();
        Map<Long, Party> partiesById = new HashMap<>();
        for (Party party : parties) partiesById.put(party.id(), party);
        Map<Long, Sku> skus = new HashMap<>();
        for (Sku sku : trade.masterData().listSkus()) skus.put(sku.id(), sku);
        Map<Long, Warehouse> warehouses = new HashMap<>();
        for (Warehouse warehouse : trade.masterData().listWarehouses()) {
            warehouses.put(warehouse.id(), warehouse);
        }
        Map<Long, String> operators = operatorNames();
        table.getColumns().add(column("退货单号", TradeQualityRepository.Quality::returnDocumentNo));
        table.getColumns().add(column("来源单据", TradeQualityRepository.Quality::sourceDocumentNo));
        table.getColumns().add(column("客户", q -> nameOf(partiesById.get(q.partyId()))));
        table.getColumns().add(column("商品", q -> skus.containsKey(q.skuId()) ? skus.get(q.skuId()).skuCode() : Long.toString(q.skuId())));
        table.getColumns().add(column("数量", q -> qty(q.quantityScaled())));
        table.getColumns().add(column("状态", q -> qualityStatusLabel(q.status())));
        table.getColumns().add(column("当前仓", q -> warehouseLabel(warehouses.get(q.currentWarehouseId()))));
        table.getColumns().add(column("质检人", q -> q.inspectedBy() == null ? ""
                : operators.getOrDefault(q.inspectedBy(), Long.toString(q.inspectedBy()))));
        table.getColumns().add(column("质检时间", q -> q.inspectedAt() == null ? ""
                : q.inspectedAt().toString()));
        prepare(table, "暂无质量记录。销售退货过账后生成。");
        table.setPrefHeight(390);
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "全部", "PENDING_INSPECTION", "SALEABLE", "DAMAGED", "UNSALEABLE",
                "CANCELLED"));
        statusFilter.setConverter(new StringConverter<>() {
            @Override public String toString(String value) {
                return value == null || "全部".equals(value) ? "全部状态"
                        : qualityStatusLabel(value);
            }
            @Override public String fromString(String value) { return null; }
        });
        statusFilter.getSelectionModel().select("全部");
        ComboBox<Party> partyFilter = new ComboBox<>();
        partyFilter.setConverter(new StringConverter<>() {
            @Override public String toString(Party value) {
                return value == null ? "全部客户" : value.code() + " " + value.name();
            }
            @Override public Party fromString(String value) { return null; }
        });
        List<Party> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(parties.stream().filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("CUSTOMER"))
                .toList());
        partyFilter.getItems().setAll(choices);
        partyFilter.getSelectionModel().select(null);
        DatePicker from = new DatePicker();
        DatePicker to = new DatePicker();
        int[] page = {0};
        int[] pageSize = {PAGE_SIZE};
        Runnable refresh = () -> {
            Long op = operatorId();
            if (op == null) { table.getItems().clear(); return; }
            String status = statusFilter.getValue();
            Party party = partyFilter.getValue();
            long total = trade.qualityService().count(op,
                    "全部".equals(status) ? null : status, party == null ? null : party.id(),
                    from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            if (page[0] >= pages) page[0] = pages - 1;
            if (page[0] < 0) page[0] = 0;
            table.setItems(FXCollections.observableArrayList(trade.qualityService().search(op,
                    "全部".equals(status) ? null : status, party == null ? null : party.id(),
                    from.getValue(), to.getValue(), page[0] * pageSize[0], pageSize[0])));
        };
        refresh.run();
        Button pass = primary("质检通过", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.inspectQuality(trade, identity, selected,
                    TradeQualityService.Result.SALEABLE, this::reload);
        });
        Button damaged = button("标记破损", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.inspectQuality(trade, identity, selected,
                    TradeQualityService.Result.DAMAGED, this::reload);
        });
        Button unsaleable = button("标记不可售", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.inspectQuality(trade, identity, selected,
                    TradeQualityService.Result.UNSALEABLE, this::reload);
        });
        Button qualityScrap = button("质量报损", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.newQualityScrap(trade, identity, selected, this::reload);
        });
        Button detail = button("详情", e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            TradeActionDialogs.qualityDetail(trade, identity, selected);
        });
        Runnable updateQualityActions = () -> {
            var selected = table.getSelectionModel().getSelectedItem();
            boolean pending = selected != null
                    && "PENDING_INSPECTION".equals(selected.status());
            pass.setDisable(!pending);
            damaged.setDisable(!pending);
            unsaleable.setDisable(!pending);
            qualityScrap.setDisable(selected == null
                    || !("DAMAGED".equals(selected.status())
                        || "UNSALEABLE".equals(selected.status())));
            detail.setDisable(selected == null);
        };
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, old, value) -> updateQualityActions.run());
        updateQualityActions.run();
        Button query = primary("查询", e -> { page[0] = 0; refresh.run(); });
        Button previous = button("上一页", e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = button("下一页", e -> { page[0]++; refresh.run(); });
        TextField jump = new TextField(); jump.getStyleClass().add("page-jump");
        jump.setPrefWidth(56); jump.setPromptText("页码");
        Button go = button("跳转", e -> { });
        ComboBox<Integer> sizes = new ComboBox<>(FXCollections.observableArrayList(20, 50, 100));
        sizes.getStyleClass().add("page-size");
        sizes.getSelectionModel().select(Integer.valueOf(pageSize[0]));
        Button clear = button("清空筛选", e -> { });
        Label pageLabel = new Label();
        Runnable updatePage = () -> {
            Long op = operatorId();
            String status = statusFilter.getValue();
            Party party = partyFilter.getValue();
            long total = op == null ? 0 : trade.qualityService().count(op,
                    "全部".equals(status) ? null : status, party == null ? null : party.id(),
                    from.getValue(), to.getValue());
            int pages = Math.max(1, (int) ((total + pageSize[0] - 1) / pageSize[0]));
            pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 " + total + " 条");
            previous.setDisable(page[0] <= 0);
            next.setDisable(page[0] >= pages - 1);
        };
        Runnable combined = () -> { refresh.run(); updatePage.run(); };
        query.setOnAction(e -> { page[0] = 0; combined.run(); });
        previous.setOnAction(e -> { page[0] = Math.max(0, page[0] - 1); combined.run(); });
        next.setOnAction(e -> { page[0]++; combined.run(); });
        go.setOnAction(e -> {
            try {
                page[0] = Math.max(0, Integer.parseInt(jump.getText().trim()) - 1);
                combined.run();
            } catch (NumberFormatException ex) {
                ToastCenter.show("请输入有效页码。");
            }
        });
        sizes.valueProperty().addListener((observable, old, value) -> {
            if (value != null) { pageSize[0] = value; page[0] = 0; combined.run(); }
        });
        clear.setOnAction(e -> {
            partyFilter.getSelectionModel().select(null);
            statusFilter.getSelectionModel().select("全部");
            from.setValue(null); to.setValue(null); page[0] = 0; combined.run();
        });
        updatePage.run();
        HBox dateRange = new HBox(6, from, new Label("至"), to);
        FlowPane filters = new FlowPane(8, 8, new Label("客户"), partyFilter,
                new Label("状态"), statusFilter, new Label("日期"), dateRange, query, clear);
        FlowPane actions = new FlowPane(8, 8, pass, damaged, unsaleable, qualityScrap, detail);
        FlowPane pager = new FlowPane(8, 8, previous, next, pageLabel, new Label("页码"),
                jump, go, new Label("每页"), sizes);
        VBox box = new VBox(8, filters, actions, pager, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("质量处置", box);
    }

    private Tab fundAccountTab(List<FundAccount> accounts) {
        TableView<FundAccount> table = new TableView<>();
        table.getColumns().add(column("编码", FundAccount::code));
        table.getColumns().add(column("名称", FundAccount::name));
        table.getColumns().add(column("类型", FundAccount::accountType));
        table.getColumns().add(column("币种", FundAccount::currency));
        table.getColumns().add(column("净额", a -> money(trade.workbenchReadService().fundNet(a.id()))));
        table.getColumns().add(column("状态", a -> statusLabel(a.status())));
        table.setItems(FXCollections.observableArrayList(accounts));
        prepare(table, "暂无资金账户。");
        Button create = primary("新增资金账户", e -> TradeActionDialogs.newFundAccount(
                trade, identity, this::reload));
        VBox box = new VBox(8, new Label("资金账户净额来自收款/付款/退款/转账/冲正流水合计。"),
                new HBox(8, create), table);
        VBox.setVgrow(table, Priority.ALWAYS);
        return new Tab("资金账户", box);
    }

    private void refreshFund(List<Party> parties) {
        // 收款/核销会同时改变应收余额、资金净额与顶部统计，必须刷新整个工作台，
        // 不能只替换“往来资金”页签内容而留下过期的统计卡片。
        reload();
    }

    private String fundTypeLabel(String type) {
        return switch (type) {
            case "CUSTOMER_RECEIPT" -> "客户收款";
            case "SUPPLIER_PAYMENT" -> "供应商付款";
            case "INTERNAL_TRANSFER" -> "内部转账";
            case "REFUND" -> "退款";
            case "REFUND_PAYMENT" -> "合并退款";
            case "REFUND_PAYMENT_REVERSAL" -> "退款单冲正";
            case "REVERSAL" -> "资金冲正";
            default -> type;
        };
    }

    private String arStatusLabel(String status) {
        return switch (status) {
            case "OPEN" -> "未收";
            case "PARTIAL" -> "部分收款";
            case "CLOSED" -> "已结清";
            case "VOID" -> "已作废";
            default -> status;
        };
    }

    private String refundStatusLabel(String status) {
        return switch (status) {
            case "PENDING" -> "待退款";
            case "PARTIAL" -> "部分退款";
            case "POSTED" -> "已退款";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    private String qualityStatusLabel(String status) {
        return switch (status) {
            case "PENDING_INSPECTION" -> "待检";
            case "SALEABLE" -> "可售";
            case "DAMAGED" -> "破损";
            case "UNSALEABLE" -> "不可售";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    private String paymentStatusLabel(String status) {
        return switch (status) {
            case "OPEN" -> "未核销";
            case "PARTIAL" -> "部分核销";
            case "ALLOCATED" -> "已核销";
            case "VOID" -> "已作废";
            default -> status;
        };
    }

    private List<Party> customerChoices(List<Party> parties) {
        List<Party> result = new ArrayList<>();
        result.add(null);
        result.addAll(parties.stream()
                .filter(p -> "ACTIVE".equals(p.status()))
                .filter(p -> trade.masterData().partyRoles(p.id()).contains("CUSTOMER"))
                .toList());
        return result;
    }

    private VBox accounting() {
        List<TradeVoucherRepository.Voucher> vouchers = trade.workbenchReadService().postedVouchers(50);
        List<Row> rows = new ArrayList<>();
        for (TradeVoucherRepository.Voucher v : vouchers) {
            rows.add(new Row(v.voucherNo(), v.voucherDate().toString(), v.periodKey(),
                    money(v.totalDebitMinor()), money(v.totalCreditMinor()), v.status()));
        }
        Label t = new Label("已过账凭证（最近 50 张）");
        t.getStyleClass().add("section-title");
        VBox voucherCard = new VBox(10, t, table(rows, "凭证号", "日期", "期间", "借方", "贷方", "状态"));
        voucherCard.getStyleClass().add("card");
        VBox aging = agingCard();
        aging.getStyleClass().add("card");
        VBox profit = grossProfitCard();
        profit.getStyleClass().add("card");
        return new VBox(14, voucherCard, aging, profit);
    }

    /** D-08=A/D-09=A/D-10=A 毛利与库存周转卡：显式期间、只读、经正式服务。 */
    private VBox grossProfitCard() {
        DatePicker gpFrom = new DatePicker(LocalDate.now().withDayOfMonth(1));
        gpFrom.setId("gpFrom");
        DatePicker gpTo = new DatePicker(LocalDate.now());
        gpTo.setId("gpTo");
        Button refresh = new Button("刷新毛利");
        refresh.setId("gpRefresh");
        Label summary = new Label();
        summary.setId("gpSummary");
        summary.setWrapText(true);
        Runnable load = () -> {
            Long operator = operatorId();
            if (operator == null) {
                return;
            }
            try {
                var report = trade.grossProfitService().report(operator,
                        gpFrom.getValue(), gpTo.getValue());
                summary.setText("D-09=A 净销售 " + money(report.netSalesMinor())
                        + "，退货 " + money(report.returnsMinor())
                        + "，销售成本 " + money(report.salesCostMinor())
                        + "，毛利 " + money(report.grossProfitMinor())
                        + "；D-10=A 期初库存 " + money(report.inventoryOpeningMinor())
                        + "，期末库存 " + money(report.inventoryClosingMinor())
                        + "，平均库存 " + report.averageInventory().toPlainString()
                        + (report.turnoverDefined()
                                ? "，周转率 " + report.turnover().toPlainString()
                                + "，周转天数 " + report.daysPerTurn().toPlainString() + " 天。"
                                : "，周转率未定义（平均库存为 0）。"));
            } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
                summary.setText("当前身份没有往来浏览权限，毛利与周转不可见。");
            } catch (RuntimeException failure) {
                summary.setText("毛利读取失败：" + rootMessage(failure));
            }
        };
        refresh.setOnAction(event -> load.run());
        load.run();
        Label title = new Label("D-08=A/D-09=A/D-10=A 毛利与库存周转（显式期间）");
        title.getStyleClass().add("section-title");
        return new VBox(10, title, new HBox(10, new Label("期间"), gpFrom, gpTo, refresh),
                summary);
    }

    /** D-11=B 双口径应收账龄卡：开票账龄 + 到期逾期；只读，经正式服务与 BROWSE 授权。 */
    private VBox agingCard() {
        DatePicker cutoff = new DatePicker(LocalDate.now());
        cutoff.setId("agingCutoff");
        Button refresh = new Button("刷新账龄");
        refresh.setId("agingRefresh");
        Button export = new Button("导出 CSV");
        export.setId("agingExport");
        export.setOnAction(event -> {
            Long currentOperator = operatorId();
            if (currentOperator == null) {
                return;
            }
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle("导出双口径应收账龄");
            chooser.setInitialFileName("receivable-aging-" + cutoff.getValue() + ".csv");
            chooser.getExtensionFilters().add(
                    new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
            java.io.File target = chooser.showSaveDialog(
                    refresh.getScene() == null ? null : refresh.getScene().getWindow());
            if (target == null) {
                return;
            }
            try {
                String csv = trade.receivableAgingService().exportCsv(currentOperator,
                        cutoff.getValue());
                java.nio.file.Files.writeString(target.toPath(), csv,
                        java.nio.charset.StandardCharsets.UTF_8);
                ToastCenter.show("已导出双口径应收账龄 CSV。");
            } catch (RuntimeException | java.io.IOException ex) {
                ToastCenter.show("导出失败：" + ex.getMessage());
            }
        });
        TableView<Row> invoiceTable = table(new ArrayList<>(), "账龄桶", "金额", "笔数");
        invoiceTable.setId("agingInvoiceTable");
        invoiceTable.setPrefHeight(230);
        TableView<Row> overdueTable = table(new ArrayList<>(), "逾期桶", "金额", "笔数");
        overdueTable.setId("agingOverdueTable");
        overdueTable.setPrefHeight(320);
        Label summary = new Label();
        summary.setId("agingSummary");
        summary.setWrapText(true);
        Runnable load = () -> {
            Long operator = operatorId();
            if (operator == null) {
                return;
            }
            try {
                var report = trade.receivableAgingService().dualAging(operator, cutoff.getValue());
                List<Row> invoice = new ArrayList<>();
                for (TradeReceivableAgingService.AgingRow row : report.invoiceAging().rows()) {
                    invoice.add(new Row(row.label(), money(row.amountMinor()),
                            Integer.toString(row.count())));
                }
                List<Row> overdue = new ArrayList<>();
                for (TradeReceivableAgingService.AgingRow row : report.overdueAging().rows()) {
                    overdue.add(new Row(row.label(), money(row.amountMinor()),
                            Integer.toString(row.count())));
                }
                invoiceTable.getItems().setAll(invoice);
                overdueTable.getItems().setAll(overdue);
                summary.setText("截至 " + cutoff.getValue() + "：未结 "
                        + money(report.totalRemainingMinor()) + "，"
                        + report.invoiceAging().openItems() + " 笔；缺到期日 "
                        + report.overdueAging().missingDueDate()
                        + " 笔（单列「无到期日」，不推断，不自动坏账）。");
            } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
                invoiceTable.getItems().clear();
                overdueTable.getItems().clear();
                summary.setText("当前身份没有往来浏览权限，账龄不可见。");
            } catch (RuntimeException failure) {
                summary.setText("账龄读取失败：" + rootMessage(failure));
            }
        };
        refresh.setOnAction(event -> load.run());
        load.run();
        Label title = new Label("D-11=B 双口径应收账龄（开票口径 + 到期逾期）");
        title.getStyleClass().add("section-title");
        return new VBox(10, title, new HBox(10, new Label("截止日"), cutoff, refresh, export),
                summary, new Label("开票账龄"), invoiceTable,
                new Label("到期逾期"), overdueTable);
    }

    // =====================================================================
    // 工具
    // =====================================================================

    private Long operatorId() {
        try {
            TradeOperator operator = identity.currentOperator();
            return operator.id();
        } catch (TradeAccessDeniedException denied) {
            return null;
        } catch (RuntimeException other) {
            return null;
        }
    }

    private String identityDescription() {
        Long id = operatorId();
        if (id == null) {
            return "未绑定商贸身份（只读）";
        }
        return operatorNames().getOrDefault(id, Long.toString(id));
    }

    private Map<Long, String> operatorNames() {
        Map<Long, String> map = new LinkedHashMap<>();
        if (trade == null) return map;
        trade.operators().listAll().forEach(op -> map.put(op.id(), op.name()));
        return map;
    }

    private static <T> TableColumn<T, String> column(String title, Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(value.apply(data.getValue())));
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty || item == null || item.isBlank() ? null : new Tooltip(item));
            }
        });
        return column;
    }

    private static <T> TableColumn<T, String> moneyColumn(String title,
                                                          Function<T, String> value) {
        TableColumn<T, String> column = column(title, value);
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
        return column;
    }

    private static Label title(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    private static GridPane infoGrid(String[][] fields) {
        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(6);
        for (int i = 0; i < fields.length; i++) {
            Label key = new Label(fields[i][0]);
            key.setStyle("-fx-font-weight: bold;");
            Label value = new Label(fields[i][1]);
            value.setWrapText(true);
            grid.add(key, 0, i);
            grid.add(value, 1, i);
        }
        return grid;
    }

    private static <T> void prepare(TableView<T> table, String placeholder) {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(300);
        table.setPlaceholder(new Label(placeholder));
    }

    private Button primary(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("primary-button");
        button.setOnAction(action);
        return button;
    }

    private Button button(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.setOnAction(action);
        return button;
    }

    @SuppressWarnings("unchecked")
    private TableView<Row> table(List<Row> rows, String... headers) {
        TableView<Row> table = new TableView<>(FXCollections.observableArrayList(rows));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(360);
        table.setPlaceholder(new Label("暂无数据"));
        for (int i = 0; i < headers.length; i++) {
            final int index = i;
            TableColumn<Row, String> column = new TableColumn<>(headers[i]);
            column.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().get(index)));
            table.getColumns().add(column);
        }
        return table;
    }

    private boolean goodsMatches(Goods g) {
        return contains(g.code(), goodsSearch) || contains(g.name(), goodsSearch);
    }

    private boolean skuMatches(Sku s, Goods g) {
        return contains(s.skuCode(), skuSearch) || contains(s.spec(), skuSearch)
                || (g != null && (contains(g.code(), skuSearch) || contains(g.name(), skuSearch)));
    }

    private boolean partyMatches(Party p, String roles) {
        return contains(p.code(), partySearch) || contains(p.name(), partySearch)
                || contains(p.phone(), partySearch) || contains(roles, partySearch);
    }

    private boolean warehouseMatches(Warehouse w) {
        return contains(w.code(), warehouseSearch) || contains(w.name(), warehouseSearch)
                || contains(w.address(), warehouseSearch);
    }

    private boolean unitMatches(Unit u) {
        return contains(u.code(), unitSearch) || contains(u.name(), unitSearch);
    }

    private String nameOf(Party party) {
        return party == null ? "" : party.code() + " " + party.name();
    }

    private static boolean contains(String value, String needle) {
        return needle == null || needle.isBlank()
                || (value != null && value.toLowerCase(java.util.Locale.ROOT)
                        .contains(needle.strip().toLowerCase(java.util.Locale.ROOT)));
    }

    private String skuLabel(Sku sku, Goods goods) {
        if (sku == null) return "";
        String goodsLabel = goods == null ? "" : goods.code() + " " + goods.name() + " / ";
        return goodsLabel + sku.skuCode();
    }

    private String warehouseLabel(Warehouse warehouse) {
        return warehouse == null ? "" : warehouse.code() + " " + warehouse.name();
    }

    private String orderNoForDocument(long documentId) {
        return TradeActionDialogs.orderNoForDocument(trade, documentId);
    }

    private String documentNo(long documentId) {
        return TradeActionDialogs.documentNo(trade, documentId);
    }

    private String money(long minor) {
        return Money.ofMinor(minor).format();
    }

    private String price(long scaled) {
        return UnitPrice.ofScaled(scaled).toDecimal().stripTrailingZeros().toPlainString();
    }

    private String qty(long scaled) {
        return Quantity.ofScaled(scaled).toDecimal().stripTrailingZeros().toPlainString();
    }

    private String percent(int basisPoints) {
        int whole = basisPoints / 100;
        int fraction = basisPoints % 100;
        if (fraction == 0) {
            return Integer.toString(whole);
        }
        String text = fraction < 10 ? "0" + fraction : Integer.toString(fraction);
        while (text.endsWith("0")) {
            text = text.substring(0, text.length() - 1);
        }
        return whole + "." + text;
    }

    private String algorithmLabel(String algorithm) {
        return switch (algorithm) {
            case "MOVING_AVERAGE" -> "移动平均";
            case "FIFO" -> "先进先出";
            default -> algorithm;
        };
    }

    private String entryStatusLabel(String status) {
        return switch (status) {
            case "READY" -> "已生成";
            case "REVERSED" -> "已反做";
            default -> status;
        };
    }

    private String payableStatusLabel(String status) {
        return switch (status) {
            case "OPEN" -> "未付款";
            case "PARTIAL" -> "部分付款";
            case "CLOSED" -> "已结清";
            case "VOID" -> "已作废";
            default -> status;
        };
    }

    private String statusLabel(String status) {
        return switch (status) {
            case "ACTIVE" -> "启用";
            case "INACTIVE" -> "停用";
            case "DRAFT" -> "草稿";
            case "APPROVED" -> "已审核";
            case "PARTIAL" -> "部分履约";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            case "CLOSED" -> "已关闭";
            case "SUBMITTED" -> "已提交";
            case "POSTED" -> "已过账";
            case "VOIDED" -> "已作废";
            case "OPEN" -> "未付款";
            default -> status;
        };
    }

    /**
     * 敏感权限变更前先验证身份；用户取消验证时不继续保存，避免出现半套权限。
     *
     * <p>与账户编辑、导入确认等页面保持同一条路径：先弹 PIN 二次验证，
     * 验证成功后把新的 AccessContext 交回安全会话，再让 Service 执行写入。
     */
    private boolean ensureRecentVerification() {
        var services = AppContext.current().services();
        var current = services.securitySession().requireCurrent();
        if (!services.authenticationService().needsRecentVerification(current)) {
            return true;
        }
        var verified = com.billing.ui.security.MemberLoginDialog.reverify(window(), current);
        if (verified.isEmpty()) {
            return false;
        }
        services.securitySession().adoptReverified(verified.get());
        return true;
    }

    private Window window() {
        return tabs.getScene() == null ? null : tabs.getScene().getWindow();
    }

    private static String rootMessage(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private record Row(String... values) {
        String get(int index) {
            return index < values.length ? values[index] : "";
        }
    }
}

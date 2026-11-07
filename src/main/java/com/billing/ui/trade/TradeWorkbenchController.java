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
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeIdentityService;
import com.billing.trade.security.TradeOperator;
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
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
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
    @FXML private HBox statPane;
    @FXML private TabPane tabs;
    @FXML private Tab workbenchTab;
    @FXML private Tab masterTab;
    @FXML private Tab purchaseTab;
    @FXML private Tab approvalTab;
    @FXML private Tab receivingTab;
    @FXML private Tab salesTab;
    @FXML private Tab inventoryTab;
    @FXML private Tab fundTab;
    @FXML private Tab accountingTab;

    private TradeServices trade;
    private TradeIdentityService identity;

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
        refreshButton.setOnAction(event -> reload());
        bindButton.setOnAction(event -> bindCurrentIdentity());
    }

    @Override
    public void onShow() {
        reload();
    }

    private void reload() {
        try {
            ensureServices();
            render();
            statusLabel.setText("本地数据已刷新 · " + java.time.LocalDateTime.now().withNano(0)
                    + " · " + identityDescription());
        } catch (RuntimeException failure) {
            statusLabel.setText("商贸数据读取失败：" + rootMessage(failure));
            ToastCenter.show("商贸工作台：" + rootMessage(failure));
        }
    }

    private void ensureServices() {
        if (trade == null) {
            trade = TradeServices.create(AppContext.current().database());
            identity = new TradeIdentityService(trade.operators(), trade.authorization(),
                    AppContext.current().database().transactions(), trade.audit(),
                    AppContext.current().services().securitySession()::requireCurrent);
        }
    }

    private void render() {
        List<Goods> goods = trade.masterData().listGoods();
        List<Sku> skus = trade.masterData().listSkus();
        List<Party> parties = trade.masterData().listParties();
        List<Unit> units = trade.masterData().listUnits();
        List<Warehouse> warehouses = trade.masterData().listWarehouses();
        List<FundAccount> accounts = trade.masterData().fundAccounts();
        List<TradeOrderRepository.Order> orders = trade.orders().listRecent(200);
        long stockQty = trade.stock().balances().stream().mapToLong(b -> b.quantityScaled()).sum();
        long ar = trade.settlements().sumOpenReceivableBalance();
        long ap = trade.payables().sumOpenPayableBalance();

        boolean bound = operatorId() != null;
        bindButton.setText(bound ? "商贸身份已绑定" : "绑定当前身份");
        bindButton.setDisable(bound);

        renderStats(goods.size(), parties.size(), orders.stream()
                        .filter(o -> "PURCHASE".equals(o.orderType())).count(),
                orders.stream().filter(o -> "SALES".equals(o.orderType())).count(),
                stockQty, ar, ap);
        workbenchTab.setContent(workbench(orders, parties));
        masterTab.setContent(masterView(goods, skus, parties, units, warehouses));
        purchaseTab.setContent(purchaseView(parties));
        approvalTab.setContent(approvalView(parties));
        receivingTab.setContent(receivingView(parties));
        salesTab.setContent(orderReadOnlyView(orders.stream()
                .filter(o -> "SALES".equals(o.orderType())).toList(), parties));
        inventoryTab.setContent(inventoryView(goods, skus, parties, warehouses));
        fundTab.setContent(fundView(accounts, ar, ap));
        accountingTab.setContent(accounting());
    }

    private void renderStats(long goods, long parties, long purchases, long sales,
                             long stockQty, long ar, long ap) {
        statPane.getChildren().setAll(
                stat("商品", Long.toString(goods), "SKU 主数据"),
                stat("往来单位", Long.toString(parties), "客户 + 供应商"),
                stat("采购订单", Long.toString(purchases), "最近 200 张"),
                stat("销售订单", Long.toString(sales), "最近 200 张"),
                stat("库存数量", qty(stockQty), "全部仓库合计"),
                stat("应收余额", money(ar), "未核销"),
                stat("应付余额", money(ap), "未核销"));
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
        Label t = new Label(title); t.getStyleClass().add("card-label");
        Label v = new Label(value); v.getStyleClass().add("card-value");
        Label h = new Label(hint); h.getStyleClass().add("card-hint");
        VBox box = new VBox(4, t, v, h);
        box.getStyleClass().add("card");
        box.setMinWidth(120);
        HBox.setHgrow(box, Priority.ALWAYS);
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
        long total = trade.orders().countSearch("PURCHASE", no, party == null ? null : party.id(),
                "全部".equals(status) ? null : status, from, to, null, null);
        int pages = Math.max(1, (int) ((total + PAGE_SIZE - 1) / PAGE_SIZE));
        if (purchasePage >= pages) purchasePage = pages - 1;
        if (purchasePage < 0) purchasePage = 0;
        List<TradeOrderRepository.Order> orders = trade.orders().search("PURCHASE", no,
                party == null ? null : party.id(), "全部".equals(status) ? null : status,
                from, to, null, null, purchasePage * PAGE_SIZE, PAGE_SIZE);
        TableView<TradeOrderRepository.Order> table = orderTable(orders, allParties, true);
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

    private VBox approvalView(List<Party> parties) {
        List<TradeOrderRepository.Order> pending = trade.orders().pendingApproval("PURCHASE");
        TableView<TradeOrderRepository.Order> table = orderTable(pending, parties, false);
        Map<Long, String> operatorNames = operatorNames();
        table.getColumns().add(column("提交时间", o -> o.submittedAt() == null ? "" : o.submittedAt()));
        Button detail = button("查看详情", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择待审核订单。"); return; }
            TradeActionDialogs.orderDetail(trade, selected);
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

    private VBox receivingView(List<Party> parties) {
        List<TradeOrderRepository.Order> approved = trade.orders().search("PURCHASE", null,
                null, "APPROVED", null, null, null, null, 0, 200);
        List<TradeOrderRepository.Order> partial = trade.orders().search("PURCHASE", null,
                null, "PARTIAL", null, null, null, null, 0, 200);
        Map<Long, TradeOrderRepository.Order> distinct = new LinkedHashMap<>();
        approved.forEach(o -> distinct.put(o.id(), o));
        partial.forEach(o -> distinct.put(o.id(), o));
        List<TradeOrderRepository.Order> rows = new ArrayList<>(distinct.values());
        rows.sort((a, b) -> {
            int byDate = b.orderDate().compareTo(a.orderDate());
            return byDate != 0 ? byDate : Long.compare(b.id(), a.id());
        });
        TableView<TradeOrderRepository.Order> table = orderTable(rows, parties, true);
        table.getColumns().add(column("明细行数", o -> Integer.toString(
                trade.orderService().lines(o.id()).size())));
        Button detail = button("查看详情", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择采购订单。"); return; }
            TradeActionDialogs.orderDetail(trade, selected);
        });
        Button receive = primary("分批入库", e -> {
            TradeOrderRepository.Order selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择采购订单。"); return; }
            TradeActionDialogs.receive(trade, identity, selected, this::reload);
        });
        Label hint = new Label("只列出已审核或部分履约的采购订单；每次入库生成独立入库单，"
                + "过账后库存、成本与应付同步更新。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(10, hint, new HBox(8, detail, receive), table);
        box.getStyleClass().add("card");
        return box;
    }

    private VBox orderReadOnlyView(List<TradeOrderRepository.Order> orders, List<Party> parties) {
        TableView<TradeOrderRepository.Order> table = orderTable(orders, parties, true);
        Label hint = new Label("销售订单在本轮只读展示；销售出库、收款与退款不在 P4-R1-CLOSURE-R2 范围内。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(10, hint, table);
        box.getStyleClass().add("card");
        return box;
    }

    private TableView<TradeOrderRepository.Order> orderTable(List<TradeOrderRepository.Order> orders,
                                                              List<Party> parties,
                                                              boolean includeAmount) {
        Map<Long, Party> partyMap = new HashMap<>();
        for (Party p : parties) partyMap.put(p.id(), p);
        Map<Long, String> operators = operatorNames();
        TableView<TradeOrderRepository.Order> table = new TableView<>(
                FXCollections.observableArrayList(orders));
        table.getColumns().add(column("单号", TradeOrderRepository.Order::orderNo));
        table.getColumns().add(column("日期", o -> o.orderDate().toString()));
        table.getColumns().add(column("供应商", o -> {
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
        TabPane pane = new TabPane(stockTab(skuMap, goodsMap, warehouseMap),
                costTab(skuMap, goodsMap, warehouseMap), payableTab(partyMap));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.setPrefHeight(600);
        VBox box = new VBox(8, new Label("库存、成本与应付均由采购入库过账事务生成；本页只读。"),
                pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return box;
    }

    private Tab stockTab(Map<Long, Sku> skus, Map<Long, Goods> goods,
                         Map<Long, Warehouse> warehouses) {
        TableView<TradeStockRepository.StockBalance> balances = new TableView<>();
        balances.getColumns().add(column("SKU", b -> skuLabel(skus.get(b.skuId()),
                goods.get(skus.get(b.skuId()) == null ? -1 : skus.get(b.skuId()).goodsId()))));
        balances.getColumns().add(column("仓库", b -> warehouseLabel(warehouses.get(b.warehouseId()))));
        balances.getColumns().add(column("当前库存", b -> qty(b.quantityScaled())));
        balances.getColumns().add(column("累计入库", b -> qty(
                trade.stock().totalInbound(b.skuId(), b.warehouseId()))));
        balances.setItems(FXCollections.observableArrayList(trade.stock().balances()));
        prepare(balances, "暂无库存余额。");

        TableView<TradeStockRepository.LedgerRow> ledger = new TableView<>();
        ledger.getColumns().add(column("单据号", TradeStockRepository.LedgerRow::documentNo));
        ledger.getColumns().add(column("日期", TradeStockRepository.LedgerRow::documentDate));
        ledger.getColumns().add(column("方向", r -> "IN".equals(r.direction()) ? "入库" : "出库"));
        ledger.getColumns().add(column("数量", r -> qty(r.quantityScaled())));
        ledger.getColumns().add(column("来源采购单", r -> r.orderNo() == null ? "" : r.orderNo()));
        prepare(ledger, "选择库存行查看流水。");
        balances.getSelectionModel().selectedItemProperty().addListener((observable, old, value) -> {
            ledger.getItems().setAll(value == null ? List.of()
                    : trade.stock().ledger(value.skuId(), value.warehouseId(), 50));
        });
        if (!balances.getItems().isEmpty()) {
            balances.getSelectionModel().selectFirst();
        }
        Label hint = new Label("当前库存必须等于库存流水净额；累计入库来自同一 SKU×仓库流水。");
        hint.getStyleClass().add("page-body");
        VBox box = new VBox(8, hint, balances, new Label("库存流水（最近 50 条）"), ledger);
        return new Tab("库存", box);
    }

    private Tab costTab(Map<Long, Sku> skus, Map<Long, Goods> goods,
                        Map<Long, Warehouse> warehouses) {
        TableView<TradeCostRepository.Pool> pools = new TableView<>();
        pools.getColumns().add(column("SKU", p -> skuLabel(skus.get(p.skuId()),
                goods.get(skus.get(p.skuId()) == null ? -1 : skus.get(p.skuId()).goodsId()))));
        pools.getColumns().add(column("仓库", p -> warehouseLabel(warehouses.get(p.warehouseId()))));
        pools.getColumns().add(column("成本方法", p -> algorithmLabel(p.algorithm())));
        pools.getColumns().add(column("成本数量", p -> qty(p.quantityScaled())));
        pools.getColumns().add(column("成本金额", p -> money(p.amountMinor())));
        pools.getColumns().add(column("单位成本", p -> p.quantityScaled() <= 0 ? ""
                : price(CostMath.unitCostScaled(p.amountMinor(), p.quantityScaled()))));
        pools.setItems(FXCollections.observableArrayList(trade.costService().poolList()));
        prepare(pools, "暂无成本池。");

        List<TradeCostRepository.Entry> entries = trade.costService().recentEntries(80);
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
        table.setItems(FXCollections.observableArrayList(trade.payables().listAll(200)));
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

    private VBox fundView(List<FundAccount> accounts, long ar, long ap) {
        return fund(accounts, ar, ap);
    }

    private VBox accounting() {
        List<TradeVoucherRepository.Voucher> vouchers = trade.voucherRepository()
                .findByStatus("POSTED", 50);
        List<Row> rows = new ArrayList<>();
        for (TradeVoucherRepository.Voucher v : vouchers) {
            rows.add(new Row(v.voucherNo(), v.voucherDate().toString(), v.periodKey(),
                    money(v.totalDebitMinor()), money(v.totalCreditMinor()), v.status()));
        }
        Label t = new Label("已过账凭证（最近 50 张）");
        t.getStyleClass().add("section-title");
        VBox box = new VBox(10, t, table(rows, "凭证号", "日期", "期间", "借方", "贷方", "状态"));
        box.getStyleClass().add("card");
        return box;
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
        return column;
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

    private String documentNo(long documentId) {
        return trade.documents().find(documentId)
                .map(com.billing.trade.domain.TradeDocument::documentNo)
                .orElse(Long.toString(documentId));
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

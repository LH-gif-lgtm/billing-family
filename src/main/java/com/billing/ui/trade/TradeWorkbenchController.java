package com.billing.ui.trade;

import com.billing.app.AppContext;
import com.billing.app.TradeServices;
import com.billing.domain.Money;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Unit;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeIdentityService;
import com.billing.ui.PageController;
import com.billing.ui.ToastCenter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.util.StringConverter;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * P4-1 商贸工作台：只读聚合真实商贸数据。
 *
 * <p>本页不执行库存、成本、往来或凭证写入；所有数字由商贸 Repository/Service 提供。
 * 写操作页面在 P4-2 之后分阶段接入，避免在未绑定操作员会话时伪造业务身份。
 */
public final class TradeWorkbenchController implements PageController {

    @FXML private Label statusLabel;
    @FXML private Button refreshButton;
    @FXML private Button bindButton;
    @FXML private HBox statPane;
    @FXML private TabPane tabs;
    @FXML private Tab workbenchTab;
    @FXML private Tab masterTab;
    @FXML private Tab purchaseTab;
    @FXML private Tab salesTab;
    @FXML private Tab inventoryTab;
    @FXML private Tab fundTab;
    @FXML private Tab accountingTab;

    private TradeServices trade;
    private TradeIdentityService identity;
    private boolean loadedOnce;

    @FXML
    private void initialize() {
        refreshButton.setOnAction(event -> reload());
        bindButton.setOnAction(event -> bindCurrentIdentity());
    }

    @Override
    public void onShow() {
        reload();
    }

    private void reload() {
        try {
            if (trade == null) {
                trade = TradeServices.create(AppContext.current().database());
                identity = new TradeIdentityService(trade.operators(), trade.authorization(),
                        AppContext.current().database().transactions(), trade.audit(),
                        AppContext.current().services().securitySession()::requireCurrent);
            }
            render();
            statusLabel.setText("本地数据已刷新 · " + java.time.LocalDateTime.now()
                    .withNano(0));
        } catch (RuntimeException failure) {
            statusLabel.setText("商贸数据读取失败：" + rootMessage(failure));
            ToastCenter.show("商贸工作台：" + rootMessage(failure));
        }
    }

    private void render() {
        List<Goods> goods = trade.masterData().listGoods();
        List<Party> parties = trade.masterData().listParties();
        List<Unit> units = trade.masterData().listUnits();
        List<TradeOrderRepository.Order> orders = trade.orders().listRecent(200);
        List<TradeOrderRepository.Order> purchases = orders.stream()
                .filter(o -> "PURCHASE".equals(o.orderType())).toList();
        List<TradeOrderRepository.Order> sales = orders.stream()
                .filter(o -> "SALES".equals(o.orderType())).toList();
        List<FundAccount> accounts = trade.masterData().fundAccounts();
        long stockQty = trade.stock().balances().stream().mapToLong(b -> b.quantityScaled()).sum();
        long ar = trade.settlements().sumOpenReceivableBalance();
        long ap = trade.payables().sumOpenPayableBalance();

        boolean bound;
        try {
            identity.currentOperator();
            bound = true;
            bindButton.setText("商贸身份已绑定");
        } catch (TradeAccessDeniedException denied) {
            bound = false;
            bindButton.setText("绑定当前身份");
        }
        bindButton.setDisable(bound);
        renderStats(goods.size(), parties.size(), purchases.size(), sales.size(),
                stockQty, ar, ap);
        workbenchTab.setContent(workbench(orders, goods, parties));
        masterTab.setContent(master(goods, parties, units));
        purchaseTab.setContent(ordersTable(purchases, "采购订单", goods, parties));
        salesTab.setContent(ordersTable(sales, "销售订单", goods, parties));
        inventoryTab.setContent(inventory(goods));
        fundTab.setContent(fund(accounts, ar, ap));
        accountingTab.setContent(accounting());
    }

    private void renderStats(int goods, int parties, int purchases, int sales,
                             long stockQty, long ar, long ap) {
        statPane.getChildren().setAll(
                stat("商品", Integer.toString(goods), "SKU 主数据"),
                stat("往来单位", Integer.toString(parties), "客户 + 供应商"),
                stat("采购订单", Integer.toString(purchases), "最近 200 张"),
                stat("销售订单", Integer.toString(sales), "最近 200 张"),
                stat("库存数量", qty(stockQty), "全部仓库合计"),
                stat("应收余额", money(ar), "未核销"),
                stat("应付余额", money(ap), "未核销"));
    }

    private void bindCurrentIdentity() {
        try {
            if (trade == null) {
                trade = TradeServices.create(AppContext.current().database());
                identity = new TradeIdentityService(trade.operators(), trade.authorization(),
                        AppContext.current().database().transactions(), trade.audit(),
                        AppContext.current().services().securitySession()::requireCurrent);
            }
            var context = AppContext.current().services().securitySession().requireCurrent();
            identity.bindCurrent("TRADE-" + context.identityId(),
                    "商贸用户 " + context.memberId(), true);
            ToastCenter.show("当前 Billing 身份已绑定为商贸管理员（测试/本地管理）。");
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

    private VBox workbench(List<TradeOrderRepository.Order> orders,
                           List<Goods> goods, List<Party> parties) {
        Map<Long, String> partyNames = new HashMap<>();
        for (Party p : parties) {
            partyNames.put(p.id(), p.name());
        }
        List<Row> rows = new ArrayList<>();
        for (TradeOrderRepository.Order o : orders) {
            rows.add(new Row(o.orderNo(), o.orderType(), o.orderDate().toString(),
                    partyNames.getOrDefault(o.partyId(), Long.toString(o.partyId())),
                    money(o.totalAmountMinor()), o.status()));
        }
        Label title = new Label("最近业务");
        title.getStyleClass().add("section-title");
        VBox box = new VBox(10, title, table(rows,
                "单号", "类型", "日期", "往来单位", "金额", "状态"));
        box.getStyleClass().add("card");
        return box;
    }

    private VBox master(List<Goods> goods, List<Party> parties, List<Unit> units) {
        List<Row> g = new ArrayList<>();
        Map<Long, String> unitNames = new HashMap<>();
        for (Unit u : units) {
            unitNames.put(u.id(), u.name());
        }
        for (Goods x : goods) {
            g.add(new Row(x.code(), x.name(), unitNames.getOrDefault(x.baseUnitId(), ""),
                    x.status()));
        }
        List<Row> p = new ArrayList<>();
        for (Party x : parties) {
            p.add(new Row(x.code(), x.name(), x.phone(), x.status()));
        }
        Label gt = new Label("商品");
        gt.getStyleClass().add("section-title");
        Button addGoods = new Button("新增商品");
        addGoods.getStyleClass().add("primary-button");
        addGoods.setOnAction(e -> TradeActionDialogs.newGoods(trade, identity, this::reload));
        Button addUnit = new Button("新增单位");
        addUnit.setOnAction(e -> TradeActionDialogs.newUnit(trade, identity, this::reload));
        VBox left = new VBox(8, gt, new HBox(8, addGoods, addUnit),
                table(g, "编码", "名称", "单位", "状态"));
        left.getStyleClass().add("card");
        HBox.setHgrow(left, Priority.ALWAYS);
        Label pt = new Label("往来单位");
        pt.getStyleClass().add("section-title");
        Button addParty = new Button("新增供应商/客户");
        addParty.getStyleClass().add("primary-button");
        addParty.setOnAction(e -> TradeActionDialogs.newParty(trade, identity, this::reload));
        Button addWarehouse = new Button("新增仓库");
        addWarehouse.setOnAction(e -> TradeActionDialogs.newWarehouse(trade, identity, this::reload));
        VBox right = new VBox(8, pt, new HBox(8, addParty, addWarehouse),
                table(p, "编码", "名称", "电话", "状态"));
        right.getStyleClass().add("card");
        HBox.setHgrow(right, Priority.ALWAYS);
        HBox row = new HBox(12, left, right);
        return new VBox(row);
    }

    private VBox ordersTable(List<TradeOrderRepository.Order> orders, String title,
                             List<Goods> goods, List<Party> parties) {
        Map<Long, String> partyNames = new HashMap<>();
        for (Party p : parties) {
            partyNames.put(p.id(), p.name());
        }
        List<Row> rows = new ArrayList<>();
        for (TradeOrderRepository.Order o : orders) {
            rows.add(new Row(o.orderNo(), o.orderDate().toString(),
                    partyNames.getOrDefault(o.partyId(), Long.toString(o.partyId())),
                    money(o.totalAmountMinor()), o.status()));
        }
        Label t = new Label(title);
        t.getStyleClass().add("section-title");
        HBox actions = new HBox(8);
        if ("采购订单".equals(title)) {
            Button create = new Button("新建采购订单");
            create.getStyleClass().add("primary-button");
            create.setOnAction(e -> TradeActionDialogs.newPurchase(trade, identity, this::reload));
            ComboBox<TradeOrderRepository.Order> picker = new ComboBox<>(
                    FXCollections.observableArrayList(orders));
            picker.setConverter(new StringConverter<>() {
                @Override public String toString(TradeOrderRepository.Order o) {
                    return o == null ? "" : o.orderNo() + " / " + o.status();
                }
                @Override public TradeOrderRepository.Order fromString(String s) { return null; }
            });
            picker.setPrefWidth(220);
            Button submit = new Button("提交");
            submit.setOnAction(e -> TradeActionDialogs.submit(trade, identity,
                    picker.getValue(), this::reload));
            Button approve = new Button("审核");
            approve.setOnAction(e -> TradeActionDialogs.approve(trade, identity,
                    picker.getValue(), this::reload));
            Button receive = new Button("入库");
            receive.setOnAction(e -> TradeActionDialogs.receive(trade, identity,
                    picker.getValue(), this::reload));
            actions.getChildren().addAll(create, picker, submit, approve, receive);
        }
        VBox box = new VBox(10, t, actions,
                table(rows, "单号", "日期", "往来单位", "金额", "状态"));
        box.getStyleClass().add("card");
        return box;
    }

    private VBox inventory(List<Goods> goods) {
        Map<Long, String> skuNames = new HashMap<>();
        for (Goods g : goods) {
            skuNames.put(g.id(), g.code() + " " + g.name());
        }
        List<Row> rows = new ArrayList<>();
        for (var b : trade.stock().balances()) {
            rows.add(new Row(skuNames.getOrDefault(b.skuId(), Long.toString(b.skuId())),
                    Long.toString(b.warehouseId()), qty(b.quantityScaled())));
        }
        Label t = new Label("库存余额");
        t.getStyleClass().add("section-title");
        VBox box = new VBox(10, t, table(rows, "商品", "仓库", "数量"));
        box.getStyleClass().add("card");
        return box;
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

    private String money(long minor) {
        return Money.ofMinor(minor).format();
    }

    private String qty(long scaled) {
        return Quantity.ofScaled(scaled).toDecimal().stripTrailingZeros().toPlainString();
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

package com.billing.integration.showcase;

import static com.billing.integration.contract.Contracts.*;
import static com.billing.integration.contract.ReportCatalog.metrics;
import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.synthetic.ReportWorkspace;
import com.billing.integration.bridge.IntegrationBridge;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import com.billing.uikit.Drawer;
import com.billing.uikit.Kit;
import com.billing.uikit.Kit.Column;
import com.billing.uikit.Kit.Record;
import com.billing.uikit.KitShowcase;
import com.billing.uikit.States;
import com.billing.uikit.Theme;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** R11 集成演示壳：8 个页面、10 类身份、四条闭环；只连接合成适配器。 */
public final class ShowcaseView extends BorderPane {
    private final SyntheticWorld world = new SyntheticWorld();
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, sessions);
    private final IntegrationBridge bridge = IntegrationBridge.synthetic(sessions, adapters);
    private final com.billing.integration.synthetic.ReportWorkspace reportWorkspace =
            new com.billing.integration.synthetic.ReportWorkspace(adapters.new ReportAdapter());
    private final VBox page = Kit.box(14, "kit-page");
    private final StackPane bodyHost = new StackPane();
    private final Drawer drawer = new Drawer(bodyHost);
    private final Label flowLog = Kit.wrap("尚未执行业务动作。", "muted", "small");
    private String section = "驾驶舱";
    private boolean dark;
    private double scale = 1.0;
    private String selectedReport = "sales-orders";

    public ShowcaseView() {
        getStyleClass().add("kit-root");
        sessions.switchTo(SyntheticSessions.identities().getFirst());
        setLeft(sidebar());
        setTop(header());
        bodyHost.getChildren().add(Kit.scroll(page));
        setCenter(bodyHost);
        Theme.apply(this, false, 1.0);
        show("驾驶舱");
    }

    private Node sidebar() {
        var links = Kit.box(5, "kit-nav");
        for (String name : List.of("驾驶舱", "采购", "销售", "库存", "资金", "凭证", "报表", "智能库存", "权限")) {
            var button = Kit.button(name, "nav-" + slug(name), "nav-item", () -> show(name));
            button.setMaxWidth(Double.MAX_VALUE);
            links.getChildren().add(button);
        }
        var aside = Kit.box(10, "kit-sidebar",
                Kit.row(9, Kit.text("◆", "brand-mark"), Kit.box(1, null,
                        Kit.text("Billing 集成演示", "brand-title"), Kit.text("R11 · 合成数据", "brand-sub"))),
                links, Kit.wrap("仅适配器合成数据 · 未连接正式账套", "muted", "small"));
        aside.setPrefWidth(220);
        return aside;
    }

    private Node header() {
        var identity = Kit.select("identity-select", List.of(SyntheticSessions.IDENTITY_NAMES));
        identity.setValue(sessions.current().displayName());
        identity.valueProperty().addListener((o, a, b) -> {
            for (var candidate : SyntheticSessions.identities()) {
                if (candidate.displayName().equals(b)) {
                    sessions.switchTo(candidate);
                    flowLog.setText("身份切换为：" + b);
                    refresh();
                    return;
                }
            }
        });
        var title = Kit.box(2, null, Kit.wrap("现代化集成准备", "page-title"),
                Kit.wrap("采购 / 销售 / 库存 / 资金 / 报表 / 智能库存 统一契约", "muted", "small"));
        var theme = Kit.button("深色", "showcase-theme", "secondary", null);
        theme.setOnAction(event -> {
            dark = !dark;
            theme.setText(dark ? "浅色" : "深色");
            com.billing.uikit.Theme.apply(this, dark, scale);
        });
        var scaleSelect = Kit.select("showcase-scale", List.of(100, 125, 150));
        scaleSelect.setValue(100);
        scaleSelect.valueProperty().addListener((o, a, b) -> {
            scale = (b == null ? 100 : b) / 100.0;
            com.billing.uikit.Theme.apply(this, dark, scale);
        });
        var header = Kit.row(12, title, Kit.stretch(), Kit.fieldLabel("字号", scaleSelect),
                Kit.fieldLabel("演示身份", identity), theme,
                Kit.button("刷新", "showcase-refresh", "secondary", this::refresh));
        header.getStyleClass().add("kit-header");
        return header;
    }

    private void show(String target) {
        section = target;
        String pageId = switch (target) {
            case "驾驶舱" -> "dashboard";
            case "报表" -> "reports";
            case "智能库存" -> "decisions";
            case "凭证" -> "vouchers";
            case "资金" -> "funds";
            default -> null;
        };
        if (pageId != null) {
            try {
                bridge.requirePage(pageId);
            } catch (com.billing.integration.contract.Contracts.AccessDeniedException error) {
                page.getChildren().setAll(com.billing.uikit.States.denied(error.getMessage(),
                        "错误代码：" + error.code()));
                return;
            }
        }
        refresh();
    }

    private void refresh() {
        page.getChildren().setAll(Kit.box(3, null, Kit.wrap(section + " · 集成演示", "page-title"),
                Kit.wrap("统一合成状态；不读取正式账本，不生成正式单据。", "muted", "small")));
        try {
            switch (section) {
                case "采购" -> purchasePage();
                case "销售" -> salesPage();
                case "库存" -> inventoryPage();
                case "资金" -> fundsPage();
                case "凭证" -> voucherPage();
                case "报表" -> reportPage();
                case "智能库存" -> decisionPage();
                case "权限" -> permissionPage();
                default -> dashboardPage();
            }
        } catch (AccessDeniedException error) {
            page.getChildren().add(States.denied(error.getMessage(), "错误代码：" + error.code()));
        }
        page.getChildren().add(flowLog);
        for (var item : getAllNodes(page)) {
            if (item instanceof Button button && button.getId() != null
                    && sessions.current().readOnly() && isWriteAction(button.getId())) {
                button.setDisable(true);
            }
        }
    }

    private boolean isWriteAction(String id) {
        return id.startsWith("po-") || id.startsWith("so-") || id.startsWith("ap-")
                || id.startsWith("ar-") || id.startsWith("transfer-") || id.startsWith("decision-plan");
    }

    private void dashboardPage() {
        var session = sessions.current();
        var purchase = adapters.new PurchaseAdapter().search(BusinessQuery.all());
        var sales = adapters.new SalesAdapter().search(BusinessQuery.all());
        var balances = adapters.new InventoryAdapter().balances(BusinessQuery.all());
        var account = adapters.new SettlementAdapter().account();
        var decision = adapters.new DecisionAdapter().snapshot(0.95, 30);
        page.getChildren().add(Kit.stats(
                Kit.stat("采购订单", purchase.total() + " 单", "当前身份可见"),
                Kit.stat("销售订单", sales.total() + " 单", "当前身份可见"),
                Kit.stat("库存行", balances.total() + " 行", "本仓范围"),
                Kit.stat("资金余额", Kit.money(account.balance()), "期初 + 流水"),
                Kit.stat("库存风险", decision.risks().size() + " 项", "契约简化口径")));
        page.getChildren().add(Kit.box(10, "panel", Kit.text("四条闭环", "section-title"),
                Kit.timeline(List.of("采购闭环", "销售闭环", "库存调拨闭环", "智能库存闭环"),
                        executeAllLoops ? 3 : 0),
                Kit.wrap(executeAllLoops ? "已完成四条闭环演示；数据留在当前会话。" : "点击下方按钮，按顺序执行四条闭环。", "muted"),
                Kit.flow(Kit.button("一键执行四条闭环", "run-all-loops", "primary", this::runAllLoops))));
        page.getChildren().add(Kit.box(10, "panel", Kit.text("指标口径登记", "section-title"),
                Kit.wrap("13 项指标已登记；未确认会计政策的项标记 NEEDS_POLICY_DECISION。", "muted"),
                Kit.flow(metrics().stream().map(metric -> Kit.badge(metric.title() + " · "
                        + (metric.status().equals("DEFINED") ? "已定义" : "待政策"),
                        metric.status().equals("DEFINED") ? "positive" : "warning")).toArray(Node[]::new))));
    }

    private boolean executeAllLoops;

    private void runAllLoops() {
        try {
            var steps = new ArrayList<String>();
            var purchaseOrder = world.orders().stream()
                    .filter(order -> order.purchase() && order.status() == SyntheticWorld.Status.REVIEW)
                    .findFirst().orElseThrow();
            world.approve(purchaseOrder.id());
            world.receive(purchaseOrder.id(), 0, 8);
            var payable = world.openItems().stream().filter(item -> !item.receivable()
                    && item.remaining().signum() > 0 && item.party().equals(purchaseOrder.party()))
                    .findFirst().orElse(null);
            if (payable != null) world.settle(payable.id(), BigDecimal.valueOf(1000));
            steps.add("采购：" + purchaseOrder.number() + " 审核→收货 8→应付已登记"
                    + (payable != null ? "→付款 1,000" : ""));
            var salesOrder = world.orders().stream()
                    .filter(order -> !order.purchase() && order.status() == SyntheticWorld.Status.REVIEW)
                    .findFirst().orElseThrow();
            world.approve(salesOrder.id());
            world.ship(salesOrder.id(), 0, 5);
            var receivable = world.openItems().stream().filter(item -> item.receivable()
                    && item.remaining().signum() > 0).findFirst().orElse(null);
            if (receivable != null) world.settle(receivable.id(), BigDecimal.valueOf(500));
            steps.add("销售：" + salesOrder.number() + " 审核→出库 5→应收已登记"
                    + (receivable != null ? "→收款 500" : ""));
            var transfer = world.transfer("SKU-01", 1, 2, 5);
            world.arrive(transfer.id(), 3);
            steps.add("库存：SKU-01 A→B 调拨 5，已到货 3，在途 2");
            var snapshot = adapters.new DecisionAdapter().snapshot(0.95, 30);
            steps.add("智能库存：输入 " + snapshot.inputs().size() + " 条，风险 " + snapshot.risks().size()
                    + " 项，补货建议 " + snapshot.suggestions().stream()
                    .filter(item -> item.suggestedQuantity() > 0).count() + " 项（未提交采购）");
            executeAllLoops = true;
            flowLog.setText(String.join("；", steps));
            flowLog.setId("flow-result");
            refresh();
            flowLog.setId("flow-result");
        } catch (RuntimeException error) {
            flowLog.setText("闭环执行失败：" + error.getMessage());
        }
    }

    private void purchasePage() {
        var session = sessions.current();
        var query = BusinessQuery.all();
        var orders = adapters.new PurchaseAdapter().search(query);
        var rows = orders.rows().stream().map(order -> new Record((Runnable) null, order.number(),
                order.party(), order.warehouseName(), order.status(), String.valueOf(order.planned()),
                Kit.money(order.amount()))).toList();
        page.getChildren().add(Kit.box(10, "panel", Kit.text("采购订单", "section-title"),
                Kit.stats(Kit.stat("可见采购单", orders.total() + " 单", "仓库范围 " + session.warehouses()),
                        Kit.stat("待审核", orders.rows().stream()
                                .filter(order -> order.status().equals("待审核")).count() + " 单", "可审核"),
                        Kit.stat("应付余额", Kit.money(sumOpen(false)), "合成往来")),
                table(rows, List.of(new Column("单号", 140), new Column("供应商", 140),
                        new Column("仓库", 110), new Column("状态", 90, "status"),
                        new Column("数量", 70, "num"), new Column("金额", 110, "num"))),
                Kit.flow(Kit.button("审核首张待审采购单", "po-approve", "primary", this::approvePurchase),
                        Kit.button("收货首张采购单 8 件", "po-receive", "secondary", this::receivePurchase),
                        Kit.button("支付首笔应付 1,000", "ap-pay", "secondary", this::payPayable)),
                statusLine("po-status")));
    }

    private void approvePurchase() {
        world.orders().stream().filter(order -> order.purchase()
                        && order.status() == SyntheticWorld.Status.REVIEW).findFirst()
                .ifPresentOrElse(order -> {
                    world.approve(order.id());
                    flowLog.setText("采购单 " + order.number() + " 已审核（合成演示）。");
                }, () -> flowLog.setText("没有待审核采购单。"));
        refresh();
    }

    private void receivePurchase() {
        world.orders().stream().filter(order -> order.purchase()
                        && (order.status() == SyntheticWorld.Status.APPROVED
                        || order.status() == SyntheticWorld.Status.PARTIAL)).findFirst()
                .ifPresentOrElse(order -> {
                    int quantity = Math.min(8, order.lines().getFirst().remaining());
                    if (quantity <= 0) { flowLog.setText("该采购单已收货完成。"); }
                    else {
                        world.receive(order.id(), 0, quantity);
                        flowLog.setText("采购单 " + order.number() + " 收货 " + quantity
                                + " 件；库存增加，应付同步登记。");
                    }
                }, () -> flowLog.setText("没有可收货的采购单。"));
        refresh();
    }

    private void payPayable() {
        world.openItems().stream().filter(item -> !item.receivable()
                        && item.remaining().compareTo(BigDecimal.valueOf(1000)) >= 0)
                .findFirst().ifPresentOrElse(item -> {
                    world.settle(item.id(), BigDecimal.valueOf(1000));
                    flowLog.setText("应付单 " + item.id() + " 付款 1,000，余额 "
                            + Kit.money(item.remaining()) + "。");
                }, () -> flowLog.setText("没有可支付的应付单据。"));
        refresh();
    }

    private void salesPage() {
        var session = sessions.current();
        var orders = adapters.new SalesAdapter().search(BusinessQuery.all());
        var rows = orders.rows().stream().map(order -> new Record((Runnable) null, order.number(),
                order.party(), order.warehouseName(), order.status(), String.valueOf(order.planned()),
                Kit.money(order.amount()))).toList();
        page.getChildren().add(Kit.box(10, "panel", Kit.text("销售订单", "section-title"),
                Kit.stats(Kit.stat("可见销售单", orders.total() + " 单", "仓库范围 " + session.warehouses()),
                        Kit.stat("待审核", orders.rows().stream()
                                .filter(order -> order.status().equals("待审核")).count() + " 单", "可审核"),
                        Kit.stat("应收余额", Kit.money(sumOpen(true)), "合成往来")),
                table(rows, List.of(new Column("单号", 140), new Column("客户", 140),
                        new Column("仓库", 110), new Column("状态", 90, "status"),
                        new Column("数量", 70, "num"), new Column("金额", 110, "num"))),
                Kit.flow(Kit.button("审核首张待审销售单", "so-approve", "primary", this::approveSales),
                        Kit.button("出库首张销售单 5 件", "so-ship", "secondary", this::shipSales),
                        Kit.button("收取首笔应收 500", "ar-collect", "secondary", this::collectReceivable)),
                statusLine("so-status")));
    }

    private void approveSales() {
        world.orders().stream().filter(order -> !order.purchase()
                        && order.status() == SyntheticWorld.Status.REVIEW).findFirst()
                .ifPresentOrElse(order -> {
                    world.approve(order.id());
                    flowLog.setText("销售单 " + order.number() + " 已审核（合成演示）。");
                }, () -> flowLog.setText("没有待审核销售单。"));
        refresh();
    }

    private void shipSales() {
        world.orders().stream().filter(order -> !order.purchase()
                        && (order.status() == SyntheticWorld.Status.APPROVED
                        || order.status() == SyntheticWorld.Status.PARTIAL)).findFirst()
                .ifPresentOrElse(order -> {
                    int quantity = Math.min(5, order.lines().getFirst().remaining());
                    if (quantity <= 0) { flowLog.setText("该销售单已出库完成。"); }
                    else {
                        world.ship(order.id(), 0, quantity);
                        flowLog.setText("销售单 " + order.number() + " 出库 " + quantity
                                + " 件；库存减少，应收同步登记。");
                    }
                }, () -> flowLog.setText("没有可出库的销售单。"));
        refresh();
    }

    private void collectReceivable() {
        world.openItems().stream().filter(item -> item.receivable()
                        && item.remaining().compareTo(BigDecimal.valueOf(500)) >= 0)
                .findFirst().ifPresentOrElse(item -> {
                    world.settle(item.id(), BigDecimal.valueOf(500));
                    flowLog.setText("应收单 " + item.id() + " 收款 500，余额 "
                            + Kit.money(item.remaining()) + "。");
                }, () -> flowLog.setText("没有可收款的应收单据。"));
        refresh();
    }

    private void inventoryPage() {
        var balances = adapters.new InventoryAdapter().balances(BusinessQuery.all());
        var rows = balances.rows().stream().map(balance -> new Record((Runnable) null, balance.sku(),
                balance.warehouseName(), String.valueOf(balance.onHand()),
                String.valueOf(balance.inTransit()), String.valueOf(balance.physical()),
                balance.unitCost() == null ? "—" : Kit.money(balance.unitCost()))).toList();
        var card = adapters.new InventoryAdapter().skuCard("SKU-01");
        page.getChildren().add(Kit.box(10, "panel", Kit.text("库存与调拨", "section-title"),
                Kit.stats(Kit.stat("SKU-01 合计", card.totalOnHand() + " 件", "本身份可见仓"),
                        Kit.stat("库存行", balances.total() + " 行", "含在途"),
                        Kit.stat("流水", world.movements().size() + " 条", "本会话累计")),
                table(rows, List.of(new Column("商品", 100), new Column("仓库", 120),
                        new Column("可用", 70, "num"), new Column("在途", 70, "num"),
                        new Column("实物", 70, "num"), new Column("单位成本", 100, "num"))),
                Kit.flow(Kit.button("创建 SKU-01 A→B 调拨 5", "transfer-create", "primary",
                                this::createTransfer),
                        Kit.button("到货 3 件", "transfer-arrive", "secondary", this::arriveTransfer)),
                statusLine("transfer-status")));
    }

    private void createTransfer() {
        try {
            var transfer = world.transfer("SKU-01", 1, 2, 5);
            flowLog.setText("调拨单 TRF-" + transfer.id() + " 创建，在途 5 件。");
        } catch (RuntimeException error) {
            flowLog.setText("调拨失败：" + error.getMessage());
        }
        refresh();
    }

    private void arriveTransfer() {
        world.transfers().stream().filter(transfer -> transfer.inTransit() > 0).findFirst()
                .ifPresentOrElse(transfer -> {
                    int quantity = Math.min(3, transfer.inTransit());
                    world.arrive(transfer.id(), quantity);
                    flowLog.setText("调拨单 TRF-" + transfer.id() + " 到货 " + quantity
                            + " 件，剩余在途 " + transfer.inTransit() + "。");
                }, () -> flowLog.setText("没有在途调拨。"));
        refresh();
    }

    private void fundsPage() {
        var account = adapters.new SettlementAdapter().account();
        var items = adapters.new SettlementAdapter().openItems(BusinessQuery.all());
        var rows = items.rows().stream().map(item -> new Record((Runnable) null, item.receivable() ? "应收" : "应付",
                item.party(), String.valueOf(item.id()), Kit.money(item.original()),
                Kit.money(item.remaining()), item.date())).toList();
        page.getChildren().add(Kit.box(10, "panel", Kit.text("资金与往来", "section-title"),
                Kit.stats(Kit.stat("账户余额", Kit.money(account.balance()), account.account()),
                        Kit.stat("应收未结", Kit.money(sumOpen(true)), "只统计未结"),
                        Kit.stat("应付未结", Kit.money(sumOpen(false)), "只统计未结")),
                table(rows, List.of(new Column("类型", 70), new Column("往来单位", 160),
                        new Column("编号", 90, "num"), new Column("原始", 110, "num"),
                        new Column("未结", 110, "num"), new Column("日期", 110)))));
    }

    private void voucherPage() {
        try {
            var voucherAdapter = adapters.new VoucherAdapter();
            var session = sessions.current();
            var search = Kit.field("voucher-search", "搜索凭证号");
            var status = Kit.select("voucher-status", List.of("全部", "POSTED", "REVERSED"));
            status.setValue("全部");
            var host = Kit.box(6, null);
            Runnable render = () -> {
                var query = new BusinessQuery(search.getText(),
                        status.getValue() == null || status.getValue().equals("全部") ? "" : status.getValue(),
                        null, PageRequest.first(200));
                var result = voucherAdapter.search(query);
                var rows = result.rows().stream().map(voucher -> new Record((Runnable) null,
                        voucher.number(), voucher.date(), voucher.status(), voucher.warehouseName(),
                        voucher.sourceRef(), voucher.debitTotal() == null ? "—" : Kit.money(voucher.debitTotal()),
                        voucher.creditTotal() == null ? "—" : Kit.money(voucher.creditTotal()))).toList();
                var pager = new Kit.Pager(List.of(new Column("凭证号", 140), new Column("日期", 100),
                        new Column("状态", 80, "status"), new Column("仓库", 110),
                        new Column("来源", 130), new Column("借方", 100, "num"),
                        new Column("贷方", 100, "num")), rows, 10);
                pager.setId("voucher-pager");
                host.getChildren().setAll(Kit.stats(
                        Kit.stat("凭证数", result.total() + " 张", "授权范围"),
                        Kit.stat("金额显示", session.canCost() ? "可见" : "已遮蔽", "COST 权限"),
                        Kit.stat("导出", session.canExport() ? "可用" : "禁用", "EXPORT 权限")), pager);
            };
            search.setOnAction(event -> render.run());
            status.valueProperty().addListener((o, a, b) -> render.run());
            render.run();
            var export = Kit.button("导出凭证 CSV（预览）", "voucher-export", "secondary", () -> {
                try {
                    var csv = voucherAdapter.export(new BusinessQuery("", "", null, PageRequest.first(200)));
                    flowLog.setText("导出预览生成：" + csv.lines().count() + " 行（不写文件）。");
                } catch (AccessDeniedException error) {
                    flowLog.setText("导出被拒绝：" + error.getMessage());
                }
            });
            export.setDisable(!session.canExport());
            page.getChildren().add(Kit.box(10, "panel", Kit.text("凭证查看", "section-title"),
                    Kit.wrap("凭证来自隔离合成总账；金额与来源受 COST 权限控制，仓库范围先于分页。", "muted"),
                    Kit.flow(Kit.fieldLabel("搜索", search), Kit.fieldLabel("状态", status), export), host));
        } catch (AccessDeniedException error) {
            page.getChildren().add(States.denied(error.getMessage(), "错误代码：" + error.code()));
        }
    }

    private void reportPage() { designerPage(); }

    private void designerPage() {
        var definitions = adapters.new ReportAdapter().definitions();
        var dataset = Kit.select("report-select", definitions.stream().map(ReportDefinition::title).toList());
        var chosen = definitions.stream().filter(d -> d.id().equals(selectedReport))
                .findFirst().orElse(definitions.getFirst());
        dataset.setValue(chosen.title());
        var fieldsHost = Kit.box(4, null);
        var fieldChecks = new java.util.LinkedHashMap<String, javafx.scene.control.CheckBox>();
        var fieldOrder = new java.util.ArrayList<String>();
        var widthInputs = new java.util.LinkedHashMap<String, javafx.scene.control.TextField>();
        var rebuildRows = new Runnable[1];
        var search = Kit.field("report-search", "条件值（包含）");
        // V4.6 多字段排序：levels 自上而下即优先级；空列表 = 不排序（默认）。
        record SortLevelRow(javafx.scene.control.ComboBox<String> field,
                            javafx.scene.control.ComboBox<String> direction,
                            javafx.scene.control.ComboBox<String> nullOrder) {}
        var sortLevels = new java.util.ArrayList<SortLevelRow>();
        var sortLevelsHost = new VBox(4);
        sortLevelsHost.setId("report-sort-levels");
        var renderRef = new Runnable[1];
        var renderSortLevels = new Runnable[1];
        var group = Kit.select("report-group", java.util.List.of("不分组"));
        var subtotal = new javafx.scene.control.CheckBox("分组小计");
        subtotal.setSelected(true);
        subtotal.setId("report-subtotal");
        var total = new javafx.scene.control.CheckBox("全表合计");
        total.setSelected(true);
        total.setId("report-total");
        var name = Kit.field("report-name", "方案名称");
        var summary = Kit.text("", "muted");
        summary.setId("report-summary");
        var totalLabel = Kit.text("", "value");
        totalLabel.setId("report-total-value");
        var host = Kit.box(6, null);
        var pageIndex = new int[]{0};
        var currentPlan = new ReportWorkspace.Plan[1];
        renderSortLevels[0] = () -> {
            var definition = definitions.stream().filter(d -> d.title().equals(dataset.getValue()))
                    .findFirst().orElse(definitions.getFirst());
            var labels = definition.fields().stream().map(f -> f.label()).toList();
            var rows = new java.util.ArrayList<Node>();
            for (int i = 0; i < sortLevels.size(); i++) {
                var level = sortLevels.get(i);
                int index = i;
                // JavaFX：setAll 会清空 ComboBox 选择；必须先取值、重建 items 后恢复。
                var previous = level.field().getValue();
                level.field().getItems().setAll(labels);
                if (previous == null || !labels.contains(previous)) {
                    previous = labels.isEmpty() ? null : labels.getFirst();
                }
                level.field().setValue(previous);
                level.field().setId("report-sort-field-" + index);
                level.direction().setId("report-sort-dir-" + index);
                level.nullOrder().setId("report-sort-null-" + index);
                var up = Kit.button("↑", "report-sort-up-" + index, "text-action", () -> {
                    if (index > 0) {
                        java.util.Collections.swap(sortLevels, index, index - 1);
                        renderSortLevels[0].run();
                        if (renderRef[0] != null) renderRef[0].run();
                    }
                });
                var down = Kit.button("↓", "report-sort-down-" + index, "text-action", () -> {
                    if (index < sortLevels.size() - 1) {
                        java.util.Collections.swap(sortLevels, index, index + 1);
                        renderSortLevels[0].run();
                        if (renderRef[0] != null) renderRef[0].run();
                    }
                });
                var remove = Kit.button("移除", "report-sort-remove-" + index, "text-action", () -> {
                    sortLevels.remove(index);
                    renderSortLevels[0].run();
                    if (renderRef[0] != null) renderRef[0].run();
                });
                rows.add(Kit.row(6, Kit.text((index + 1) + "｜", "field-caption"), level.field(),
                        level.direction(), level.nullOrder(), up, down, remove));
            }
            sortLevelsHost.getChildren().setAll(rows);
        };
        Runnable rebuildFields = () -> {
            var definition = definitions.stream().filter(d -> d.title().equals(dataset.getValue()))
                    .findFirst().orElse(definitions.getFirst());
            selectedReport = definition.id();
            fieldChecks.clear();
            widthInputs.clear();
            fieldOrder.clear();
            for (var field : definition.fields()) {
                var check = new javafx.scene.control.CheckBox(field.label());
                check.setSelected(true);
                check.setId("rf-" + field.key());
                fieldChecks.put(field.label(), check);
                var width = new javafx.scene.control.TextField("120");
                width.setPrefColumnCount(4);
                width.setId("rw-" + field.key());
                widthInputs.put(field.label(), width);
                fieldOrder.add(field.label());
            }
            rebuildRows[0].run();
            sortLevels.clear();
            renderSortLevels[0].run();
            group.getItems().setAll(java.util.List.of("不分组"));
            for (var field : definition.fields()) group.getItems().add(field.label());
            group.setValue("不分组");
            pageIndex[0] = 0;
        };
        rebuildRows[0] = () -> {
            var rows = new java.util.ArrayList<Node>();
            for (var label : fieldOrder) {
                var check = fieldChecks.get(label);
                var width = widthInputs.get(label);
                if (check == null || width == null) continue;
                var up = Kit.button("↑", null, "text-action", () -> {
                    int index = fieldOrder.indexOf(label);
                    if (index > 0) { java.util.Collections.swap(fieldOrder, index, index - 1); rebuildRows[0].run(); }
                });
                var down = Kit.button("↓", null, "text-action", () -> {
                    int index = fieldOrder.indexOf(label);
                    if (index >= 0 && index < fieldOrder.size() - 1) {
                        java.util.Collections.swap(fieldOrder, index, index + 1); rebuildRows[0].run();
                    }
                });
                rows.add(Kit.row(6, check, up, down, Kit.text("宽", "muted", "small"), width));
            }
            fieldsHost.getChildren().setAll(rows);
        };
        Runnable render = () -> {
            var definition = definitions.stream().filter(d -> d.title().equals(dataset.getValue()))
                    .findFirst().orElse(definitions.getFirst());
            var selectedFields = fieldOrder.stream().filter(label -> fieldChecks.containsKey(label)
                    && fieldChecks.get(label).isSelected()).toList();
            var widths = new java.util.LinkedHashMap<String, Integer>();
            for (var label : selectedFields) {
                try { widths.put(label, Integer.parseInt(widthInputs.get(label).getText().strip())); }
                catch (RuntimeException ignored) { widths.put(label, 120); }
            }
            var conditions = new java.util.ArrayList<ReportWorkspace.Condition>();
            if (!search.getText().isBlank()) {
                var textField = definition.fields().stream()
                        .filter(f -> f.type().equals("TEXT")).findFirst();
                textField.ifPresent(f -> conditions.add(new ReportWorkspace.Condition(f.label(), "包含",
                        search.getText().strip())));
            }
            var sorts = new java.util.ArrayList<ReportWorkspace.SortSpec>();
            var seenSortFields = new java.util.LinkedHashSet<String>();
            for (var level : sortLevels) {
                var sortField = level.field().getValue();
                if (sortField == null || sortField.isBlank()) continue;
                // UI 层不得构造重复字段的非法方案（下拉重复选择时跳过，预览层会告警）。
                if (!seenSortFields.add(sortField)) continue;
                var direction = "降序".equals(level.direction().getValue())
                        ? ReportWorkspace.SortDirection.DESC : ReportWorkspace.SortDirection.ASC;
                var nullOrder = switch (level.nullOrder().getValue() == null ? "" : level.nullOrder().getValue()) {
                    case "空值在前" -> ReportWorkspace.NullOrder.NULLS_FIRST;
                    case "空值在后" -> ReportWorkspace.NullOrder.NULLS_LAST;
                    default -> ReportWorkspace.NullOrder.DEFAULT;
                };
                sorts.add(new ReportWorkspace.SortSpec(sortField, direction, nullOrder));
            }
            var plan = new ReportWorkspace.Plan(definition.id(), selectedFields, conditions, false,
                    "", false, sorts,
                    group.getValue() == null || group.getValue().equals("不分组") ? "" : group.getValue(),
                    subtotal.isSelected(), total.isSelected(), 10, widths);
            currentPlan[0] = plan;
            try {
                var preview = reportWorkspace.preview(plan, pageIndex[0]);
                pageIndex[0] = preview.page();
                var columns = new java.util.ArrayList<Column>();
                for (int i = 0; i < preview.columns().size(); i++) {
                    columns.add(new Column(preview.columns().get(i), plan.width(preview.columns().get(i)),
                            i == 0 ? "" : "num"));
                }
                var table = Kit.table(columns);
                table.getItems().setAll(preview.pageRows().stream()
                        .map(values -> new Record((Runnable) null, values.toArray(String[]::new))).toList());
                var groupText = new StringBuilder();
                var labelOf = (java.util.function.Function<String, String>) key -> definition.fields().stream()
                        .filter(field -> field.key().equals(key)).map(field -> field.label())
                        .findFirst().orElse(key);
                if (preview.subtotalIncluded() && preview.groups().size() > 1) {
                    for (var item : preview.groups()) {
                        var parts = item.subtotals().entrySet().stream()
                                .map(entry -> labelOf.apply(entry.getKey()) + " " + Kit.money(entry.getValue()))
                                .toList();
                        groupText.append(item.key()).append(" · 小计 ")
                                .append(parts.isEmpty() ? Kit.money(item.subtotal()) : String.join(" / ", parts))
                                .append("  ");
                    }
                }
                var totalParts = preview.totals().entrySet().stream()
                        .map(entry -> labelOf.apply(entry.getKey()) + " " + Kit.money(entry.getValue()))
                        .toList();
                var warningText = preview.warnings().isEmpty() ? ""
                        : " · ⚠ " + String.join("；", preview.warnings());
                summary.setText("共 " + preview.matchedRows() + " 行 · 第 " + (preview.page() + 1)
                        + "/" + preview.pages() + " 页" + warningText
                        + (groupText.isEmpty() ? "" : " · " + groupText));
                totalLabel.setText(preview.totalIncluded()
                        ? "全表合计 " + (totalParts.isEmpty()
                            ? Kit.money(preview.grandTotal()) : String.join(" / ", totalParts)) : "");
                host.getChildren().setAll(table);
            } catch (AccessDeniedException error) {
                host.getChildren().setAll(States.denied(error.getMessage(), "错误代码：" + error.code()));
            }
        };
        renderRef[0] = render;
        var schemeHost = Kit.box(4, null);
        Runnable renderSchemes = () -> {
            var items = new java.util.ArrayList<Node>();
            for (var scheme : reportWorkspace.schemes()) {
                var restore = Kit.button("恢复", "report-restore-" + scheme.id(), "text-action", () -> {
                    dataset.setValue(definitions.stream().filter(d -> d.id().equals(scheme.plan().reportId()))
                            .map(ReportDefinition::title).findFirst().orElse(dataset.getValue()));
                    rebuildFields.run();
                    for (var field : scheme.plan().fields()) {
                        var check = fieldChecks.get(field);
                        if (check != null) check.setSelected(true);
                    }
                    sortLevels.clear();
                    var sortDefinition = definitions.stream()
                            .filter(d -> d.id().equals(scheme.plan().reportId())).findFirst().orElseThrow();
                    var keyToSortLabel = new java.util.LinkedHashMap<String, String>();
                    sortDefinition.fields().forEach(f -> keyToSortLabel.put(f.key(), f.label()));
                    for (var spec : scheme.plan().sorts()) {
                        var field = new javafx.scene.control.ComboBox<String>();
                        field.getItems().setAll(sortDefinition.fields().stream().map(f -> f.label()).toList());
                        field.setValue(keyToSortLabel.getOrDefault(spec.field(), spec.field()));
                        var direction = new javafx.scene.control.ComboBox<String>();
                        direction.getItems().setAll("升序", "降序");
                        direction.setValue(spec.direction() == ReportWorkspace.SortDirection.DESC ? "降序" : "升序");
                        var nullOrder = new javafx.scene.control.ComboBox<String>();
                        nullOrder.getItems().setAll("空值默认", "空值在前", "空值在后");
                        nullOrder.setValue(switch (spec.nullOrder()) {
                            case NULLS_FIRST -> "空值在前";
                            case NULLS_LAST -> "空值在后";
                            default -> "空值默认";
                        });
                        sortLevels.add(new SortLevelRow(field, direction, nullOrder));
                    }
                    renderSortLevels[0].run();
                    group.setValue(scheme.plan().groupLabel().isBlank() ? "不分组" : scheme.plan().groupLabel());
                    subtotal.setSelected(scheme.plan().subtotal());
                    total.setSelected(scheme.plan().total());
                    pageIndex[0] = 0;
                    var definition = definitions.stream()
                            .filter(d -> d.id().equals(scheme.plan().reportId())).findFirst().orElseThrow();
                    var labelByKey = new java.util.LinkedHashMap<String, String>();
                    var keyByLabel = new java.util.LinkedHashMap<String, String>();
                    definition.fields().forEach(f -> { labelByKey.put(f.key(), f.label());
                        keyByLabel.put(f.label(), f.key()); });
                    var restoredLabels = scheme.plan().fields().stream()
                            .map(key -> labelByKey.getOrDefault(key, key)).toList();
                    fieldOrder.clear();
                    for (var label : restoredLabels) if (fieldChecks.containsKey(label)) fieldOrder.add(label);
                    for (var entry : fieldChecks.entrySet()) {
                        entry.getValue().setSelected(restoredLabels.contains(entry.getKey()));
                    }
                    for (var entry : widthInputs.entrySet()) {
                        String key = keyByLabel.get(entry.getKey());
                        entry.getValue().setText(String.valueOf(key == null ? 120 : scheme.plan().width(key)));
                    }
                    rebuildRows[0].run();
                    flowLog.setText("已恢复方案：" + scheme.name());
                    render.run();
                });
                var rename = Kit.button("重命名", "report-rename-" + scheme.id(), "text-action", () -> {
                    try {
                        if (name.getText().isBlank()) throw new IllegalArgumentException("请先填写新名称。");
                        reportWorkspace.rename(scheme.id(), name.getText());
                        name.clear();
                        flowLog.setText("方案已重命名。");
                        refresh();
                    } catch (IllegalArgumentException error) {
                        flowLog.setText("重命名失败：" + error.getMessage());
                    }
                });
                var remove = Kit.button("删除", "report-delete-" + scheme.id(), "text-action", () -> {
                    reportWorkspace.delete(scheme.id());
                    flowLog.setText("已删除方案：" + scheme.name());
                    refresh();
                });
                items.add(Kit.row(8, Kit.text(scheme.name() + " · " + scheme.plan().reportId(), "muted"),
                        Kit.stretch(), restore, rename, remove));
            }
            schemeHost.getChildren().setAll(items);
        };
        dataset.valueProperty().addListener((o, a, b) -> { rebuildFields.run(); render.run(); });
        rebuildFields.run();
        render.run();
        renderSchemes.run();
        var prev = Kit.button("上一页", "report-page-prev", "secondary", () -> {
            if (pageIndex[0] > 0) { pageIndex[0]--; render.run(); }
        });
        var next = Kit.button("下一页", "report-page-next", "secondary", () -> {
            pageIndex[0]++;
            render.run();
        });
        page.getChildren().add(Kit.box(10, "panel", Kit.text("专业报表设计器", "section-title"),
                Kit.wrap("25 个数据集；字段/条件/排序/分组/小计/合计/分页/方案全部基于 R12-01a 实际执行器。", "muted"),
                Kit.flow(Kit.fieldLabel("数据集", dataset), Kit.fieldLabel("条件值", search)),
                Kit.text("字段", "field-caption"), fieldsHost,
                Kit.flow(Kit.fieldLabel("分组", group), subtotal, total),
                Kit.box(4, null,
                        Kit.row(8, Kit.text("多字段排序（自上而下为优先级）", "field-caption"), Kit.stretch(),
                                Kit.button("添加排序", "report-sort-add", "text-action", () -> {
                                    var definition = definitions.stream()
                                            .filter(d -> d.title().equals(dataset.getValue()))
                                            .findFirst().orElse(definitions.getFirst());
                                    var labels = definition.fields().stream().map(f -> f.label()).toList();
                                    var used = new java.util.LinkedHashSet<String>();
                                    for (var level : sortLevels) {
                                        if (level.field().getValue() != null) {
                                            used.add(level.field().getValue());
                                        }
                                    }
                                    var nextField = labels.stream().filter(label -> !used.contains(label)).findFirst();
                                    if (nextField.isEmpty()) {
                                        flowLog.setText("该数据集的所有字段均已加入排序。");
                                        return;
                                    }
                                    var field = new javafx.scene.control.ComboBox<String>();
                                    field.getItems().setAll(labels);
                                    field.setValue(nextField.get());
                                    var direction = new javafx.scene.control.ComboBox<String>();
                                    direction.getItems().setAll("升序", "降序");
                                    direction.getSelectionModel().selectFirst();
                                    var nullOrder = new javafx.scene.control.ComboBox<String>();
                                    nullOrder.getItems().setAll("空值默认", "空值在前", "空值在后");
                                    nullOrder.getSelectionModel().selectFirst();
                                    sortLevels.add(new SortLevelRow(field, direction, nullOrder));
                                    renderSortLevels[0].run();
                                    // setAll 可能清空选择；渲染后再断言一次预期字段。
                                    field.setValue(nextField.get());
                                    if (renderRef[0] != null) renderRef[0].run();
                                }),
                                Kit.button("恢复默认排序", "report-sort-clear", "text-action", () -> {
                                    sortLevels.clear();
                                    renderSortLevels[0].run();
                                    if (renderRef[0] != null) renderRef[0].run();
                                })),
                        sortLevelsHost),
                Kit.flow(Kit.fieldLabel("方案名称", name), Kit.button("预览", "report-run", "primary", render),
                        Kit.button("保存方案", "report-save", "secondary", () -> {
                            try {
                                if (currentPlan[0] == null) render.run();
                                reportWorkspace.save(name.getText(), currentPlan[0], null);
                                name.clear();
                                flowLog.setText("方案已保存（当前会话）。");
                                refresh();
                            } catch (IllegalArgumentException error) {
                                flowLog.setText("保存失败：" + error.getMessage());
                            }
                        }),
                        Kit.button("另存为", "report-save-as", "secondary", () -> {
                            try {
                                if (name.getText().isBlank()) throw new IllegalArgumentException("另存为需要填写方案名称。");
                                reportWorkspace.save(name.getText(), currentPlan[0], null);
                                flowLog.setText("已另存为新方案（当前会话）。");
                                name.clear();
                                refresh();
                            } catch (IllegalArgumentException error) {
                                flowLog.setText("另存为失败：" + error.getMessage());
                            }
                        })),
                summary, totalLabel, host,
                Kit.row(8, prev, next), Kit.text("已保存方案", "field-caption"), schemeHost));
    }

    private void decisionPage() {
        try {
            var snapshot = adapters.new DecisionAdapter().snapshot(0.95, 30);
            var rows = snapshot.suggestions().stream().map(item -> new Record((Runnable) null,
                    item.sku(), item.warehouse(), String.valueOf(item.inventoryPosition()),
                    String.valueOf(item.safety()), String.valueOf(item.suggestedQuantity()),
                    item.capital() == null ? "—" : Kit.money(item.capital()), item.priority()))
                    .toList();
            var riskRows = snapshot.risks().stream().limit(8).map(risk -> new Record((Runnable) null,
                    risk.severity(), risk.type(), risk.sku(), risk.warehouse(), risk.evidence())).toList();
            page.getChildren().add(Kit.box(10, "panel", Kit.text("智能库存契约", "section-title"),
                    Kit.stats(Kit.stat("输入记录", snapshot.inputs().size() + " 条", "SKU × 仓库"),
                            Kit.stat("风险", snapshot.risks().size() + " 项", "契约简化口径"),
                            Kit.stat("补货建议", snapshot.suggestions().stream()
                                    .filter(item -> item.suggestedQuantity() > 0).count() + " 项", "未提交"),
                            Kit.stat("调拨建议", snapshot.transfers().size() + " 项", "仅本身份仓")),
                    Kit.wrap(snapshot.engineNote(), "muted", "small"),
                    table(riskRows, List.of(new Column("等级", 70, "status"), new Column("类型", 110),
                            new Column("商品", 90), new Column("仓库", 110), new Column("证据", 260))),
                    table(rows, List.of(new Column("商品", 90), new Column("仓库", 110),
                            new Column("库存位置", 90, "num"), new Column("安全", 70, "num"),
                            new Column("建议", 70, "num"), new Column("金额", 100, "num"),
                            new Column("优先级", 90))),
                    Kit.flow(Kit.button("生成演示补货计划", "decision-plan", "primary", () -> {
                        flowLog.setText("已生成演示补货计划："
                                + snapshot.suggestions().stream().filter(item -> item.suggestedQuantity() > 0)
                                .count() + " 项；不创建正式采购单。");
                        refresh();
                    }), Kit.button("查看采购中心", "decision-to-purchase", "secondary", () -> show("采购")))));
        } catch (AccessDeniedException error) {
            page.getChildren().add(States.denied(error.getMessage(), "错误代码：" + error.code()));
        }
    }

    private void permissionPage() {
        var session = sessions.current();
        var result = Kit.wrap("", "muted");
        result.setId("permission-result");
        Runnable attemptPurchase = () -> {
            try {
                adapters.new ReportAdapter().run("sales-orders", BusinessQuery.all());
                result.setText("查询成功：当前身份可读报表。");
            } catch (AccessDeniedException error) {
                result.setText("拒绝：" + error.code() + " · " + error.getMessage());
            }
        };
        page.getChildren().add(Kit.box(10, "panel", Kit.text("权限与会话", "section-title"),
                Kit.propertyList("身份", session.displayName(),
                        "模块", session.modules().toString(),
                        "仓库", session.warehouses().toString(),
                        "COST", String.valueOf(session.canCost()),
                        "EXPORT", String.valueOf(session.canExport()),
                        "只读", String.valueOf(session.readOnly()),
                        "权限代次", String.valueOf(session.generation())),
                Kit.flow(Kit.button("校验报表读取", "permission-probe", "secondary", attemptPurchase),
                        Kit.button("撤销报表模块", "revoke-module", "secondary", () -> {
                            sessions.revokeModule(Module.REPORTS);
                            attemptPurchase.run();
                            refresh();
                            page.getChildren().add(result);
                        }),
                        Kit.button("撤销 B 仓", "revoke-warehouse", "secondary", () -> {
                            sessions.revokeWarehouse(2);
                            refresh();
                            page.getChildren().add(result);
                        }),
                        Kit.button("撤销 COST", "revoke-cost", "secondary", () -> {
                            sessions.revokeCost();
                            refresh();
                            page.getChildren().add(result);
                        })),
                result,
                Kit.wrap("权限在适配器层默认拒绝；界面不能传入 operatorId 或扩大仓库范围。", "muted", "small")));
    }

    private BigDecimal sumOpen(boolean receivable) {
        return world.openItems().stream().filter(item -> item.receivable() == receivable)
                .map(SyntheticWorld.OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private TableView<Record> table(List<Record> rows, List<Column> columns) {
        var table = Kit.table(columns);
        table.getItems().setAll(rows);
        return table;
    }

    private Node statusLine(String id) {
        var label = Kit.wrap(flowLog.getText(), "muted", "small");
        label.setId(id);
        return label;
    }

    private static List<Node> getAllNodes(Node root) {
        var nodes = new ArrayList<Node>();
        collect(root, nodes);
        return nodes;
    }

    private static void collect(Node node, List<Node> nodes) {
        nodes.add(node);
        if (node instanceof javafx.scene.Parent parent) parent.getChildrenUnmodifiable().forEach(child -> collect(child, nodes));
    }

    private static String slug(String name) {
        return switch (name) {
            case "驾驶舱" -> "dashboard";
            case "采购" -> "purchase";
            case "销售" -> "sales";
            case "库存" -> "inventory";
            case "资金" -> "funds";
            case "凭证" -> "vouchers";
            case "报表" -> "reports";
            case "智能库存" -> "decisions";
            default -> "permissions";
        };
    }

    public Drawer drawer() { return drawer; }
    public SyntheticWorld world() { return world; }
    public SyntheticSessions.Store sessions() { return sessions; }
    public SyntheticAdapters adapters() { return adapters; }
    public Label flowLog() { return flowLog; }
    public String section() { return section; }
}

package com.billing.integration.showcase;

import static com.billing.integration.contract.Contracts.*;

import com.billing.integration.bridge.IntegrationBridge;
import com.billing.integration.report.ReportGateway;
import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.uikit.Kit;
import com.billing.uikit.Kit.Column;
import com.billing.uikit.Kit.Record;
import com.billing.uikit.States;
import com.billing.uikit.Theme;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * R13-02 统一集成 Shell：导航、面包屑、身份/权限状态、失败关闭。
 * 生产模式无适配器；仅显式 SYNTHETIC_ISOLATED 才渲染数据页。
 */
public final class IntegrationShell extends BorderPane {
    private final IntegrationBridge bridge;
    private final SessionStore sessions;
    private final SyntheticAdapters adapters;
    private final ReportGateway gateway;
    private final StackPane content = new StackPane();
    private final Label breadcrumb = Kit.text("", "muted", "small");
    private final Label identity = Kit.text("", "muted", "small");
    private final Label mode = Kit.badge("", "warning");
    private String current = "";

    private IntegrationShell(IntegrationBridge bridge, SessionStore sessions, SyntheticAdapters adapters) {
        this.bridge = bridge;
        this.sessions = sessions;
        this.adapters = adapters;
        this.gateway = bridge.mode() == IntegrationBridge.Mode.SYNTHETIC_ISOLATED
                ? ReportGateway.synthetic(sessions, adapters)
                : ReportGateway.formalUnconfigured();
        getStyleClass().add("kit-root");
        setLeft(sidebar());
        setTop(header());
        setCenter(content);
        Theme.apply(this, false, 1.0);
        open("dashboard");
    }

    public static IntegrationShell productionUnconfigured() {
        return new IntegrationShell(IntegrationBridge.productionUnconfigured(), null, null);
    }

    public static IntegrationShell synthetic(SyntheticSessions.Store sessions, SyntheticAdapters adapters) {
        return new IntegrationShell(IntegrationBridge.synthetic(sessions, adapters), sessions, adapters);
    }

    private Node sidebar() {
        var links = Kit.box(4, "kit-nav");
        for (var page : IntegrationBridge.PAGES) {
            var button = Kit.button(page.title(), "shell-" + page.id(), "nav-item", () -> open(page.id()));
            button.setMaxWidth(Double.MAX_VALUE);
            links.getChildren().add(button);
        }
        var aside = Kit.box(10, "kit-sidebar",
                Kit.row(9, Kit.text("◆", "brand-mark"), Kit.box(1, null,
                        Kit.text("Billing 集成 Shell", "brand-title"),
                        Kit.text("R13 · 可逆集成", "brand-sub"))),
                links, Kit.wrap("默认拒绝 · 无自动回退", "muted", "small"));
        aside.setPrefWidth(220);
        return aside;
    }

    private Node header() {
        mode.setText(bridge.mode() == IntegrationBridge.Mode.SYNTHETIC_ISOLATED
                ? "隔离合成模式" : "生产未配置");
        mode.getStyleClass().setAll("badge", bridge.mode() == IntegrationBridge.Mode.SYNTHETIC_ISOLATED
                ? "warning" : "negative");
        var header = Kit.row(12,
                Kit.box(2, null, Kit.wrap("商贸集成工作台", "page-title"), breadcrumb),
                Kit.stretch(), identity, mode);
        header.getStyleClass().add("kit-header");
        return header;
    }

    private void open(String pageId) {
        current = pageId;
        breadcrumb.setText("工作台 / " + title(pageId));
        identity.setText(sessions == null || sessions.current() == null ? "未登录"
                : "身份：" + sessions.current().displayName());
        try {
            bridge.requirePage(pageId);
            content.getChildren().setAll(Kit.scroll(page(pageId)));
        } catch (AccessDeniedException error) {
            content.getChildren().setAll(Kit.scroll(States.denied(error.getMessage(),
                    "错误代码：" + error.code())));
        }
    }

    private String title(String id) {
        return IntegrationBridge.PAGES.stream().filter(page -> page.id().equals(id))
                .map(IntegrationBridge.PageSpec::title).findFirst().orElse("未知页面");
    }

    private Node page(String id) {
        var page = Kit.box(14, "kit-page");
        page.getChildren().add(Kit.box(3, null, Kit.wrap(title(id), "page-title"),
                Kit.wrap("仅通过 ReadPort 访问数据；不直连数据库。", "muted", "small")));
        if (adapters == null) return page;
        try {
            switch (id) {
                case "dashboard" -> {
                    var purchase = adapters.new PurchaseAdapter().search(BusinessQuery.all());
                    var sales = adapters.new SalesAdapter().search(BusinessQuery.all());
                    var stock = adapters.new InventoryAdapter().balances(BusinessQuery.all());
                    int onHand = stock.rows().stream().mapToInt(StockBalance::onHand).sum();
                    var stats = new java.util.ArrayList<Node>();
                    stats.add(Kit.stat("采购订单", purchase.total() + " 单", "授权范围"));
                    stats.add(Kit.stat("销售订单", sales.total() + " 单", "授权范围"));
                    stats.add(Kit.stat("库存行", stock.total() + " 行", "本仓范围"));
                    stats.add(Kit.stat("库存件数", onHand + " 件", "可用合计"));
                    if (sessions.current().has(Module.SETTLEMENT)) {
                        var items = adapters.new SettlementAdapter().openItems(BusinessQuery.all());
                        var receivable = items.rows().stream().filter(OpenItemView::receivable)
                                .map(OpenItemView::remaining).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
                        var payable = items.rows().stream().filter(item -> !item.receivable())
                                .map(OpenItemView::remaining).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
                        stats.add(Kit.stat("应收余额", Kit.money(receivable), "未结合计"));
                        stats.add(Kit.stat("应付余额", Kit.money(payable), "未结合计"));
                    }
                    page.getChildren().add(Kit.stats(stats.toArray(Node[]::new)));
                }
                case "reports" -> {
                    var dataset = Kit.select("shell-report-dataset",
                            gateway.plans().stream().map(ReportGateway.DatasetPlan::reportId).toList());
                    dataset.setValue("sales-orders");
                    var host = Kit.box(6, null);
                    var summary = Kit.text("", "muted");
                    summary.setId("shell-report-summary");
                    Runnable render = () -> {
                        try {
                            var result = gateway.run(dataset.getValue(),
                                    new BusinessQuery("", "", null, PageRequest.first(200)));
                            var columns = new java.util.ArrayList<Column>();
                            for (int i = 0; i < result.columns().size(); i++) {
                                columns.add(new Column(result.columns().get(i), i == 0 ? 160 : 120));
                            }
                            var table = Kit.table(columns);
                            table.getItems().setAll(result.rows().stream()
                                    .map(row -> new Record((Runnable) null, row.toArray(String[]::new))).toList());
                            summary.setText("数据集 " + dataset.getValue() + " · " + result.total() + " 行"
                                    + (result.costIncluded() ? " · 含成本（COST 已校验）" : ""));
                            host.getChildren().setAll(table);
                        } catch (AccessDeniedException error) {
                            summary.setText("查询被拒绝：" + error.code());
                            host.getChildren().setAll(States.denied(error.getMessage(),
                                    "错误代码：" + error.code()));
                        }
                    };
                    dataset.valueProperty().addListener((o, a, b) -> render.run());
                    var export = Kit.button("导出预览", "shell-report-export", "secondary", () -> {
                        try {
                            var csv = gateway.export(dataset.getValue(),
                                    new BusinessQuery("", "", null, PageRequest.first(200)));
                            summary.setText("导出预览 " + csv.lines().count() + " 行（不写文件）");
                        } catch (AccessDeniedException error) {
                            summary.setText("导出被拒绝：" + error.code());
                        }
                    });
                    export.setDisable(!sessions.current().has(Module.REPORTS) || !sessions.current().canExport());
                    page.getChildren().add(Kit.flow(Kit.fieldLabel("数据集", dataset), export));
                    render.run();
                    page.getChildren().addAll(summary, host);
                }
                case "decisions" -> {
                    var snapshot = adapters.new DecisionAdapter().snapshot(0.95, 30);
                    page.getChildren().add(Kit.stats(
                            Kit.stat("决策输入", snapshot.inputs().size() + " 条", "SKU × 仓库"),
                            Kit.stat("风险", snapshot.risks().size() + " 项", "共享算法"),
                            Kit.stat("补货建议", snapshot.suggestions().size() + " 项", "未提交")));
                }
                case "vouchers" -> {
                    var vouchers = adapters.new VoucherAdapter().search(BusinessQuery.all());
                    var table = Kit.table(List.of(new Column("凭证号", 140), new Column("状态", 80, "status"),
                            new Column("仓库", 110), new Column("来源", 130),
                            new Column("借方", 100, "num"), new Column("贷方", 100, "num")));
                    table.getItems().setAll(vouchers.rows().stream().map(voucher -> new Record((Runnable) null,
                            voucher.number(), voucher.status(), voucher.warehouseName(), voucher.sourceRef(),
                            voucher.debitTotal() == null ? "—" : Kit.money(voucher.debitTotal()),
                            voucher.creditTotal() == null ? "—" : Kit.money(voucher.creditTotal()))).toList());
                    page.getChildren().add(table);
                }
                default -> {
                    var account = adapters.new SettlementAdapter().account();
                    var items = adapters.new SettlementAdapter().openItems(BusinessQuery.all());
                    page.getChildren().add(Kit.stats(
                            Kit.stat("账户余额", Kit.money(account.balance()), account.account()),
                            Kit.stat("往来单据", items.total() + " 张", "含应收应付")));
                }
            }
        } catch (AccessDeniedException error) {
            page.getChildren().add(States.denied(error.getMessage(), "错误代码：" + error.code()));
        }
        return page;
    }

    public String currentPage() { return current; }
}

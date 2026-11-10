package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.SyntheticDataProvider.*;
import static com.billingprototype.Ui.*;

import com.billingprototype.Ui.Record;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

final class OperationsPages {
    private static final List<String> STATES = List.of("全部状态", "草稿", "待审核", "待执行", "部分执行", "已完成", "已退回", "已冲正");
    private final Workbench app;
    private final SyntheticBusinessRepository repo;

    OperationsPages(Workbench app) { this.app = app; repo = app.repo; }

    List<Node> orders(Center kind) {
        boolean buying = kind == Center.PURCHASE;
        String execution = buying ? "入库" : "出库";
        String party = buying ? "供应商" : "客户";
        String selected = app.tab().isBlank() ? "订单" : app.tab();
        var all = repo.orders(kind);
        var tabs = app.tabs("订单", "工作台", "订单", "审核", execution, party, buying ? "历史" : "排行");
        var summary = stats(stat("可见订单", all.size() + " 单", "当前模拟仓范围"),
                stat("待审核", count(all, Status.REVIEW) + " 单", "等待模拟审核"),
                stat("待履约", (count(all, Status.APPROVED) + count(all, Status.PARTIAL)) + " 单", "含部分执行"),
                stat("订单金额", money(all.stream().map(Order::total).reduce(BigDecimal.ZERO, BigDecimal::add)), "可见演示订单合计"));
        if (selected.equals(party)) {
            var people = repo.contacts(kind).stream().map(c -> {
                var subset = all.stream().filter(o -> o.party().equals(c.name()) && o.warehouse() == c.warehouse()).toList();
                return new Record(() -> contactDetail(kind, c), c.name(), c.warehouse().title, Integer.toString(subset.size()),
                        money(subset.stream().map(Order::total).reduce(BigDecimal.ZERO, BigDecimal::add)));
            }).toList();
            return List.of(summary, tabs, list(people, repo.writable(kind) ? () -> contactForm(kind, null) : null,
                    "新增演示" + party, List.of(), col(party, 250), col("归属仓", 160), num("可见订单", 120), num("订单合计", 175)));
        }
        if (selected.equals("排行")) {
            var people = all.stream().map(Order::party).distinct().map(name -> {
                var subset = all.stream().filter(order -> order.party().equals(name)).toList();
                String total = money(subset.stream().map(Order::total).reduce(BigDecimal.ZERO, BigDecimal::add));
                return new Record(() -> app.show(name, "当前身份可见的合成往来记录",
                        propertyList("订单笔数", subset.size() + " 单", "订单合计", total),
                        button("返回订单", null, "secondary", () -> app.route(kind, "订单"))),
                        name, Integer.toString(subset.size()), total);
            }).toList();
            return List.of(summary, tabs, list(people, null, null, List.of(), col(party, 300), num("订单", 140), num("合计", 190)));
        }
        var rows = all.stream().filter(o -> switch (selected) {
            case "审核" -> o.status() == Status.REVIEW;
            case "入库", "出库" -> o.status() == Status.APPROVED || o.status() == Status.PARTIAL;
            case "历史" -> o.status() == Status.DONE || o.status() == Status.REJECTED;
            default -> true;
        }).map(o -> new Record(() -> orderDetail(kind, o.id()), o.id(), o.party(), o.warehouse().title,
                o.status().title, o.completed() + " / " + o.planned(), money(o.total()), o.date())).toList();
        return List.of(summary, tabs, list(rows, repo.writable(kind) ? () -> orderForm(kind) : null,
                buying ? "新建采购订单" : "新建销售订单", STATES, col("单号", 145), col(party, 160),
                col("仓库", 135), status("状态", 100), num("履约 / 件", 100), num("金额", 140), col("日期", 115)));
    }

    private void contactDetail(Center kind, Contact contact) {
        var count = repo.orders(kind).stream().filter(o -> o.party().equals(contact.name()) && o.warehouse() == contact.warehouse()).count();
        var actions = flow(button("查看订单", null, "secondary", () -> app.route(kind, "订单")));
        if (repo.writable(kind)) actions.getChildren().add(button("编辑演示备注", "contact-edit", "primary",
                () -> contactForm(kind, contact)));
        app.show(contact.name(), "演示往来单位", propertyList("归属仓", contact.warehouse().title,
                "可见订单", count + " 单", "备注", contact.note().isBlank() ? "—" : contact.note()), actions);
    }

    private void contactForm(Center kind, Contact old) {
        var warehouse = select("contact-warehouse", repo.warehouses());
        var name = field("contact-name", "输入虚构名称");
        var note = field("contact-note", "可选，输入演示备注");
        if (old != null) {
            warehouse.setValue(old.warehouse()); warehouse.setDisable(true);
            name.setText(old.name()); name.setDisable(true); note.setText(old.note());
        }
        String type = kind == Center.PURCHASE ? "供应商" : "客户";
        app.form(old == null ? "新增演示" + type : "编辑演示备注", "只在内存中使用；请不要输入真实名称或信息。", "保存演示资料", () -> {
            repo.saveContact(kind, warehouse.getValue(), name.getText(), note.getText(), old != null);
            app.route(kind, type); app.message("演示资料已保存。", false);
        }, fieldLabel("归属仓", warehouse), fieldLabel("演示名称", name), fieldLabel("备注", note));
    }

    private void orderForm(Center kind) {
        boolean buy = kind == Center.PURCHASE;
        var warehouse = select("order-warehouse", repo.warehouses());
        var party = select("order-party", contactNames(kind, warehouse.getValue()));
        warehouse.valueProperty().addListener((o, a, b) -> {
            party.getItems().setAll(contactNames(kind, b));
            party.getSelectionModel().selectFirst();
        });
        var lineBox = box(10, null);
        var lines = new ArrayList<LineInput>();
        int[] lineId = {0};
        var total = text("¥0.00", "summary-value");
        Runnable sum = () -> {
            BigDecimal value = BigDecimal.ZERO;
            for (var line : lines) {
                try { value = value.add(new Line(line.sku().getValue(), units(line.qty()), amount(line.price()), 0).amount()); }
                catch (IllegalArgumentException ignored) { /* partial input is validated on save */ }
            }
            total.setText(money(value));
        };
        Runnable add = () -> {
            if (lines.size() >= 8) { app.message("演示单据最多添加 8 条明细。", true); return; }
            int index = lineId[0]++;
            var line = new LineInput(select("line-sku-" + index, List.of(SKU)),
                    field("line-qty-" + index, "数量"), field("line-price-" + index, "单价"));
            line.qty().textProperty().addListener((o, a, b) -> sum.run());
            line.price().textProperty().addListener((o, a, b) -> sum.run());
            var qty = fieldLabel("数量", line.qty());
            var price = fieldLabel("单价（元）", line.price());
            HBox.setHgrow(qty, Priority.ALWAYS);
            HBox.setHgrow(price, Priority.ALWAYS);
            var card = box(8, "line-input", fieldLabel("商品 SKU", line.sku()), row(8, qty, price));
            card.getChildren().add(button("移除明细", null, "text-action", () -> {
                lines.remove(line); lineBox.getChildren().remove(card); sum.run();
            }));
            lines.add(line);
            lineBox.getChildren().add(card);
        };
        add.run();
        app.form(buy ? "新建采购订单" : "新建销售订单", "仅保存到当前演示会话。", "保存演示草稿", () -> {
            var selected = lines.stream().map(l -> new Line(l.sku().getValue(), units(l.qty()), amount(l.price()), 0)).toList();
            var order = repo.createOrder(kind, party.getValue(), warehouse.getValue(), selected);
            app.route(kind, "订单");
            orderDetail(kind, order.id());
            app.message("已创建演示草稿 " + order.id(), false);
        }, fieldLabel(buy ? "供应商" : "客户", party), fieldLabel("业务仓库", warehouse),
                row(10, text("商品明细", "section-title"), stretch(), button("添加明细", "add-line", "secondary", add)),
                lineBox, row(10, text("订单合计", "muted"), stretch(), total));
    }

    private List<String> contactNames(Center kind, Warehouse warehouse) {
        return repo.contacts(kind).stream().filter(c -> c.warehouse() == warehouse).map(Contact::name).toList();
    }

    private record LineInput(ComboBox<String> sku, TextField qty, TextField price) {}

    void orderDetail(Center kind, String id) {
        app.safe(() -> {
            var order = repo.order(kind, id);
            var actions = flow();
            if (repo.writable(kind)) {
                switch (order.status()) {
                    case DRAFT, REJECTED -> actions.getChildren().add(orderChange(order, "提交审核", Status.REVIEW, "order-submit"));
                    case REVIEW -> actions.getChildren().addAll(orderChange(order, "模拟审核通过", Status.APPROVED, "order-approve"),
                            orderChange(order, "退回", Status.REJECTED, "order-reject"),
                            orderChange(order, "撤回", Status.DRAFT, "order-withdraw"));
                    case APPROVED, PARTIAL -> actions.getChildren().add(button(
                            kind == Center.PURCHASE ? "录入本批收货" : "录入本批出库", "order-fulfill", "primary", () -> fulfillment(order)));
                    default -> { }
                }
            }
            var progress = new ProgressBar(order.completed() / (double) order.planned());
            progress.setMaxWidth(Double.MAX_VALUE);
            var steps = flow(badge("1 草稿", "neutral"), badge("2 审核", "neutral"), badge("3 履约", "neutral"), badge("4 完成", "neutral"));
            var lines = box(8, null);
            order.lines().forEach(line -> lines.getChildren().add(propertyList("商品", name(line.sku()),
                    "计划 / 已执行", line.quantity() + " / " + line.fulfilled() + " 件", "金额", money(line.amount()))));
            app.show(order.id(), "演示单据 · " + kind.title, badge(order.status()),
                    propertyList("往来单位", order.party(), "仓库", order.warehouse().title, "金额", money(order.total())),
                    text("履约进度", "section-title"), steps,
                    text("已执行 " + order.completed() + " / " + order.planned() + " 件", "muted"), progress,
                    text("商品明细", "section-title"), lines, actions);
        });
    }

    private Node orderChange(Order order, String title, Status next, String id) {
        return button(title, id, next == Status.DRAFT || next == Status.REJECTED ? "secondary" : "primary", () -> app.safe(() -> {
            repo.changeOrder(order.center(), order.id(), next);
            app.refresh();
            orderDetail(order.center(), order.id());
            app.message("已更新演示单据：" + next.title, false);
        }));
    }

    private void fulfillment(Order order) {
        record Choice(int index, String title) { @Override public String toString() { return title; } }
        var choices = new ArrayList<Choice>();
        for (int i = 0; i < order.lines().size(); i++) {
            var line = order.lines().get(i);
            if (line.fulfilled() < line.quantity()) choices.add(new Choice(i, name(line.sku()) + " · 剩余 " + (line.quantity() - line.fulfilled())));
        }
        var line = select("fulfill-line", choices);
        var qty = field("fulfill-qty", "本批整数数量");
        app.form(order.center() == Center.PURCHASE ? "模拟部分收货" : "模拟分批出库",
                order.id() + " · 本批更新演示库存与未结金额。", "确认本批数量", () -> {
            repo.fulfill(order.center(), order.id(), line.getValue().index(), units(qty));
            app.refresh(); orderDetail(order.center(), order.id()); app.message("已登记本批履约，并更新演示库存和往来余额。", false);
        }, fieldLabel("商品明细", line), fieldLabel("本批数量", qty));
    }

    List<Node> inventory() {
        var stock = repo.stock();
        var transfer = repo.transfers();
        var selected = app.tab().isBlank() ? "库存查询" : app.tab();
        var totals = stats(stat("可用库存", stock.stream().mapToInt(Stock::available).sum() + " 件", "可用于履约"),
                stat("实物库存", stock.stream().mapToInt(Stock::physical).sum() + " 件", "含待检、破损与不可售"),
                stat("可见在途", transfer.stream().filter(t -> !t.arrived()).mapToInt(Transfer::quantity).sum() + " 件", "仅统计可追溯的调拨"),
                stat("库存异常", stock.stream().filter(s -> s.available() < 16).count() + " 项", "可用库存少于 16 件"));
        var tabs = app.tabs("库存查询", "总览", "库存查询", "库存流水", "在途", "调拨", "盘点", "报损", "领退料", "质量", "异常");
        Node content = switch (selected) {
            case "总览" -> list(repo.warehouses().stream().map(wh -> {
                var local = stock.stream().filter(s -> s.warehouse() == wh).toList();
                var available = Integer.toString(local.stream().mapToInt(Stock::available).sum());
                var physical = Integer.toString(local.stream().mapToInt(Stock::physical).sum());
                var inspection = Integer.toString(local.stream().mapToInt(Stock::inspection).sum());
                var damaged = Integer.toString(local.stream().mapToInt(Stock::damaged).sum());
                var unsaleable = Integer.toString(local.stream().mapToInt(Stock::unsaleable).sum());
                return new Record(() -> app.show(wh.title, "演示仓储分布", propertyList("实物", physical, "可用", available,
                        "待检", inspection, "破损", damaged, "不可售", unsaleable),
                        app.notificationLink("查看库存查询", Center.INVENTORY, "库存查询")),
                        wh.title, available, physical, inspection, damaged, unsaleable);
            }).toList(), null, null, List.of(), col("仓库", 220), num("可用", 115), num("实存", 115),
                    num("待检", 110), num("破损", 110), num("不可售", 110));
            case "库存流水" -> list(repo.ledger().stream().map(this::ledgerRow).toList(), null, null, List.of(),
                    col("业务类型", 135), col("商品 SKU", 150), col("本仓", 160), num("数量变化", 105),
                    col("来源单据", 160), col("关联仓", 140));
            case "在途", "调拨" -> list(transfer.stream().filter(t -> !selected.equals("在途") || !t.arrived()).map(t ->
                    new Record(() -> transferDetail(t), t.id(), name(t.sku()), t.source().title, t.target().title,
                            Integer.toString(t.quantity()), t.arrived() ? "已完成" : "在途")).toList(),
                    repo.writable(Center.INVENTORY) && repo.warehouses().size() == 2 ? this::transferForm : null,
                    "新建演示调拨", List.of("全部状态", "在途", "已完成"), col("调拨单", 155), col("商品", 165),
                    col("调出仓", 145), col("调入仓", 145), num("数量", 95), status("状态", 105));
            case "盘点", "报损", "领退料" -> list(repo.ledger().stream().filter(v -> selected.equals("领退料")
                            ? List.of("领料", "退料").contains(v.type()) : v.type().equals(selected)).map(this::ledgerRow).toList(),
                    repo.writable(Center.INVENTORY) ? () -> inventoryJob(selected) : null, "登记演示作业", List.of(),
                    col("作业", 120), col("SKU", 150), col("仓库", 170), num("变化", 110), col("单号", 155), col("关联仓", 140));
            default -> list(stock.stream().filter(s -> selected.equals("异常") ? s.available() < 16
                            : !selected.equals("质量") || s.inspection() + s.damaged() + s.unsaleable() > 0).map(s ->
                    new Record(() -> stockDetail(s), s.sku(), s.name(), s.warehouse().title, "" + s.available(), "" + s.physical(),
                            "" + s.inspection(), "" + s.damaged(), "" + s.unsaleable(), money(s.unitCost()))).toList(),
                    null, null, List.of(), col("商品 SKU", 140), col("商品名称", 150), col("仓库", 140), num("可用", 70),
                    num("实存", 70), num("待检", 70), num("破损", 70), num("不可售", 80), num("单位成本", 110));
        };
        return List.of(totals, tabs, content);
    }

    void stockDetail(Stock chosen) {
        app.safe(() -> {
            var stock = repo.stock().stream().filter(s -> s.sku().equals(chosen.sku()) && s.warehouse() == chosen.warehouse())
                    .findFirst().orElseThrow(() -> new SecurityException("该 SKU 的仓库不可查看。"));
            var actions = flow();
            app.show(stock.name(), stock.sku() + " · " + stock.warehouse().title,
                    propertyList("可用库存", stock.available() + " 件", "实物库存", stock.physical() + " 件",
                            "待检", stock.inspection() + " 件", "破损", stock.damaged() + " 件",
                            "不可售", stock.unsaleable() + " 件", "单位成本", money(stock.unitCost())),
                    actions);
            actions.getChildren().add(button("查看该仓流水", "sku-ledger", "primary", () -> {
                        var rows = box(8, null);
                        repo.ledger().stream().filter(v -> v.sku().equals(stock.sku()) && v.warehouse().equals(stock.warehouse().title))
                                .forEach(v -> rows.getChildren().add(button(v.type() + " · " + signed(v.quantity()) + " 件",
                                        null, "notification-link", () -> movement(v))));
                        if (rows.getChildren().isEmpty()) rows.getChildren().add(wrap("该仓当前无演示流水。", "muted"));
                        app.show("SKU 库存流水", stock.name() + " · " + stock.warehouse().title, rows);
                    }));
            if (stock.inspection() > 0 && repo.writable(Center.INVENTORY)) {
                actions.getChildren().add(button("模拟质量处置", "inspect-stock", "secondary", () -> {
                    var quantity = field("inspect-qty", "最多 " + stock.inspection() + " 件");
                    var result = select("inspect-result", List.of("转可用库存", "转破损库存", "转不可售库存"));
                    app.form("模拟质量处置", stock.name() + " · 不改变总实物数量", "确认质量结果", () -> {
                        repo.inspectStock(stock.sku(), stock.warehouse(), units(quantity),
                                QualityOutcome.values()[result.getSelectionModel().getSelectedIndex()]);
                        app.refresh(); stockDetail(stock); app.message("待检库存已调整。", false);
                    }, fieldLabel("本次质检数量", quantity), fieldLabel("处理结果", result));
                }));
            }
        });
    }

    private Record ledgerRow(LedgerView v) {
        return new Record(() -> movement(v), v.type(), v.sku(), v.warehouse(), signed(v.quantity()), v.reference(), v.peer());
    }

    private void movement(LedgerView v) {
        app.safe(() -> {
            if (!repo.ledger().contains(v)) throw new SecurityException("当前身份无法查看该流水。");
            var link = repo.transfers().stream().filter(t -> t.id().equals(v.reference())).findFirst();
            var actions = flow();
            link.ifPresent(t -> actions.getChildren().add(button("追溯调拨", "movement-source", "primary", () -> transferDetail(t))));
            for (Center kind : List.of(Center.PURCHASE, Center.SALES)) {
                if (repo.readable(kind) && repo.orders(kind).stream().anyMatch(o -> o.id().equals(v.reference()))) {
                    actions.getChildren().add(button("追溯订单", "movement-source", "primary", () -> orderDetail(kind, v.reference())));
                }
            }
            app.show(v.type(), "演示流水 · " + v.warehouse(), propertyList("SKU", v.sku(), "数量变化",
                    signed(v.quantity()) + " 件", "业务来源", v.reference(), "关联仓", v.peer()), actions);
        });
    }

    private void transferForm() {
        var sku = select("transfer-sku", List.of(SKU));
        var source = select("transfer-from", repo.warehouses());
        var target = select("transfer-to", repo.warehouses());
        if (target.getItems().size() > 1) target.getSelectionModel().select(1);
        var qty = field("transfer-qty", "正整数");
        app.form("新建演示调拨", "调出先进入在途，确认调入后才计入目标仓。", "模拟调出", () -> {
            var created = repo.ship(sku.getValue(), source.getValue(), target.getValue(), units(qty));
            app.refresh(); transferDetail(created); app.message("演示库存已从源仓转入在途。", false);
        }, fieldLabel("商品 SKU", sku), fieldLabel("调出仓", source), fieldLabel("调入仓", target), fieldLabel("数量", qty));
    }

    private void transferDetail(Transfer chosen) {
        app.safe(() -> {
            var t = repo.transfers().stream().filter(row -> row.id().equals(chosen.id())).findFirst()
                    .orElseThrow(() -> new SecurityException("该演示调拨不可查看。"));
            var actions = flow();
            if (!t.arrived() && repo.writable(Center.INVENTORY)) actions.getChildren().add(button("模拟确认调入",
                    "transfer-receive", "primary", () -> app.safe(() -> {
                        repo.receive(t.id()); app.refresh(); transferDetail(t); app.message("在途数量已进入演示目标仓。", false);
                    })));
            app.show(t.id(), "演示调拨 · " + (t.arrived() ? "已完成" : "在途"), propertyList("商品", name(t.sku()),
                    "调出仓", t.source().title, "调入仓", t.target().title, "总数量", t.quantity() + " 件",
                    "在途", (t.arrived() ? 0 : t.quantity()) + " 件"), actions);
        });
    }

    private void inventoryJob(String page) {
        var sku = select("job-sku", List.of(SKU));
        var warehouse = select("job-warehouse", repo.warehouses());
        var type = select("job-type", page.equals("领退料") ? List.of("领料", "退料") : List.of(page));
        var qty = field("job-qty", "正整数");
        app.form("登记库存作业", "盘点填盘后可用数量；其他作业填本次变动数量。", "登记演示数量", () -> {
            repo.inventoryAdjustment(type.getValue(), sku.getValue(), warehouse.getValue(), units(qty));
            app.closeDrawer(); app.refresh(); app.message("已登记库存作业，可在演示流水中追溯。", false);
        }, fieldLabel("作业类型", type), fieldLabel("商品 SKU", sku), fieldLabel("仓库", warehouse), fieldLabel("数量", qty));
    }

    List<Node> funds() {
        var items = repo.openItems();
        var selected = app.tab().isBlank() ? "应收" : app.tab();
        var summary = stats(stat("资金账户", money(repo.accountBalance()), "DEMO · 经营账户"),
                stat("应收余额", money(balance(items, true)), "当前可见未收"),
                stat("应付余额", money(balance(items, false)), "当前可见未付"),
                stat("收付流水", repo.funds().size() + " 笔", "本会话可追溯"));
        var tabs = app.tabs("应收", "账户", "资金流水", "应收", "应付", "预收预付", "对账");
        var content = switch (selected) {
            case "账户" -> list(List.of(new Record(() -> app.show("DEMO · 经营账户", "演示人民币账户",
                            propertyList("当前余额", money(repo.accountBalance()), "币种", "人民币"),
                            button("查看资金流水", null, "primary", () -> app.route(Center.FUNDS, "资金流水"))),
                            "DEMO · 经营账户", "人民币", money(repo.accountBalance()), "正常")), null, null, List.of(),
                    col("账户", 285), col("币种", 140), num("余额", 200), status("状态", 125));
            case "资金流水" -> list(repo.funds().stream().map(v -> new Record(() -> app.show(v.id(), "演示资金流水",
                            propertyList("账户", v.account(), "关联单据", v.item(), "资金变化", money(v.amount()), "用途", v.description())),
                            v.id(), v.account(), v.description(), v.item(), money(v.amount()))).toList(), null, null, List.of(),
                    col("流水号", 155), col("账户", 190), col("用途", 140), col("核销单据", 145), num("资金变化", 155));
            case "预收预付" -> list(repo.prepayments().stream().map(p -> new Record(() ->
                            app.show(p.id(), "预收预付 · 演示样例", propertyList("往来单位", p.party(), "类型", p.type(),
                                    "原始金额", money(p.amount()), "未分配金额", money(p.unused())),
                                    wrap("此样例不自动参加资金账户或应收应付计算。", "muted")),
                            p.id(), p.party(), p.type(), money(p.amount()), money(p.unused()))).toList(),
                    null, null, List.of(), col("单号", 165), col("往来单位", 220), col("类型", 100),
                    num("原始金额", 145), num("未分配", 145));
            default -> list(items.stream().filter(i -> selected.equals("对账") || i.receivable() == selected.equals("应收"))
                            .map(i -> new Record(() -> openItem(i.id()), i.id(), i.party(), i.receivable() ? "应收" : "应付",
                                    money(i.original()), money(i.remaining()), i.remaining().signum() == 0 ? "已结清" : "待核销")).toList(),
                    null, null, List.of("全部状态", "待核销", "已结清"), col("往来单据", 160), col("往来单位", 200),
                    col("类型", 90), num("原始金额", 125), num("未结金额", 125), status("状态", 110));
        };
        return List.of(summary, tabs, content);
    }

    private void openItem(String id) {
        app.safe(() -> {
            var item = repo.openItems().stream().filter(i -> i.id().equals(id)).findFirst()
                    .orElseThrow(() -> new SecurityException("当前没有权限查看该演示往来项。"));
            var actions = flow();
            if (item.remaining().signum() > 0 && repo.writable(Center.FUNDS)) {
                var label = item.receivable() ? "模拟收款并核销" : "模拟付款并核销";
                actions.getChildren().add(button(label, "settle", "primary", () -> {
                    var amount = field("settle-amount", "输入本次核销金额");
                    app.form(label, id + " · 当前未结 " + money(item.remaining()), "确认演示核销", () -> {
                        var remaining = repo.settle(id, amount(amount));
                        app.refresh(); openItem(id);
                        app.message("核销已登记；剩余 " + money(remaining.remaining()) + "。", false);
                    }, fieldLabel("本次金额", amount));
                }));
            }
            app.show(id, item.receivable() ? "演示应收" : "演示应付", propertyList("往来单位", item.party(),
                    "原始金额", money(item.original()), "未结金额", money(item.remaining()),
                    "已核销", money(item.original().subtract(item.remaining()))), actions);
        });
    }

    List<Node> returns() {
        String selected = app.tab().isBlank() ? "全部退货" : app.tab();
        var all = repo.returns();
        var tabs = app.tabs("全部退货", "全部退货", "采购退货", "销售退货", "审核", "质量", "客户退款", "供应商退款", "合并与分配", "冲正", "历史");
        var rows = all.stream().filter(r -> switch (selected) {
            case "采购退货", "供应商退款" -> r.kind().equals("采购退货");
            case "销售退货", "客户退款" -> r.kind().equals("销售退货");
            case "审核" -> r.status() == Status.REVIEW;
            case "质量" -> r.status() == Status.APPROVED || r.status() == Status.PARTIAL;
            case "合并与分配" -> r.status() == Status.PARTIAL;
            case "冲正" -> r.status() == Status.DONE || r.status() == Status.REVERSED;
            default -> true;
        }).map(r -> new Record(() -> returnDetail(r.id()), r.id(), r.kind(), r.party(), name(r.sku()),
                r.status().title, money(r.amount()))).toList();
        return List.of(stats(stat("可见退货", all.size() + " 单", "合成单据"), stat("待审核",
                all.stream().filter(r -> r.status() == Status.REVIEW).count() + " 单", "待确认"),
                stat("部分执行", all.stream().filter(r -> r.status() == Status.PARTIAL).count() + " 单", "仍需处理")),
                tabs, list(rows, repo.writable(Center.RETURNS) ? this::returnForm : null, "新建退货", STATES,
                        col("退货单", 150), col("类型", 120), col("往来单位", 165), col("商品", 145), status("状态", 105), num("金额", 140)));
    }

    private void returnForm() {
        var type = select("return-kind", List.of("销售退货", "采购退货"));
        var party = select("return-party", List.of(CUSTOMERS));
        type.valueProperty().addListener((o, a, b) -> {
            party.getItems().setAll(List.of(b.equals("采购退货") ? SUPPLIERS : CUSTOMERS));
            party.getSelectionModel().selectFirst();
        });
        var sku = select("return-sku", List.of(SKU));
        var warehouse = select("return-warehouse", repo.warehouses());
        var qty = field("return-qty", "正整数");
        app.form("新建演示退货", "按演示单价生成草稿，不生成真实退款或会计分录。", "保存退货草稿", () -> {
            var item = repo.createReturn(type.getValue(), party.getValue(), sku.getValue(), warehouse.getValue(), units(qty));
            app.route(Center.RETURNS, "全部退货"); returnDetail(item.id()); app.message("演示退货草稿已保存。", false);
        }, fieldLabel("退货类型", type), fieldLabel("往来单位", party), fieldLabel("SKU", sku),
                fieldLabel("仓库", warehouse), fieldLabel("数量", qty));
    }

    private void returnDetail(String id) {
        app.safe(() -> {
            var r = repo.returns().stream().filter(i -> i.id().equals(id)).findFirst()
                    .orElseThrow(() -> new SecurityException("该演示退货不可查看。"));
            var actions = flow();
            if (repo.writable(Center.RETURNS)) {
                switch (r.status()) {
                    case DRAFT -> actions.getChildren().add(returnAction(id, "提交审核", Status.REVIEW));
                    case REVIEW -> actions.getChildren().addAll(returnAction(id, "模拟审核", Status.APPROVED), returnAction(id, "撤回", Status.DRAFT));
                    case APPROVED -> actions.getChildren().addAll(returnAction(id, "登记质量处理", Status.PARTIAL),
                            button("分配退款", "return-refund", "primary", () -> refundForm(r)));
                    case PARTIAL -> actions.getChildren().add(button("分配退款", "return-refund", "primary", () -> refundForm(r)));
                    default -> { }
                }
            }
            var history = box(7, null);
            for (var batch : repo.refundHistory(id)) {
                history.getChildren().add(button(batch.id() + (batch.reversed() ? " · 已冲正" : " · 查看分配"),
                        null, "notification-link", () -> refundDetail(batch, id)));
            }
            app.show(r.id(), r.kind() + " · 演示状态流转", badge(r.status()),
                    propertyList("往来单位", r.party(), "商品", name(r.sku()), "业务仓", r.warehouse().title,
                            "数量", r.quantity() + " 件", "演示金额", money(r.amount()), "未退金额", money(repo.remainingRefund(id))),
                    wrap("退款分配只更新演示退货记录；不写资金账户或真实凭证。", "muted"), actions,
                    text("退款批次", "section-title"), history.getChildren().isEmpty() ? text("暂无批次", "muted") : history);
        });
    }

    private void refundForm(ReturnItem base) {
        record RefundInput(String id, TextField amount) {}
        var candidates = repo.returns().stream().filter(r -> r.kind().equals(base.kind()) && r.party().equals(base.party()))
                .filter(r -> r.status() == Status.APPROVED || r.status() == Status.PARTIAL)
                .sorted(java.util.Comparator.comparing(r -> !r.id().equals(base.id()))).limit(4).toList();
        var inputs = new ArrayList<RefundInput>();
        var fields = box(10, null);
        for (int i = 0; i < candidates.size(); i++) {
            var r = candidates.get(i);
            var amount = field("refund-amount-" + i, "留空表示不参与该批");
            if (r.id().equals(base.id())) amount.setText(repo.remainingRefund(r.id()).toPlainString());
            inputs.add(new RefundInput(r.id(), amount));
            fields.getChildren().add(fieldLabel(r.id() + " · 未退 " + money(repo.remainingRefund(r.id())), amount));
        }
        app.form("模拟退款分配", "同往来单位、同类型可合并。每笔不超过未退金额。", "确认分配", () -> {
            var allocations = inputs.stream().filter(i -> !i.amount().getText().isBlank())
                    .map(i -> new Allocation(i.id(), amount(i.amount()))).toList();
            var batch = repo.refund(allocations);
            app.refresh(); refundDetail(batch, allocations.getFirst().returnId()); app.message("已登记退款分配 " + batch.id(), false);
        }, fields);
    }

    private void refundDetail(RefundBatch batch, String id) {
        app.safe(() -> {
            var live = repo.refundHistory(id).stream().filter(b -> b.id().equals(batch.id())).findFirst()
                    .orElseThrow(() -> new SecurityException("当前身份不可查看完整分配。"));
            var allocations = box(4, null);
            live.allocations().forEach(a -> allocations.getChildren().add(propertyList(a.returnId(), money(a.amount()))));
            var actions = flow(button("返回退货单", null, "secondary", () -> returnDetail(id)));
            if (!live.reversed() && repo.writable(Center.RETURNS)) actions.getChildren().add(
                    button("模拟冲正", "return-reversed", "secondary", () -> app.form("冲正演示退款批次",
                            "确认后将恢复各原退货单的未退金额。", "确认模拟冲正", () -> {
                                repo.reverseRefund(live.id(), id); app.refresh(); returnDetail(id);
                                app.message("演示退款批次已冲正。", false);
                            })));
            app.show(live.id(), live.reversed() ? "已冲正 · 仅演示" : "退款分配明细 · 仅演示", allocations, actions);
        });
    }

    private Node returnAction(String id, String label, Status status) {
        return button(label, "return-" + status.name().toLowerCase(java.util.Locale.ROOT), "secondary", () -> app.safe(() -> {
            repo.changeReturn(id, status); app.refresh(); returnDetail(id); app.message("退货状态已更新为：" + status.title, false);
        }));
    }

    private Node list(List<Record> rows, Runnable create, String label, List<String> states, Column... cols) {
        return records(List.of(cols), rows, states, create, label, app.scale());
    }
    private static long count(List<Order> orders, Status status) { return orders.stream().filter(o -> o.status() == status).count(); }
    static BigDecimal balance(List<OpenItem> items, boolean receivable) {
        return items.stream().filter(i -> i.receivable() == receivable).map(OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    static Column col(String title, int width) { return new Column(title, width); }
    static Column num(String title, int width) { return new Column(title, width, "num"); }
    static Column status(String title, int width) { return new Column(title, width, "status"); }
    private static String signed(int value) { return (value > 0 ? "+" : "") + value; }
}

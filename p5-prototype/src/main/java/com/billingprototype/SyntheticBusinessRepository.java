package com.billingprototype;

import static com.billingprototype.Model.*;
import static com.billingprototype.SyntheticDataProvider.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Only boundary used by the prototype. It has no external storage or connector. */
final class SyntheticBusinessRepository {
    private PrototypeStateStore data;
    private final SyntheticPermissionProvider permission;
    private final SyntheticSessionProvider session;
    private final SyntheticScenarioProvider scenarios;

    SyntheticBusinessRepository(SyntheticDataProvider provider, SyntheticPermissionProvider permission,
                                SyntheticSessionProvider session) {
        this(provider, permission, session, new SyntheticScenarioProvider());
    }

    SyntheticBusinessRepository(SyntheticDataProvider provider, SyntheticPermissionProvider permission,
                                SyntheticSessionProvider session, SyntheticScenarioProvider scenarios) {
        this.scenarios = scenarios;
        this.data = provider == null ? null : provider.fresh(scenarios == null
                ? DemoScenario.NORMAL : scenarios.current());
        this.permission = permission;
        this.session = session;
    }

    DemoScenario scenario() { return scenarios == null ? DemoScenario.NORMAL : scenarios.current(); }

    void switchScenario(DemoScenario next) {
        if (session == null || session.current() != Role.ADMIN) {
            throw new SecurityException("只有演示管理员可以切换场景。");
        }
        if (next == null || next == scenarios.current()) return;
        scenarios.switchTo(next);
        data = new SyntheticDataProvider().fresh(next);
    }


    private Role role() { return session == null ? null : session.current(); }
    boolean readable(Center center) { return data != null && permission != null && permission.canRead(role(), center); }
    boolean writable(Center center) { return readable(center) && permission.canWrite(role(), center); }
    boolean costsVisible() { return readable(Center.INVENTORY) && permission.canCost(role()); }
    List<Warehouse> warehouses() {
        if (!readable(Center.INVENTORY)) return List.of();
        return List.of(Warehouse.values()).stream().filter(this::local).toList();
    }

    private boolean local(Warehouse warehouse) { return permission != null && permission.canSee(role(), warehouse); }
    private void read(Center center) {
        if (!readable(center)) throw new SecurityException("当前演示身份没有查看权限。");
    }
    private void write(Center center) {
        if (!writable(center)) throw new SecurityException("当前演示身份无操作权限。");
    }
    private void requireWarehouse(Warehouse warehouse) {
        if (!local(warehouse)) throw new SecurityException("当前演示身份未获授权访问该仓。");
    }

    List<Order> orders(Center center) {
        if (center != Center.PURCHASE && center != Center.SALES) throw new IllegalArgumentException("选择订单类型。");
        read(center);
        return data.orders.stream().filter(o -> o.center() == center && local(o.warehouse())).toList();
    }

    Order createOrder(Center center, String party, Warehouse warehouse, List<Line> lines) {
        write(center);
        if (center != Center.PURCHASE && center != Center.SALES) throw new IllegalArgumentException("请选择订单类型。");
        requireWarehouse(warehouse);
        if (party == null || contacts(center).stream().noneMatch(c -> c.warehouse() == warehouse && c.name().equals(party))
                || lines == null || lines.isEmpty() || lines.size() > 8) {
            throw new IllegalArgumentException("请选择演示往来单位，并添加 1–8 条商品明细。");
        }
        for (Line line : lines) {
            if (line.fulfilled() != 0) throw new IllegalArgumentException("新订单不能带有履约数量。");
            stockAt(line.sku(), warehouse);
        }
        var value = new Order(data.nextId(center == Center.PURCHASE ? "PO" : "SO"), center, party, warehouse,
                DATE, Status.DRAFT, lines);
        data.orders.addFirst(value);
        return value;
    }

    List<Contact> contacts(Center kind) {
        read(kind);
        return contactsInternal(kind).stream().filter(c -> local(c.warehouse())).toList();
    }

    private List<Contact> contactsInternal(Center kind) {
        return switch (kind) {
            case PURCHASE -> data.suppliers;
            case SALES -> data.customers;
            default -> throw new IllegalArgumentException("请选择供应商或客户。");
        };
    }

    void saveContact(Center kind, Warehouse warehouse, String name, String note, boolean editing) {
        write(kind);
        requireWarehouse(warehouse);
        String suffix = "（演示）";
        String value = name == null ? "" : name.strip();
        String alias = value.endsWith(suffix) ? value.substring(0, value.length() - suffix.length()).strip() : value;
        if (alias.isBlank() || alias.length() > 34 || note == null || note.length() > 120) {
            throw new IllegalArgumentException("请填写 1–34 字的演示名称，备注不超过 120 字。");
        }
        String key = alias + suffix;
        var list = contactsInternal(kind);
        var previous = list.stream().filter(c -> c.warehouse() == warehouse && c.name().equals(key)).findFirst();
        if (editing != previous.isPresent()) throw new IllegalArgumentException(editing ? "演示往来单位不可编辑。" : "该仓已有同名演示单位。");
        var contact = new Contact(key, warehouse, note.strip());
        if (previous.isPresent()) list.set(list.indexOf(previous.get()), contact);
        else list.addFirst(contact);
    }

    Order order(Center center, String id) {
        return orders(center).stream().filter(o -> o.id().equals(id)).findFirst()
                .orElseThrow(() -> new SecurityException("该演示订单不可查看。"));
    }

    Order changeOrder(Center center, String id, Status next) {
        write(center);
        Order current = order(center, id);
        boolean valid = switch (current.status()) {
            case DRAFT, REJECTED -> next == Status.REVIEW;
            case REVIEW -> next == Status.APPROVED || next == Status.REJECTED || next == Status.DRAFT;
            default -> false;
        };
        if (!valid) throw new IllegalStateException("当前状态不允许执行此操作。");
        return replaceOrder(current, current.next(next, current.lines()));
    }

    Order fulfill(Center center, String id, int lineIndex, int quantity) {
        write(center);
        Order current = order(center, id);
        if (current.status() != Status.APPROVED && current.status() != Status.PARTIAL) {
            throw new IllegalStateException("请先审核订单。");
        }
        if (lineIndex < 0 || lineIndex >= current.lines().size()) throw new IllegalArgumentException("请选择明细。");
        Line line = current.lines().get(lineIndex);
        if (quantity < 1 || quantity > line.quantity() - line.fulfilled()) {
            throw new IllegalArgumentException("执行数量必须大于 0 且不能超过明细剩余数量。");
        }
        boolean sales = center == Center.SALES;
        int delta = sales ? -quantity : quantity;
        adjustStock(line.sku(), current.warehouse(), delta);
        data.moves.addFirst(new Move(data.nextId("MV"), line.sku(), current.warehouse(), null, id,
                sales ? "销售出库" : "采购入库", delta));
        BigDecimal amount = line.price().multiply(BigDecimal.valueOf(quantity));
        data.openItems.addFirst(new OpenItem(data.nextId(sales ? "AR" : "AP"), current.party(), sales, amount,
                amount, SyntheticDataProvider.DATE));
        var updatedLines = new java.util.ArrayList<>(current.lines());
        updatedLines.set(lineIndex, line.withFulfilled(quantity));
        Status state = current.completed() + quantity == current.planned() ? Status.DONE : Status.PARTIAL;
        return replaceOrder(current, current.next(state, updatedLines));
    }

    private Order replaceOrder(Order previous, Order next) {
        data.orders.set(data.orders.indexOf(previous), next);
        return next;
    }

    List<Stock> stock() {
        read(Center.INVENTORY);
        return data.stock.stream().filter(s -> local(s.warehouse())).map(s -> costsVisible() ? s
                : new Stock(s.sku(), s.name(), s.warehouse(), s.available(), s.inspection(), s.damaged(), s.unsaleable(), null)).toList();
    }

    private Stock stockAt(String sku, Warehouse warehouse) {
        return data.stock.stream().filter(s -> s.sku().equals(sku) && s.warehouse() == warehouse).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("请选择有效商品和仓库。"));
    }

    private void adjustStock(String sku, Warehouse warehouse, int delta) {
        Stock old = stockAt(sku, warehouse);
        if (old.available() + delta < 0) throw new IllegalArgumentException("可用库存不足。");
        data.stock.set(data.stock.indexOf(old), old.delta(delta));
    }

    List<LedgerView> ledger() {
        read(Center.INVENTORY);
        return data.moves.stream().filter(move -> local(move.warehouse())).map(move -> {
            boolean linked = move.peer() == null || local(move.peer());
            return new LedgerView(move.type(), move.sku(), move.warehouse().title, move.delta(),
                    linked ? move.reference() : "受限业务单据", linked && move.peer() != null ? move.peer().title : "—");
        }).toList();
    }

    List<Transfer> transfers() {
        read(Center.INVENTORY);
        return data.transfers.stream().filter(t -> local(t.source()) && local(t.target())).toList();
    }

    Transfer ship(String sku, Warehouse source, Warehouse target, int quantity) {
        write(Center.INVENTORY);
        requireWarehouse(source);
        requireWarehouse(target);
        if (source == target || quantity < 1) throw new IllegalArgumentException("请选择不同仓库，并填写正数数量。");
        stockAt(sku, target);
        adjustStock(sku, source, -quantity);
        var transfer = new Transfer(data.nextId("TR"), sku, source, target, quantity, false);
        data.transfers.addFirst(transfer);
        data.moves.addFirst(new Move(data.nextId("MV"), sku, source, target, transfer.id(), "调拨出库", -quantity));
        return transfer;
    }

    void receive(String id) {
        write(Center.INVENTORY);
        Transfer current = transfers().stream().filter(t -> t.id().equals(id)).findFirst()
                .orElseThrow(() -> new SecurityException("当前演示身份无法操作该调拨。"));
        if (current.arrived()) throw new IllegalStateException("该调拨已经入库。");
        adjustStock(current.sku(), current.target(), current.quantity());
        data.transfers.set(data.transfers.indexOf(current), new Transfer(current.id(), current.sku(),
                current.source(), current.target(), current.quantity(), true));
        data.moves.addFirst(new Move(data.nextId("MV"), current.sku(), current.target(), current.source(),
                current.id(), "调拨入库", current.quantity()));
    }

    void inventoryAdjustment(String type, String sku, Warehouse warehouse, int quantity) {
        write(Center.INVENTORY);
        requireWarehouse(warehouse);
        if (quantity < 1 || quantity > 10000) throw new IllegalArgumentException("数量必须在 1–10,000 之间。");
        int delta = switch (type) {
            case "盘点" -> quantity - stockAt(sku, warehouse).available();
            case "报损", "领料" -> -quantity;
            case "退料" -> quantity;
            default -> throw new IllegalArgumentException("未知演示作业。");
        };
        adjustStock(sku, warehouse, delta);
        data.moves.addFirst(new Move(data.nextId("MV"), sku, warehouse, null, data.nextId("IV"), type, delta));
    }

    void inspectStock(String sku, Warehouse warehouse, int quantity, QualityOutcome outcome) {
        write(Center.INVENTORY);
        requireWarehouse(warehouse);
        var old = stockAt(sku, warehouse);
        if (outcome == null || quantity < 1 || quantity > old.inspection()) throw new IllegalArgumentException("请选择质检结果，数量不能超过待检数量。");
        var next = new Stock(sku, old.name(), warehouse, old.available() + (outcome == QualityOutcome.SALEABLE ? quantity : 0),
                old.inspection() - quantity, old.damaged() + (outcome == QualityOutcome.DAMAGED ? quantity : 0),
                old.unsaleable() + (outcome == QualityOutcome.UNSALEABLE ? quantity : 0), old.unitCost());
        data.stock.set(data.stock.indexOf(old), next);
        data.moves.addFirst(new Move(data.nextId("MV"), sku, warehouse, null, data.nextId("QC"),
                switch (outcome) { case SALEABLE -> "质检转可用"; case DAMAGED -> "质检转破损"; case UNSALEABLE -> "质检转不可售"; },
                outcome == QualityOutcome.SALEABLE ? quantity : 0));
    }

    List<OpenItem> openItems() { read(Center.FUNDS); return List.copyOf(data.openItems); }
    List<FundFlow> funds() { read(Center.FUNDS); return List.copyOf(data.funds); }
    List<Prepayment> prepayments() { read(Center.FUNDS); return List.copyOf(data.prepayments); }
    BigDecimal accountBalance() {
        return funds().stream().map(FundFlow::amount).reduce(money(386500), BigDecimal::add);
    }

    OpenItem settle(String id, BigDecimal amount) {
        write(Center.FUNDS);
        var item = openItems().stream().filter(i -> i.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("该演示往来单据不可用。"));
        try { amount = amount.setScale(2, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException ex) { throw new IllegalArgumentException("金额最多保留两位小数。"); }
        if (amount.signum() <= 0 || amount.compareTo(item.remaining()) > 0) {
            throw new IllegalArgumentException("核销金额必须大于零且不能超过未结金额。");
        }
        if (!item.receivable() && amount.compareTo(accountBalance()) > 0) {
            throw new IllegalArgumentException("演示账户余额不足。");
        }
        var next = new OpenItem(item.id(), item.party(), item.receivable(), item.original(),
                item.remaining().subtract(amount), item.date());
        data.openItems.set(data.openItems.indexOf(item), next);
        data.funds.addFirst(new FundFlow(data.nextId("FD"), "DEMO · 经营账户", id,
                item.receivable() ? amount : amount.negate(), item.receivable() ? "客户收款核销" : "供应商付款核销"));
        return next;
    }

    List<ReturnItem> returns() {
        read(Center.RETURNS);
        return data.returns.stream().filter(r -> local(r.warehouse())).toList();
    }

    ReturnItem createReturn(String kind, String party, String sku, Warehouse warehouse, int quantity) {
        write(Center.RETURNS);
        requireWarehouse(warehouse);
        if (quantity < 1 || quantity > 10000) throw new IllegalArgumentException("数量必须在 1–10,000 之间。");
        stockAt(sku, warehouse);
        if (!List.of("采购退货", "销售退货").contains(kind) || party == null
                || contacts(kind.equals("采购退货") ? Center.PURCHASE : Center.SALES).stream()
                        .noneMatch(c -> c.warehouse() == warehouse && c.name().equals(party))) {
            throw new IllegalArgumentException("请选择退货类型和往来单位。");
        }
        var item = new ReturnItem(data.nextId("RT"), kind, party, sku, warehouse, quantity, money(80L * quantity), Status.DRAFT);
        data.returns.addFirst(item);
        return item;
    }

    void changeReturn(String id, Status status) {
        write(Center.RETURNS);
        var item = returns().stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> new SecurityException("该演示退货单不可用。"));
        boolean valid = switch (item.status()) {
            case DRAFT -> status == Status.REVIEW;
            case REVIEW -> status == Status.APPROVED || status == Status.DRAFT;
            case APPROVED -> status == Status.PARTIAL;
            default -> false;
        };
        if (!valid) throw new IllegalStateException("当前退货状态不能执行此操作。");
        data.returns.set(data.returns.indexOf(item), item.withStatus(status));
    }

    private ReturnItem findReturn(String id) {
        return returns().stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> new SecurityException("该演示退货不可查看。"));
    }

    BigDecimal remainingRefund(String id) { return findReturn(id).amount().subtract(refunded(id)); }

    private BigDecimal refunded(String id) {
        return data.refunds.stream().filter(batch -> !batch.reversed()).flatMap(batch -> batch.allocations().stream())
                .filter(a -> a.returnId().equals(id)).map(Allocation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    List<RefundBatch> refundHistory(String id) {
        findReturn(id);
        var visible = returns().stream().map(ReturnItem::id).toList();
        return data.refunds.stream().filter(b -> b.allocations().stream().anyMatch(a -> a.returnId().equals(id))
                && b.allocations().stream().allMatch(a -> visible.contains(a.returnId()))).toList();
    }

    RefundBatch refund(List<Allocation> allocations) {
        write(Center.RETURNS);
        if (allocations == null || allocations.isEmpty() || allocations.size() > 4
                || allocations.stream().map(Allocation::returnId).distinct().count() != allocations.size()) {
            throw new IllegalArgumentException("选择 1–4 笔不同的退款分配明细。");
        }
        var normalized = new java.util.ArrayList<Allocation>();
        String kind = null;
        String party = null;
        for (var allocation : allocations) {
            var item = findReturn(allocation.returnId());
            if (item.status() != Status.APPROVED && item.status() != Status.PARTIAL) {
                throw new IllegalStateException("只有待执行或部分执行的退货单可以分配退款。");
            }
            if (kind == null) { kind = item.kind(); party = item.party(); }
            if (!kind.equals(item.kind()) || !party.equals(item.party())) {
                throw new IllegalArgumentException("合并仅允许同往来单位和同退货类型。");
            }
            BigDecimal amount;
            try { amount = allocation.amount().setScale(2, RoundingMode.UNNECESSARY); }
            catch (ArithmeticException ex) { throw new IllegalArgumentException("退款最多保留两位小数。"); }
            if (amount.signum() <= 0 || amount.compareTo(remainingRefund(item.id())) > 0) {
                throw new IllegalArgumentException("退款金额必须大于零且不超过单据未退金额。");
            }
            normalized.add(new Allocation(item.id(), amount));
        }
        var result = new RefundBatch(data.nextId("RF"), normalized, false);
        data.refunds.addFirst(result);
        for (var allocation : normalized) {
            var item = findReturn(allocation.returnId());
            data.returns.set(data.returns.indexOf(item), item.withStatus(
                    remainingRefund(item.id()).signum() == 0 ? Status.DONE : Status.PARTIAL));
        }
        return result;
    }

    void reverseRefund(String batchId, String id) {
        write(Center.RETURNS);
        var batch = refundHistory(id).stream().filter(b -> b.id().equals(batchId) && !b.reversed()).findFirst()
                .orElseThrow(() -> new SecurityException("该演示退款批次不可冲正。"));
        data.refunds.set(data.refunds.indexOf(batch), new RefundBatch(batch.id(), batch.allocations(), true));
        for (var allocation : batch.allocations()) {
            var item = findReturn(allocation.returnId());
            data.returns.set(data.returns.indexOf(item), item.withStatus(
                    refunded(item.id()).signum() == 0 ? Status.REVERSED : Status.PARTIAL));
        }
    }

    List<SavedReport> reports() { read(Center.REPORTS); return List.copyOf(data.reportHistory); }

    boolean exportable() {
        return readable(Center.REPORTS) && permission != null && permission.canExport(role());
    }

    SavedReport saveReport(String name, ReportPlan plan) {
        write(Center.REPORTS);
        if (plan == null || plan.fields().isEmpty()) throw new IllegalArgumentException("请选择至少一个字段。");
        var saved = new SavedReport(data.nextId("RP"), reportName(name), plan);
        data.reportHistory.addFirst(saved);
        return saved;
    }

    SavedReport renameReport(String id, String name) {
        write(Center.REPORTS);
        var index = reportIndex(id);
        var renamed = new SavedReport(data.reportHistory.get(index).id(), reportName(name),
                data.reportHistory.get(index).plan());
        data.reportHistory.set(index, renamed);
        return renamed;
    }

    void deleteReport(String id) {
        write(Center.REPORTS);
        data.reportHistory.remove(reportIndex(id));
    }

    private int reportIndex(String id) {
        for (int i = 0; i < data.reportHistory.size(); i++) {
            if (data.reportHistory.get(i).id().equals(id)) return i;
        }
        throw new IllegalArgumentException("该演示方案不存在或已被删除。");
    }

    private static String reportName(String name) {
        var value = name == null ? "" : name.strip();
        if (value.isEmpty()) throw new IllegalArgumentException("请填写方案名称。");
        if (value.length() > 40) throw new IllegalArgumentException("方案名称最多 40 个字。");
        return value;
    }
}

package com.billing.ui.trade;

import javafx.application.Platform;
import com.billing.infra.BusinessException;
import com.billing.app.TradeServices;
import com.billing.domain.Money;
import com.billing.trade.audit.TradeAuditEvent;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeQualityRepository;
import com.billing.trade.repository.TradeRefundPaymentRepository;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeIdentityService;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderFulfillmentService;
import com.billing.trade.service.TradeOrderService;
import com.billing.trade.service.TradeInventoryOperationService;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeQualityService;
import com.billing.trade.service.TradeRefundService;
import com.billing.trade.service.TradeStocktakeService;
import com.billing.trade.service.TradeReturnService;
import com.billing.trade.security.TradeModule;
import com.billing.ui.ToastCenter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/** P4-R1 商贸写操作与业务详情对话框；所有写动作经商贸 Service。 */
public final class TradeActionDialogs {

    private TradeActionDialogs() {
    }

    // =====================================================================
    // 基础资料
    // =====================================================================

    public static void newUnit(TradeServices trade, TradeIdentityService identity, Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增计量单位");
        TextField code = new TextField(); code.setId("unitCode");
        TextField name = new TextField(); name.setId("unitName");
        TextField decimals = new TextField("0"); decimals.setId("unitDecimals");
        form(dialog, "编码", code, "名称", name, "小数位", decimals);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createUnit(actor(identity), code.getText(),
                    name.getText(), Integer.parseInt(decimals.getText().trim()));
            success("单位已创建。", done);
        } catch (RuntimeException e) {
            fail("新增单位失败", e);
        }
    }

    public static void editUnit(TradeServices trade, TradeIdentityService identity,
                                Unit unit, Runnable done) {
        Dialog<ButtonType> dialog = dialog("编辑计量单位");
        TextField code = new TextField(unit.code()); code.setId("unitCode");
        TextField name = new TextField(unit.name()); name.setId("unitName");
        TextField decimals = new TextField(Integer.toString(unit.decimalPlaces()));
        decimals.setId("unitDecimals");
        form(dialog, "编码", code, "名称", name, "小数位", decimals);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().updateUnit(actor(identity), unit.id(), code.getText(),
                    name.getText(), Integer.parseInt(decimals.getText().trim()));
            success("单位已保存。", done);
        } catch (RuntimeException e) {
            fail("保存单位失败", e);
        }
    }

    public static void showUnit(TradeServices trade, Unit unit) {
        info("计量单位详情", new String[][]{
                {"编码", unit.code()}, {"名称", unit.name()},
                {"小数位", Integer.toString(unit.decimalPlaces())},
                {"状态", statusLabel(unit.status())}});
    }

    public static void setUnitStatus(TradeServices trade, TradeIdentityService identity,
                                     Unit unit, Runnable done) {
        changeStatus(trade, identity, "计量单位", unit.name(), unit.status(),
                () -> trade.masterDataService().setUnitStatus(actor(identity), unit.id(),
                        toggle(unit.status())), done);
    }

    public static void newGoods(TradeServices trade, TradeIdentityService identity, Runnable done) {
        List<Unit> units = trade.masterData().listUnits().stream()
                .filter(u -> "ACTIVE".equals(u.status())).toList();
        if (units.isEmpty()) { ToastCenter.show("请先创建有效的计量单位。"); return; }
        Dialog<ButtonType> dialog = dialog("新增商品与 SKU");
        TextField code = new TextField(); code.setId("goodsCode");
        TextField name = new TextField(); name.setId("goodsName");
        TextField spec = new TextField(); spec.setId("goodsSpec");
        TextField barcode = new TextField(); barcode.setId("goodsBarcode");
        ComboBox<Unit> unit = combo(units, u -> u.code() + " " + u.name());
        unit.getSelectionModel().selectFirst();
        form(dialog, "编码", code, "名称", name, "规格", spec, "条码", barcode, "单位", unit);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createGoods(actor(identity), code.getText(),
                    name.getText(), unit.getValue().id(), spec.getText(), barcode.getText());
            success("商品与 SKU 已创建。", done);
        } catch (RuntimeException e) {
            fail("新增商品失败", e);
        }
    }

    public static void editGoods(TradeServices trade, TradeIdentityService identity,
                                 Goods goods, Runnable done) {
        Dialog<ButtonType> dialog = dialog("编辑商品");
        TextField code = new TextField(goods.code()); code.setId("goodsCode");
        TextField name = new TextField(goods.name()); name.setId("goodsName");
        TextField tax = new TextField(percent(goods.taxRateBp())); tax.setId("goodsTax");
        TextArea remark = new TextArea(goods.remark() == null ? "" : goods.remark());
        remark.setId("goodsRemark");
        remark.setPrefRowCount(3);
        form(dialog, "编码", code, "名称", name, "税率%", tax, "备注", remark);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().updateGoods(actor(identity), goods.id(), code.getText(),
                    name.getText(), basisPoints(tax.getText()), remark.getText());
            success("商品已保存。", done);
        } catch (RuntimeException e) {
            fail("保存商品失败", e);
        }
    }

    public static void showGoods(TradeServices trade, Goods goods) {
        List<Sku> skus = trade.masterData().listSkusByGoods(goods.id());
        List<Row> rows = new ArrayList<>();
        for (Sku sku : skus) {
            rows.add(new Row(sku.skuCode(), sku.spec() == null ? "" : sku.spec(),
                    statusLabel(sku.status())));
        }
        Dialog<ButtonType> dialog = detailDialog("商品详情 · " + goods.code());
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"商品编码", goods.code()}, {"商品名称", goods.name()},
                        {"状态", statusLabel(goods.status())},
                        {"税率", percent(goods.taxRateBp()) + "%"},
                        {"备注", goods.remark() == null ? "" : goods.remark()}}),
                title("关联 SKU"),
                table(rows, "SKU 编码", "规格", "状态"));
        dialog.getDialogPane().setContent(box);
        dialog.showAndWait();
    }

    public static void setGoodsStatus(TradeServices trade, TradeIdentityService identity,
                                      Goods goods, Runnable done) {
        changeStatus(trade, identity, "商品", goods.name(), goods.status(),
                () -> trade.masterDataService().setGoodsStatus(actor(identity), goods.id(),
                        toggle(goods.status())), done);
    }

    public static void editSku(TradeServices trade, TradeIdentityService identity, Sku sku,
                               Runnable done) {
        Dialog<ButtonType> dialog = dialog("编辑 SKU");
        TextField code = new TextField(sku.skuCode());
        TextField spec = new TextField(sku.spec() == null ? "" : sku.spec());
        form(dialog, "SKU 编码", code, "规格", spec);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().updateSku(actor(identity), sku.id(), code.getText(),
                    spec.getText());
            success("SKU 已保存。", done);
        } catch (RuntimeException e) {
            fail("保存 SKU 失败", e);
        }
    }

    public static void showSku(TradeServices trade, Sku sku) {
        Goods goods = trade.masterData().findGoodsById(sku.goodsId()).orElse(null);
        info("SKU 详情", new String[][]{
                {"SKU 编码", sku.skuCode()},
                {"规格", sku.spec() == null ? "" : sku.spec()},
                {"所属商品", goods == null ? Long.toString(sku.goodsId())
                        : goods.code() + " " + goods.name()},
                {"状态", statusLabel(sku.status())}});
    }

    public static void setSkuStatus(TradeServices trade, TradeIdentityService identity,
                                    Sku sku, Runnable done) {
        changeStatus(trade, identity, "SKU", sku.skuCode(), sku.status(),
                () -> trade.masterDataService().setSkuStatus(actor(identity), sku.id(),
                        toggle(sku.status())), done);
    }

    public static void newParty(TradeServices trade, TradeIdentityService identity, Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增往来单位");
        TextField code = new TextField(); code.setId("partyCode");
        TextField name = new TextField(); name.setId("partyName");
        TextField contact = new TextField(); contact.setId("partyContact");
        TextField phone = new TextField(); phone.setId("partyPhone");
        TextField address = new TextField(); address.setId("partyAddress");
        ComboBox<String> role = new ComboBox<>(
                FXCollections.observableArrayList("SUPPLIER", "CUSTOMER", "BOTH"));
        role.setId("partyRole");
        role.getSelectionModel().selectFirst();
        form(dialog, "编码", code, "名称", name, "角色", role,
                "联系人", contact, "电话", phone, "地址", address);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createParty(actor(identity), code.getText(),
                    name.getText(), role.getValue(), contact.getText(), phone.getText(),
                    address.getText());
            success("往来单位已创建。", done);
        } catch (RuntimeException e) {
            fail("新增往来单位失败", e);
        }
    }

    public static void editParty(TradeServices trade, TradeIdentityService identity, Party party,
                                 Runnable done) {
        Dialog<ButtonType> dialog = dialog("编辑往来单位");
        TextField code = new TextField(party.code()); code.setId("partyCode");
        TextField name = new TextField(party.name()); name.setId("partyName");
        TextField contact = new TextField(party.contact() == null ? "" : party.contact());
        contact.setId("partyContact");
        TextField phone = new TextField(party.phone() == null ? "" : party.phone());
        phone.setId("partyPhone");
        TextField address = new TextField(party.address() == null ? "" : party.address());
        address.setId("partyAddress");
        TextField taxNo = new TextField(party.taxNo() == null ? "" : party.taxNo());
        taxNo.setId("partyTaxNo");
        form(dialog, "编码", code, "名称", name, "联系人", contact,
                "电话", phone, "地址", address, "税号", taxNo);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().updateParty(actor(identity), party.id(), code.getText(),
                    name.getText(), contact.getText(), phone.getText(), address.getText(),
                    taxNo.getText());
            success("往来单位已保存。", done);
        } catch (RuntimeException e) {
            fail("保存往来单位失败", e);
        }
    }

    public static void showParty(TradeServices trade, Party party) {
        List<Row> history = new ArrayList<>();
        for (TradeOrderRepository.Order order : trade.orderService().search("PURCHASE", null,
                party.id(), null, null, null, null, null, 0, 10)) {
            history.add(new Row(order.orderNo(), order.orderDate().toString(),
                    money(order.totalAmountMinor()), statusLabel(order.status())));
        }
        List<Row> salesHistory = new ArrayList<>();
        for (TradeOrderRepository.Order order : trade.orderService().search("SALES", null,
                party.id(), null, null, null, null, null, 0, 10)) {
            salesHistory.add(new Row(order.orderNo(), order.orderDate().toString(),
                    money(order.totalAmountMinor()), statusLabel(order.status())));
        }
        Dialog<ButtonType> dialog = detailDialog("往来单位详情 · " + party.code());
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"编码", party.code()}, {"名称", party.name()},
                        {"角色", String.join(" / ", trade.masterData().partyRoles(party.id()))},
                        {"联系人", party.contact() == null ? "" : party.contact()},
                        {"电话", party.phone() == null ? "" : party.phone()},
                        {"地址", party.address() == null ? "" : party.address()},
                        {"状态", statusLabel(party.status())}}),
                title("最近采购订单"),
                table(history, "单号", "日期", "金额", "状态"),
                title("最近销售订单"),
                table(salesHistory, "单号", "日期", "金额", "状态"));
        dialog.getDialogPane().setContent(box);
        dialog.showAndWait();
    }

    public static void setPartyStatus(TradeServices trade, TradeIdentityService identity,
                                      Party party, Runnable done) {
        changeStatus(trade, identity, "往来单位", party.name(), party.status(),
                () -> trade.masterDataService().setPartyStatus(actor(identity), party.id(),
                        toggle(party.status())), done);
    }

    public static void newWarehouse(TradeServices trade, TradeIdentityService identity,
                                    Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增仓库");
        TextField code = new TextField(); code.setId("warehouseCode");
        TextField name = new TextField(); name.setId("warehouseName");
        TextField address = new TextField(); address.setId("warehouseAddress");
        form(dialog, "编码", code, "名称", name, "地址", address);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createWarehouse(actor(identity), code.getText(),
                    name.getText(), address.getText(), false);
            success("仓库已创建。", done);
        } catch (RuntimeException e) {
            fail("新增仓库失败", e);
        }
    }

    public static void editWarehouse(TradeServices trade, TradeIdentityService identity,
                                     Warehouse warehouse, Runnable done) {
        Dialog<ButtonType> dialog = dialog("编辑仓库");
        TextField code = new TextField(warehouse.code()); code.setId("warehouseCode");
        TextField name = new TextField(warehouse.name()); name.setId("warehouseName");
        TextField address = new TextField(warehouse.address() == null ? "" : warehouse.address());
        address.setId("warehouseAddress");
        TextField manager = new TextField(warehouse.manager() == null ? "" : warehouse.manager());
        manager.setId("warehouseManager");
        TextField phone = new TextField(warehouse.phone() == null ? "" : warehouse.phone());
        phone.setId("warehousePhone");
        form(dialog, "编码", code, "名称", name, "地址", address,
                "负责人", manager, "电话", phone);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().updateWarehouse(actor(identity), warehouse.id(),
                    code.getText(), name.getText(), address.getText(), manager.getText(),
                    phone.getText());
            success("仓库已保存。", done);
        } catch (RuntimeException e) {
            fail("保存仓库失败", e);
        }
    }

    public static void showWarehouse(TradeServices trade, Warehouse warehouse) {
        info("仓库详情", new String[][]{
                {"编码", warehouse.code()}, {"名称", warehouse.name()},
                {"地址", warehouse.address() == null ? "" : warehouse.address()},
                {"负责人", warehouse.manager() == null ? "" : warehouse.manager()},
                {"电话", warehouse.phone() == null ? "" : warehouse.phone()},
                {"默认仓", warehouse.defaultWarehouse() ? "是" : "否"},
                {"状态", statusLabel(warehouse.status())}});
    }

    public static void setWarehouseStatus(TradeServices trade, TradeIdentityService identity,
                                          Warehouse warehouse, Runnable done) {
        changeStatus(trade, identity, "仓库", warehouse.name(), warehouse.status(),
                () -> trade.masterDataService().setWarehouseStatus(actor(identity), warehouse.id(),
                        toggle(warehouse.status())), done);
    }

    public static void newFundAccount(TradeServices trade, TradeIdentityService identity,
                                       Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增资金账户");
        TextField code = new TextField(); code.setId("fundCode");
        TextField name = new TextField(); name.setId("fundName");
        ComboBox<String> type = new ComboBox<>(FXCollections.observableArrayList(
                "CASH", "BANK", "WECHAT", "ALIPAY", "OTHER"));
        type.setId("fundType");
        type.getSelectionModel().selectFirst();
        form(dialog, "编码", code, "名称", name, "类型", type);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createFundAccount(actor(identity), code.getText(),
                    name.getText(), type.getValue(), false);
            success("资金账户已创建。", done);
        } catch (RuntimeException e) {
            fail("新增资金账户失败", e);
        }
    }

    public static void newReceipt(TradeServices trade, TradeIdentityService identity,
                                  Runnable done) {
        List<Party> customers = trade.masterData().listPartiesByRole("CUSTOMER");
        List<com.billing.trade.domain.FundAccount> accounts = trade.workbenchReadService().fundAccounts()
                .stream().filter(a -> "ACTIVE".equals(a.status())).toList();
        if (customers.isEmpty() || accounts.isEmpty()) {
            ToastCenter.show("请先创建有效的客户和资金账户。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("新增收款");
        ComboBox<Party> customer = combo(customers, p -> p.code() + " " + p.name());
        customer.setId("receiptCustomer");
        customer.getSelectionModel().selectFirst();
        ComboBox<com.billing.trade.domain.FundAccount> account = combo(accounts,
                a -> a.code() + " " + a.name());
        account.setId("receiptAccount");
        account.getSelectionModel().selectFirst();
        TextField amount = new TextField("0.00"); amount.setId("receiptAmount");
        DatePicker date = new DatePicker(LocalDate.now()); date.setId("receiptDate");
        TextField note = new TextField(); note.setId("receiptNote");
        form(dialog, "客户", customer, "资金账户/收款方式", account, "收款金额", amount,
                "收款日期", date, "收款备注", note);
        if (!ok(dialog)) return;
        try {
            trade.settlementService().recordReceipt(operator(identity),
                    customer.getValue().id(), account.getValue().id(),
                    TradeAmount.ofYuan(amount.getText()), date.getValue(), note.getText(),
                    "P4-UI-RC-" + UUID.randomUUID());
            success("收款已登记。", done);
        } catch (RuntimeException e) {
            fail("新增收款失败", e);
        }
    }

    public static void allocate(TradeServices trade, TradeIdentityService identity,
                                TradeSettlementRepository.Payment payment, Runnable done) {
        if (payment == null) { ToastCenter.show("请选择收款单。"); return; }
        List<TradeSettlementRepository.Receivable> receivables;
        try {
            receivables = trade.settlementService().openReceivables(operator(identity),
                    payment.partyId());
        } catch (RuntimeException e) {
            fail("读取应收失败", e);
            return;
        }
        if (receivables.isEmpty()) {
            ToastCenter.show("该客户没有未核销应收。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("收款核销 · " + payment.paymentNo());
        ComboBox<TradeSettlementRepository.Receivable> receivable = combo(receivables,
                r -> documentNo(trade, r.documentId()) + " · 未收 " + money(r.balanceMinor()));
        receivable.setId("allocationReceivable");
        receivable.getSelectionModel().selectFirst();
        TextField amount = new TextField(money(payment.amountMinor()
                - payment.allocatedMinor()).replace("¥", "").replace(",", ""));
        amount.setId("allocationAmount");
        Label info = new Label("收款金额 " + money(payment.amountMinor())
                + "　已分配 " + money(payment.allocatedMinor())
                + "　未分配 " + money(payment.amountMinor() - payment.allocatedMinor()));
        form(dialog, "应收", receivable, "本次核销", amount, "说明", info);
        if (!ok(dialog)) return;
        try {
            trade.settlementService().allocate(operator(identity), payment.id(),
                    receivable.getValue().id(), TradeAmount.ofYuan(amount.getText()),
                    "P4-UI-ALLOC-" + UUID.randomUUID());
            success("核销完成。", done);
        } catch (RuntimeException e) {
            fail("核销失败", e);
        }
    }

    public static void receivableDetail(TradeServices trade,
                                        TradeSettlementRepository.Receivable receivable) {
        if (receivable == null) { ToastCenter.show("请选择应收。"); return; }
        long actor = trade.workbenchReadService().currentOperatorId();
        receivable = trade.settlementService().receivable(actor, receivable.id());
        Map<Long, Party> parties = partyMap(trade);
        Dialog<ButtonType> dialog = detailDialog("应收详情 · #" + receivable.id());
        List<Row> allocations = new ArrayList<>();
        for (TradeSettlementRepository.Allocation allocation
                : trade.settlementService().allocationsForReceivable(actor, receivable.id())) {
            TradeSettlementRepository.Payment payment =
                    trade.settlementService().payment(actor, allocation.paymentId());
            allocations.add(new Row(payment == null ? Long.toString(allocation.paymentId())
                            : payment.paymentNo(),
                    money(allocation.amountMinor()), money(allocation.reversedMinor())));
        }
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"客户", nameOf(parties.get(receivable.partyId()))},
                        {"来源出库单", documentNo(trade, receivable.documentId())},
                        {"来源销售订单", orderNoForDocument(trade, receivable.documentId())},
                        {"应收金额", money(receivable.originalAmountMinor())},
                        {"已收款", money(receivable.receivedMinor())},
                        {"已退回", money(receivable.returnedMinor())},
                        {"已核销抵销", money(receivable.offsetMinor())},
                        {"未收金额", money(receivable.balanceMinor())},
                        {"到期日", receivable.dueDate() == null ? "" : receivable.dueDate().toString()},
                        {"状态", payableStatusLabel(receivable.status())}}),
                title("核销历史"),
                table(allocations, "收款单号", "核销金额", "已冲回"));
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    public static void paymentDetail(TradeServices trade,
                                     TradeSettlementRepository.Payment payment) {
        if (payment == null) { ToastCenter.show("请选择收款单。"); return; }
        long actor = trade.workbenchReadService().currentOperatorId();
        payment = trade.settlementService().payment(actor, payment.id());
        Map<Long, Party> parties = partyMap(trade);
        Map<Long, String> operators = operatorMap(trade);
        Map<Long, com.billing.trade.domain.FundAccount> accounts = new HashMap<>();
        for (var account : trade.workbenchReadService().fundAccounts()) {
            accounts.put(account.id(), account);
        }
        List<Row> allocations = new ArrayList<>();
        for (TradeSettlementRepository.Allocation allocation : trade.settlementService()
                .allocations(actor, payment.id())) {
            TradeSettlementRepository.Receivable receivable =
                    trade.settlementService().receivable(actor, allocation.receivableId());
            allocations.add(new Row(receivable == null
                            ? Long.toString(allocation.receivableId())
                            : documentNo(trade, receivable.documentId()),
                    money(allocation.amountMinor()), money(allocation.reversedMinor())));
        }
        String note = "";
        for (TradeAuditEvent event : trade.settlementService().paymentHistory(actor, payment.id())) {
            if (event.changeSummary() != null && event.changeSummary().contains("\"note\"")) {
                note = receiptNote(event.changeSummary());
            }
        }
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"收款单号", payment.paymentNo()},
                        {"客户", nameOf(parties.get(payment.partyId()))},
                        {"资金账户", accounts.containsKey(payment.fundAccountId())
                                ? accounts.get(payment.fundAccountId()).code() + " "
                                        + accounts.get(payment.fundAccountId()).name()
                                : Long.toString(payment.fundAccountId())},
                        {"收款方式", accounts.containsKey(payment.fundAccountId())
                                ? accounts.get(payment.fundAccountId()).accountType() : ""},
                        {"收款日期", payment.paymentDate().toString()},
                        {"收款金额", money(payment.amountMinor())},
                        {"已分配", money(payment.allocatedMinor())},
                        {"未分配", money(payment.amountMinor() - payment.allocatedMinor())},
                        {"状态", payableStatusLabel(payment.status())},
                        {"操作员", operators.getOrDefault(payment.operatorId(),
                                Long.toString(payment.operatorId()))},
                        {"收款备注", note}}),
                title("核销分配"),
                table(allocations, "应收来源出库单", "核销金额", "已冲回"));
        Dialog<ButtonType> dialog = detailDialog("收款详情 · " + payment.paymentNo());
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    public static void newPayment(TradeServices trade, TradeIdentityService identity,
                                  Runnable done) {
        List<Party> suppliers = trade.masterData().listPartiesByRole("SUPPLIER");
        List<com.billing.trade.domain.FundAccount> accounts = trade.workbenchReadService().fundAccounts()
                .stream().filter(a -> "ACTIVE".equals(a.status())).toList();
        if (suppliers.isEmpty() || accounts.isEmpty()) {
            ToastCenter.show("请先创建有效的供应商和资金账户。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("新增供应商付款");
        ComboBox<Party> supplier = combo(suppliers, p -> p.code() + " " + p.name());
        supplier.setId("paymentSupplier");
        supplier.getSelectionModel().selectFirst();
        ComboBox<com.billing.trade.domain.FundAccount> account = combo(accounts,
                a -> a.code() + " " + a.name() + " / " + a.accountType());
        account.setId("paymentAccount");
        account.getSelectionModel().selectFirst();
        TextField amount = new TextField("0.00"); amount.setId("paymentAmount");
        DatePicker date = new DatePicker(LocalDate.now()); date.setId("paymentDate");
        TextField note = new TextField(); note.setId("paymentNote");
        form(dialog, "供应商", supplier, "资金账户", account, "付款金额", amount,
                "付款日期", date, "付款备注", note);
        if (!ok(dialog)) return;
        try {
            trade.payableService().recordDisbursement(operator(identity),
                    supplier.getValue().id(), account.getValue().id(),
                    TradeAmount.ofYuan(amount.getText()), date.getValue(), note.getText(),
                    "P4-UI-DS-" + UUID.randomUUID());
            success("付款已登记。", done);
        } catch (RuntimeException e) {
            fail("新增供应商付款失败", e);
        }
    }

    public static void allocatePayable(TradeServices trade, TradeIdentityService identity,
                                       TradePayableRepository.Disbursement payment,
                                       Runnable done) {
        if (payment == null) { ToastCenter.show("请选择付款单。"); return; }
        List<TradePayableRepository.Payable> payables;
        try {
            payables = trade.payableService().openPayables(operator(identity),
                    payment.partyId());
        } catch (RuntimeException e) {
            fail("读取应付失败", e);
            return;
        }
        if (payables.isEmpty()) {
            ToastCenter.show("该供应商没有未核销应付。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("付款核销 · " + payment.disbursementNo());
        ComboBox<TradePayableRepository.Payable> payable = combo(payables,
                p -> orderNoForDocument(trade, p.documentId()) + " · 未付 "
                        + money(p.balanceMinor()));
        payable.setId("payableAllocationTarget");
        payable.getSelectionModel().selectFirst();
        TextField amount = new TextField(money(payment.amountMinor()
                - payment.allocatedMinor()).replace("¥", "").replace(",", ""));
        amount.setId("payableAllocationAmount");
        Label info = new Label("付款金额 " + money(payment.amountMinor())
                + "　已分配 " + money(payment.allocatedMinor())
                + "　未分配 " + money(payment.amountMinor() - payment.allocatedMinor()));
        form(dialog, "应付", payable, "本次核销", amount, "说明", info);
        if (!ok(dialog)) return;
        try {
            trade.payableService().allocate(operator(identity), payment.id(),
                    payable.getValue().id(), TradeAmount.ofYuan(amount.getText()),
                    "P4-UI-APALLOC-" + UUID.randomUUID());
            success("应付核销完成。", done);
        } catch (RuntimeException e) {
            fail("应付核销失败", e);
        }
    }

    public static void payableDetail(TradeServices trade, TradePayableRepository.Payable payable) {
        if (payable == null) { ToastCenter.show("请选择应付。"); return; }
        long actor = trade.workbenchReadService().currentOperatorId();
        payable = trade.payableService().payable(actor, payable.id());
        Map<Long, Party> parties = partyMap(trade);
        List<Row> allocations = new ArrayList<>();
        for (TradePayableRepository.PayableAllocation allocation
                : trade.payableService().allocationsForPayable(actor, payable.id())) {
            TradePayableRepository.Disbursement payment =
                    trade.payableService().disbursement(actor, allocation.disbursementId());
            allocations.add(new Row(payment == null
                            ? Long.toString(allocation.disbursementId())
                            : payment.disbursementNo(),
                    money(allocation.amountMinor()), money(allocation.reversedMinor())));
        }
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"供应商", nameOf(parties.get(payable.partyId()))},
                        {"来源采购订单", orderNoForDocument(trade, payable.documentId())},
                        {"来源入库单", documentNo(trade, payable.documentId())},
                        {"应付原额", money(payable.originalAmountMinor())},
                        {"已付款", money(payable.paidMinor())},
                        {"已退货", money(payable.returnedMinor())},
                        {"已抵销", money(payable.offsetMinor())},
                        {"未付金额", money(payable.balanceMinor())},
                        {"到期日", payable.dueDate() == null ? "" : payable.dueDate().toString()},
                        {"状态", payableStatusLabel(payable.status())}}),
                title("付款核销历史"),
                table(allocations, "付款单号", "核销金额", "已冲回"));
        Dialog<ButtonType> dialog = detailDialog("应付详情 · #" + payable.id());
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    public static void disbursementDetail(TradeServices trade,
                                          TradePayableRepository.Disbursement payment) {
        if (payment == null) { ToastCenter.show("请选择付款单。"); return; }
        long actor = trade.workbenchReadService().currentOperatorId();
        payment = trade.payableService().disbursement(actor, payment.id());
        Map<Long, Party> parties = partyMap(trade);
        Map<Long, String> operators = operatorMap(trade);
        Map<Long, com.billing.trade.domain.FundAccount> accounts = new HashMap<>();
        for (var account : trade.workbenchReadService().fundAccounts()) {
            accounts.put(account.id(), account);
        }
        List<Row> allocations = new ArrayList<>();
        for (TradePayableRepository.PayableAllocation allocation
                : trade.payableService().allocationsForDisbursement(actor, payment.id())) {
            TradePayableRepository.Payable payable =
                    trade.payableService().payable(actor, allocation.payableId());
            allocations.add(new Row(payable == null
                            ? Long.toString(allocation.payableId())
                            : orderNoForDocument(trade, payable.documentId()),
                    money(allocation.amountMinor()), money(allocation.reversedMinor())));
        }
        String note = "";
        for (TradeAuditEvent event : trade.payableService().disbursementHistory(actor, payment.id())) {
            if (event.changeSummary() != null && event.changeSummary().contains("\"note\"")) {
                note = receiptNote(event.changeSummary());
            }
        }
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"付款单号", payment.disbursementNo()},
                        {"供应商", nameOf(parties.get(payment.partyId()))},
                        {"资金账户", accounts.containsKey(payment.fundAccountId())
                                ? accounts.get(payment.fundAccountId()).code() + " "
                                        + accounts.get(payment.fundAccountId()).name()
                                : Long.toString(payment.fundAccountId())},
                        {"付款日期", payment.paymentDate().toString()},
                        {"付款金额", money(payment.amountMinor())},
                        {"已分配", money(payment.allocatedMinor())},
                        {"未分配", money(payment.amountMinor() - payment.allocatedMinor())},
                        {"状态", payableStatusLabel(payment.status())},
                        {"操作员", operators.getOrDefault(payment.operatorId(),
                                Long.toString(payment.operatorId()))},
                        {"付款备注", note}}),
                title("应付核销分配"),
                table(allocations, "采购订单", "核销金额", "已冲回"));
        Dialog<ButtonType> dialog = detailDialog("付款详情 · " + payment.disbursementNo());
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    // =====================================================================
    // 采购订单
    // =====================================================================

    public static void newPurchase(TradeServices trade, TradeIdentityService identity,
                                   Runnable done) {
        orderEditor(trade, identity, null, true, done);
    }

    public static void editPurchase(TradeServices trade, TradeIdentityService identity,
                                    TradeOrderRepository.Order order, Runnable done) {
        editOrder(trade, identity, order, true, done);
    }

    public static void newSale(TradeServices trade, TradeIdentityService identity, Runnable done) {
        orderEditor(trade, identity, null, false, done);
    }

    public static void editSale(TradeServices trade, TradeIdentityService identity,
                                TradeOrderRepository.Order order, Runnable done) {
        editOrder(trade, identity, order, false, done);
    }

    private static void editOrder(TradeServices trade, TradeIdentityService identity,
                                  TradeOrderRepository.Order order, boolean purchase,
                                  Runnable done) {
        String label = purchase ? "采购订单" : "销售订单";
        if (order == null) { ToastCenter.show("请选择" + label + "。"); return; }
        if (!"DRAFT".equals(order.status()) || order.submittedBy() != null) {
            ToastCenter.show("只有未提交" + label + "草稿可以编辑。");
            return;
        }
        orderEditor(trade, identity, order, purchase, done);
    }

    private static void orderEditor(TradeServices trade, TradeIdentityService identity,
                                    TradeOrderRepository.Order existing, boolean purchase,
                                    Runnable done) {
        String label = purchase ? "采购" : "销售";
        String partyRole = purchase ? "SUPPLIER" : "CUSTOMER";
        List<Party> counterparties = trade.masterData().listPartiesByRole(partyRole);
        List<Warehouse> warehouses = trade.masterData().listWarehouses().stream()
                .filter(w -> "ACTIVE".equals(w.status())).toList();
        Map<Long, Goods> goodsById = new HashMap<>();
        for (Goods goods : trade.masterData().listGoods()) {
            goodsById.put(goods.id(), goods);
        }
        List<Sku> skus = trade.masterData().listSkus().stream()
                .filter(s -> "ACTIVE".equals(s.status()))
                .filter(s -> {
                    Goods goods = goodsById.get(s.goodsId());
                    return goods != null && "ACTIVE".equals(goods.status());
                }).toList();
        if (counterparties.isEmpty() || warehouses.isEmpty() || skus.isEmpty()) {
            ToastCenter.show("请先创建有效的" + (purchase ? "供应商" : "客户")
                    + "、仓库和商品/SKU。");
            return;
        }
        Dialog<ButtonType> dialog = dialog(existing == null
                ? "新建" + label + "订单" : "编辑" + label + "订单草稿");
        dialog.getDialogPane().setPrefWidth(980);
        ComboBox<Party> counterparty = combo(counterparties, p -> p.code() + " " + p.name());
        counterparty.setId(purchase ? "purchaseSupplier" : "saleCustomer");
        ComboBox<Warehouse> warehouse = combo(warehouses, w -> w.code() + " " + w.name());
        warehouse.setId(purchase ? "purchaseWarehouse" : "saleWarehouse");
        DatePicker date = new DatePicker(existing == null ? LocalDate.now() : existing.orderDate());
        date.setId(purchase ? "purchaseDate" : "saleDate");
        TextField note = new TextField(); note.setId(purchase ? "purchaseNote" : "saleNote");
        if (existing != null) {
            counterparties.stream().filter(p -> p.id() == existing.partyId())
                    .findFirst().ifPresent(counterparty.getSelectionModel()::select);
            warehouses.stream().filter(w -> w.id() == existing.warehouseId())
                    .findFirst().ifPresent(warehouse.getSelectionModel()::select);
        } else {
            counterparty.getSelectionModel().selectFirst();
            warehouse.getSelectionModel().selectFirst();
        }
        VBox lines = new VBox(6);
        List<LineRow> rows = new ArrayList<>();
        Button add = new Button("添加明细");
        add.setOnAction(e -> {
            LineRow row = new LineRow(skus, 0, 0, 0);
            rows.add(row);
            lines.getChildren().add(row.node);
        });
        if (existing == null) {
            LineRow row = new LineRow(skus, 0, 0, 0);
            rows.add(row);
            lines.getChildren().add(row.node);
        } else {
            for (TradeOrderRepository.OrderLine line : trade.orderService().lines(existing.id())) {
                LineRow row = new LineRow(skus, line.skuId(), line.orderedQuantityScaled(),
                        line.unitPriceScaled());
                rows.add(row);
                lines.getChildren().add(row.node);
            }
        }
        VBox content = new VBox(10,
                formOnly(purchase ? "供应商" : "客户", counterparty, "仓库", warehouse,
                        "日期", date, "行备注", note),
                new Label(label + "明细"), lines, add);
        dialog.getDialogPane().setContent(content);
        if (!ok(dialog)) return;
        try {
            List<TradeDocumentCommands.Line> request = new ArrayList<>();
            for (LineRow row : rows) {
                if (row.removed() || row.sku.getValue() == null) continue;
                String qtyText = row.qty.getText().trim();
                String priceText = row.price.getText().trim();
                if (qtyText.isEmpty() || priceText.isEmpty()) {
                    ToastCenter.show("采购明细的数量和单价不能为空。");
                    return;
                }
                Sku sku = row.sku.getValue();
                request.add(new TradeDocumentCommands.Line(sku.id(), sku.baseUnitId(), 1, 1,
                        Quantity.of(qtyText), UnitPrice.of(new BigDecimal(priceText)), 0,
                        note.getText().isBlank() ? null : note.getText().strip(), null));
            }
            if (request.isEmpty()) {
                ToastCenter.show("采购订单至少需要一行有效明细。");
                return;
            }
            TradeOrderService.Create command = new TradeOrderService.Create(purchase,
                    counterparty.getValue().id(), warehouse.getValue().id(),
                    date.getValue(), request);
            if (existing == null) {
                trade.orderService().create(operator(identity), command,
                        "P4-UI-" + UUID.randomUUID());
                success(label + "订单草稿已创建。", done);
            } else {
                trade.orderService().updateDraft(existing.id(), operator(identity), command,
                        "P4-UI-EDIT-" + UUID.randomUUID());
                success(label + "订单草稿已保存。", done);
            }
        } catch (RuntimeException e) {
            fail(existing == null ? "新建" + label + "订单失败"
                    : "保存" + label + "订单失败", e);
        }
    }

    public static void submit(TradeServices trade, TradeIdentityService identity,
                              TradeOrderRepository.Order order, Runnable done) {
        if (order == null) { ToastCenter.show("请选择订单。"); return; }
        try {
            trade.orderService().submit(order.id(), operator(identity));
            success("订单已提交审核。", done);
        } catch (RuntimeException e) {
            fail("提交失败", e);
        }
    }

    public static void approve(TradeServices trade, TradeIdentityService identity,
                               TradeOrderRepository.Order order, Runnable done) {
        if (order == null) { ToastCenter.show("请选择采购订单。"); return; }
        String label = "SALES".equals(order.orderType()) ? "销售" : "采购";
        TextInputDialog note = new TextInputDialog("同意");
        com.billing.ui.shell.ThemeManager.applyDialogSize(note.getDialogPane(), 620, 220);
        note.setTitle("审核" + label + "订单");
        note.setHeaderText("审核意见（审核人不能与制单人/提交人相同）");
        note.setContentText("审核意见");
        String text = note.showAndWait().orElse("");
        try {
            trade.orderService().approve(order.id(), operator(identity), text);
            success("订单已审核。", done);
        } catch (RuntimeException e) {
            fail("审核失败", e);
        }
    }

    public static void returnOrder(TradeServices trade, TradeIdentityService identity,
                                  TradeOrderRepository.Order order, Runnable done) {
        if (order == null) { ToastCenter.show("请选择采购订单。"); return; }
        String label = "SALES".equals(order.orderType()) ? "销售" : "采购";
        TextInputDialog reason = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(reason.getDialogPane(), 620, 220);
        reason.setTitle("退回" + label + "订单");
        reason.setHeaderText("退回修改（退回人不能与制单人/提交人相同）");
        reason.setContentText("退回原因");
        String text = reason.showAndWait().orElse("");
        try {
            trade.orderService().returnForRevision(order.id(), operator(identity), text);
            success("订单已退回草稿，原提交人与审核历史保留在审计中。", done);
        } catch (RuntimeException e) {
            fail("退回失败", e);
        }
    }

    public static void receive(TradeServices trade, TradeIdentityService identity,
                               TradeOrderRepository.Order order, Runnable done) {
        fulfillmentDialog(trade, identity, order, true, done);
    }

    public static void ship(TradeServices trade, TradeIdentityService identity,
                            TradeOrderRepository.Order order, Runnable done) {
        fulfillmentDialog(trade, identity, order, false, done);
    }

    private static void fulfillmentDialog(TradeServices trade, TradeIdentityService identity,
                                          TradeOrderRepository.Order order, boolean purchase,
                                          Runnable done) {
        String label = purchase ? "采购" : "销售";
        String actionLabel = purchase ? "入库" : "出库";
        if (order == null) { ToastCenter.show("请选择" + label + "订单。"); return; }
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(order.id());
        if (lines.isEmpty()) { ToastCenter.show("订单没有明细。"); return; }
        Map<Long, Sku> skus = skuMap(trade);
        Map<Long, Warehouse> warehouses = warehouseMap(trade);
        Dialog<ButtonType> dialog = dialog(label + actionLabel + " · " + order.orderNo());
        dialog.getDialogPane().setPrefWidth(820);
        VBox box = new VBox(8);
        List<TextField> inputs = new ArrayList<>();
        box.getChildren().add(new Label("仓库：" + nameOf(warehouses.get(order.warehouseId()))
                + "　订单总额：" + money(order.totalAmountMinor())
                + "　状态：" + statusLabel(order.status())));
        for (TradeOrderRepository.OrderLine line : lines) {
            TextField qty = new TextField(qty(line.remainingScaled()));
            qty.getStyleClass().add("receive-qty");
            qty.setPromptText("本次" + actionLabel + "数量");
            inputs.add(qty);
            String skuText = nameOfSku(skus.get(line.skuId()));
            box.getChildren().add(new HBox(8,
                    new Label(String.format("行%d %s 订购 %s 已" + (purchase ? "收" : "出")
                                    + " %s 剩余 %s",
                            line.lineNo(), skuText, qty(line.orderedQuantityScaled()),
                            qty(line.fulfilledQuantityScaled()), qty(line.remainingScaled()))),
                    qty));
        }
        TextField note = new TextField();
        box.getChildren().add(formOnly(actionLabel + "备注", note));
        dialog.getDialogPane().setContent(box);
        if (!ok(dialog)) return;
        try {
            List<TradeOrderFulfillmentService.FulfillLine> request = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                String value = inputs.get(i).getText().trim();
                if (value.isEmpty() || new BigDecimal(value).signum() == 0) continue;
                request.add(new TradeOrderFulfillmentService.FulfillLine(lines.get(i).id(),
                        Quantity.of(value)));
            }
            if (request.isEmpty()) {
                ToastCenter.show("本次" + actionLabel + "数量不能全部为空/为零。");
                return;
            }
            long documentId = purchase
                    ? trade.fulfillmentService().receive(order.id(), operator(identity),
                            LocalDate.now(), request, note.getText(),
                            "P4-UI-RCV-" + UUID.randomUUID())
                    : trade.fulfillmentService().ship(order.id(), operator(identity),
                            LocalDate.now(), request, note.getText(),
                            "P4-UI-SHIP-" + UUID.randomUUID());
            success(actionLabel + "完成，" + actionLabel + "单 ID " + documentId + "。", done);
        } catch (RuntimeException e) {
            fail(actionLabel + "失败", e);
        }
    }

    // =====================================================================
    // 订单详情
    // =====================================================================

    public static void orderDetail(TradeServices trade, TradeOrderRepository.Order order) {
        orderDetail(trade, order, true);
    }

    public static void saleDetail(TradeServices trade, TradeOrderRepository.Order order) {
        orderDetail(trade, order, false);
    }

    private static void orderDetail(TradeServices trade, TradeOrderRepository.Order order,
                                    boolean purchase) {
        String label = purchase ? "采购" : "销售";
        if (order == null) { ToastCenter.show("请选择" + label + "订单。"); return; }
        try {
            order = trade.orderService().require(order.id());
        } catch (RuntimeException denied) {
            fail("查看订单", denied);
            return;
        }
        long actor = trade.workbenchReadService().currentOperatorId();
        boolean canReceivable = !purchase && trade.workbenchReadService().canBrowse(actor,
                com.billing.trade.security.TradeModule.RECEIVABLE_PAYABLE);
        Map<Long, Party> parties = partyMap(trade);
        Map<Long, Warehouse> warehouses = warehouseMap(trade);
        Map<Long, Sku> skus = skuMap(trade);
        Map<Long, String> operators = operatorMap(trade);
        Dialog<ButtonType> dialog = detailDialog(label + "订单详情 · " + order.orderNo());
        dialog.getDialogPane().setPrefWidth(1080);
        dialog.getDialogPane().setPrefHeight(780);
        List<Row> lineRows = new ArrayList<>();
        for (TradeOrderRepository.OrderLine line : trade.orderService().lines(order.id())) {
            lineRows.add(new Row(Integer.toString(line.lineNo()),
                    nameOfSku(skus.get(line.skuId())),
                    qty(line.orderedQuantityScaled()), qty(line.fulfilledQuantityScaled()),
                    qty(line.remainingScaled()), price(line.unitPriceScaled()),
                    money(line.amountMinor())));
        }
        List<Row> receiveRows = new ArrayList<>();
        Map<Long, List<TradeOrderRepository.Fulfillment>> byDocument = new LinkedHashMap<>();
        for (TradeOrderRepository.Fulfillment fulfillment
                : trade.orderService().fulfillments(order.id())) {
            byDocument.computeIfAbsent(fulfillment.documentId(), key -> new ArrayList<>())
                    .add(fulfillment);
        }
        long arOriginal = 0;
        long arReceived = 0;
        long arBalance = 0;
        List<Row> arRows = new ArrayList<>();
        List<Row> paymentRows = new ArrayList<>();
        for (List<TradeOrderRepository.Fulfillment> group : byDocument.values()) {
            TradeOrderRepository.Fulfillment first = group.get(0);
            long total = group.stream().mapToLong(
                    TradeOrderRepository.Fulfillment::quantityScaled).sum();
            receiveRows.add(new Row(first.documentNo(), first.documentDate().toString(),
                    statusLabel(first.documentStatus()), qty(total)));
            if (canReceivable) {
                var receivable = trade.settlementService().receivableByDocument(actor, first.documentId());
                if (receivable.isPresent()) {
                    var ar = receivable.get();
                    arOriginal += ar.originalAmountMinor();
                    arReceived += ar.receivedMinor();
                    arBalance += ar.balanceMinor();
                    arRows.add(new Row(first.documentNo(), money(ar.originalAmountMinor()),
                            money(ar.receivedMinor()), money(ar.balanceMinor()),
                            payableStatusLabel(ar.status())));
                    for (var allocation : trade.settlementService()
                            .allocationsForReceivable(actor, ar.id())) {
                        var payment = trade.settlementService().payment(actor, allocation.paymentId());
                        if (payment != null) {
                            paymentRows.add(new Row(payment.paymentNo(),
                                    payment.paymentDate().toString(),
                                    money(allocation.amountMinor()),
                                    money(payment.allocatedMinor()),
                                    payableStatusLabel(payment.status())));
                        }
                    }
                }
            }
        }
        List<Row> historyRows = new ArrayList<>();
        for (TradeAuditEvent event : trade.orderService().history(order.id())) {
            historyRows.add(new Row(event.createdAt().toString(),
                    actorLabel(event.actor(), operators), actionLabel(event.action()),
                    event.result(),
                    event.reason() == null ? "" : event.reason(),
                    event.changeSummary() == null ? "" : limit(event.changeSummary(), 160)));
        }
        List<Node> blocks = new ArrayList<>();
        blocks.add(infoGrid(new String[][]{
                {"订单编号", order.orderNo()},
                {purchase ? "供应商" : "客户", nameOf(parties.get(order.partyId()))},
                {"仓库", nameOf(warehouses.get(order.warehouseId()))},
                {"订单日期", order.orderDate().toString()},
                {"状态", statusLabel(order.status())},
                {"制单人", operators.getOrDefault(order.operatorId(),
                        Long.toString(order.operatorId()))},
                {"提交人", order.submittedBy() == null ? ""
                        : operators.getOrDefault(order.submittedBy(),
                                Long.toString(order.submittedBy()))},
                {"提交时间", order.submittedAt() == null ? "" : order.submittedAt()},
                {"审核人", order.approvedBy() == null ? ""
                        : operators.getOrDefault(order.approvedBy(),
                                Long.toString(order.approvedBy()))},
                {"审核时间", order.approvedAt() == null ? "" : order.approvedAt()},
                {"审核意见", order.approvalNote() == null ? "" : order.approvalNote()},
                {"订单总额", money(order.totalAmountMinor())},
                {"应收/已收/未收", purchase ? "不适用" : !canReceivable ? "无查看权限"
                        : money(arOriginal) + " / " + money(arReceived) + " / "
                                + money(arBalance)}}));
        blocks.add(title("商品明细"));
        blocks.add(table(lineRows, "行", "商品/SKU", "订购",
                purchase ? "已收" : "已出", "剩余", "单价", "金额"));
        blocks.add(title(purchase ? "收货历史" : "出库历史"));
        blocks.add(table(receiveRows, purchase ? "入库单号" : "出库单号", "日期",
                "单据状态", purchase ? "收货数量" : "出库数量"));
        if (canReceivable) {
            blocks.add(title("应收明细"));
            blocks.add(table(arRows, "出库单号", "应收金额", "已收", "未收", "状态"));
            blocks.add(title("收款历史"));
            blocks.add(table(paymentRows, "收款单号", "日期", "本次核销", "已核销", "状态"));
        }
        blocks.add(title("提交/审核/退回历史"));
        blocks.add(table(historyRows, "时间", "操作员", "动作", "结果", "原因", "摘要"));
        VBox box = new VBox(12);
        box.getChildren().addAll(blocks);
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(680);
        dialog.getDialogPane().setContent(scroll);
        showInventoryProtected(dialog);
    }

    // =====================================================================
    // 采购/销售退货、退款
    // =====================================================================

    public static void newReturn(TradeServices trade, TradeIdentityService identity,
                                 boolean purchase, Runnable done) {
        long op;
        try {
            op = operator(identity);
        } catch (RuntimeException e) {
            fail("退货", e);
            return;
        }
        List<TradeDocument> sources = trade.returnService().returnableSources(op, purchase, 200);
        if (sources.isEmpty()) {
            ToastCenter.show("没有可退货的已过账" + (purchase ? "采购入库" : "销售出库") + "单。");
            return;
        }
        Dialog<ButtonType> dialog = dialog((purchase ? "新建采购退货" : "新建销售退货"));
        dialog.getDialogPane().setPrefWidth(980);
        ComboBox<TradeDocument> source = combo(sources,
                d -> d.documentNo() + " · " + d.documentDate());
        source.setId("returnSource");
        source.getSelectionModel().selectFirst();
        DatePicker date = new DatePicker(LocalDate.now()); date.setId("returnDate");
        TextField reason = new TextField(); reason.setId("returnReason");
        ComboBox<TradeReturnService.QualityDisposition> quality = combo(
                List.of(TradeReturnService.QualityDisposition.values()),
                TradeReturnService.QualityDisposition::label);
        quality.setId("returnQuality");
        quality.getSelectionModel().select(TradeReturnService.QualityDisposition.SELLABLE);
        List<com.billing.trade.domain.Warehouse> dispositionWarehouses =
                trade.masterData().listWarehouses().stream()
                        .filter(w -> "ACTIVE".equals(w.status())).toList();
        ComboBox<com.billing.trade.domain.Warehouse> qualityWarehouse =
                combo(dispositionWarehouses, w -> w.code() + " " + w.name());
        qualityWarehouse.setId("returnQualityWarehouse");
        qualityWarehouse.setPromptText("选择与来源仓不同的处置仓");
        qualityWarehouse.setDisable(true);
        quality.valueProperty().addListener((observable, old, value) ->
                qualityWarehouse.setDisable(value == null
                        || !value.requiresSeparateWarehouse()));
        VBox lineBox = new VBox(6);
        List<ReturnInput> inputs = new ArrayList<>();
        Runnable rebuild = () -> {
            lineBox.getChildren().clear();
            inputs.clear();
            TradeDocument selected = source.getValue();
            if (selected == null) return;
            for (TradeReturnService.ReturnableLine line
                    : trade.returnService().returnableLines(op, selected.id(), purchase)) {
                if (line.remainingScaled() <= 0) continue;
                String label = nameOfSku(skuMap(trade).get(line.sourceLine().skuId()))
                        + " · 原数量 " + qty(line.sourceLine().quantityScaled())
                        + " · 可见已退 " + qty(line.returnedScaled())
                        + " · 提交时校验余量";
                TextField quantity = new TextField("0");
                quantity.getStyleClass().add("return-qty");
                inputs.add(new ReturnInput(line.sourceLine().id(), quantity));
                lineBox.getChildren().add(new HBox(8, new Label(label), quantity));
            }
        };
        source.valueProperty().addListener((observable, old, value) -> rebuild.run());
        rebuild.run();
        GridPane header = purchase
                ? formOnly("来源单据", source, "退货日期", date, "退货原因", reason)
                : formOnly("来源单据", source, "退货日期", date, "退货原因", reason,
                        "质量处置", quality, "处置仓", qualityWarehouse);
        dialog.getDialogPane().setContent(new VBox(10, header,
                new Label("退货明细（数量为 0 的行不会提交）"), lineBox));
        if (!ok(dialog)) return;
        try {
            List<TradeReturnService.ReturnLine> lines = new ArrayList<>();
            for (ReturnInput input : inputs) {
                String text = input.quantity().getText().trim();
                if (text.isEmpty() || new BigDecimal(text).signum() == 0) continue;
                lines.add(new TradeReturnService.ReturnLine(input.sourceLineId(),
                        Quantity.of(text)));
            }
            if (lines.isEmpty()) {
                ToastCenter.show("退货至少需要一行有效数量。");
                return;
            }
            long id = purchase
                    ? trade.returnService().createPurchaseReturn(op, source.getValue().id(),
                            date.getValue(), reason.getText(), lines,
                            "P4-UI-PRET-" + UUID.randomUUID())
                    : trade.returnService().createSaleReturn(op, source.getValue().id(),
                            date.getValue(), reason.getText(), quality.getValue(),
                            qualityWarehouse.getValue() == null ? null
                                    : qualityWarehouse.getValue().id(),
                            lines, "P4-UI-SRET-" + UUID.randomUUID());
            success("退货草稿已创建，单号 " + documentNo(trade, id)
                    + "。", done);
        } catch (RuntimeException e) {
            fail("新建退货失败", e);
        }
    }

    public static void returnDetail(TradeServices trade, TradeDocument document, boolean purchase) {
        if (document == null) { ToastCenter.show("请选择退货单。"); return; }
        var detail = trade.returnService().detail(document.id(), purchase);
        document = detail.document();
        Map<Long, Party> parties = partyMap(trade);
        Map<Long, Sku> skus = skuMap(trade);
        Map<Long, String> operators = operatorMap(trade);
        List<Row> lines = new ArrayList<>();
        for (TradeDocumentLine line : detail.lines()) {
            lines.add(new Row(Integer.toString(line.lineNo()),
                    nameOfSku(skus.get(line.skuId())), qty(line.quantityScaled()),
                    price(line.unitPriceScaled()), money(line.amountMinor())));
        }
        TradeDocument source = detail.source();
        Map<Long, Warehouse> warehouses = warehouseMap(trade);
        boolean sellableReturn = source != null && source.warehouseId() != null
                && source.warehouseId().equals(document.warehouseId());
        String quality = purchase ? "不适用（退回供应商）"
                : sellableReturn ? "可售 / 回来源仓" : "待检、破损或不可售 / 独立处置仓";
        boolean showRefund = trade.workbenchReadService().canBrowse(TradeModule.RECEIVABLE_PAYABLE);
        TradeRefundRepository.Refund refund = showRefund ? trade.refundService()
                .refundForReturn(trade.workbenchReadService().currentOperatorId(),
                        document.id()).orElse(null) : null;
        String[][] header = {
                {"退货单号", document.documentNo()},
                {purchase ? "供应商" : "客户", nameOf(parties.get(document.partyId()))},
                {"来源单据", source == null ? "" : source.documentNo()},
                {"退货日期", document.documentDate().toString()},
                {"退货仓", nameOf(warehouses.get(document.warehouseId()))},
                {"质量处置", quality},
                {"状态", statusLabel(document.status().name())},
                {"制单人", operators.getOrDefault(document.operatorId(),
                        Long.toString(document.operatorId()))},
                {"退货原因", document.remark() == null ? "" : document.remark()},
                {"退货金额", money(document.totalAmountMinor())},
                {"退款义务", !showRefund ? "无权查看" : refund == null ? "无（原往来未多收/多付）"
                        : refund.refundType() + " / " + refund.refundDirection()
                                + " / 可退 " + money(refund.amountMinor() - refund.refundedMinor())}};
        Dialog<ButtonType> dialog = detailDialog((purchase ? "采购" : "销售") + "退货详情 · "
                + document.documentNo());
        dialog.getDialogPane().setContent(new VBox(12, infoGrid(header),
                title("退货明细"), table(lines, "行", "商品/SKU", "数量", "原单价", "金额")));
        showInventoryProtected(dialog);
    }

    public static void submitReturn(TradeServices trade, TradeIdentityService identity,
                                    TradeDocument document, Runnable done) {
        if (document == null) { ToastCenter.show("请选择退货单。"); return; }
        try {
            trade.returnService().submit(document.id(), operator(identity),
                    "P4-UI-RET-SUB-" + UUID.randomUUID());
            success("退货单已提交审核。", done);
        } catch (RuntimeException e) {
            fail("提交退货失败", e);
        }
    }

    public static void approveReturn(TradeServices trade, TradeIdentityService identity,
                                     TradeDocument document, Runnable done) {
        if (document == null) { ToastCenter.show("请选择退货单。"); return; }
        try {
            trade.returnService().approve(document.id(), operator(identity),
                    "P4-UI-RET-APR-" + UUID.randomUUID());
            success("退货单已审核。", done);
        } catch (RuntimeException e) {
            fail("审核退货失败", e);
        }
    }

    public static void postReturn(TradeServices trade, TradeIdentityService identity,
                                  TradeDocument document, Runnable done) {
        if (document == null) { ToastCenter.show("请选择退货单。"); return; }
        try {
            trade.returnService().post(document.id(), operator(identity),
                    "P4-UI-RET-POST-" + UUID.randomUUID());
            success("退货单已过账。", done);
        } catch (RuntimeException e) {
            fail("退货过账失败", e);
        }
    }

    public static void voidReturn(TradeServices trade, TradeIdentityService identity,
                                  TradeDocument document, Runnable done) {
        if (document == null) { ToastCenter.show("请选择退货单。"); return; }
        TextInputDialog reason = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(reason.getDialogPane(), 620, 220);
        reason.setTitle("冲正退货单");
        reason.setHeaderText("冲正已过账退货（必须填写原因）");
        reason.setContentText("冲正原因");
        String text = reason.showAndWait().orElse("");
        try {
            trade.returnService().voidPosted(document.id(), operator(identity), text,
                    "P4-UI-RET-VOID-" + UUID.randomUUID());
            success("退货单已冲正。", done);
        } catch (RuntimeException e) {
            fail("退货冲正失败", e);
        }
    }

    public static void executeRefund(TradeServices trade, TradeIdentityService identity,
                                     TradeRefundRepository.Refund refund, Runnable done) {
        if (refund == null) { ToastCenter.show("请选择退款义务。"); return; }
        List<com.billing.trade.domain.FundAccount> accounts = trade.workbenchReadService().fundAccounts()
                .stream().filter(a -> "ACTIVE".equals(a.status())).toList();
        if (accounts.isEmpty()) { ToastCenter.show("请先创建有效的资金账户。"); return; }
        Dialog<ButtonType> dialog = dialog("执行" + (refund.refundType().equals("SUPPLIER")
                ? "供应商退款（资金流入）" : "客户退款（资金流出）"));
        ComboBox<com.billing.trade.domain.FundAccount> account = combo(accounts,
                a -> a.code() + " " + a.name());
        account.setId("refundAccount");
        account.getSelectionModel().selectFirst();
        TextField amount = new TextField(money(refund.amountMinor()
                - refund.refundedMinor()).replace("¥", "").replace(",", ""));
        amount.setId("refundAmount");
        DatePicker date = new DatePicker(LocalDate.now()); date.setId("refundDate");
        TextField reason = new TextField(); reason.setId("refundReason");
        form(dialog, "资金账户", account, "退款金额", amount, "退款日期", date,
                "退款原因", reason);
        if (!ok(dialog)) return;
        try {
            trade.refundService().refund(refund.id(), operator(identity), account.getValue().id(),
                    TradeAmount.ofYuan(amount.getText()), date.getValue(), reason.getText(),
                    "P4-UI-REF-" + UUID.randomUUID());
            success("退款已执行。", done);
        } catch (RuntimeException e) {
            fail("执行退款失败", e);
        }
    }

    public static void refundDetail(TradeServices trade, TradeRefundRepository.Refund refund) {
        if (refund == null) { ToastCenter.show("请选择退款义务。"); return; }
        long operatorId = trade.workbenchReadService().currentOperatorId();
        refund = trade.refundService().find(operatorId, refund.id());
        Map<Long, Party> parties = partyMap(trade);
        TradeDocument source = visibleDocument(trade, refund.returnDocumentId());
        Map<Long, com.billing.trade.domain.FundAccount> accounts = new HashMap<>();
        if (trade.workbenchReadService().canBrowse(TradeModule.FUND)) {
            for (var account : trade.workbenchReadService().fundAccounts()) accounts.put(account.id(), account);
        }
        String note = "";
        for (TradeAuditEvent event : trade.refundService().history(operatorId, refund.id())) {
            if (event.changeSummary() != null && event.changeSummary().contains("\"reason\"")) {
                note = receiptNote(event.changeSummary());
            }
        }
        Dialog<ButtonType> dialog = detailDialog("退款详情 · #" + refund.id());
        dialog.getDialogPane().setContent(new VBox(12, infoGrid(new String[][]{
                {"退款类型", "SUPPLIER".equals(refund.refundType())
                        ? "供应商退款" : "客户退款"},
                {"资金方向", "IN".equals(refund.refundDirection()) ? "资金流入" : "资金流出"},
                {"往来单位", nameOf(parties.get(refund.partyId()))},
                {"来源退货单", source == null ? "" : source.documentNo()},
                {"退款义务金额", money(refund.amountMinor())},
                {"已退款", money(refund.refundedMinor())},
                {"未退款", money(refund.amountMinor() - refund.refundedMinor())},
                {"资金账户", refund.fundAccountId() == null ? ""
                        : accounts.containsKey(refund.fundAccountId())
                                ? accounts.get(refund.fundAccountId()).code() + " "
                                        + accounts.get(refund.fundAccountId()).name()
                                : Long.toString(refund.fundAccountId())},
                {"退款原因", note},
                {"状态", refundStatusLabel(refund.status())}})));
        dialog.showAndWait();
    }

    public static void reverseRefund(TradeServices trade, TradeIdentityService identity,
                                     TradeRefundRepository.Refund refund, Runnable done) {
        if (refund == null) { ToastCenter.show("请选择退款义务。"); return; }
        TextInputDialog reason = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(reason.getDialogPane(), 620, 220);
        reason.setTitle("冲正退款");
        reason.setHeaderText("冲正已发生的退款（必须填写原因）");
        reason.setContentText("冲正原因");
        String text = reason.showAndWait().orElse("");
        try {
            trade.reversalService().reverseRefund(operator(identity), refund.id(), text,
                    "P4-UI-REF-REV-" + UUID.randomUUID());
            success("退款已冲正。", done);
        } catch (RuntimeException e) {
            fail("退款冲正失败", e);
        }
    }

    public static void mergedRefund(TradeServices trade, TradeIdentityService identity,
                                    List<TradeRefundRepository.Refund> selected,
                                    Runnable done) {
        if (selected == null || selected.isEmpty()) {
            ToastCenter.show("请先在退款义务表中选择一条或多条义务。");
            return;
        }
        long op;
        try {
            op = operator(identity);
        } catch (RuntimeException e) {
            fail("合并退款", e);
            return;
        }
        TradeRefundRepository.Refund first = selected.get(0);
        for (TradeRefundRepository.Refund refund : selected) {
            if (!first.refundType().equals(refund.refundType())
                    || first.partyId() != refund.partyId()) {
                ToastCenter.show("合并退款只能选择同一往来单位、同一退款类型的义务。");
                return;
            }
        }
        List<com.billing.trade.domain.FundAccount> accounts = trade.workbenchReadService().fundAccounts()
                .stream().filter(a -> "ACTIVE".equals(a.status())).toList();
        if (accounts.isEmpty()) { ToastCenter.show("请先创建有效的资金账户。"); return; }
        Dialog<ButtonType> dialog = dialog("合并" + ("SUPPLIER".equals(first.refundType())
                ? "供应商退款（资金流入）" : "客户退款（资金流出）"));
        dialog.getDialogPane().setPrefWidth(900);
        ComboBox<com.billing.trade.domain.FundAccount> account = combo(accounts,
                a -> a.code() + " " + a.name());
        account.setId("refundAccount");
        account.getSelectionModel().selectFirst();
        DatePicker date = new DatePicker(LocalDate.now()); date.setId("refundDate");
        TextField reason = new TextField(); reason.setId("refundReason");
        List<MergeInput> inputs = new ArrayList<>();
        VBox rows = new VBox(6);
        for (TradeRefundRepository.Refund refund : selected) {
            long remaining = refund.amountMinor() - refund.refundedMinor();
            TradeDocument source = visibleDocument(trade, refund.returnDocumentId());
            TextField amount = new TextField(TradeAmount.ofMinor(remaining).toPlainString());
            amount.getStyleClass().add("merge-amount");
            amount.setPrefWidth(130);
            inputs.add(new MergeInput(refund, amount));
            rows.getChildren().add(new HBox(10,
                    new Label((source == null ? "" : source.documentNo())
                            + " · 剩余可退 " + money(remaining)), amount));
        }
        Label total = new Label();
        total.setId("mergeTotal");
        Runnable recompute = () -> {
            long sum = 0;
            for (MergeInput input : inputs) {
                try {
                    sum = Math.addExact(sum, TradeAmount.ofYuan(input.amount().getText()).toMinor());
                } catch (RuntimeException ignored) {
                    total.setText("本次退款合计：金额格式错误");
                    return;
                }
            }
            total.setText("本次退款合计：" + money(sum));
        };
        for (MergeInput input : inputs) {
            input.amount().textProperty().addListener((observable, old, value) -> Platform.runLater(recompute));
        }
        recompute.run();
        dialog.getDialogPane().setContent(new VBox(10,
                formOnly("资金账户", account, "退款日期", date, "退款原因", reason),
                new Label("分配明细（每行必须大于 0）"), rows, total));
        if (!ok(dialog)) return;
        try {
            List<TradeRefundService.AllocationLine> lines = new ArrayList<>();
            for (MergeInput input : inputs) {
                TradeAmount amount = TradeAmount.ofYuan(input.amount().getText());
                if (!amount.isPositive()) {
                    throw new BusinessException("每条退款义务的分配金额必须大于 0。");
                }
                lines.add(new TradeRefundService.AllocationLine(input.refund().id(), amount));
            }
            long id = trade.refundService().createMergedRefund(op, first.refundType(),
                    first.partyId(), account.getValue().id(), date.getValue(), reason.getText(),
                    lines, "P4-UI-MERGE-" + UUID.randomUUID());
            success("合并退款单已创建：" + trade.refundService().findPayment(op, id).refundNo(),
                    done);
        } catch (RuntimeException e) {
            fail("合并退款失败", e);
        }
    }

    public static void refundPaymentDetail(TradeServices trade, TradeIdentityService identity,
                                           TradeRefundPaymentRepository.RefundPayment payment) {
        if (payment == null) { ToastCenter.show("请选择退款单。"); return; }
        long op;
        try {
            op = operator(identity);
        } catch (RuntimeException e) {
            fail("退款单详情", e);
            return;
        }
        Map<Long, Party> parties = partyMap(trade);
        Map<Long, com.billing.trade.domain.FundAccount> accounts = new HashMap<>();
        for (var account : trade.workbenchReadService().fundAccounts()) accounts.put(account.id(), account);
        List<Row> rows = new ArrayList<>();
        for (var allocation : trade.refundService().allocations(op, payment.id())) {
            TradeRefundRepository.Refund obligation = trade.refundService().find(
                    op, allocation.refundObligationId());
            TradeDocument source = visibleDocument(trade, obligation.returnDocumentId());
            rows.add(new Row(source == null ? "" : source.documentNo(),
                    money(obligation.amountMinor()), money(allocation.amountMinor()),
                    money(allocation.reversedMinor())));
        }
        Dialog<ButtonType> dialog = detailDialog("退款单详情 · " + payment.refundNo());
        dialog.getDialogPane().setContent(new VBox(12, infoGrid(new String[][]{
                {"退款单号", payment.refundNo()},
                {"退款类型", "SUPPLIER".equals(payment.refundType())
                        ? "供应商退款" : "客户退款"},
                {"资金方向", "IN".equals(payment.refundDirection()) ? "资金流入" : "资金流出"},
                {"往来单位", nameOf(parties.get(payment.partyId()))},
                {"退款日期", payment.refundDate().toString()},
                {"资金账户", accounts.containsKey(payment.fundAccountId())
                        ? accounts.get(payment.fundAccountId()).code() + " "
                                + accounts.get(payment.fundAccountId()).name()
                        : Long.toString(payment.fundAccountId())},
                {"退款总额", money(payment.totalAmountMinor())},
                {"已分配", money(payment.allocatedMinor())},
                {"未分配", money(payment.unallocatedMinor())},
                {"状态", "VOID".equals(payment.status()) ? "已冲正" : "已退款"},
                {"备注", payment.remark() == null ? "" : payment.remark()}}),
                title("分配明细"), table(rows, "来源退货单", "义务金额", "本次分配", "已冲正")));
        dialog.showAndWait();
    }

    public static void reverseRefundPayment(TradeServices trade, TradeIdentityService identity,
                                            TradeRefundPaymentRepository.RefundPayment payment,
                                            Runnable done) {
        if (payment == null) { ToastCenter.show("请选择退款单。"); return; }
        TextInputDialog reason = new TextInputDialog();
        com.billing.ui.shell.ThemeManager.applyDialogSize(reason.getDialogPane(), 620, 220);
        reason.setTitle("冲正退款单");
        reason.setHeaderText("冲正整笔退款单（必须填写原因）");
        reason.setContentText("冲正原因");
        String text = reason.showAndWait().orElse("");
        try {
            trade.reversalService().reverseRefundPayment(operator(identity), payment.id(), text,
                    "P4-UI-REF-PAY-REV-" + UUID.randomUUID());
            success("退款单已冲正。", done);
        } catch (RuntimeException e) {
            fail("退款单冲正失败", e);
        }
    }

    public static void inspectQuality(TradeServices trade, TradeIdentityService identity,
                                      TradeQualityRepository.Quality quality,
                                      TradeQualityService.Result result, Runnable done) {
        if (quality == null) { ToastCenter.show("请选择质量记录。"); return; }
        long op;
        try {
            op = operator(identity);
        } catch (RuntimeException e) {
            fail("质检", e);
            return;
        }
        Dialog<ButtonType> dialog = dialog(result.label());
        dialog.getDialogPane().setPrefWidth(720);
        TextField note = new TextField(); note.setId("qualityNote");
        ComboBox<com.billing.trade.domain.Warehouse> target = combo(
                trade.masterData().listWarehouses().stream()
                        .filter(w -> "ACTIVE".equals(w.status()))
                        .filter(w -> w.id() != quality.currentWarehouseId()).toList(),
                w -> w.code() + " " + w.name());
        target.setId("qualityTargetWarehouse");
        target.getSelectionModel().selectFirst();
        if (result == TradeQualityService.Result.SALEABLE) {
            target.setDisable(true);
            form(dialog, "退货单", new Label(quality.returnDocumentNo()),
                    "商品数量", new Label(qty(quality.quantityScaled())),
                    "质检结果", new Label(result.label() + " / 回原来源仓"),
                    "备注", note);
        } else {
            form(dialog, "退货单", new Label(quality.returnDocumentNo()),
                    "商品数量", new Label(qty(quality.quantityScaled())),
                    "质检结果", new Label(result.label()),
                    "目标仓", target, "备注", note);
        }
        if (!ok(dialog)) return;
        try {
            trade.qualityService().inspect(op, quality.id(), result,
                    result == TradeQualityService.Result.SALEABLE ? null
                            : target.getValue() == null ? null : target.getValue().id(),
                    note.getText(), "P4-UI-QUALITY-" + UUID.randomUUID());
            success("质检已记录：" + result.label(), done);
        } catch (RuntimeException e) {
            fail("质检失败", e);
        }
    }

    public static void newQualityScrap(TradeServices trade, TradeIdentityService identity,
                                       TradeQualityRepository.Quality quality, Runnable done) {
        if (quality == null) { ToastCenter.show("请选择质量记录。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("质量报损", e); return; }
        long remaining;
        try {
            remaining = trade.inventoryOperationService().qualityScrapRemaining(op, quality.id());
        } catch (RuntimeException e) { fail("质量报损", e); return; }
        if (remaining <= 0) {
            ToastCenter.show("该质量记录已无可报损数量。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("质量报损（部分数量）");
        TextField quantity = new TextField(qty(remaining));
        quantity.setId("qualityScrapQty");
        TextField reason = new TextField("质量处置报损");
        reason.setId("qualityScrapReason");
        javafx.scene.control.CheckBox submitNow = new javafx.scene.control.CheckBox("创建后立即提交");
        submitNow.setId("qualityScrapSubmitNow");
        submitNow.setSelected(true);
        form(dialog, "退货单", new Label(quality.returnDocumentNo()),
                "商品数量", new Label(qty(quality.quantityScaled())),
                "剩余可报损", new Label(qty(remaining)),
                "本次数量", quantity, "原因", reason, "流程", submitNow);
        if (!ok(dialog)) return;
        try {
            long qtyScaled = Quantity.of(quantity.getText()).toScaled();
            if (qtyScaled <= 0 || qtyScaled > remaining) {
                ToastCenter.show("质量报损数量必须大于 0 且不超过剩余可报损数量。");
                return;
            }
            var sku = trade.masterData().listSkus().stream()
                    .filter(value -> value.id() == quality.skuId()).findFirst()
                    .orElseThrow(() -> new BusinessException("质量记录的商品不存在。"));
            String key = "P4R5-QSCRAP-" + UUID.randomUUID();
            long id = trade.inventoryOperationService().createScrap(op,
                    quality.currentWarehouseId(), LocalDate.now(),
                    List.of(new TradeDocumentCommands.Line(quality.skuId(), sku.baseUnitId(),
                            1, 1, Quantity.ofScaled(qtyScaled), UnitPrice.ZERO, 0,
                            "质量报损", null)),
                    quality.id(), reason.getText(), key);
            if (submitNow.isSelected()) {
                trade.inventoryOperationService().submitScrap(id, op, key + ".submit");
            }
            success("质量报损单已创建：" + documentNo(trade, id)
                    + "（数量 " + qty(qtyScaled) + "）", done);
        } catch (RuntimeException e) { fail("质量报损", e); }
    }

    public static void qualityDetail(TradeServices trade, TradeIdentityService identity,
                                     TradeQualityRepository.Quality quality) {
        if (quality == null) { ToastCenter.show("请选择质量记录。"); return; }
        com.billing.trade.service.TradeQualityService.QualityDetail detail;
        try {
            detail = trade.qualityService().detail(operator(identity), quality.id());
        } catch (RuntimeException denied) {
            fail("质量详情", denied);
            return;
        }
        quality = detail.quality();
        Map<Long, Warehouse> warehouses = warehouseMap(trade);
        Map<Long, String> operators = operatorMap(trade);
        List<Row> events = new ArrayList<>();
        for (var event : detail.events()) {
            events.add(new Row(event.createdAt().toString(), event.fromStatus() == null
                            ? "创建" : qualityStatusLabel(event.fromStatus()),
                    qualityStatusLabel(event.toStatus()),
                    nameOf(warehouses.get(event.fromWarehouseId())),
                    nameOf(warehouses.get(event.toWarehouseId())),
                    event.reason() == null ? "" : event.reason()));
        }
        Dialog<ButtonType> dialog = detailDialog("质量详情 · " + quality.returnDocumentNo());
        dialog.getDialogPane().setContent(new VBox(12, infoGrid(new String[][]{
                {"退货单号", quality.returnDocumentNo()},
                {"来源单据", quality.sourceDocumentNo()},
                {"商品数量", qty(quality.quantityScaled())},
                {"初始状态", qualityStatusLabel(quality.initialStatus())},
                {"当前状态", qualityStatusLabel(quality.status())},
                {"初始仓", nameOf(warehouses.get(quality.initialWarehouseId()))},
                {"当前仓", nameOf(warehouses.get(quality.currentWarehouseId()))},
                {"来源仓", nameOf(warehouses.get(quality.sourceWarehouseId()))},
                {"质检人", quality.inspectedBy() == null ? ""
                        : operators.getOrDefault(quality.inspectedBy(),
                                Long.toString(quality.inspectedBy()))},
                {"质检时间", quality.inspectedAt() == null ? ""
                        : quality.inspectedAt().toString()},
                {"质检备注", quality.inspectionNote() == null ? ""
                        : quality.inspectionNote()},
                {"转仓单据", quality.transferDocumentId() == null ? ""
                        : documentNo(trade, quality.transferDocumentId())}}),
                title("质量事件"), table(events, "时间", "原状态", "新状态", "原仓", "目标仓", "原因")));
        showInventoryProtected(dialog);
    }

    public static void newTransfer(TradeServices trade, TradeIdentityService identity,
                                   List<Warehouse> warehouses, List<Sku> skus, Runnable done) {
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("调拨", e); return; }
        Dialog<ButtonType> dialog = dialog("新建仓库调拨");
        dialog.getDialogPane().setPrefWidth(760);
        ComboBox<Warehouse> source = combo(warehouses, w -> w.code() + " " + w.name());
        ComboBox<Warehouse> target = combo(warehouses, w -> w.code() + " " + w.name());
        ComboBox<Sku> sku = combo(skus, Sku::skuCode);
        source.setId("transferSource");
        target.setId("transferTarget");
        sku.setId("inventorySku");
        sku.getSelectionModel().selectFirst();
        TextField qty = new TextField("1"); qty.setId("inventoryQty");
        DatePicker date = new DatePicker(LocalDate.now());
        TextField reason = new TextField(); reason.setId("inventoryReason");
        source.getSelectionModel().selectFirst();
        if (warehouses.size() > 1) target.getSelectionModel().select(1);
        form(dialog, "来源仓库", source, "目标仓库", target, "SKU", sku,
                "数量", qty, "日期", date, "备注", reason);
        if (!ok(dialog)) return;
        try {
            long id = trade.inventoryOperationService().createTransfer(op, source.getValue().id(),
                    target.getValue().id(), date.getValue(),
                    List.of(new TradeDocumentCommands.Line(sku.getValue().id(),
                            sku.getValue().baseUnitId(), 1, 1, Quantity.of(qty.getText()),
                            UnitPrice.ZERO, 0, "仓库调拨", null)),
                    reason.getText(), "P4R5-TR-" + UUID.randomUUID());
            success("调拨单已创建：" + trade.inventoryOperationService()
                    .requireVisible(op, id).documentNo(), done);
        } catch (RuntimeException e) { fail("新建调拨失败", e); }
    }

    public static void moveTransfer(TradeServices trade, TradeIdentityService identity,
                                    TradeDocument document, boolean ship, Runnable done) {
        if (document == null) { ToastCenter.show("请选择调拨单。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("调拨", e); return; }
        TradeDocument full = trade.inventoryOperationService().requireVisible(op, document.id());
        TradeDocumentLine line = full.lines().get(0);
        var progress = trade.inventoryOperationService().progress(op, line.id());
        long remaining = ship ? line.quantityScaled() - progress.shippedScaled()
                : progress.shippedScaled() - progress.receivedScaled();
        if (remaining <= 0) { ToastCenter.show(ship ? "没有可调出数量。" : "没有可调入数量。"); return; }
        Dialog<ButtonType> dialog = dialog(ship ? "调拨调出" : "调拨调入");
        TextField qty = new TextField(String.valueOf(remaining / 10_000.0));
        qty.setId("inventoryQty");
        form(dialog, "数量", qty, "说明", new Label(ship ? "来源仓 → 在途仓" : "在途仓 → 目标仓"));
        if (!ok(dialog)) return;
        try {
            var request = List.of(new TradeInventoryOperationService.MoveLine(line.id(),
                    Quantity.of(qty.getText())));
            if (ship) trade.inventoryOperationService().ship(document.id(), op, request,
                    "P4R5-TR-SHIP-" + UUID.randomUUID());
            else trade.inventoryOperationService().receive(document.id(), op, request,
                    "P4R5-TR-RECV-" + UUID.randomUUID());
            success(ship ? "调拨已调出。" : "调拨已调入。", done);
        } catch (RuntimeException e) { fail(ship ? "调出失败" : "调入失败", e); }
    }

    public static void newStocktake(TradeServices trade, TradeIdentityService identity,
                                    List<Warehouse> warehouses, List<Sku> skus, Runnable done) {
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("盘点", e); return; }
        Dialog<ButtonType> dialog = dialog("新建库存盘点");
        ComboBox<Warehouse> warehouse = combo(warehouses, w -> w.code() + " " + w.name());
        warehouse.setId("stocktakeWarehouse");
        warehouse.getSelectionModel().selectFirst();
        ComboBox<Sku> sku = combo(skus, Sku::skuCode);
        sku.setId("inventorySku");
        sku.getSelectionModel().selectFirst();
        TextField qty = new TextField("0"); qty.setId("inventoryQty");
        DatePicker date = new DatePicker(LocalDate.now());
        TextField reason = new TextField(); reason.setId("inventoryReason");
        form(dialog, "仓库", warehouse, "SKU", sku, "实盘数量", qty, "日期", date, "差异原因", reason);
        if (!ok(dialog)) return;
        try {
            long id = trade.inventoryOperationService().createStocktake(op,
                    warehouse.getValue().id(), date.getValue(),
                    List.of(new TradeStocktakeService.Count(
                            sku.getValue().id(), sku.getValue().baseUnitId(),
                            Quantity.of(qty.getText()), reason.getText())),
                    "P4R5-BA-" + UUID.randomUUID());
            success("盘点单已创建：" + documentNo(trade, id), done);
        } catch (RuntimeException e) { fail("新建盘点失败", e); }
    }

    public static void newScrap(TradeServices trade, TradeIdentityService identity,
                                List<Warehouse> warehouses, List<Sku> skus, Runnable done) {
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("报损", e); return; }
        Dialog<ButtonType> dialog = dialog("新建库存报损");
        ComboBox<Warehouse> warehouse = combo(warehouses, w -> w.code() + " " + w.name());
        warehouse.setId("scrapWarehouse");
        warehouse.getSelectionModel().selectFirst();
        ComboBox<Sku> sku = combo(skus, Sku::skuCode);
        sku.setId("inventorySku");
        sku.getSelectionModel().selectFirst();
        TextField qty = new TextField("1"); qty.setId("inventoryQty");
        DatePicker date = new DatePicker(LocalDate.now());
        TextField reason = new TextField(); reason.setId("inventoryReason");
        form(dialog, "仓库", warehouse, "SKU", sku, "数量", qty, "日期", date, "报损原因", reason);
        if (!ok(dialog)) return;
        try {
            long id = trade.inventoryOperationService().createScrap(op, warehouse.getValue().id(),
                    date.getValue(), List.of(new TradeDocumentCommands.Line(sku.getValue().id(),
                            sku.getValue().baseUnitId(), 1, 1, Quantity.of(qty.getText()),
                            UnitPrice.ZERO, 0, "库存报损", null)),
                    null, reason.getText(), "P4R5-AR-" + UUID.randomUUID());
            success("报损单已创建：" + documentNo(trade, id), done);
        } catch (RuntimeException e) { fail("新建报损失败", e); }
    }

    public static void newMaterialRequest(TradeServices trade, TradeIdentityService identity,
                                          List<Warehouse> warehouses, List<Sku> skus, Runnable done) {
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("领料", e); return; }
        Dialog<ButtonType> dialog = dialog("新建内部领料");
        dialog.getDialogPane().setPrefWidth(760);
        ComboBox<Warehouse> warehouse = combo(warehouses, w -> w.code() + " " + w.name());
        warehouse.setId("materialWarehouse");
        warehouse.getSelectionModel().selectFirst();
        ComboBox<Sku> sku = combo(skus, Sku::skuCode);
        sku.setId("inventorySku");
        sku.getSelectionModel().selectFirst();
        TextField qty = new TextField("1"); qty.setId("inventoryQty");
        DatePicker date = new DatePicker(LocalDate.now());
        TextField department = new TextField(); department.setId("inventoryDepartment");
        TextField project = new TextField(); project.setId("inventoryProject");
        TextField purpose = new TextField(); purpose.setId("inventoryPurpose");
        form(dialog, "仓库", warehouse, "SKU", sku, "数量", qty, "日期", date,
                "部门", department, "项目", project, "用途", purpose);
        if (!ok(dialog)) return;
        try {
            long id = trade.inventoryOperationService().createMaterialRequest(op,
                    warehouse.getValue().id(), date.getValue(), department.getText(),
                    project.getText(), purpose.getText(),
                    List.of(new TradeDocumentCommands.Line(sku.getValue().id(),
                            sku.getValue().baseUnitId(), 1, 1, Quantity.of(qty.getText()),
                            UnitPrice.ZERO, 0, "内部领料", null)),
                    "P4R5-DR-" + UUID.randomUUID());
            success("领料单已创建：" + documentNo(trade, id), done);
        } catch (RuntimeException e) { fail("新建领料失败", e); }
    }

    public static void moveMaterial(TradeServices trade, TradeIdentityService identity,
                                    TradeDocument document, boolean issue, Runnable done) {
        if (document == null) { ToastCenter.show("请选择领料单。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("领料", e); return; }
        TradeDocument full = trade.inventoryOperationService().requireVisible(op, document.id());
        TradeDocumentLine line = full.lines().get(0);
        var progress = trade.inventoryOperationService().progress(op, line.id());
        long remaining = issue ? line.quantityScaled() - progress.issuedScaled()
                : progress.issuedScaled() - progress.returnedScaled();
        if (remaining <= 0) { ToastCenter.show(issue ? "没有可发料数量。" : "没有可退料数量。"); return; }
        Dialog<ButtonType> dialog = dialog(issue ? "仓库发料" : "领料退回");
        TextField qty = new TextField(String.valueOf(remaining / 10_000.0));
        qty.setId("inventoryQty");
        TextField reason = new TextField(); reason.setId("inventoryReason");
        form(dialog, "数量", qty, "原因", reason);
        if (!ok(dialog)) return;
        try {
            var request = List.of(new TradeInventoryOperationService.MoveLine(line.id(),
                    Quantity.of(qty.getText())));
            if (issue) trade.inventoryOperationService().issue(document.id(), op, request,
                    "P4R5-DR-ISSUE-" + UUID.randomUUID());
            else trade.inventoryOperationService().returnMaterial(document.id(), op, request,
                    reason.getText(), "P4R5-DR-RET-" + UUID.randomUUID());
            success(issue ? "领料已发料。" : "领料已退回。", done);
        } catch (RuntimeException e) { fail(issue ? "发料失败" : "退料失败", e); }
    }

    private record MergeInput(TradeRefundRepository.Refund refund, TextField amount) {
    }

    private record ReturnInput(long sourceLineId, TextField quantity) {
    }

    // =====================================================================
    // 期初建账与冲销
    // =====================================================================

    private record OpeningInventoryRow(Sku sku, Warehouse warehouse, String quantity, String amount) {
    }

    private record OpeningPartyRow(Party party, String amount, LocalDate dueDate) {
    }

    private record OpeningFundRow(com.billing.trade.domain.FundAccount account, String amount) {
    }

    /** 期初建账：库存/应收/应付/资金一次录入；服务端生成单据、子账、资金净额与总账凭证。 */
    public static void openingBalance(TradeServices trade, TradeIdentityService identity,
                                      Runnable done) {
        List<Sku> skus = trade.masterData().listSkus().stream()
                .filter(s -> "ACTIVE".equals(s.status())).toList();
        List<Warehouse> warehouses = trade.masterData().listWarehouses().stream()
                .filter(w -> "ACTIVE".equals(w.status())).toList();
        List<Party> customers = trade.masterData().listPartiesByRole("CUSTOMER");
        List<Party> suppliers = trade.masterData().listPartiesByRole("SUPPLIER");
        List<com.billing.trade.domain.FundAccount> accounts =
                trade.workbenchReadService().fundAccounts().stream()
                        .filter(a -> "ACTIVE".equals(a.status())).toList();
        if (skus.isEmpty() && customers.isEmpty() && suppliers.isEmpty() && accounts.isEmpty()) {
            ToastCenter.show("请先创建商品/往来方/资金账户等基础资料。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("期初建账");
        DatePicker date = new DatePicker(LocalDate.now());
        date.setId("openingDate");

        var inventoryRows = FXCollections.<OpeningInventoryRow>observableArrayList();
        TableView<OpeningInventoryRow> inventoryTable = inventoryTable(inventoryRows);
        inventoryTable.setId("openingInventoryTable");
        inventoryTable.setPrefHeight(140);
        inventoryTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ComboBox<Sku> inventorySku = combo(skus, s -> s.skuCode() + " " + s.spec());
        inventorySku.setId("openingInventorySku");
        ComboBox<Warehouse> inventoryWarehouse = combo(warehouses, w -> w.code() + " " + w.name());
        inventoryWarehouse.setId("openingInventoryWarehouse");
        TextField inventoryQuantity = new TextField();
        inventoryQuantity.setPromptText("数量");
        inventoryQuantity.setId("openingInventoryQuantity");
        inventoryQuantity.setPrefWidth(90);
        TextField inventoryAmount = new TextField();
        inventoryAmount.setPromptText("金额(元)");
        inventoryAmount.setId("openingInventoryAmount");
        inventoryAmount.setPrefWidth(110);
        Button addInventory = new Button("添加库存行");
        addInventory.setId("openingAddInventory");
        addInventory.setOnAction(event -> {
            if (inventorySku.getValue() == null || inventoryWarehouse.getValue() == null) {
                ToastCenter.show("请选择 SKU 与仓库。");
                return;
            }
            try {
                Quantity.of(inventoryQuantity.getText());
                TradeAmount.ofYuan(inventoryAmount.getText());
            } catch (RuntimeException e) {
                ToastCenter.show("数量/金额格式无效。");
                return;
            }
            inventoryRows.add(new OpeningInventoryRow(inventorySku.getValue(),
                    inventoryWarehouse.getValue(), inventoryQuantity.getText().trim(),
                    inventoryAmount.getText().trim()));
            inventoryQuantity.clear();
            inventoryAmount.clear();
        });

        var arRows = FXCollections.<OpeningPartyRow>observableArrayList();
        TableView<OpeningPartyRow> arTable = partyTable(arRows);
        arTable.setId("openingArTable");
        arTable.setPrefHeight(120);
        arTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ComboBox<Party> arCustomer = combo(customers, p -> p.code() + " " + p.name());
        arCustomer.setId("openingArCustomer");
        TextField arAmount = new TextField();
        arAmount.setPromptText("金额(元)");
        arAmount.setId("openingArAmount");
        arAmount.setPrefWidth(110);
        DatePicker arDue = new DatePicker();
        arDue.setPromptText("到期日(可选)");
        arDue.setId("openingArDue");
        Button addAr = new Button("添加应收行");
        addAr.setId("openingAddAr");
        addAr.setOnAction(event -> {
            if (arCustomer.getValue() == null) {
                ToastCenter.show("请选择客户。");
                return;
            }
            try {
                TradeAmount.ofYuan(arAmount.getText());
            } catch (RuntimeException e) {
                ToastCenter.show("金额格式无效。");
                return;
            }
            arRows.add(new OpeningPartyRow(arCustomer.getValue(), arAmount.getText().trim(),
                    arDue.getValue()));
            arAmount.clear();
            arDue.setValue(null);
        });

        var apRows = FXCollections.<OpeningPartyRow>observableArrayList();
        TableView<OpeningPartyRow> apTable = partyTable(apRows);
        apTable.setId("openingApTable");
        apTable.setPrefHeight(120);
        apTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ComboBox<Party> apSupplier = combo(suppliers, p -> p.code() + " " + p.name());
        apSupplier.setId("openingApSupplier");
        TextField apAmount = new TextField();
        apAmount.setPromptText("金额(元)");
        apAmount.setId("openingApAmount");
        apAmount.setPrefWidth(110);
        DatePicker apDue = new DatePicker();
        apDue.setPromptText("到期日(可选)");
        apDue.setId("openingApDue");
        Button addAp = new Button("添加应付行");
        addAp.setId("openingAddAp");
        addAp.setOnAction(event -> {
            if (apSupplier.getValue() == null) {
                ToastCenter.show("请选择供应商。");
                return;
            }
            try {
                TradeAmount.ofYuan(apAmount.getText());
            } catch (RuntimeException e) {
                ToastCenter.show("金额格式无效。");
                return;
            }
            apRows.add(new OpeningPartyRow(apSupplier.getValue(), apAmount.getText().trim(),
                    apDue.getValue()));
            apAmount.clear();
            apDue.setValue(null);
        });

        var fundRows = FXCollections.<OpeningFundRow>observableArrayList();
        TableView<OpeningFundRow> fundTable = fundTable(fundRows);
        fundTable.setId("openingFundTable");
        fundTable.setPrefHeight(120);
        fundTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ComboBox<com.billing.trade.domain.FundAccount> fundAccount =
                combo(accounts, a -> a.code() + " " + a.name());
        fundAccount.setId("openingFundAccount");
        TextField fundAmount = new TextField();
        fundAmount.setPromptText("金额(元)");
        fundAmount.setId("openingFundAmount");
        fundAmount.setPrefWidth(110);
        Button addFund = new Button("添加资金行");
        addFund.setId("openingAddFund");
        addFund.setOnAction(event -> {
            if (fundAccount.getValue() == null) {
                ToastCenter.show("请选择资金账户。");
                return;
            }
            try {
                TradeAmount.ofYuan(fundAmount.getText());
            } catch (RuntimeException e) {
                ToastCenter.show("金额格式无效。");
                return;
            }
            fundRows.add(new OpeningFundRow(fundAccount.getValue(), fundAmount.getText().trim()));
            fundAmount.clear();
        });
        ComboBox<com.billing.trade.domain.FundAccount> equity =
                combo(accounts, a -> a.code() + " " + a.name());
        equity.setId("openingEquity");
        equity.setPromptText("期初权益账户（贷方承担净额）");
        TextField remark = new TextField();
        remark.setId("openingRemark");
        remark.setPromptText("备注（可选）");

        VBox content = new VBox(10,
                labeled("期初日期", date),
                sectionTitle("期初库存（借 1201 / 贷 3001）"),
                new HBox(8, inventorySku, inventoryWarehouse, inventoryQuantity, inventoryAmount,
                        addInventory, rowRemoveButton("删除库存行", inventoryTable)),
                inventoryTable,
                sectionTitle("期初应收（借 1101 / 贷 3001）"),
                new HBox(8, arCustomer, arAmount, arDue, addAr, rowRemoveButton("删除应收行", arTable)),
                arTable,
                sectionTitle("期初应付（借 3001 / 贷 2001）"),
                new HBox(8, apSupplier, apAmount, apDue, addAp, rowRemoveButton("删除应付行", apTable)),
                apTable,
                sectionTitle("期初资金（借 1001/1002 / 贷 3001）"),
                new HBox(8, fundAccount, fundAmount, addFund, rowRemoveButton("删除资金行", fundTable)),
                fundTable,
                labeled("期初权益账户", equity),
                labeled("备注", remark));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(620);
        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().setPrefWidth(820);
        if (!ok(dialog)) {
            return;
        }
        if (!fundRows.isEmpty() && equity.getValue() == null) {
            ToastCenter.show("期初资金必须选择期初权益账户。");
            return;
        }
        try {
            List<TradeOpeningBalanceService.InventoryOpening> inventory =
                    inventoryRows.stream().map(row -> new TradeOpeningBalanceService.InventoryOpening(
                            row.sku().id(), row.sku().baseUnitId(), row.warehouse().id(),
                            Quantity.of(row.quantity()).toScaled(),
                            TradeAmount.ofYuan(row.amount()).toMinor())).toList();
            List<TradeOpeningBalanceService.PartyOpening> receivables = partyOpenings(arRows);
            List<TradeOpeningBalanceService.PartyOpening> payables = partyOpenings(apRows);
            List<TradeOpeningBalanceService.FundOpening> funds =
                    fundRows.stream().map(row -> new TradeOpeningBalanceService.FundOpening(
                            row.account().id(), TradeAmount.ofYuan(row.amount()).toMinor())).toList();
            var request = new TradeOpeningBalanceService.Request(date.getValue(), inventory,
                    receivables, payables, funds,
                    equity.getValue() == null ? null : equity.getValue().id(),
                    remark.getText() == null || remark.getText().isBlank()
                            ? null : remark.getText().trim());
            var result = trade.openingBalanceService().initialize(operator(identity), request,
                    "P4-UI-OPENING-" + UUID.randomUUID());
            success("期初建账完成：库存单 " + (result.inventoryDocumentId() > 0 ? 1 : 0)
                    + "、应收 " + result.receivableDocumentIds().size()
                    + "、应付 " + result.payableDocumentIds().size()
                    + "、资金 " + result.fundTransferIds().size()
                    + " 笔；期初权益 " + money(result.computedEquityMinor()) + "。", done);
        } catch (RuntimeException e) {
            fail("期初建账失败", e);
        }
    }

    /** 期初冲销：整张反向（单据/凭证/库存成本/往来/资金），冲销后同一日期可重新建账。 */
    public static void reverseOpening(TradeServices trade, TradeIdentityService identity,
                                      Runnable done) {
        Dialog<ButtonType> dialog = dialog("期初冲销");
        DatePicker date = new DatePicker(LocalDate.now());
        date.setId("openingReverseDate");
        TextArea reason = new TextArea();
        reason.setId("openingReverseReason");
        reason.setPromptText("冲销原因（必填，写入单据历史与审计）");
        reason.setPrefRowCount(3);
        Label note = new Label("仅可冲销尚无任何下游业务（业务单据/收付款/资金转账）的期初；"
                + "冲销会反向过账全部期初凭证并还原库存/成本/往来/资金。");
        note.setWrapText(true);
        form(dialog, "期初日期", date, "冲销原因", reason, "说明", note);
        if (!ok(dialog)) {
            return;
        }
        if (reason.getText() == null || reason.getText().isBlank()) {
            ToastCenter.show("请填写冲销原因。");
            return;
        }
        try {
            var result = trade.openingBalanceService().reverse(operator(identity),
                    date.getValue(), reason.getText().trim(),
                    "P4-UI-OPENING-REV-" + UUID.randomUUID());
            success("期初冲销完成：单据 " + result.reversedDocumentIds().size()
                    + " 张、冲销凭证 " + result.reversalVoucherIds().size()
                    + " 张、转账 " + result.reversedTransferIds().size() + " 笔。", done);
        } catch (RuntimeException e) {
            fail("期初冲销失败", e);
        }
    }

    private static List<TradeOpeningBalanceService.PartyOpening> partyOpenings(
            List<OpeningPartyRow> rows) {
        return rows.stream().map(row -> new TradeOpeningBalanceService.PartyOpening(
                row.party().id(), TradeAmount.ofYuan(row.amount()).toMinor(), row.dueDate()))
                .toList();
    }

    private static TableView<OpeningInventoryRow> inventoryTable(
            javafx.collections.ObservableList<OpeningInventoryRow> rows) {
        TableView<OpeningInventoryRow> table = new TableView<>(rows);
        TableColumn<OpeningInventoryRow, String> sku = new TableColumn<>("SKU");
        sku.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().sku().skuCode()));
        TableColumn<OpeningInventoryRow, String> warehouse = new TableColumn<>("仓库");
        warehouse.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().warehouse().name()));
        TableColumn<OpeningInventoryRow, String> quantity = new TableColumn<>("数量");
        quantity.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().quantity()));
        TableColumn<OpeningInventoryRow, String> amount = new TableColumn<>("金额");
        amount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amount()));
        table.getColumns().setAll(sku, warehouse, quantity, amount);
        return table;
    }

    private static TableView<OpeningPartyRow> partyTable(
            javafx.collections.ObservableList<OpeningPartyRow> rows) {
        TableView<OpeningPartyRow> table = new TableView<>(rows);
        TableColumn<OpeningPartyRow, String> party = new TableColumn<>("往来方");
        party.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().party().code() + " " + data.getValue().party().name()));
        TableColumn<OpeningPartyRow, String> amount = new TableColumn<>("金额");
        amount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amount()));
        TableColumn<OpeningPartyRow, String> due = new TableColumn<>("到期日");
        due.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().dueDate() == null ? "-" : data.getValue().dueDate().toString()));
        table.getColumns().setAll(party, amount, due);
        return table;
    }

    private static TableView<OpeningFundRow> fundTable(
            javafx.collections.ObservableList<OpeningFundRow> rows) {
        TableView<OpeningFundRow> table = new TableView<>(rows);
        TableColumn<OpeningFundRow, String> account = new TableColumn<>("资金账户");
        account.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().account().code() + " " + data.getValue().account().name()));
        TableColumn<OpeningFundRow, String> amount = new TableColumn<>("金额");
        amount.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().amount()));
        table.getColumns().setAll(account, amount);
        return table;
    }

    private static Button rowRemoveButton(String text, TableView<?> table) {
        Button button = new Button(text);
        button.setOnAction(event -> {
            Object selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                table.getItems().remove(selected);
            }
        });
        return button;
    }

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-weight: bold;");
        return label;
    }

    private static HBox labeled(String text, Node control) {
        Label label = new Label(text);
        label.setMinWidth(90);
        return new HBox(8, label, control);
    }

    // =====================================================================
    // 内部工具
    // =====================================================================

    private static long operator(TradeIdentityService identity) {
        return identity.currentOperator().id();
    }

    private static String actor(TradeIdentityService identity) {
        return "operator:" + identity.currentOperator().id();
    }

    private static void changeStatus(TradeServices trade, TradeIdentityService identity,
                                     String type, String name, String currentStatus,
                                     Runnable action, Runnable done) {
        String target = toggle(currentStatus);
        if (!confirm("停用".equals(statusAction(target)) ? "停用" + type : "启用" + type,
                "是否将" + type + "「" + name + "」" + statusAction(target) + "？",
                "停用不会删除历史数据；已有单据仍按原 ID 展示。")) {
            return;
        }
        try {
            action.run();
            success(type + "已" + statusAction(target) + "。", done);
        } catch (RuntimeException e) {
            fail(statusAction(target) + type + "失败", e);
        }
    }

    private static String statusAction(String target) {
        return "ACTIVE".equals(target) ? "启用" : "停用";
    }

    private static String toggle(String status) {
        return "ACTIVE".equals(status) ? "INACTIVE" : "ACTIVE";
    }

    private static boolean confirm(String title, String header, String detail) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(detail);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private static void info(String title, String[][] fields) {
        Dialog<ButtonType> dialog = detailDialog(title);
        dialog.getDialogPane().setContent(infoGrid(fields));
        dialog.showAndWait();
    }

    private static GridPane infoGrid(String[][] fields) {
        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(8);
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

    private static Dialog<ButtonType> detailDialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        com.billing.ui.shell.ThemeManager.applyDialogSize(dialog.getDialogPane(), 780, 420);
        return dialog;
    }

    private static Label title(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    private static void success(String message, Runnable done) {
        ToastCenter.show(message);
        done.run();
    }

    private static void fail(String title, RuntimeException failure) {
        Throwable root = failure;
        while (root.getCause() != null) root = root.getCause();
        ToastCenter.show(title + "：" + (root.getMessage() == null
                ? root.getClass().getSimpleName() : root.getMessage()));
    }

    private static Dialog<ButtonType> dialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        com.billing.ui.shell.ThemeManager.applyDialogSize(dialog.getDialogPane(), 720, 0);
        return dialog;
    }

    private static boolean ok(Dialog<ButtonType> dialog) {
        return dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private static void form(Dialog<ButtonType> dialog, Object... pairs) {
        dialog.getDialogPane().setContent(formOnly(pairs));
    }

    private static GridPane formOnly(Object... pairs) {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        for (int i = 0; i < pairs.length; i += 2) {
            grid.add(new Label((String) pairs[i]), 0, i / 2);
            grid.add((Node) pairs[i + 1], 1, i / 2);
        }
        return grid;
    }

    private static <T> ComboBox<T> combo(List<T> items, java.util.function.Function<T, String> text) {
        ComboBox<T> box = new ComboBox<>(FXCollections.observableArrayList(items));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(T value) { return value == null ? "" : text.apply(value); }
            @Override public T fromString(String value) { return null; }
        });
        return box;
    }

    @SuppressWarnings("unchecked")
    private static TableView<Row> table(List<Row> rows, String... headers) {
        TableView<Row> table = new TableView<>(FXCollections.observableArrayList(rows));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(Math.min(360, Math.max(90, rows.size() * 28 + 40)));
        table.setPlaceholder(new Label("暂无记录"));
        for (int i = 0; i < headers.length; i++) {
            final int index = i;
            TableColumn<Row, String> column = new TableColumn<>(headers[i]);
            column.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().get(index)));
            table.getColumns().add(column);
        }
        return table;
    }

    private static Map<Long, Party> partyMap(TradeServices trade) {
        Map<Long, Party> map = new HashMap<>();
        for (Party party : trade.masterData().listParties()) {
            map.put(party.id(), party);
        }
        return map;
    }

    private static Map<Long, Warehouse> warehouseMap(TradeServices trade) {
        Map<Long, Warehouse> map = new HashMap<>();
        for (Warehouse warehouse : trade.masterData().listWarehouses()) {
            map.put(warehouse.id(), warehouse);
        }
        return map;
    }

    private static Map<Long, Sku> skuMap(TradeServices trade) {
        Map<Long, Sku> map = new HashMap<>();
        for (Sku sku : trade.masterData().listSkus()) {
            map.put(sku.id(), sku);
        }
        return map;
    }

    private static Map<Long, String> operatorMap(TradeServices trade) {
        Map<Long, String> map = new HashMap<>();
        trade.operators().listAll().forEach(op -> map.put(op.id(), op.name()));
        return map;
    }

    private static String actorLabel(String actor, Map<Long, String> operators) {
        if (actor != null && actor.startsWith("operator:")) {
            try {
                long id = Long.parseLong(actor.substring("operator:".length()));
                return operators.getOrDefault(id, actor);
            } catch (NumberFormatException ignored) {
                return actor;
            }
        }
        return actor == null ? "" : actor;
    }

    public static void inventoryCard(TradeServices trade, TradeIdentityService identity,
                                     com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow row) {
        if (row == null) { ToastCenter.show("请选择库存行。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("库存卡片", e); return; }
        com.billing.trade.repository.TradeInventoryLedgerRepository.SkuCard card;
        try {
            card = trade.inventoryLedgerService().card(op, row.skuId());
        } catch (RuntimeException e) { fail("库存卡片", e); return; }
        var header = card.header();
        List<Row> warehouses = new ArrayList<>();
        for (var value : card.warehouses()) {
            warehouses.add(new Row(value.warehouseCode() + " " + value.warehouseName(),
                    qty(value.onHandScaled()), qty(value.availableScaled()),
                    qty(value.inTransitScaled()), qty(value.pendingInspectionScaled()),
                    qty(value.damagedScaled()), qty(value.unsaleableScaled()),
                    money(value.costAmountMinor()), inventoryStatus(value.status())));
        }
        List<Row> documents = new ArrayList<>();
        for (var value : card.documents()) {
            documents.add(new Row(value.documentDate(), value.documentNo(),
                    documentTypeLabel(value.documentType()), statusLabel(value.status()),
                    qty(value.quantityScaled()), value.warehouseCode() == null ? "" : value.warehouseCode(),
                    value.parentNo() == null ? "" : value.parentNo()));
        }
        List<Row> qualities = new ArrayList<>();
        for (var value : card.qualities()) {
            qualities.add(new Row(value.returnDocumentNo(), qualityStatusLabel(value.status()),
                    qty(value.quantityScaled()), qty(value.scrappedScaled()),
                    value.currentWarehouseCode()));
        }
        List<Row> transit = new ArrayList<>();
        for (var value : card.transitProgress()) {
            transit.add(new Row(value.documentNo(), qty(value.shippedScaled()),
                    qty(value.receivedScaled()), qty(value.inTransitScaled()),
                    money(value.inTransitCostMinor())));
        }
        ComboBox<String> warehouseChoice = new ComboBox<>(FXCollections.observableArrayList(
                card.warehouses().stream().map(value -> value.warehouseCode() + " "
                        + value.warehouseName() + "|" + value.warehouseId()).toList()));
        warehouseChoice.setId("inventoryCardWarehouse");
        if (!warehouseChoice.getItems().isEmpty()) warehouseChoice.getSelectionModel().selectFirst();
        Button ledger = new Button("查看该仓库存流水");
        ledger.setOnAction(e -> {
            String selected = warehouseChoice.getValue();
            if (selected == null) return;
            long warehouseId = Long.parseLong(selected.substring(selected.lastIndexOf('|') + 1));
            inventoryLedger(trade, identity, row, warehouseId);
        });
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"SKU", header.skuCode()},
                        {"商品", header.goodsCode() + " " + header.goodsName()},
                        {"规格", header.spec() == null ? "" : header.spec()},
                        {"分类", header.categoryName() == null ? "" : header.categoryName()},
                        {"条码", header.barcode() == null ? "" : header.barcode()},
                        {"单位", header.unitCode()},
                        {"SKU 状态", statusLabel(header.skuStatus())},
                        {"商品状态", statusLabel(header.goodsStatus())}}),
                title("仓库分布"),
                table(warehouses, "仓库", "账面", "可用", "在途", "待检", "破损", "不可售",
                        "金额", "状态"),
                new HBox(8, new Label("选择仓库"), warehouseChoice, ledger),
                title("最近业务单据"),
                table(documents, "日期", "单据号", "类型", "状态", "数量", "仓库", "母单"),
                title("质量记录"),
                table(qualities, "退货单", "状态", "数量", "已报损", "当前仓"),
                title("在途进度"),
                table(transit, "调拨单", "已调出", "已调入", "在途", "在途成本"));
        Dialog<ButtonType> dialog = detailDialog("SKU 库存卡片 · " + header.skuCode());
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    public static void inventoryLedger(TradeServices trade, TradeIdentityService identity,
                                       com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow row,
                                       Long warehouseId) {
        if (row == null) { ToastCenter.show("请选择库存行。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("库存流水", e); return; }
        long wh = warehouseId == null ? row.warehouseId() : warehouseId;
        TextField documentNo = new TextField(); documentNo.setId("inventoryLedgerDocNo");
        documentNo.setPromptText("单据号");
        ComboBox<String> type = new ComboBox<>(FXCollections.observableArrayList(
                "ALL", "PURCHASE", "SALE", "TRANSFER", "DAMAGE", "STOCKTAKE",
                "MATERIAL_ISSUE", "OTHER_ISSUE", "OTHER_RECEIPT"));
        type.setId("inventoryLedgerType");
        type.getSelectionModel().select("ALL");
        ComboBox<String> direction = new ComboBox<>(FXCollections.observableArrayList(
                "ALL", "IN", "OUT"));
        direction.setId("inventoryLedgerDirection");
        direction.getSelectionModel().select("ALL");
        DatePicker from = new DatePicker();
        DatePicker to = new DatePicker();
        ComboBox<Integer> sizes = new ComboBox<>(FXCollections.observableArrayList(20, 50, 100));
        sizes.getStyleClass().add("page-size");
        sizes.getSelectionModel().select(Integer.valueOf(20));
        int[] page = {0};
        int[] pageSize = {20};
        TableView<com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerRow> table =
                new TableView<>();
        table.setId("inventoryLedgerRows");
        table.getColumns().add(inventoryColumn("日期", r -> r.documentDate()));
        table.getColumns().add(inventoryColumn("单据号", r -> r.documentNo() == null
                ? "受限业务单据" : r.documentNo()));
        table.getColumns().add(inventoryColumn("类型", r -> documentTypeLabel(r.documentType())));
        table.getColumns().add(inventoryColumn("状态",
                r -> r.documentStatus() == null ? "" : statusLabel(r.documentStatus())));
        table.getColumns().add(inventoryColumn("方向", r -> "IN".equals(r.direction()) ? "入库" : "出库"));
        table.getColumns().add(inventoryColumn("数量", r -> qty(r.quantityScaled())));
        table.getColumns().add(inventoryColumn("单位成本", r -> price(r.unitCostScaled())));
        table.getColumns().add(inventoryColumn("金额", r -> money(r.amountMinor())));
        table.getColumns().add(inventoryColumn("来源母单", r -> r.parentDocumentNo() == null ? "" : r.parentDocumentNo()));
        table.getColumns().add(inventoryColumn("操作员", r -> r.operatorName() == null ? "" : r.operatorName()));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(380);
        table.setPlaceholder(new Label("暂无库存流水"));
        Label pageLabel = new Label();
        Runnable refresh = () -> {
            try {
                var result = trade.inventoryLedgerService().ledger(op, row.skuId(), wh,
                        documentNo.getText(), type.getValue(), direction.getValue(),
                        from.getValue() == null ? null : from.getValue().toString(),
                        to.getValue() == null ? null : to.getValue().toString(),
                        page[0] * pageSize[0], pageSize[0]);
                table.setItems(FXCollections.observableArrayList(result.rows()));
                int pages = Math.max(1, (int) ((result.total() + pageSize[0] - 1) / pageSize[0]));
                if (page[0] >= pages) page[0] = pages - 1;
                pageLabel.setText("第 " + (page[0] + 1) + " / " + pages + " 页 · 共 "
                        + result.total() + " 条");
            } catch (RuntimeException e) {
                table.getItems().clear();
                pageLabel.setText("当前范围不可查看");
                fail("库存流水", e);
            }
        };
        Button query = new Button("查询");
        query.setOnAction(e -> { page[0] = 0; refresh.run(); });
        Button previous = new Button("上一页");
        previous.setOnAction(e -> { page[0] = Math.max(0, page[0] - 1); refresh.run(); });
        Button next = new Button("下一页");
        next.setOnAction(e -> { page[0]++; refresh.run(); });
        sizes.valueProperty().addListener((observable, old, value) -> {
            if (value != null) { pageSize[0] = value; page[0] = 0; refresh.run(); }
        });
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<
                    com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerRow> tableRow =
                    new javafx.scene.control.TableRow<>();
            tableRow.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !tableRow.isEmpty()) {
                    openInventoryLedgerDocument(trade, identity, tableRow.getItem().documentId());
                }
            });
            return tableRow;
        });
        refresh.run();
        FlowPane filters = new FlowPane(8, 8, new Label("单据号"), documentNo,
                new Label("类型"), type, new Label("方向"), direction,
                new Label("日期"), from, new Label("至"), to, query);
        Button openDocument = new Button("查看原始单据");
        openDocument.setOnAction(e -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) { ToastCenter.show("请选择流水行。"); return; }
            openInventoryLedgerDocument(trade, identity, selected.documentId());
        });
        FlowPane pager = new FlowPane(8, 8, previous, next, pageLabel, new Label("每页"), sizes,
                openDocument);
        VBox box = new VBox(10, new Label("SKU " + row.skuCode() + " · 仓库 "
                + row.warehouseCode() + " " + row.warehouseName()), filters, pager, table,
                new Label("双击流水行查看原始单据；母单和子单分别显示，不做重复汇总。"));
        Dialog<ButtonType> dialog = detailDialog("库存流水穿透 · " + row.skuCode());
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    public static void reverseScrap(TradeServices trade, TradeIdentityService identity,
                                    TradeDocument document, Runnable done) {
        if (document == null) { ToastCenter.show("请选择报损单。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("报损冲正", e); return; }
        TradeDocument full = trade.inventoryOperationService().requireVisible(op, document.id());
        if (full.status() != TradeDocumentStatus.POSTED) {
            ToastCenter.show("只有已过账报损单可以冲正。");
            return;
        }
        var preview = trade.inventoryOperationService().movementPreview(op, full.id());
        var moves = preview.moves().stream()
                .filter(move -> "SCRAP".equals(move.moveType())).toList();
        long quantity = moves.stream().mapToLong(m -> m.quantityScaled()).sum();
        long cost = moves.stream().mapToLong(m -> m.costMinor()).sum();
        List<Row> history = new ArrayList<>();
        for (var event : trade.inventoryOperationService().visibleHistory(op, full.id())) {
            history.add(new Row(event.createdAt() == null ? "" : event.createdAt().toString(),
                    event.action(), event.result(), event.reason() == null ? "" : event.reason()));
        }
        TextField reason = new TextField(); reason.setId("scrapReverseReason");
        javafx.scene.control.CheckBox confirm = new javafx.scene.control.CheckBox(
                "我确认冲正该报损单，系统将恢复库存并增加反向成本事实");
        confirm.setId("scrapReverseConfirm");
        VBox box = new VBox(10,
                infoGrid(new String[][]{
                        {"报损单", full.documentNo()},
                        {"日期", full.documentDate().toString()},
                        {"状态", statusLabel(full.status().name())},
                        {"影响因素", "库存 +" + qty(quantity) + "；成本恢复 "
                                + (preview.costsVisible() ? money(cost) : "无权查看")},
                        {"来源质量", full.sourceDocumentId() == null ? ""
                                : documentNo(trade, full.sourceDocumentId())}}),
                new Label("冲正不会物理删除原报损、库存流水或成本分录；原单据保留并置 VOIDED。"),
                title("审计历史"), table(history, "时间", "动作", "结果", "原因"),
                new Label("冲正原因"), reason, confirm);
        Dialog<ButtonType> dialog = dialog("报损冲正二次确认");
        dialog.getDialogPane().setContent(box);
        if (!ok(dialog)) return;
        if (!confirm.isSelected() || reason.getText().isBlank()) {
            ToastCenter.show("必须勾选确认并填写冲正原因。");
            return;
        }
        try {
            trade.inventoryOperationService().voidScrap(full.id(), op, reason.getText(),
                    "P4R5-SCRAP-REV-" + UUID.randomUUID());
            success("报损已冲正，库存与成本事实已恢复。", done);
        } catch (RuntimeException e) { fail("报损冲正", e); }
    }

    public static void reverseTransfer(TradeServices trade, TradeIdentityService identity,
                                       TradeDocument document, Runnable done) {
        if (document == null) { ToastCenter.show("请选择调拨单。"); return; }
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("调拨冲正", e); return; }
        TradeDocument full = trade.inventoryOperationService().requireVisible(op, document.id());
        if (full.status() != TradeDocumentStatus.POSTED
                && full.status() != TradeDocumentStatus.APPROVED) {
            ToastCenter.show("只有已审核/已完成调拨单可以冲正。");
            return;
        }
        var preview = trade.inventoryOperationService().movementPreview(op, full.id());
        var moves = preview.moves();
        long shipped = moves.stream().filter(m -> "SHIP".equals(m.moveType()))
                .mapToLong(m -> m.quantityScaled()).sum();
        long received = moves.stream().filter(m -> "RECEIVE".equals(m.moveType()))
                .mapToLong(m -> m.quantityScaled()).sum();
        long shipCost = moves.stream().filter(m -> "SHIP".equals(m.moveType()))
                .mapToLong(m -> m.costMinor()).sum();
        long receiveCost = moves.stream().filter(m -> "RECEIVE".equals(m.moveType()))
                .mapToLong(m -> m.costMinor()).sum();
        List<Row> history = new ArrayList<>();
        for (var event : trade.inventoryOperationService().visibleHistory(op, full.id())) {
            history.add(new Row(event.createdAt() == null ? "" : event.createdAt().toString(),
                    event.action(), event.result(), event.reason() == null ? "" : event.reason()));
        }
        TextField reason = new TextField(); reason.setId("transferReverseReason");
        javafx.scene.control.CheckBox confirm = new javafx.scene.control.CheckBox(
                "我确认冲正该调拨单，系统将先反向调入、再反向调出并置原单 VOIDED");
        confirm.setId("transferReverseConfirm");
        VBox box = new VBox(10,
                infoGrid(new String[][]{
                        {"调拨单", full.documentNo()},
                        {"日期", full.documentDate().toString()},
                        {"状态", statusLabel(full.status().name())},
                        {"已调出", qty(shipped) + "，成本 " + (preview.costsVisible() ? money(shipCost) : "无权查看")},
                        {"已调入", qty(received) + "，成本 " + (preview.costsVisible() ? money(receiveCost) : "无权查看")},
                        {"目标仓", full.id() > 0 ? "" : ""}}),
                new Label(moves.isEmpty()
                        ? "该调拨没有库存移动，冲正只取消已审核单据，不改库存/成本。"
                        : "冲正按实际移动逆序执行；在途/目标/来源库存与成本会按原成本层恢复。"),
                title("审计历史"), table(history, "时间", "动作", "结果", "原因"),
                new Label("冲正原因"), reason, confirm);
        Dialog<ButtonType> dialog = dialog("调拨冲正二次确认");
        dialog.getDialogPane().setContent(box);
        if (!ok(dialog)) return;
        if (!confirm.isSelected() || reason.getText().isBlank()) {
            ToastCenter.show("必须勾选确认并填写冲正原因。");
            return;
        }
        try {
            trade.inventoryOperationService().reverseTransfer(full.id(), op,
                    reason.getText(), "P4R5-TR-REV-" + UUID.randomUUID());
            success("调拨已冲正。", done);
        } catch (RuntimeException e) { fail("调拨冲正", e); }
    }

    public static void inventoryReconcile(TradeServices trade, TradeIdentityService identity) {
        long op;
        try { op = operator(identity); } catch (RuntimeException e) { fail("独立复算", e); return; }
        var report = trade.inventoryReconcileService().run(op);
        List<Row> rows = new ArrayList<>();
        for (var check : report.checks()) {
            rows.add(new Row(check.code(), check.status(), Long.toString(check.expected()),
                    Long.toString(check.actual()), check.detail()));
        }
        VBox box = new VBox(10,
                new Label("状态：" + report.status() + " · 差异 " + report.differences()
                        + " · 未验证 " + report.unverified() + " · " + report.generatedAt()),
                table(rows, "检查项", "结果", "应有", "实际", "说明"),
                new Label("复算器独立读取余额/流水/成本池/成本分录/成本层/进度/移动/质量/在途事实；"
                        + "只读，不自动调整。"));
        Dialog<ButtonType> dialog = detailDialog("独立库存复算");
        dialog.getDialogPane().setContent(box);
        dialog.showAndWait();
    }

    public static void inventoryDocumentDetail(TradeServices trade, TradeIdentityService identity,
                                               long documentId) {
        long operatorId;
        TradeDocument document;
        try {
            operatorId = identity.currentOperator().id();
            document = trade.inventoryOperationService().requireVisible(operatorId, documentId);
        } catch (RuntimeException denied) {
            fail("查看原始单据", denied);
            return;
        }
        boolean canViewCost = document.warehouseId() != null
                && trade.inventoryAccessService().can(operatorId,
                        com.billing.trade.security.InventoryAction.COST)
                && trade.inventoryAccessService().hasWarehouse(operatorId, document.warehouseId(),
                        com.billing.trade.security.InventoryAction.COST);
        List<Row> lines = new ArrayList<>();
        for (var line : document.lines()) {
            lines.add(new Row(Integer.toString(line.lineNo()), Long.toString(line.skuId()),
                    qty(line.quantityScaled()), canViewCost ? price(line.unitPriceScaled()) : "",
                    canViewCost ? money(line.amountMinor()) : "", line.descriptionSnapshot() == null
                            ? "" : line.descriptionSnapshot()));
        }
        List<Row> costs = new ArrayList<>();
        if (canViewCost) {
            try {
                for (var entry : trade.financialReportService().costEntriesForDocument(operatorId,
                        documentId)) {
                    costs.add(new Row(entry.direction(), qty(entry.quantityScaled()),
                            money(entry.amountMinor()), price(entry.unitCostScaled()),
                            entry.algorithm(), entry.status()));
                }
            } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
                canViewCost = false;
                costs.clear();
            }
        }
        VBox box = new VBox(12,
                infoGrid(new String[][]{
                        {"单据号", document.documentNo()},
                        {"类型", documentTypeLabel(document.documentType().name())},
                        {"子类型", document.documentSubtype().name()},
                        {"日期", document.documentDate().toString()},
                        {"状态", statusLabel(document.status().name())},
                        {"仓库", document.warehouseId() == null ? "" : Long.toString(document.warehouseId())},
                        {"来源单据", inventorySourceNumber(trade, operatorId, document)},
                        {"制单人", Long.toString(document.operatorId())},
                        {"金额", canViewCost ? money(document.totalAmountMinor()) : ""},
                        {"备注", document.remark() == null ? "" : document.remark()}}),
                title("单据明细"),
                table(lines, "行号", "SKU", "数量", "单价", "金额", "说明"),
                title(canViewCost ? "成本分录（仅授权仓）" : "成本分录（无查看权限）"),
                table(costs, "方向", "数量", "金额", "单位成本", "算法", "状态"));
        Dialog<ButtonType> dialog = detailDialog("原始单据 · " + document.documentNo());
        dialog.getDialogPane().setContent(box);
        showInventoryProtected(dialog);
    }

    private static void openInventoryLedgerDocument(TradeServices trade, TradeIdentityService identity,
                                                    Long documentId) {
        if (documentId == null) {
            ToastCenter.show("当前只可查看本仓流水，不能打开关联单据。");
            return;
        }
        inventoryDocumentDetail(trade, identity, documentId);
    }

    private static String inventorySourceNumber(TradeServices trade, long operatorId,
                                                TradeDocument document) {
        if (document.sourceDocumentId() == null) return "";
        try {
            return trade.inventoryOperationService().requireVisible(
                    operatorId, document.sourceDocumentId()).documentNo();
        } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
            return "";
        }
    }

    private static void showInventoryProtected(Dialog<ButtonType> dialog) {
        var session = com.billing.app.AppContext.current().services().securitySession();
        Runnable close = () -> {
            if (Platform.isFxApplicationThread()) dialog.close();
            else Platform.runLater(dialog::close);
        };
        try (var identity = session.onClearSensitiveState(close);
             var permission = session.onPermissionChanged(close)) {
            dialog.showAndWait();
        } catch (Exception failure) {
            fail("库存详情", new BusinessException("库存详情操作失败。"));
        }
    }

    private static <T> TableColumn<T, String> inventoryColumn(String title,
                                                              Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(value.apply(data.getValue())));
        return column;
    }

    private static String inventoryStatus(String status) {
        return switch (status == null ? "" : status) {
            case "ZERO" -> "零库存";
            case "COST_MISSING" -> "缺成本";
            case "COST_MISMATCH" -> "成本不符";
            case "NORMAL" -> "正常";
            default -> status == null ? "" : status;
        };
    }

    private static String documentTypeLabel(String type) {
        return switch (type == null ? "" : type) {
            case "PURCHASE" -> "采购";
            case "SALE" -> "销售";
            case "TRANSFER" -> "调拨";
            case "DAMAGE" -> "报损";
            case "STOCKTAKE" -> "盘点";
            case "MATERIAL_ISSUE" -> "领料";
            case "OTHER_ISSUE" -> "其他出库";
            case "OTHER_RECEIPT" -> "其他入库";
            default -> type == null ? "" : type;
        };
    }

    private static String actionLabel(String action) {
        return switch (action) {
            case "order.create" -> "创建订单";
            case "order.update" -> "编辑草稿";
            case "order.submit" -> "提交审核";
            case "order.approve" -> "审核通过";
            case "order.return" -> "退回修改";
            case "order.cancel" -> "取消订单";
            case "order.close" -> "关闭订单";
            default -> action;
        };
    }

    private static String receiptNote(String summary) {
        int index = summary.indexOf("\"note\":\"");
        if (index < 0) return summary;
        int start = index + "\"note\":\"".length();
        int end = summary.indexOf('"', start);
        if (end < 0) return summary;
        return summary.substring(start, end).replace("\\\"", "\"");
    }

    static String orderNoForDocument(TradeServices trade, long documentId) {
        try {
            Long orderId = trade.inventoryOperationService().visibleOrderId(
                    trade.workbenchReadService().currentOperatorId(), documentId);
            return orderId == null ? "" : trade.orderService().require(orderId).orderNo();
        } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
            return "";
        }
    }

    static String documentNo(TradeServices trade, long documentId) {
        TradeDocument document = visibleDocument(trade, documentId);
        return document == null ? "—" : document.documentNo();
    }

    private static TradeDocument visibleDocument(TradeServices trade, long documentId) {
        try {
            return trade.inventoryOperationService().requireVisible(
                    trade.workbenchReadService().currentOperatorId(), documentId);
        } catch (com.billing.trade.security.TradeAccessDeniedException denied) {
            return null;
        }
    }

    private static String nameOf(Party party) {
        return party == null ? "" : party.code() + " " + party.name();
    }

    private static String nameOf(Warehouse warehouse) {
        return warehouse == null ? "" : warehouse.code() + " " + warehouse.name();
    }

    private static String nameOfSku(Sku sku) {
        return sku == null ? "" : sku.skuCode()
                + (sku.spec() == null || sku.spec().isBlank() ? "" : " / " + sku.spec());
    }

    private static String refundStatusLabel(String status) {
        return switch (status) {
            case "PENDING" -> "待退款";
            case "PARTIAL" -> "部分退款";
            case "POSTED" -> "已退款";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    private static String qualityStatusLabel(String status) {
        return switch (status) {
            case "PENDING_INSPECTION" -> "待检";
            case "SALEABLE" -> "可售";
            case "DAMAGED" -> "破损";
            case "UNSALEABLE" -> "不可售";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    private static String payableStatusLabel(String status) {
        return switch (status) {
            case "OPEN" -> "未收/未付";
            case "PARTIAL" -> "部分";
            case "CLOSED" -> "已结清";
            case "VOID" -> "已作废";
            case "ALLOCATED" -> "已核销";
            default -> status;
        };
    }

    private static String statusLabel(String status) {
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
            default -> status;
        };
    }

    private static String money(long minor) {
        return Money.ofMinor(minor).format();
    }

    private static String price(long scaled) {
        return UnitPrice.ofScaled(scaled).toDecimal().stripTrailingZeros().toPlainString();
    }

    private static String qty(long scaled) {
        return Quantity.ofScaled(scaled).toDecimal().stripTrailingZeros().toPlainString();
    }

    private static String percent(int basisPoints) {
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

    private static int basisPoints(String text) {
        return new BigDecimal(text.trim()).multiply(BigDecimal.valueOf(100))
                .intValueExact();
    }

    private static String limit(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static final class LineRow {
        private final ComboBox<Sku> sku;
        private final TextField qty = new TextField("1");
        private final TextField price = new TextField("0.00");
        private final HBox node;

        private LineRow(List<Sku> skus, long skuId, long qtyScaled, long priceScaled) {
            sku = combo(skus, s -> s.skuCode());
            if (skuId > 0) {
                skus.stream().filter(s -> s.id() == skuId)
                        .findFirst().ifPresent(sku.getSelectionModel()::select);
                qty.setText(qty(qtyScaled));
                price.setText(price(priceScaled));
            } else {
                sku.getSelectionModel().selectFirst();
            }
            sku.getStyleClass().add("purchase-line-sku");
            qty.getStyleClass().add("purchase-line-qty");
            price.getStyleClass().add("purchase-line-price");
            Button remove = new Button("删除");
            node = new HBox(8, sku, new Label("数量"), qty, new Label("单价"), price, remove);
            HBox.setHgrow(sku, Priority.ALWAYS);
            remove.setOnAction(e -> {
                if (node.getParent() instanceof VBox parent) {
                    parent.getChildren().remove(node);
                    // 调用方会在明细框中维护同样顺序的 rows；这里通过 userData 标记，
                    // 提交时只收集仍在场景图中的行。
                }
                node.setUserData("removed");
            });
        }

        private boolean removed() {
            return "removed".equals(node.getUserData());
        }
    }

    private record Row(String... values) {
        String get(int index) {
            return index < values.length ? values[index] : "";
        }
    }
}

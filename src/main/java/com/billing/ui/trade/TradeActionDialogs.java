package com.billing.ui.trade;

import com.billing.app.TradeServices;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeIdentityService;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderFulfillmentService;
import com.billing.trade.service.TradeOrderService;
import com.billing.ui.ToastCenter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javafx.collections.FXCollections;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/** P4-R1 商贸写操作对话框；所有写动作经商贸 Service。 */
public final class TradeActionDialogs {

    private TradeActionDialogs() {
    }

    public static void newUnit(TradeServices trade, TradeIdentityService identity, Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增计量单位");
        TextField code = new TextField();
        TextField name = new TextField();
        TextField decimals = new TextField("0");
        form(dialog, "编码", code, "名称", name, "小数位", decimals);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createUnit(actor(identity), code.getText().trim(),
                    name.getText().trim(), Integer.parseInt(decimals.getText().trim()));
            success("单位已创建。", done);
        } catch (RuntimeException e) {
            fail("新增单位失败", e);
        }
    }

    public static void newGoods(TradeServices trade, TradeIdentityService identity, Runnable done) {
        List<Unit> units = trade.masterData().listUnits();
        if (units.isEmpty()) { ToastCenter.show("请先创建计量单位。"); return; }
        Dialog<ButtonType> dialog = dialog("新增商品与 SKU");
        TextField code = new TextField();
        TextField name = new TextField();
        TextField spec = new TextField();
        TextField barcode = new TextField();
        ComboBox<Unit> unit = combo(units, u -> u.code() + " " + u.name());
        unit.getSelectionModel().selectFirst();
        form(dialog, "编码", code, "名称", name, "规格", spec, "条码", barcode, "单位", unit);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createGoods(actor(identity), code.getText().trim(),
                    name.getText().trim(), unit.getValue().id(), spec.getText().trim(),
                    barcode.getText().trim());
            success("商品与 SKU 已创建。", done);
        } catch (RuntimeException e) {
            fail("新增商品失败", e);
        }
    }

    public static void newParty(TradeServices trade, TradeIdentityService identity, Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增往来单位");
        TextField code = new TextField();
        TextField name = new TextField();
        TextField contact = new TextField();
        TextField phone = new TextField();
        TextField address = new TextField();
        ComboBox<String> role = new ComboBox<>(FXCollections.observableArrayList("SUPPLIER", "CUSTOMER"));
        role.getSelectionModel().selectFirst();
        form(dialog, "编码", code, "名称", name, "角色", role,
                "联系人", contact, "电话", phone, "地址", address);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createParty(actor(identity), code.getText().trim(),
                    name.getText().trim(), role.getValue(), contact.getText().trim(),
                    phone.getText().trim(), address.getText().trim());
            success("往来单位已创建。", done);
        } catch (RuntimeException e) {
            fail("新增往来单位失败", e);
        }
    }

    public static void newWarehouse(TradeServices trade, TradeIdentityService identity, Runnable done) {
        Dialog<ButtonType> dialog = dialog("新增仓库");
        TextField code = new TextField();
        TextField name = new TextField();
        TextField address = new TextField();
        form(dialog, "编码", code, "名称", name, "地址", address);
        if (!ok(dialog)) return;
        try {
            trade.masterDataService().createWarehouse(actor(identity), code.getText().trim(),
                    name.getText().trim(), address.getText().trim(), false);
            success("仓库已创建。", done);
        } catch (RuntimeException e) {
            fail("新增仓库失败", e);
        }
    }

    public static void newPurchase(TradeServices trade, TradeIdentityService identity, Runnable done) {
        List<Party> suppliers = trade.masterData().listPartiesByRole("SUPPLIER");
        List<Warehouse> warehouses = trade.masterData().listWarehouses().stream()
                .filter(w -> "ACTIVE".equals(w.status())).toList();
        List<Sku> skus = trade.masterData().listSkus().stream()
                .filter(s -> "ACTIVE".equals(s.status())).toList();
        if (suppliers.isEmpty() || warehouses.isEmpty() || skus.isEmpty()) {
            ToastCenter.show("请先创建有效的供应商、仓库和商品/SKU。");
            return;
        }
        Dialog<ButtonType> dialog = dialog("新建采购订单");
        ComboBox<Party> supplier = combo(suppliers, p -> p.code() + " " + p.name());
        supplier.getSelectionModel().selectFirst();
        ComboBox<Warehouse> warehouse = combo(warehouses, w -> w.code() + " " + w.name());
        warehouse.getSelectionModel().selectFirst();
        TextField note = new TextField();
        VBox lines = new VBox(6);
        List<LineRow> rows = new ArrayList<>();
        Button add = new Button("添加明细");
        add.setOnAction(e -> {
            LineRow row = new LineRow(skus);
            rows.add(row);
            lines.getChildren().add(row.node);
        });
        add.fire();
        VBox content = new VBox(10,
                formOnly("供应商", supplier, "仓库", warehouse, "备注", note),
                new Label("采购明细"), lines, add);
        dialog.getDialogPane().setContent(content);
        if (!ok(dialog)) return;
        try {
            List<TradeDocumentCommands.Line> request = new ArrayList<>();
            for (LineRow row : rows) {
                if (row.sku.getValue() == null) continue;
                Sku s = row.sku.getValue();
                request.add(new TradeDocumentCommands.Line(s.id(), s.baseUnitId(), 1, 1,
                        Quantity.of(row.qty.getText().trim()),
                        UnitPrice.of(new BigDecimal(row.price.getText().trim())),
                        0, null, null));
            }
            if (request.isEmpty()) {
                ToastCenter.show("采购订单至少需要一行有效明细。");
                return;
            }
            trade.orderService().create(identity.currentOperator().id(),
                    new TradeOrderService.Create(true, supplier.getValue().id(),
                            warehouse.getValue().id(), LocalDate.now(), request),
                    "P4-UI-" + UUID.randomUUID());
            success("采购订单草稿已创建。", done);
        } catch (RuntimeException e) {
            fail("新建采购订单失败", e);
        }
    }

    public static void submit(TradeServices trade, TradeIdentityService identity,
                              TradeOrderRepository.Order order, Runnable done) {
        if (order == null) { ToastCenter.show("请选择采购订单。"); return; }
        try {
            trade.orderService().submit(order.id(), identity.currentOperator().id());
            success("订单已提交审核。", done);
        } catch (RuntimeException e) {
            fail("提交失败", e);
        }
    }

    public static void approve(TradeServices trade, TradeIdentityService identity,
                               TradeOrderRepository.Order order, Runnable done) {
        if (order == null) { ToastCenter.show("请选择采购订单。"); return; }
        TextInputDialog note = new TextInputDialog("同意");
        note.setHeaderText("审核意见（审核人不能与制单人/提交人相同）");
        String text = note.showAndWait().orElse("");
        try {
            trade.orderService().approve(order.id(), identity.currentOperator().id(), text);
            success("订单已审核。", done);
        } catch (RuntimeException e) {
            fail("审核失败", e);
        }
    }

    public static void receive(TradeServices trade, TradeIdentityService identity,
                               TradeOrderRepository.Order order, Runnable done) {
        if (order == null) { ToastCenter.show("请选择采购订单。"); return; }
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(order.id());
        if (lines.isEmpty()) { ToastCenter.show("订单没有明细。"); return; }
        Dialog<ButtonType> dialog = dialog("采购入库");
        VBox box = new VBox(8);
        List<TextField> inputs = new ArrayList<>();
        for (TradeOrderRepository.OrderLine line : lines) {
            TextField qty = new TextField(qty(line.remainingScaled()));
            qty.setPromptText("本次收货数量");
            inputs.add(qty);
            box.getChildren().add(new HBox(8,
                    new Label("行" + line.lineNo() + " 剩余 " + qty(line.remainingScaled())), qty));
        }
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
            if (request.isEmpty()) { ToastCenter.show("本次收货数量不能全部为空/为零。"); return; }
            trade.fulfillmentService().receive(order.id(), identity.currentOperator().id(),
                    LocalDate.now(), request, "P4-UI-RCV-" + UUID.randomUUID());
            success("入库完成。", done);
        } catch (RuntimeException e) {
            fail("入库失败", e);
        }
    }

    private static String actor(TradeIdentityService identity) {
        return "operator:" + identity.currentOperator().id();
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
            grid.add((javafx.scene.Node) pairs[i + 1], 1, i / 2);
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

    private static String qty(long scaled) {
        return Quantity.ofScaled(scaled).toDecimal().stripTrailingZeros().toPlainString();
    }

    private static final class LineRow {
        private final ComboBox<Sku> sku;
        private final TextField qty = new TextField("1");
        private final TextField price = new TextField("0.00");
        private final HBox node;

        private LineRow(List<Sku> skus) {
            sku = combo(skus, s -> s.skuCode());
            sku.getSelectionModel().selectFirst();
            Button remove = new Button("删除");
            node = new HBox(8, sku, new Label("数量"), qty, new Label("单价"), price, remove);
            remove.setOnAction(e -> {
                if (node.getParent() instanceof VBox parent) {
                    ((VBox) node.getParent()).getChildren().remove(node);
                }
            });
        }
    }
}

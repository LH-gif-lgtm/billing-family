package com.billingprototype;

import static com.billingprototype.Model.*;

import java.math.BigDecimal;
import java.util.List;

final class SyntheticDataProvider {
    static final String DATE = "2026-11-10";
    static final String[] SKU = {"DEMO-SKU-01", "DEMO-SKU-02", "DEMO-SKU-03", "DEMO-SKU-04", "DEMO-SKU-05", "DEMO-SKU-06"};
    static final String[] GOODS = {"折叠周转箱", "缓冲蜂窝纸", "晨雾保温杯", "便携打包机", "防潮收纳袋", "原木展示架"};
    static final String[] SUPPLIERS = {"北屿物料（演示）", "澄禾包装（演示）", "栖湾器具（演示）"};
    static final String[] CUSTOMERS = {"云岫零售（演示）", "谷雨集市（演示）", "青麓工坊（演示）"};

    PrototypeStateStore fresh(DemoScenario scenario) {
        var state = fresh();
        apply(state, scenario == null ? DemoScenario.NORMAL : scenario);
        return state;
    }

    private static void apply(PrototypeStateStore state, DemoScenario scenario) {
        switch (scenario) {
            case FRESH -> {
                state.orders.clear();
                state.moves.clear();
                state.transfers.clear();
                state.openItems.clear();
                state.funds.clear();
                state.returns.clear();
                state.refunds.clear();
                state.prepayments.clear();
                state.stock.replaceAll(stock -> new Stock(stock.sku(), stock.name(), stock.warehouse(),
                        24, stock.inspection(), stock.damaged(), stock.unsaleable(), stock.unitCost()));
            }
            case PEAK -> {
                for (int i = 0; i < 10; i++) {
                    state.orders.addFirst(new Order("DEMO-SO-PEAK-" + String.format("%02d", i),
                            Center.SALES, CUSTOMERS[i % CUSTOMERS.length], Warehouse.values()[i % 2], DATE,
                            Status.DONE, List.of(new Line(SKU[i % SKU.length], 40, money(88 + i * 4), 40))));
                }
                for (int i = 0; i < 4; i++) {
                    state.funds.add(new FundFlow("DEMO-FD-PEAK-" + String.format("%02d", i), "DEMO · 经营账户",
                            "旺季收款批次", money(12000 + i * 1800), "旺季客户收款"));
                }
            }
            case OVERSTOCK -> state.stock.replaceAll(stock -> new Stock(stock.sku(), stock.name(),
                    stock.warehouse(), stock.available() * 6 + 120, stock.inspection(), stock.damaged(),
                    stock.unsaleable(), stock.unitCost()));
            case REORDER -> {
                state.orders.clear();
                state.moves.clear();
                state.transfers.clear();
                state.returns.clear();
                state.refunds.clear();
                state.openItems.clear();
                state.funds.clear();
                state.stock.replaceAll(stock -> new Stock(stock.sku(), stock.name(),
                    stock.warehouse(), stock.sku().endsWith("01") ? 3 : 6, stock.inspection(),
                    stock.damaged(), stock.unsaleable(), stock.unitCost()));
            }
            case OVERDUE -> {
                state.openItems.set(0, new OpenItem("DEMO-AR-106", CUSTOMERS[0], true, money(12400), money(11800), "2026-09-25"));
                state.openItems.add(new OpenItem("DEMO-AR-099", CUSTOMERS[1], true, money(6800), money(6800), "2026-06-20"));
            }
            case PAYMENT -> state.funds.addFirst(new FundFlow("DEMO-FD-031", "DEMO · 经营账户",
                    "DEMO-AP-034", money(-3200), "供应商付款"));
            case RETURNS -> {
                for (int i = 0; i < 6; i++) {
                    state.returns.addFirst(new ReturnItem("DEMO-RT-PEAK-" + String.format("%02d", i),
                            i % 2 == 0 ? "销售退货" : "采购退货", CUSTOMERS[i % 2], SKU[i % SKU.length],
                            Warehouse.values()[i % 2], 3 + i, money(120 * (3 + i)), Status.REVIEW));
                }
            }
            case TRANSFER -> {
                for (int i = 0; i < 4; i++) {
                    state.transfers.addFirst(new Transfer("DEMO-TR-05" + (i + 1), SKU[i % SKU.length],
                            Warehouse.A, Warehouse.B, 6 + i * 2, i % 2 == 1));
                    state.moves.addFirst(new Move("DEMO-MV-TR05" + (i + 1), SKU[i % SKU.length], Warehouse.A,
                            Warehouse.B, "DEMO-TR-05" + (i + 1), "调拨出库", -(6 + i * 2)));
                }
            }
            case ANOMALY -> {
                state.openItems.addFirst(new OpenItem("DEMO-AR-090", CUSTOMERS[1], true, money(24000), money(24000), "2026-10-01"));
                state.returns.addFirst(new ReturnItem("DEMO-RT-090", "销售退货", CUSTOMERS[0], SKU[0],
                        Warehouse.A, 12, money(3200), Status.REVIEW));
                state.funds.addFirst(new FundFlow("DEMO-FD-090", "DEMO · 经营账户", "异常样例",
                        money(-2600), "未分类支出"));
            }
            case VOLUME -> {
                for (int i = 0; i < 1500; i++) {
                    state.orders.add(new Order("DEMO-SO-V" + String.format("%04d", i), Center.SALES,
                            CUSTOMERS[i % CUSTOMERS.length], Warehouse.values()[i % 2], DATE,
                            List.of(Status.REVIEW, Status.PARTIAL, Status.APPROVED, Status.DONE, Status.DRAFT).get(i % 5),
                            List.of(new Line(SKU[i % SKU.length], 10 + i % 40, money(60 + i % 90), i % 3 == 0 ? 8 : 0))));
                    state.orders.add(new Order("DEMO-PO-V" + String.format("%04d", i), Center.PURCHASE,
                            SUPPLIERS[i % SUPPLIERS.length], Warehouse.values()[(i + 1) % 2], DATE,
                            List.of(Status.REVIEW, Status.PARTIAL, Status.DONE, Status.DRAFT).get(i % 4),
                            List.of(new Line(SKU[(i + 1) % SKU.length], 12 + i % 30, money(30 + i % 40), i % 4 == 0 ? 6 : 0))));
                    state.moves.add(new Move("DEMO-MV-V" + String.format("%04d", i), SKU[i % SKU.length],
                            Warehouse.values()[i % 2], null, "DEMO-SO-V" + String.format("%04d", i),
                            i % 2 == 0 ? "销售出库" : "采购入库", i % 2 == 0 ? -(5 + i % 20) : (5 + i % 20)));
                }
                for (int i = 0; i < 400; i++) {
                    state.funds.add(new FundFlow("DEMO-FD-V" + String.format("%04d", i), "DEMO · 经营账户",
                            "DEMO-SO-V" + String.format("%04d", i), money(i % 3 == 0 ? -(120 + i) : (220 + i)),
                            i % 3 == 0 ? "供应商付款" : "客户收款"));
                }
            }
            case SPIKE -> {
                state.stock.replaceAll(stock -> stock.available() > 20
                        ? new Stock(stock.sku(), stock.name(), stock.warehouse(), Math.max(4, stock.available() / 3),
                                stock.inspection(), stock.damaged(), stock.unsaleable(), stock.unitCost())
                        : stock);
            }
            case IMBALANCE -> state.stock.replaceAll(stock -> new Stock(stock.sku(), stock.name(),
                    stock.warehouse(), stock.warehouse() == Warehouse.A ? 180 + stock.available()
                            : Math.max(3, stock.available() / 6), stock.inspection(), stock.damaged(),
                    stock.unsaleable(), stock.unitCost()));
            case SLOW -> state.stock.replaceAll(stock -> stock.sku().endsWith("05") || stock.sku().endsWith("06")
                    ? new Stock(stock.sku(), stock.name(), stock.warehouse(), 260, stock.inspection(),
                            stock.damaged(), stock.unsaleable(), stock.unitCost())
                    : stock);
            case CAPITAL -> state.stock.replaceAll(stock -> new Stock(stock.sku(), stock.name(), stock.warehouse(),
                    stock.available() * 3, stock.inspection(), stock.damaged(), stock.unsaleable(),
                    stock.unitCost() == null ? null : stock.unitCost().multiply(money(2))));
            case PRICE_SURGE -> state.stock.replaceAll(stock -> stock.sku().endsWith("01")
                    || stock.sku().endsWith("03") || stock.sku().endsWith("05")
                    ? new Stock(stock.sku(), stock.name(), stock.warehouse(), stock.available(),
                            stock.inspection(), stock.damaged(), stock.unsaleable(),
                            stock.unitCost() == null ? null : stock.unitCost().multiply(money(160)).divide(money(100)))
                    : stock);
            case SEASONAL, SUPPLIER_DELAY, INTERMITTENT, LOW_HISTORY, SERVICE_COMPARE -> { }
            case NORMAL -> { }
        }
    }

    PrototypeStateStore fresh() {
        var state = new PrototypeStateStore();
        for (Warehouse wh : Warehouse.values()) {
            for (String name : SUPPLIERS) state.suppliers.add(new Contact(name, wh, "演示供货伙伴"));
            for (String name : CUSTOMERS) state.customers.add(new Contact(name, wh, "演示零售伙伴"));
            for (int i = 0; i < SKU.length; i++) {
                int available = (wh == Warehouse.A ? 1 : 2) * (i == 4 ? 8 : 48 - 5 * i);
                state.stock.add(new Stock(SKU[i], GOODS[i], wh, available, i % 3, i % 2, i == 3 ? 2 : 0, money(16 + 8 * i)));
            }
        }
        for (int i = 0; i < 15; i++) {
            Warehouse warehouse = Warehouse.values()[i % 2];
            Status status = List.of(Status.REVIEW, Status.PARTIAL, Status.APPROVED, Status.DRAFT, Status.DONE).get(i % 5);
            int done = status == Status.DONE ? 24 : status == Status.PARTIAL ? 8 : 0;
            String sequence = String.format("%03d", 108 - i);
            state.orders.add(new Order("DEMO-PO-" + sequence, Center.PURCHASE, SUPPLIERS[i % 3], warehouse, DATE, status,
                    List.of(new Line(SKU[i % 6], 24, money(30 + i * 3), done))));
            state.orders.add(new Order("DEMO-SO-" + sequence, Center.SALES, CUSTOMERS[i % 3], warehouse, DATE, status,
                    List.of(new Line(SKU[(i + 1) % 6], 24, money(65 + i * 5), done))));
        }
        state.transfers.add(new Transfer("DEMO-TR-042", SKU[0], Warehouse.A, Warehouse.B, 12, false));
        state.moves.add(new Move("DEMO-MV-041", SKU[0], Warehouse.A, Warehouse.B, "DEMO-TR-042", "调拨出库", -12));
        state.moves.add(new Move("DEMO-MV-031", SKU[0], Warehouse.A, null, "DEMO-PO-104", "采购入库", 24));
        state.moves.add(new Move("DEMO-MV-027", SKU[1], Warehouse.B, null, "DEMO-SO-107", "销售出库", -8));
        state.openItems.add(new OpenItem("DEMO-AR-106", CUSTOMERS[0], true, money(12400), money(8400), "2026-09-25"));
        state.openItems.add(new OpenItem("DEMO-AR-105", CUSTOMERS[1], true, money(18400), money(18400), "2026-10-28"));
        state.openItems.add(new OpenItem("DEMO-AP-034", SUPPLIERS[0], false, money(9800), money(9800), "2026-10-15"));
        state.openItems.add(new OpenItem("DEMO-AP-033", SUPPLIERS[1], false, money(15260), money(6260), "2026-08-30"));
        state.funds.add(new FundFlow("DEMO-FD-018", "DEMO · 经营账户", "DEMO-AR-106", money(4000), "客户收款"));
        state.funds.add(new FundFlow("DEMO-FD-017", "DEMO · 经营账户", "DEMO-AP-033", money(-9000), "供应商付款"));
        state.prepayments.add(new Prepayment("DEMO-ADV-031", CUSTOMERS[2], "预收款", money(3500), money(2300)));
        state.prepayments.add(new Prepayment("DEMO-ADV-030", SUPPLIERS[2], "预付款", money(7000), money(3200)));
        state.returns.add(new ReturnItem("DEMO-RT-028", "销售退货", CUSTOMERS[0], SKU[2], Warehouse.A, 5, money(840), Status.REVIEW));
        state.returns.add(new ReturnItem("DEMO-RT-027", "采购退货", SUPPLIERS[0], SKU[0], Warehouse.B, 4, money(480), Status.PARTIAL));
        state.returns.add(new ReturnItem("DEMO-RT-026", "销售退货", CUSTOMERS[1], SKU[4], Warehouse.B, 3, money(360), Status.DONE));
        state.refunds.add(new RefundBatch("DEMO-RF-006", List.of(new Allocation("DEMO-RT-026", money(360))), false));
        return state;
    }

    static BigDecimal money(long amount) { return BigDecimal.valueOf(amount).setScale(2); }

    static String name(String sku) {
        for (int i = 0; i < SKU.length; i++) if (SKU[i].equals(sku)) return GOODS[i];
        return sku;
    }
}

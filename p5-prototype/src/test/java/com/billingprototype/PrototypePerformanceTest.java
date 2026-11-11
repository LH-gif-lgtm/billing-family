package com.billingprototype;

import static com.billingprototype.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * R8 主线 B：合成数据量仓层性能基准。
 * 全部内存操作，不接触正式类路径、数据库、网络或文件系统（隔离边界保持成立）。
 * 时间阈值宽松（防抖动），实测毫秒数输出到 stdout 作为证据记录。
 * 说明：仓库不提供外部注入状态 store 的通道（封装保持），因此数据管道按
 * 仓库同构的流式过滤测量，仓库级操作（场景重建）走真实仓库。
 */
class PrototypePerformanceTest {

    private static final int ORDERS = 2000;
    private static final int STOCK_ROWS = 400;
    private static final int OPEN_ITEMS = 600;
    private static final int FUNDS = 800;
    private static final int RETURNS = 300;
    private static final int TRANSFERS = 200;

    private static PrototypeStateStore volumeState() {
        var state = new PrototypeStateStore();
        for (int i = 0; i < STOCK_ROWS / Warehouse.values().length; i++) {
            for (Warehouse wh : Warehouse.values()) {
                state.stock.add(new Stock("VOL-SKU-" + String.format("%03d", i), "体积商品 " + i, wh,
                        10 + i % 90, i % 4, i % 3, i % 5, SyntheticDataProvider.money(12 + i % 40)));
            }
        }
        for (int i = 0; i < ORDERS; i++) {
            boolean purchase = i % 2 == 0;
            state.orders.add(new Order("VOL-" + (purchase ? "PO" : "SO") + "-" + String.format("%05d", i),
                    purchase ? Center.PURCHASE : Center.SALES,
                    purchase ? SyntheticDataProvider.SUPPLIERS[i % SyntheticDataProvider.SUPPLIERS.length]
                            : SyntheticDataProvider.CUSTOMERS[i % SyntheticDataProvider.CUSTOMERS.length],
                    Warehouse.values()[i % 2], SyntheticDataProvider.DATE,
                    List.of(Status.REVIEW, Status.PARTIAL, Status.APPROVED, Status.DONE, Status.DRAFT).get(i % 5),
                    List.of(new Line("VOL-SKU-" + String.format("%03d", i % (STOCK_ROWS / 2)),
                            1 + i % 40, SyntheticDataProvider.money(30 + i % 60), i % 3 == 0 ? (i % 40) : 0))));
        }
        for (int i = 0; i < OPEN_ITEMS; i++) {
            state.openItems.add(new OpenItem("VOL-AR-" + String.format("%04d", i),
                    "往来单位 " + i, i % 2 == 0, SyntheticDataProvider.money(100 + i),
                    SyntheticDataProvider.money(i % 4 == 0 ? 100 + i : 0), SyntheticDataProvider.DATE));
        }
        for (int i = 0; i < FUNDS; i++) {
            state.funds.add(new FundFlow("VOL-FD-" + String.format("%04d", i), "DEMO · 经营账户",
                    "VOL-AR-" + String.format("%04d", i % OPEN_ITEMS), SyntheticDataProvider.money(50 + i),
                    i % 2 == 0 ? "客户收款" : "供应商付款"));
        }
        for (int i = 0; i < RETURNS; i++) {
            state.returns.add(new ReturnItem("VOL-RT-" + String.format("%04d", i), i % 2 == 0 ? "销售退货" : "采购退货",
                    "往来单位 " + i, "VOL-SKU-" + String.format("%03d", i % (STOCK_ROWS / 2)),
                    Warehouse.values()[i % 2], 1 + i % 12, SyntheticDataProvider.money(80 + i), Status.REVIEW));
        }
        for (int i = 0; i < TRANSFERS; i++) {
            state.transfers.add(new Transfer("VOL-TR-" + String.format("%04d", i),
                    "VOL-SKU-" + String.format("%03d", i % (STOCK_ROWS / 2)),
                    Warehouse.values()[i % 2], Warehouse.values()[(i + 1) % 2], 1 + i % 30, i % 4 != 0));
        }
        return state;
    }

    private static long measure(String label, Runnable action) {
        long start = System.nanoTime();
        action.run();
        long ms = (System.nanoTime() - start) / 1_000_000;
        System.out.println("PERF " + label + " " + ms + " ms");
        assertTrue(ms < 5_000, label + " 超过 5 秒：" + ms + " ms");
        return ms;
    }

    @Test
    void repositoryVolumeOperationsStayWithinBounds() {
        var session = new SyntheticSessionProvider();
        session.switchTo(Role.ADMIN);
        var volume = volumeState();
        assertEquals(ORDERS, volume.orders.size());
        assertEquals(STOCK_ROWS, volume.stock.size());

        measure("volume-build", () -> volumeState());
        measure("orders-center-filter", () -> {
            var sales = volume.orders.stream().filter(o -> o.center() == Center.SALES).toList();
            assertEquals(ORDERS / 2, sales.size());
        });
        var permission = new SyntheticPermissionProvider();
        measure("stock-warehouse-filter", () -> {
            var rows = volume.stock.stream().filter(s -> permission.canSee(Role.ADMIN, s.warehouse())).toList();
            assertEquals(STOCK_ROWS, rows.size());
        });
        measure("warehouse-restricted-filter", () -> {
            var aRows = volume.stock.stream().filter(s -> permission.canSee(Role.A, s.warehouse())).toList();
            assertEquals(STOCK_ROWS / 2, aRows.size());
        });
        measure("openitems-receivable-scan", () -> {
            long overdue = volume.openItems.stream().filter(OpenItem::receivable)
                    .filter(i -> i.remaining().signum() > 0).count();
            assertEquals(OPEN_ITEMS / 4, overdue);
        });
        measure("returns-pending-scan", () -> {
            long pending = volume.returns.stream().filter(r -> r.status() == Status.REVIEW).count();
            assertEquals(RETURNS, pending);
        });
        measure("transfers-in-transit", () -> {
            long transit = volume.transfers.stream().filter(t -> !t.arrived()).count();
            assertEquals(TRANSFERS / 4, transit);
        });

        var repo = new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), session);
        measure("scenario-reorder-rebuild", () -> repo.switchScenario(DemoScenario.REORDER));
        assertTrue(repo.stock().stream().allMatch(s -> s.available() <= 6));
        assertEquals(3, repo.stock().getFirst().available());
        measure("scenario-normal-rebuild", () -> repo.switchScenario(DemoScenario.NORMAL));
        assertEquals(48, repo.stock().getFirst().available());
    }
}

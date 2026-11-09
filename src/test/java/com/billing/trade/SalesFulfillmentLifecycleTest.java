package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderFulfillmentService;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SalesFulfillmentLifecycleTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long supplierId;
    private long customerId;
    private long warehouseId;
    private long unitId;
    private long skuA;
    private long skuB;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("SALE-CREATOR", "销售制单人", null);
        approver = trade.operators().insert("SALE-APPROVER", "销售审核人", null);
        for (long op : List.of(creator, approver)) {
            for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                    TradeModule.SALES, TradeModule.INVENTORY,
                    TradeModule.RECEIVABLE_PAYABLE)) {
                for (TradeOperation operation : TradeOperation.values()) {
                    trade.operators().grant(op, module, operation, true);
                }
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unitId = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        supplierId = party("SUP01", "供应商", "SUPPLIER");
        customerId = party("CUS01", "客户", "CUSTOMER");
        long goodsA = trade.masterData().insertGoods(new Goods(0, "GA", "商品A", "GOODS",
                unitId, 0, "ACTIVE", null));
        long goodsB = trade.masterData().insertGoods(new Goods(0, "GB", "商品B", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuA = trade.masterData().insertSku(new Sku(0, goodsA, "SKU-A", null, unitId, "ACTIVE"));
        skuB = trade.masterData().insertSku(new Sku(0, goodsB, "SKU-B", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuA, unitId, 1, 1, true);
        trade.masterData().insertSkuUnit(skuB, unitId, 1, 1, true);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("三次销售出库：库存扣减、成本结转、三张应收与来源订单一致")
    void threePartialShipmentsReconcileStockCostAndAr() {
        seedPurchase("20", "5.00", "30", "7.00");
        long order = approvedSalesOrder("10", "10.00", "20", "12.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(order);
        long a = lines.get(0).id();
        long b = lines.get(1).id();

        ship(order, a, "3", b, "5");
        assertEquals(170_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(250_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals("PARTIAL", trade.orderService().require(order).status());

        ship(order, a, "4", b, "10");
        assertEquals(130_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(150_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals("PARTIAL", trade.orderService().require(order).status());

        ship(order, a, "3", b, "5");
        assertEquals(100_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(100_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals("COMPLETED", trade.orderService().require(order).status());
        assertEquals(34_000L, trade.orderService().require(order).totalAmountMinor());

        var receivables = trade.settlements().listReceivables(customerId, null, null, null, 20);
        assertEquals(3, receivables.size());
        assertEquals(9_000L, receivables.stream().mapToLong(r -> r.originalAmountMinor()).min()
                .orElseThrow());
        assertEquals(34_000L, trade.settlements().sumOpenReceivableBalance());
        assertEquals(3, receivables.stream().filter(r -> "OPEN".equals(r.status())).count());
        assertEquals(6, trade.orders().fulfillments(order).size());

        var poolA = com.billing.support.CostEngineFixture.from(database).pool(skuA, warehouseId).orElseThrow();
        var poolB = com.billing.support.CostEngineFixture.from(database).pool(skuB, warehouseId).orElseThrow();
        assertEquals(100_000L, poolA.quantityScaled());
        assertEquals(5_000L, poolA.amountMinor());
        assertEquals(100_000L, poolB.quantityScaled());
        assertEquals(7_000L, poolB.amountMinor());
        assertEquals(trade.stock().balance(skuA, warehouseId),
                trade.stock().ledgerNet(skuA, warehouseId));
        assertEquals(trade.stock().balance(skuB, warehouseId),
                trade.stock().ledgerNet(skuB, warehouseId));
        assertEquals(8, com.billing.support.CostEngineFixture.from(database).recentEntries(20).size()); // 2 入库 + 6 出库
    }

    @Test
    @DisplayName("未审核/零/负数/超量/跨订单行/停用 SKU/库存不足/中途失败均拒绝")
    void invalidShipmentsAreRejected() {
        seedPurchase("20", "5.00", "30", "7.00");
        long draft = trade.orderService().create(creator, salesCommand("10", "10.00", "20", "12.00"),
                key("draft"));
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(draft);
        long a = lines.get(0).id();
        long b = lines.get(1).id();
        assertThrows(BusinessException.class, () -> ship(draft, a, "1"));
        assertEquals(200_000L, trade.stock().balance(skuA, warehouseId));
        assertTrue(trade.settlements().listReceivables(customerId, null, null, null, 10).isEmpty());

        trade.orderService().submit(draft, creator);
        trade.orderService().approve(draft, approver, "同意");
        assertThrows(BusinessException.class, () -> ship(draft, a, "0"));
        assertThrows(BusinessException.class, () -> ship(draft, a, "-1"));
        assertThrows(BusinessException.class, () -> ship(draft, a, "11"));
        assertThrows(BusinessException.class, () -> ship(draft, a, "1", b, "21"));
        assertTrue(trade.settlements().listReceivables(customerId, null, null, null, 10).isEmpty());
        assertEquals(0L, trade.orderService().lines(draft).get(0).fulfilledQuantityScaled());

        long other = approvedSalesOrder("1", "10.00", "1", "12.00");
        long otherLine = trade.orderService().lines(other).get(0).id();
        assertThrows(BusinessException.class, () -> ship(draft, otherLine, "1"));

        trade.masterDataService().setSkuStatus("operator:" + creator, skuA, "INACTIVE");
        assertThrows(BusinessException.class, () -> ship(draft, a, "1"));
        trade.masterDataService().setSkuStatus("operator:" + creator, skuA, "ACTIVE");

        assertThrows(BusinessException.class, () -> ship(draft, a, "999"));

        long stockABefore = trade.stock().balance(skuA, warehouseId);
        long stockBBefore = trade.stock().balance(skuB, warehouseId);
        long arBefore = trade.settlements().sumOpenReceivableBalance();
        assertThrows(BusinessException.class, () -> ship(draft, a, "1", b, "999"));
        assertEquals(stockABefore, trade.stock().balance(skuA, warehouseId));
        assertEquals(stockBBefore, trade.stock().balance(skuB, warehouseId));
        assertEquals(arBefore, trade.settlements().sumOpenReceivableBalance());
    }

    @Test
    @DisplayName("重复幂等键不重复出库；并发出库只有一个成功")
    void idempotentAndConcurrentShipments() throws Exception {
        seedPurchase("20", "5.00", "30", "7.00");
        long order = approvedSalesOrder("10", "10.00", "20", "12.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(order);
        long a = lines.get(0).id();
        long b = lines.get(1).id();
        String key = key("same-ship");
        long first = shipWithKey(order, key, a, "2", b, "3");
        long replay = shipWithKey(order, key, a, "2", b, "3");
        assertEquals(first, replay);
        assertEquals(180_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(270_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals(1, trade.settlements().listReceivables(customerId, null, null, null, 10).size());

        long concurrentOrder = approvedSalesOrder("10", "10.00", "20", "12.00");
        List<TradeOrderRepository.OrderLine> cl = trade.orderService().lines(concurrentOrder);
        long ca = cl.get(0).id();
        long cb = cl.get(1).id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            String k = key("concurrent-" + i);
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    ship(concurrentOrder, ca, "10", cb, "20", k);
                    return true;
                } catch (BusinessException rejected) {
                    return false;
                }
            }));
        }
        start.countDown();
        int successes = 0;
        for (Future<Boolean> future : futures) {
            if (future.get(30, TimeUnit.SECONDS)) successes++;
        }
        pool.shutdownNow();
        assertEquals(1, successes);
        assertEquals("COMPLETED", trade.orderService().require(concurrentOrder).status());
        assertEquals(2, trade.settlements().listReceivables(customerId, null, null, null, 20).size());
    }

    private long seedPurchase(String qtyA, String priceA, String qtyB, String priceB) {
        String k = key("seed-purchase");
        long doc = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplierId, warehouseId, null,
                        "销售测试备货",
                        List.of(new TradeDocumentCommands.Line(skuA, unitId, 1, 1,
                                        Quantity.of(qtyA), UnitPrice.of(priceA), 0, "A", null),
                                new TradeDocumentCommands.Line(skuB, unitId, 1, 1,
                                        Quantity.of(qtyB), UnitPrice.of(priceB), 0, "B", null))),
                k + "-create");
        trade.documentService().submit(doc, creator, k + "-submit");
        trade.documentService().approve(doc, approver, k + "-approve");
        trade.documentService().post(doc, creator, k + "-post");
        return doc;
    }

    private long approvedSalesOrder(String qtyA, String priceA, String qtyB, String priceB) {
        long order = trade.orderService().create(creator,
                salesCommand(qtyA, priceA, qtyB, priceB), key("sale-order"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        return order;
    }

    private TradeOrderService.Create salesCommand(String qtyA, String priceA,
                                                  String qtyB, String priceB) {
        return new TradeOrderService.Create(false, customerId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuA, unitId, 1, 1,
                                Quantity.of(qtyA), UnitPrice.of(priceA), 0, "A", null),
                        new TradeDocumentCommands.Line(skuB, unitId, 1, 1,
                                Quantity.of(qtyB), UnitPrice.of(priceB), 0, "B", null)));
    }

    private void ship(long order, long lineA, String qtyA) {
        ship(order, lineA, qtyA, 0, null, key("ship"));
    }

    private void ship(long order, long lineA, String qtyA, long lineB, String qtyB) {
        ship(order, lineA, qtyA, lineB, qtyB, key("ship"));
    }

    private void ship(long order, long lineA, String qtyA, long lineB, String qtyB, String key) {
        shipWithKey(order, key, lineA, qtyA, lineB, qtyB);
    }

    private long shipWithKey(long order, String key, long lineA, String qtyA,
                             long lineB, String qtyB) {
        List<TradeOrderFulfillmentService.FulfillLine> request = new ArrayList<>();
        request.add(new TradeOrderFulfillmentService.FulfillLine(lineA, Quantity.of(qtyA)));
        if (lineB > 0) {
            request.add(new TradeOrderFulfillmentService.FulfillLine(lineB, Quantity.of(qtyB)));
        }
        return trade.fulfillmentService().ship(order, creator, DATE, request, key);
    }

    private long party(String code, String name, String role) {
        long id = trade.masterData().insertParty(new Party(0, code, name, null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(id, role);
        return id;
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

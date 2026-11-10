package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

class TradePurchaseFulfillmentLifecycleTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long partyId;
    private long warehouseId;
    private long unitId;
    private long skuA;
    private long skuB;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("RCV-CREATOR", "收货制单人", null);
        approver = trade.operators().insert("RCV-APPROVER", "收货审核人", null);
        for (long op : List.of(creator, approver)) {
            for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                    TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE)) {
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
        partyId = trade.masterData().insertParty(new Party(0, "SUP01", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(partyId, "SUPPLIER");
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
    @DisplayName("三次部分收货：订单完成、库存/成本/应付与来源入库单一致")
    void threePartialReceiptsReconcileStockCostAndPayable() throws java.sql.SQLException {
        long order = approvedOrder(false, "10", "5.00", "20", "7.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orders().lines(order);
        long a = lines.get(0).id();
        long b = lines.get(1).id();

        long firstDocument = trade.fulfillmentService().receive(order, creator, DATE,
                List.of(new TradeOrderFulfillmentService.FulfillLine(a, Quantity.of("3")),
                        new TradeOrderFulfillmentService.FulfillLine(b, Quantity.of("5"))),
                "第一批到货", key("receive-note"));
        assertTrue(trade.documents().find(firstDocument).orElseThrow().remark()
                .contains("第一批到货"));
        assertEquals(30_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(50_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals("PARTIAL", trade.orders().find(order).orElseThrow().status());

        receive(order, a, "4", b, "10");
        assertEquals(70_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(150_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals("PARTIAL", trade.orders().find(order).orElseThrow().status());

        receive(order, a, "3", b, "5");
        assertEquals(100_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(200_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals("COMPLETED", trade.orders().find(order).orElseThrow().status());

        try (var count = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_stock_ledger WHERE warehouse_id=? AND sku_id IN (?, ?)")) {
            count.setLong(1, warehouseId);
            count.setLong(2, skuA);
            count.setLong(3, skuB);
            try (var rows = count.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(6, rows.getLong(1));
            }
        }
        assertEquals(trade.stock().balance(skuA, warehouseId),
                trade.stock().ledgerNet(skuA, warehouseId));
        assertEquals(trade.stock().balance(skuB, warehouseId),
                trade.stock().ledgerNet(skuB, warehouseId));

        var poolA = com.billing.support.CostEngineFixture.from(database).pool(skuA, warehouseId).orElseThrow();
        var poolB = com.billing.support.CostEngineFixture.from(database).pool(skuB, warehouseId).orElseThrow();
        assertEquals(100_000L, poolA.quantityScaled());
        assertEquals(5_000L, poolA.amountMinor());
        assertEquals(200_000L, poolB.quantityScaled());
        assertEquals(14_000L, poolB.amountMinor());
        assertEquals(6, com.billing.support.CostEngineFixture.from(database).recentEntries(100).stream()
                .filter(entry -> entry.status().equals("READY")).count());

        assertEquals(19_000L, trade.payables().sumOpenPayableBalance());
        assertEquals(3, trade.payables().listAll(10).size());
        assertEquals(19_000L, trade.payables().listAll(10).stream()
                .mapToLong(p -> p.originalAmountMinor()).sum());
        assertTrue(trade.orders().find(order).orElseThrow().approvedBy() == approver);
        assertEquals(6, trade.orders().fulfillments(order).size());
    }

    @Test
    @DisplayName("零/负数/超量/未审核/跨订单行/停用 SKU 收款均被拒绝且不留后果")
    void invalidReceiptsAreRejectedWithoutSideEffects() {
        long draft = trade.orderService().create(creator, order("10", "5.00", "20", "7.00"),
                key("draft"));
        List<TradeOrderRepository.OrderLine> draftLines = trade.orders().lines(draft);
        assertThrows(BusinessException.class, () -> receive(draft, draftLines.get(0).id(), "1"));
        assertEquals(0L, trade.stock().balance(skuA, warehouseId));

        trade.orderService().submit(draft, creator);
        trade.orderService().approve(draft, approver, "同意");
        List<TradeOrderRepository.OrderLine> lines = trade.orders().lines(draft);
        long a = lines.get(0).id();
        long b = lines.get(1).id();

        assertThrows(BusinessException.class, () -> receive(draft, a, "0"));
        assertThrows(BusinessException.class, () -> receive(draft, a, "-1"));
        assertThrows(BusinessException.class, () -> receive(draft, a, "11"));
        assertThrows(BusinessException.class, () -> receive(draft, a, "1", b, "21"));
        assertEquals(0L, trade.stock().balance(skuA, warehouseId));
        assertEquals(0L, trade.stock().balance(skuB, warehouseId));
        assertTrue(trade.payables().listAll(10).isEmpty());
        assertTrue(com.billing.support.CostEngineFixture.from(database).recentEntries(20).isEmpty());
        assertEquals(0L, trade.orders().lines(draft).get(0).fulfilledQuantityScaled());

        long other = approvedOrder(false, "1", "5.00", "1", "7.00");
        long otherLine = trade.orders().lines(other).get(0).id();
        assertThrows(BusinessException.class, () -> receive(draft, otherLine, "1"));

        trade.masterDataService().setSkuStatus("operator:" + creator, skuA, "INACTIVE");
        assertThrows(BusinessException.class, () -> receive(draft, a, "1"));
        assertEquals(0L, trade.stock().balance(skuA, warehouseId));
        trade.masterDataService().setSkuStatus("operator:" + creator, skuA, "ACTIVE");
        long goodsA = trade.masterData().findSkuById(skuA).orElseThrow().goodsId();
        trade.masterDataService().setGoodsStatus("operator:" + creator, goodsA, "INACTIVE");
        assertThrows(BusinessException.class, () -> receive(draft, a, "1"));
        assertEquals(0L, trade.stock().balance(skuA, warehouseId));
        trade.masterDataService().setGoodsStatus("operator:" + creator, goodsA, "ACTIVE");
    }

    @Test
    @DisplayName("重复幂等键不重复入库；多行超量在一个事务中完整回滚")
    void idempotentReplayAndTransactionRollback() {
        long order = approvedOrder(true, "10", "5.00", "20", "7.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orders().lines(order);
        long a = lines.get(0).id();
        long b = lines.get(1).id();
        String key = key("same-receipt");
        long first = receiveWithKey(order, key, a, "2", b, "3");
        assertEquals(20_000L, trade.stock().balance(skuA, warehouseId));
        long replay = receiveWithKey(order, key, a, "2", b, "3");
        assertEquals(first, replay);
        assertEquals(20_000L, trade.stock().balance(skuA, warehouseId),
                "相同幂等键不能重复入库");
        assertEquals(30_000L, trade.stock().balance(skuB, warehouseId));

        long rollbackOrder = approvedOrder(true, "10", "5.00", "20", "7.00");
        List<TradeOrderRepository.OrderLine> rollbackLines = trade.orders().lines(rollbackOrder);
        long ra = rollbackLines.get(0).id();
        long rb = rollbackLines.get(1).id();
        long stockABefore = trade.stock().balance(skuA, warehouseId);
        long stockBBefore = trade.stock().balance(skuB, warehouseId);
        long payableBefore = trade.payables().sumOpenPayableBalance();
        long costBefore = com.billing.support.CostEngineFixture.from(database).recentEntries(50).size();
        assertThrows(BusinessException.class, () -> receive(rollbackOrder, ra, "1", rb, "21"));
        assertEquals(stockABefore, trade.stock().balance(skuA, warehouseId));
        assertEquals(stockBBefore, trade.stock().balance(skuB, warehouseId));
        assertEquals(payableBefore, trade.payables().sumOpenPayableBalance());
        assertEquals(costBefore, com.billing.support.CostEngineFixture.from(database).recentEntries(50).size());
        assertEquals(0L, trade.orders().lines(rollbackOrder).get(0).fulfilledQuantityScaled());
        assertEquals("APPROVED", trade.orders().find(rollbackOrder).orElseThrow().status());
    }

    @Test
    @DisplayName("并发收货只有一个请求成功，库存/应付/成本不重复")
    void concurrentReceiptsOnlyOneSucceeds() throws Exception {
        long order = approvedOrder(true, "10", "5.00", "20", "7.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orders().lines(order);
        long a = lines.get(0).id();
        long b = lines.get(1).id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            String key = key("concurrent-" + i);
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    receive(order, a, "10", b, "20", key);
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
        assertEquals(1, successes, "并发全量收货只能有一个成功");
        assertEquals(100_000L, trade.stock().balance(skuA, warehouseId));
        assertEquals(200_000L, trade.stock().balance(skuB, warehouseId));
        assertEquals(19_000L, trade.payables().sumOpenPayableBalance());
        assertEquals(2, com.billing.support.CostEngineFixture.from(database).recentEntries(20).size());
        assertEquals(2, trade.orders().fulfillments(order).size());
        assertEquals("COMPLETED", trade.orders().find(order).orElseThrow().status());
        assertFalse(com.billing.support.CostEngineFixture.from(database).recentEntries(20).isEmpty());
    }

    private long approvedOrder(boolean basic, String qtyA, String priceA,
                               String qtyB, String priceB) {
        long order = trade.orderService().create(creator, order(qtyA, priceA, qtyB, priceB),
                key("order"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        return order;
    }

    private TradeOrderService.Create order(String qtyA, String priceA,
                                           String qtyB, String priceB) {
        return new TradeOrderService.Create(true, partyId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuA, unitId, 1, 1,
                                Quantity.of(qtyA), UnitPrice.of(priceA), 0, "A", null),
                        new TradeDocumentCommands.Line(skuB, unitId, 1, 1,
                                Quantity.of(qtyB), UnitPrice.of(priceB), 0, "B", null)));
    }

    private void receive(long order, long lineA, String qtyA) {
        receive(order, lineA, qtyA, 0, null);
    }

    private void receive(long order, long lineA, String qtyA, long lineB, String qtyB) {
        receive(order, lineA, qtyA, lineB, qtyB, key("receive"));
    }

    private void receive(long order, long lineA, String qtyA, long lineB, String qtyB,
                         String key) {
        receiveWithKey(order, key, lineA, qtyA, lineB, qtyB);
    }

    private long receiveWithKey(long order, String key, long lineA, String qtyA,
                                long lineB, String qtyB) {
        List<TradeOrderFulfillmentService.FulfillLine> request = new ArrayList<>();
        request.add(new TradeOrderFulfillmentService.FulfillLine(lineA, Quantity.of(qtyA)));
        if (lineB > 0) {
            request.add(new TradeOrderFulfillmentService.FulfillLine(lineB, Quantity.of(qtyB)));
        }
        return trade.fulfillmentService().receive(order, creator, DATE, request, key);
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

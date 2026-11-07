package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeQualityService;
import com.billing.trade.service.TradeReturnService;
import java.nio.file.Path;
import java.time.LocalDate;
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

class QualityWorkflowTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long customerId;
    private long warehouseId;
    private long qcWarehouseId;
    private long damageWarehouseId;
    private long unitId;
    private long skuId;
    private long saleDocId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("QW-OP", "质检操作员", null);
        approver = trade.operators().insert("QW-AUD", "质检审核员", null);
        for (long op : List.of(creator, approver)) {
            for (var module : com.billing.trade.security.TradeModule.values()) {
                for (var operation : com.billing.trade.security.TradeOperation.values()) {
                    trade.operators().grant(op, module, operation, true);
                }
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unitId = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        qcWarehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "QC01", "待检仓",
                null, null, null, false, "ACTIVE"));
        damageWarehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "DM01", "破损仓",
                null, null, null, false, "ACTIVE"));
        long supplier = party("SUP01", "供应商", "SUPPLIER");
        customerId = party("CUS01", "客户", "CUSTOMER");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goods, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
        trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金", "CASH",
                "CNY", true, "ACTIVE", null));
        purchaseReceipt(supplier, "20", "5.00");
        saleDocId = saleDoc(customerId, "10", "10.00");
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("待检退货质检通过：库存与成本从待检仓转回原仓，重复质检被拒绝")
    void pendingInspectionMovesToSellableWarehouse() {
        long returnId = saleReturn("4");
        var quality = onlyQuality(returnId);
        assertEquals("PENDING_INSPECTION", quality.status());
        assertEquals(qcWarehouseId, quality.currentWarehouseId());
        assertEquals(100_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(40_000L, trade.stock().balance(skuId, qcWarehouseId));
        assertEquals(5_000L, trade.costService().pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
        assertEquals(2_000L, trade.costService().pool(skuId, qcWarehouseId).orElseThrow()
                .amountMinor());

        long inspected = trade.qualityService().inspect(creator, quality.id(),
                TradeQualityService.Result.SALEABLE, null, "外观合格", key("pass"));
        assertEquals(quality.id(), inspected);
        assertEquals(140_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(0L, trade.stock().balance(skuId, qcWarehouseId));
        assertEquals(7_000L, trade.costService().pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
        assertEquals(0L, trade.costService().pool(skuId, qcWarehouseId).orElseThrow()
                .amountMinor());
        var passed = trade.qualityService().find(creator, quality.id());
        assertEquals("SALEABLE", passed.status());
        assertEquals(warehouseId, passed.currentWarehouseId());
        assertTrue(passed.transferDocumentId() != null);
        assertEquals(2, trade.qualities().events(quality.id()).size());
        assertThrows(BusinessException.class, () -> trade.qualityService().inspect(
                creator, quality.id(), TradeQualityService.Result.SALEABLE, null, "重复", key("again")));
        assertThrows(BusinessException.class, () -> trade.returnService().voidPosted(
                returnId, approver, "已质检不能退", key("void")));
        assertThrows(BusinessException.class, () -> trade.documentService().voidPosted(
                passed.transferDocumentId(), creator, "不能直接撤销质检转仓", key("void-transfer")));
    }

    @Test
    @DisplayName("待检退货标记破损：进入破损仓；未质检退货可冲正并取消质量记录")
    void damagedInspectionAndUninspectedReturnReversal() {
        long returnId = saleReturn("4");
        var quality = onlyQuality(returnId);
        trade.qualityService().inspect(creator, quality.id(),
                TradeQualityService.Result.DAMAGED, damageWarehouseId, "外箱破损",
                key("damage"));
        assertEquals(0L, trade.stock().balance(skuId, qcWarehouseId));
        assertEquals(40_000L, trade.stock().balance(skuId, damageWarehouseId));
        assertEquals(2_000L, trade.costService().pool(skuId, damageWarehouseId).orElseThrow()
                .amountMinor());
        assertEquals("DAMAGED", trade.qualityService().find(creator, quality.id()).status());

        long reversible = saleReturn("2");
        var reversibleQuality = onlyQuality(reversible);
        assertEquals("PENDING_INSPECTION", reversibleQuality.status());
        assertEquals(20_000L, trade.stock().balance(skuId, qcWarehouseId));
        trade.returnService().voidPosted(reversible, approver, "退货数量录错", key("void-return"));
        assertEquals(0L, trade.stock().balance(skuId, qcWarehouseId));
        assertEquals("CANCELLED",
                trade.qualityService().find(creator, reversibleQuality.id()).status());
    }

    @Test
    @DisplayName("并发质检同一待检记录只有一个成功，库存只移动一次")
    void concurrentInspectionOnlyOneSucceeds() throws Exception {
        long returnId = saleReturn("4");
        var quality = onlyQuality(returnId);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) {
            boolean sellable = i == 0;
            String key = key("concurrent-" + i);
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    trade.qualityService().inspect(creator, quality.id(),
                            sellable ? TradeQualityService.Result.SALEABLE
                                    : TradeQualityService.Result.DAMAGED,
                            sellable ? null : damageWarehouseId, "并发质检", key);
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
        long main = trade.stock().balance(skuId, warehouseId);
        long damage = trade.stock().balance(skuId, damageWarehouseId);
        assertTrue((main == 140_000L && damage == 0L)
                || (main == 100_000L && damage == 40_000L));
        assertEquals(0L, trade.stock().balance(skuId, qcWarehouseId));
        assertEquals(2, trade.qualities().events(quality.id()).size());
    }

    private long saleReturn(String quantity) {
        long id = trade.returnService().createSaleReturn(creator, saleDocId, DATE, "待检退货",
                TradeReturnService.QualityDisposition.PENDING_INSPECTION, qcWarehouseId,
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(saleDocId).get(0).id(), Quantity.of(quantity))),
                key("sret"));
        trade.returnService().submit(id, creator, key("s"));
        trade.returnService().approve(id, approver, key("a"));
        trade.returnService().post(id, creator, key("p"));
        return id;
    }

    private com.billing.trade.repository.TradeQualityRepository.Quality onlyQuality(long returnId) {
        var list = trade.qualityService().search(creator, null, null, null, null, 0, 100)
                .stream().filter(q -> q.returnDocumentId() == returnId).toList();
        assertEquals(1, list.size());
        return list.get(0);
    }

    private void purchaseReceipt(long supplier, String quantity, String price) {
        String key = key("purchase");
        long doc = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, warehouseId, null,
                        "质检测试入库",
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-c");
        trade.documentService().submit(doc, creator, key + "-s");
        trade.documentService().approve(doc, approver, key + "-a");
        trade.documentService().post(doc, creator, key + "-p");
    }

    private long saleDoc(long customer, String quantity, String price) {
        long order = trade.orderService().create(creator,
                new com.billing.trade.service.TradeOrderService.Create(false, customer,
                        warehouseId, DATE,
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "销售", null))),
                key("sale"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        long line = trade.orderService().lines(order).get(0).id();
        trade.fulfillmentService().ship(order, creator, DATE,
                List.of(new com.billing.trade.service.TradeOrderFulfillmentService.FulfillLine(
                        line, Quantity.of(quantity))), key("ship"));
        return trade.orders().fulfillments(order).get(0).documentId();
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

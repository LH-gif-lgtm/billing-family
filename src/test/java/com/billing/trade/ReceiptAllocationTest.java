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
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradeSettlementRepository;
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

class ReceiptAllocationTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long supplierId;
    private long customerId;
    private long secondCustomerId;
    private long warehouseId;
    private long unitId;
    private long skuA;
    private long skuB;
    private long fundAccountId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("AR-CREATOR", "应收操作员", null);
        approver = trade.operators().insert("AR-APPROVER", "应收审核员", null);
        for (long op : List.of(creator, approver)) {
            for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                    TradeModule.SALES, TradeModule.INVENTORY,
                    TradeModule.RECEIVABLE_PAYABLE, TradeModule.FUND)) {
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
        customerId = party("CUS01", "客户甲", "CUSTOMER");
        secondCustomerId = party("CUS02", "客户乙", "CUSTOMER");
        long goodsA = trade.masterData().insertGoods(new Goods(0, "GA", "商品A", "GOODS",
                unitId, 0, "ACTIVE", null));
        long goodsB = trade.masterData().insertGoods(new Goods(0, "GB", "商品B", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuA = trade.masterData().insertSku(new Sku(0, goodsA, "SKU-A", null, unitId, "ACTIVE"));
        skuB = trade.masterData().insertSku(new Sku(0, goodsB, "SKU-B", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuA, unitId, 1, 1, true);
        trade.masterData().insertSkuUnit(skuB, unitId, 1, 1, true);
        fundAccountId = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01",
                "现金", "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("两次收款、多张应收部分核销与完成核销，资金/应收/收款一致")
    void twoReceiptsAllocateMultipleReceivables() {
        seedPurchase("20", "5.00", "30", "7.00");
        long order = approvedSalesOrder("10", "10.00", "20", "12.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(order);
        ship(order, lines.get(0).id(), "3", lines.get(1).id(), "5");
        ship(order, lines.get(0).id(), "4", lines.get(1).id(), "10");
        ship(order, lines.get(0).id(), "3", lines.get(1).id(), "5");

        List<TradeSettlementRepository.Receivable> open =
                trade.settlementService().openReceivables(creator, customerId);
        assertEquals(3, open.size());
        long ar1 = open.get(0).id();
        long ar2 = open.get(1).id();
        long ar3 = open.get(2).id();

        long payment1 = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("200.00"), DATE, "第一笔收款",
                key("rc1"));
        trade.settlementService().allocate(creator, payment1, ar1,
                TradeAmount.ofYuan("90.00"), key("a1"));
        trade.settlementService().allocate(creator, payment1, ar2,
                TradeAmount.ofYuan("110.00"), key("a2"));
        assertEquals(31_000L, trade.payables().sumOpenPayableBalance());
        assertEquals(14_000L, trade.settlements().sumOpenReceivableBalance());
        assertEquals(0L, trade.settlements().sumUnallocatedReceipts());
        assertEquals("ALLOCATED", trade.settlements().findPayment(payment1).orElseThrow().status());

        long payment2 = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("140.00"), DATE, "第二笔收款",
                key("rc2"));
        trade.settlementService().allocate(creator, payment2, ar2,
                TradeAmount.ofYuan("50.00"), key("a3"));
        trade.settlementService().allocate(creator, payment2, ar3,
                TradeAmount.ofYuan("90.00"), key("a4"));
        assertEquals(0L, trade.settlements().sumOpenReceivableBalance());
        assertEquals(0L, trade.settlements().sumUnallocatedReceipts());
        assertEquals("CLOSED", trade.settlements().findReceivable(ar1).orElseThrow().status());
        assertEquals("CLOSED", trade.settlements().findReceivable(ar2).orElseThrow().status());
        assertEquals("CLOSED", trade.settlements().findReceivable(ar3).orElseThrow().status());
        assertEquals(34_000L, trade.fundLedger().netForAccount(fundAccountId));
        assertEquals(2, trade.settlements().listPayments(customerId, null, null, 10).size());
        assertTrue(trade.audit().history("PAYMENT", Long.toString(payment1)).stream()
                .anyMatch(event -> event.changeSummary() != null
                        && event.changeSummary().contains("第一笔收款")));

        assertThrows(BusinessException.class, () -> trade.settlementService().allocate(
                creator, payment1, ar1, TradeAmount.ofYuan("1.00"), key("over")));
        assertThrows(BusinessException.class, () -> trade.settlementService().allocate(
                creator, payment1, ar1, TradeAmount.ofYuan("0.00"), key("zero")));
        assertThrows(BusinessException.class, () -> trade.settlementService().allocate(
                creator, payment1, ar1, TradeAmount.ofYuan("-1.00"), key("negative")));
    }

    @Test
    @DisplayName("跨客户核销拒绝；并发核销同一应收只有一个成功")
    void crossCustomerAndConcurrentAllocationRejected() throws Exception {
        seedPurchase("20", "5.00", "30", "7.00");
        long order = approvedSalesOrder("10", "10.00", "20", "12.00");
        List<TradeOrderRepository.OrderLine> lines = trade.orderService().lines(order);
        ship(order, lines.get(0).id(), "3", lines.get(1).id(), "5");
        ship(order, lines.get(0).id(), "4", lines.get(1).id(), "10");
        ship(order, lines.get(0).id(), "3", lines.get(1).id(), "5");
        List<TradeSettlementRepository.Receivable> open =
                trade.settlementService().openReceivables(creator, customerId);
        long ar1 = open.get(0).id();
        long payment = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("p"));
        trade.settlementService().allocate(creator, payment, ar1,
                TradeAmount.ofYuan("90.00"), key("close-ar1"));

        long otherOrder = trade.orderService().create(creator, new TradeOrderService.Create(
                false, secondCustomerId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuA, unitId, 1, 1,
                        Quantity.of("1"), UnitPrice.of("10.00"), 0, "B", null))),
                key("other-order"));
        trade.orderService().submit(otherOrder, creator);
        trade.orderService().approve(otherOrder, approver, "同意");
        long otherLine = trade.orderService().lines(otherOrder).get(0).id();
        ship(otherOrder, otherLine, "1");
        long otherAr = trade.settlementService().openReceivables(creator, secondCustomerId)
                .get(0).id();
        assertThrows(BusinessException.class, () -> trade.settlementService().allocate(
                creator, payment, otherAr, TradeAmount.ofYuan("1.00"), key("cross")));

        long concurrentOrder = approvedSalesOrder("9", "10.00", "1", "12.00");
        List<TradeOrderRepository.OrderLine> cl = trade.orderService().lines(concurrentOrder);
        ship(concurrentOrder, cl.get(0).id(), "9", cl.get(1).id(), "1");
        long ar = trade.settlementService().openReceivables(creator, customerId)
                .stream().filter(r -> "OPEN".equals(r.status()) && r.balanceMinor() == 9_000L)
                .findFirst().orElseThrow().id();
        long payment2 = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("p2"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            String k = key("concurrent-alloc-" + i);
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    trade.settlementService().allocate(creator, payment2, ar,
                            TradeAmount.ofYuan("90.00"), k);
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
        assertEquals(0L, trade.settlements().findReceivable(ar).orElseThrow().balanceMinor());
    }

    @Test
    @DisplayName("收款列表数据库分页：25 笔，偏移 20 只返回剩余 5 笔")
    void receiptListUsesDatabasePagination() {
        for (int i = 0; i < 25; i++) {
            trade.settlementService().recordReceipt(creator, customerId, fundAccountId,
                    TradeAmount.ofYuan("1.00"), DATE, "分页收款 " + i, key("page-" + i));
        }
        assertEquals(25L, trade.settlementService().countPayments(creator, customerId,
                null, null, null, null));
        assertEquals(20, trade.settlementService().searchPayments(creator, customerId,
                null, null, null, null, 0, 20).size());
        assertEquals(5, trade.settlementService().searchPayments(creator, customerId,
                null, null, null, null, 20, 20).size());
    }

    private void seedPurchase(String qtyA, String priceA, String qtyB, String priceB) {
        String k = key("seed");
        long doc = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplierId, warehouseId, null,
                        "销售备货",
                        List.of(new TradeDocumentCommands.Line(skuA, unitId, 1, 1,
                                        Quantity.of(qtyA), UnitPrice.of(priceA), 0, "A", null),
                                new TradeDocumentCommands.Line(skuB, unitId, 1, 1,
                                        Quantity.of(qtyB), UnitPrice.of(priceB), 0, "B", null))),
                k + "-create");
        trade.documentService().submit(doc, creator, k + "-submit");
        trade.documentService().approve(doc, approver, k + "-approve");
        trade.documentService().post(doc, creator, k + "-post");
    }

    private long approvedSalesOrder(String qtyA, String priceA, String qtyB, String priceB) {
        long order = trade.orderService().create(creator, new TradeOrderService.Create(
                false, customerId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuA, unitId, 1, 1,
                                Quantity.of(qtyA), UnitPrice.of(priceA), 0, "A", null),
                        new TradeDocumentCommands.Line(skuB, unitId, 1, 1,
                                Quantity.of(qtyB), UnitPrice.of(priceB), 0, "B", null))),
                key("sale"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        return order;
    }

    private void ship(long order, long lineA, String qtyA) {
        ship(order, lineA, qtyA, 0, null);
    }

    private void ship(long order, long lineA, String qtyA, long lineB, String qtyB) {
        List<TradeOrderFulfillmentService.FulfillLine> request = new ArrayList<>();
        request.add(new TradeOrderFulfillmentService.FulfillLine(lineA, Quantity.of(qtyA)));
        if (lineB > 0) {
            request.add(new TradeOrderFulfillmentService.FulfillLine(lineB, Quantity.of(qtyB)));
        }
        trade.fulfillmentService().ship(order, creator, DATE, request, key("ship"));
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

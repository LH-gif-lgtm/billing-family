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
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeRefundService;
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

class MergedRefundTest {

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
    private long skuId;
    private long fundAccountId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("MR-OP", "合并退款操作员", null);
        approver = trade.operators().insert("MR-AUD", "合并退款审核员", null);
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
        supplierId = party("SUP01", "供应商", "SUPPLIER");
        customerId = party("CUS01", "客户", "CUSTOMER");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goods, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
        fundAccountId = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01",
                "现金", "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("两张采购退货合成一笔供应商退款，分配、义务、资金流水同事务")
    void supplierMergedRefundAllocatesTwoObligations() {
        long purchase = purchaseReceipt("20", "5.00");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payment = trade.payableService().recordDisbursement(creator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("pay"));
        trade.payableService().allocate(creator, payment, payable, TradeAmount.ofYuan("100.00"),
                key("alloc"));
        long firstReturn = purchaseReturn(purchase, "2");
        long secondReturn = purchaseReturn(purchase, "3");
        long firstObligation = trade.refunds().findByReturnDocument(firstReturn).orElseThrow().id();
        long secondObligation = trade.refunds().findByReturnDocument(secondReturn).orElseThrow().id();
        assertEquals(1_000L, trade.refunds().find(firstObligation).orElseThrow().amountMinor());
        assertEquals(1_500L, trade.refunds().find(secondObligation).orElseThrow().amountMinor());

        long refundId = trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId,
                fundAccountId, DATE, "合并退供应商",
                List.of(new TradeRefundService.AllocationLine(firstObligation,
                                TradeAmount.ofYuan("10.00")),
                        new TradeRefundService.AllocationLine(secondObligation,
                                TradeAmount.ofYuan("10.00"))),
                key("merge"));
        var header = trade.refundPayments().findPayment(refundId).orElseThrow();
        assertEquals("SUPPLIER", header.refundType());
        assertEquals("IN", header.refundDirection());
        assertEquals(2_000L, header.totalAmountMinor());
        assertEquals(0L, header.unallocatedMinor());
        assertEquals(2, trade.refundPayments().allocations(refundId).size());
        assertEquals("POSTED", trade.refunds().find(firstObligation).orElseThrow().status());
        assertEquals("PARTIAL", trade.refunds().find(secondObligation).orElseThrow().status());
        assertEquals(500L, trade.refunds().find(secondObligation).orElseThrow().amountMinor()
                - trade.refunds().find(secondObligation).orElseThrow().refundedMinor());
        var entries = trade.fundLedger().listEntries(fundAccountId, "REFUND_PAYMENT",
                DATE, DATE, 0, 10);
        assertEquals(1, entries.size());
        assertEquals(2_000L, entries.get(0).amountMinor());
        assertEquals("IN", entries.get(0).direction());
        assertEquals(-8_000L, trade.fundLedger().netAll());

        assertThrows(BusinessException.class, () -> trade.refundService().refund(
                firstObligation, creator, fundAccountId, TradeAmount.ofYuan("1.00"),
                "旧单笔路径", key("legacy")));
    }

    @Test
    @DisplayName("客户合并退款为资金流出；退款单冲正恢复两条义务和资金净额")
    void customerMergedRefundAndReversalRestoreObligations() {
        purchaseReceipt("20", "5.00");
        long sale = saleDoc("10", "10.00");
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("receipt"));
        trade.settlementService().allocate(creator, receipt, receivable,
                TradeAmount.ofYuan("100.00"), key("ar-alloc"));
        long firstReturn = saleReturn(sale, "2");
        long secondReturn = saleReturn(sale, "3");
        long firstObligation = trade.refunds().findByReturnDocument(firstReturn).orElseThrow().id();
        long secondObligation = trade.refunds().findByReturnDocument(secondReturn).orElseThrow().id();

        long refundId = trade.refundService().createMergedRefund(creator, "CUSTOMER", customerId,
                fundAccountId, DATE, "合并退客户",
                List.of(new TradeRefundService.AllocationLine(firstObligation,
                                TradeAmount.ofYuan("20.00")),
                        new TradeRefundService.AllocationLine(secondObligation,
                                TradeAmount.ofYuan("20.00"))),
                key("customer-merge"));
        var header = trade.refundPayments().findPayment(refundId).orElseThrow();
        assertEquals("OUT", header.refundDirection());
        assertEquals(4_000L, header.totalAmountMinor());
        assertEquals(6_000L, trade.fundLedger().netAll());
        assertEquals(1_000L, trade.refunds().find(secondObligation).orElseThrow().amountMinor()
                - trade.refunds().find(secondObligation).orElseThrow().refundedMinor());

        long reversal = trade.reversalService().reverseRefundPayment(creator, refundId,
                "客户合并退款冲正", key("reverse-payment"));
        assertTrue(reversal > 0);
        assertEquals("VOID", trade.refundPayments().findPayment(refundId).orElseThrow().status());
        assertEquals("PENDING", trade.refunds().find(firstObligation).orElseThrow().status());
        assertEquals("PENDING", trade.refunds().find(secondObligation).orElseThrow().status());
        assertEquals(0L, trade.refunds().find(firstObligation).orElseThrow().refundedMinor());
        assertEquals(0L, trade.refunds().find(secondObligation).orElseThrow().refundedMinor());
        assertEquals(10_000L, trade.fundLedger().netAll());
        var reversalEntries = trade.fundLedger().listEntries(fundAccountId,
                "REFUND_PAYMENT_REVERSAL", LocalDate.now(), LocalDate.now(), 0, 10);
        assertEquals(1, reversalEntries.size());
        assertEquals("IN", reversalEntries.get(0).direction());
        assertEquals(4_000L, reversalEntries.get(0).amountMinor());
    }

    @Test
    @DisplayName("合并退款拒绝跨类型、跨往来、超额、重复分配和已冲正义务")
    void mergedRefundRejectsInvalidAllocations() {
        long purchase = purchaseReceipt("20", "5.00");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payment = trade.payableService().recordDisbursement(creator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("pay2"));
        trade.payableService().allocate(creator, payment, payable, TradeAmount.ofYuan("100.00"),
                key("alloc2"));
        long firstReturn = purchaseReturn(purchase, "2");
        long secondReturn = purchaseReturn(purchase, "3");
        long first = trade.refunds().findByReturnDocument(firstReturn).orElseThrow().id();
        long second = trade.refunds().findByReturnDocument(secondReturn).orElseThrow().id();

        assertThrows(BusinessException.class, () -> trade.refundService().createMergedRefund(
                creator, "CUSTOMER", supplierId, fundAccountId, DATE, "类型错误",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("1.00"))),
                key("bad-type")));
        assertThrows(BusinessException.class, () -> trade.refundService().createMergedRefund(
                creator, "SUPPLIER", customerId, fundAccountId, DATE, "跨往来",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("1.00"))),
                key("bad-party")));
        assertThrows(BusinessException.class, () -> trade.refundService().createMergedRefund(
                creator, "SUPPLIER", supplierId, fundAccountId, DATE, "超额",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("11.00"))),
                key("over")));
        assertThrows(BusinessException.class, () -> trade.refundService().createMergedRefund(
                creator, "SUPPLIER", supplierId, fundAccountId, DATE, "重复",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("1.00")),
                        new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("1.00"))),
                key("dup")));

        long refundId = trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId,
                fundAccountId, DATE, "全部",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("10.00")),
                        new TradeRefundService.AllocationLine(second, TradeAmount.ofYuan("15.00"))),
                key("all"));
        assertThrows(BusinessException.class, () -> trade.refundService().createMergedRefund(
                creator, "SUPPLIER", supplierId, fundAccountId, DATE, "已结清",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("1.00"))),
                key("closed")));
        trade.reversalService().reverseRefundPayment(creator, refundId, "冲正", key("rev"));
        long restored = trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId,
                fundAccountId, DATE, "冲正后恢复",
                List.of(new TradeRefundService.AllocationLine(first, TradeAmount.ofYuan("1.00"))),
                key("after-rev"));
        assertTrue(restored > 0);
    }

    @Test
    @DisplayName("同一幂等键重复提交只生成一张退款单")
    void mergedRefundIdempotency() {
        long purchase = purchaseReceipt("20", "5.00");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payment = trade.payableService().recordDisbursement(creator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("pay-idem"));
        trade.payableService().allocate(creator, payment, payable, TradeAmount.ofYuan("100.00"),
                key("alloc-idem"));
        long returnId = purchaseReturn(purchase, "2");
        long obligation = trade.refunds().findByReturnDocument(returnId).orElseThrow().id();
        String sameKey = key("idem-merge");
        long first = trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId,
                fundAccountId, DATE, "幂等退款",
                List.of(new TradeRefundService.AllocationLine(obligation,
                        TradeAmount.ofYuan("10.00"))), sameKey);
        long second = trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId,
                fundAccountId, DATE, "幂等退款",
                List.of(new TradeRefundService.AllocationLine(obligation,
                        TradeAmount.ofYuan("10.00"))), sameKey);
        assertEquals(first, second);
        assertEquals(1, trade.refundPayments().searchPayments(supplierId, "SUPPLIER",
                null, null, null, 0, 10).size());
        assertEquals(1_000L, trade.refunds().find(obligation).orElseThrow().refundedMinor());
    }

    @Test
    @DisplayName("并发合并退款同一义务只有一个成功，资金只记一笔")
    void concurrentMergedRefundOnlyOneSucceeds() throws Exception {
        long purchase = purchaseReceipt("20", "5.00");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payment = trade.payableService().recordDisbursement(creator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("pay-con"));
        trade.payableService().allocate(creator, payment, payable, TradeAmount.ofYuan("100.00"),
                key("alloc-con"));
        long returnId = purchaseReturn(purchase, "2");
        long obligation = trade.refunds().findByReturnDocument(returnId).orElseThrow().id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) {
            String k = key("concurrent-refund-" + i);
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    trade.refundService().createMergedRefund(creator, "SUPPLIER", supplierId,
                            fundAccountId, DATE, "并发退款",
                            List.of(new TradeRefundService.AllocationLine(obligation,
                                    TradeAmount.ofYuan("10.00"))), k);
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
        assertEquals(1, trade.refundPayments().searchPayments(supplierId, "SUPPLIER",
                null, null, null, 0, 10).size());
        assertEquals(1_000L, trade.refunds().find(obligation).orElseThrow().refundedMinor());
    }

    private long purchaseReceipt(String quantity, String price) {
        String key = key("purchase");
        long doc = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplierId, warehouseId, null,
                        "合并退款入库",
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-c");
        trade.documentService().submit(doc, creator, key + "-s");
        trade.documentService().approve(doc, approver, key + "-a");
        trade.documentService().post(doc, creator, key + "-p");
        return doc;
    }

    private long saleDoc(String quantity, String price) {
        long order = trade.orderService().create(creator, new com.billing.trade.service.TradeOrderService.Create(
                false, customerId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of(quantity), UnitPrice.of(price), 0, "销售", null))),
                key("sale-order"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        long line = trade.orders().lines(order).get(0).id();
        trade.fulfillmentService().ship(order, creator, DATE,
                List.of(new com.billing.trade.service.TradeOrderFulfillmentService.FulfillLine(
                        line, Quantity.of(quantity))), key("ship"));
        return trade.orders().fulfillments(order).get(0).documentId();
    }

    private long purchaseReturn(long source, String quantity) {
        long id = trade.returnService().createPurchaseReturn(creator, source, DATE, "合并采购退货",
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(source).get(0).id(), Quantity.of(quantity))),
                key("pret"));
        trade.returnService().submit(id, creator, key("ps"));
        trade.returnService().approve(id, approver, key("pa"));
        trade.returnService().post(id, creator, key("pp"));
        return id;
    }

    private long saleReturn(long source, String quantity) {
        long id = trade.returnService().createSaleReturn(creator, source, DATE, "合并销售退货",
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(source).get(0).id(), Quantity.of(quantity))),
                key("sret"));
        trade.returnService().submit(id, creator, key("ss"));
        trade.returnService().approve(id, approver, key("sa"));
        trade.returnService().post(id, creator, key("sp"));
        return id;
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

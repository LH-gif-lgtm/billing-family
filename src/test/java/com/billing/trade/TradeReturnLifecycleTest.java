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
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import com.billing.trade.service.TradeReturnService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeReturnLifecycleTest {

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
        creator = trade.operators().insert("RET-OP", "退货操作员", null);
        approver = trade.operators().insert("RET-AUD", "退货审核员", null);
        for (long op : List.of(creator, approver)) {
            for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                    TradeModule.SALES, TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE)) {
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
    @DisplayName("采购退货：数量/库存/成本/应付调整；多付形成供应商退款义务并可部分退款")
    void purchaseReturnAndSupplierRefund() {
        long purchase = purchaseReceipt("10", "5.00");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long payment = trade.payableService().recordDisbursement(creator, supplierId,
                fundAccountId, TradeAmount.ofYuan("50.00"), DATE, null, key("pay"));
        trade.payableService().allocate(creator, payment, payable, TradeAmount.ofYuan("50.00"),
                key("alloc"));
        long returnId = createReturn(true, purchase, List.of(new TradeReturnService.ReturnLine(
                trade.documents().lines(purchase).get(0).id(), Quantity.of("3"))));
        assertEquals("DRAFT", trade.documents().find(returnId).orElseThrow().status().name());
        trade.returnService().submit(returnId, creator, key("sub"));
        assertThrows(BusinessException.class, () -> trade.returnService().approve(returnId,
                creator, key("self")));
        trade.returnService().approve(returnId, approver, key("apr"));
        trade.returnService().post(returnId, creator, key("post"));

        assertEquals("POSTED", trade.documents().find(returnId).orElseThrow().status().name());
        assertEquals(70_000L, trade.stock().balance(skuId, warehouseId));
        var payableAfter = trade.payables().findPayable(payable).orElseThrow();
        assertEquals(3_500L, payableAfter.originalAmountMinor());
        assertEquals(3_500L, payableAfter.paidMinor());
        assertEquals(1_500L, trade.refunds().findByReturnDocument(returnId).orElseThrow()
                .amountMinor());
        assertEquals("SUPPLIER", trade.refunds().findByReturnDocument(returnId).orElseThrow()
                .refundType());
        assertEquals("IN", trade.refunds().findByReturnDocument(returnId).orElseThrow()
                .refundDirection());

        long refundId = trade.refunds().findByReturnDocument(returnId).orElseThrow().id();
        trade.refundService().refund(refundId, creator, fundAccountId,
                TradeAmount.ofYuan("10.00"), DATE.minusDays(1), "供应商退回部分", key("ref"));
        var partial = trade.refunds().find(refundId).orElseThrow();
        assertEquals(1_000L, partial.refundedMinor());
        assertEquals("PARTIAL", partial.status());
        var refundEntries = trade.fundLedger().listEntries(fundAccountId, "REFUND",
                DATE.minusDays(1), DATE.minusDays(1), 0, 10);
        assertEquals(1, refundEntries.size());
        assertTrue(refundEntries.get(0).occurredAt().startsWith(DATE.minusDays(1).toString()));
        trade.reversalService().reverseRefund(creator, refundId, "退款错误", key("revref"));
        var reversed = trade.refunds().find(refundId).orElseThrow();
        assertEquals(0L, reversed.refundedMinor());
        assertEquals("PENDING", reversed.status());

        long sourceLine = trade.documents().lines(purchase).get(0).id();
        long returned = trade.documents().postedReturnedQuantity(sourceLine);
        assertEquals(30_000L, returned);
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(sourceLine, Quantity.of("8")))));
    }

    @Test
    @DisplayName("已过账采购退货冲正：库存回补、应付恢复、退款义务取消")
    void postedPurchaseReturnCanBeReversed() {
        long purchase = purchaseReceipt("10", "5.00");
        long line = trade.documents().lines(purchase).get(0).id();
        long returnId = createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("3"))));
        trade.returnService().submit(returnId, creator, key("s"));
        trade.returnService().approve(returnId, approver, key("a"));
        trade.returnService().post(returnId, creator, key("p"));
        assertEquals(70_000L, trade.stock().balance(skuId, warehouseId));
        trade.returnService().voidPosted(returnId, approver, "退货单录错", key("v"));
        assertEquals("VOIDED", trade.documents().find(returnId).orElseThrow().status().name());
        assertEquals(100_000L, trade.stock().balance(skuId, warehouseId));
        var payable = trade.payables().findPayableByDocument(purchase).orElseThrow();
        assertEquals(5_000L, payable.originalAmountMinor());
    }

    @Test
    @DisplayName("销售退货：库存回补、原销售成本冲回、应收调整；多收形成客户退款义务")
    void saleReturnAndCustomerRefund() {
        purchaseReceipt("20", "5.00");
        long order = salesOrder("10", "10.00");
        long source = trade.orders().fulfillments(order).get(0).documentId();
        long receivable = trade.settlements().findReceivableByDocument(source).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("rcv"));
        trade.settlementService().allocate(creator, receipt, receivable,
                TradeAmount.ofYuan("100.00"), key("aralloc"));
        long returnId = createReturn(false, source, List.of(new TradeReturnService.ReturnLine(
                trade.documents().lines(source).get(0).id(), Quantity.of("3"))));
        trade.returnService().submit(returnId, creator, key("sub"));
        trade.returnService().approve(returnId, approver, key("apr"));
        trade.returnService().post(returnId, creator, key("post"));

        assertEquals("POSTED", trade.documents().find(returnId).orElseThrow().status().name());
        assertEquals(130_000L, trade.stock().balance(skuId, warehouseId));
        var ar = trade.settlements().findReceivable(receivable).orElseThrow();
        assertEquals(7_000L, ar.originalAmountMinor());
        assertEquals(7_000L, ar.receivedMinor());
        assertEquals(3_000L, trade.refunds().findByReturnDocument(returnId).orElseThrow()
                .amountMinor());
        assertEquals("CUSTOMER", trade.refunds().findByReturnDocument(returnId).orElseThrow()
                .refundType());
        assertEquals("OUT", trade.refunds().findByReturnDocument(returnId).orElseThrow()
                .refundDirection());
        var pool = com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow();
        assertEquals(130_000L, pool.quantityScaled());
        assertEquals(6_500L, pool.amountMinor());
    }

    @Test
    @DisplayName("已过账销售退货冲正：库存回补、原销售成本恢复、应收恢复")
    void postedSaleReturnCanBeReversed() {
        purchaseReceipt("20", "5.00");
        long order = salesOrder("10", "10.00");
        long source = trade.orders().fulfillments(order).get(0).documentId();
        long returnId = createReturn(false, source,
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(source).get(0).id(), Quantity.of("3"))));
        trade.returnService().submit(returnId, creator, key("s"));
        trade.returnService().approve(returnId, approver, key("a"));
        trade.returnService().post(returnId, creator, key("p"));
        assertEquals(130_000L, trade.stock().balance(skuId, warehouseId));
        var ar = trade.settlements().findReceivableByDocument(source).orElseThrow();
        assertEquals(7_000L, ar.originalAmountMinor());
        assertEquals(3_000L, ar.returnedMinor());

        trade.returnService().voidPosted(returnId, approver, "销售退货录错", key("v"));
        assertEquals("VOIDED", trade.documents().find(returnId).orElseThrow().status().name());
        assertEquals(100_000L, trade.stock().balance(skuId, warehouseId));
        var restored = trade.settlements().findReceivable(ar.id()).orElseThrow();
        assertEquals(10_000L, restored.originalAmountMinor());
        assertEquals(0L, restored.returnedMinor());
        assertEquals(0L, restored.receivedMinor());
        assertEquals("OPEN", restored.status());
        var pool = com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow();
        assertEquals(100_000L, pool.quantityScaled());
        assertEquals(5_000L, pool.amountMinor());
    }

    @Test
    @DisplayName("销售退货冲正：客户退款已执行时必须先冲正退款")
    void saleReturnReversalRequiresRefundReversal() {
        purchaseReceipt("20", "5.00");
        long order = salesOrder("10", "10.00");
        long source = trade.orders().fulfillments(order).get(0).documentId();
        long receivable = trade.settlements().findReceivableByDocument(source).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(creator, customerId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("rcv"));
        trade.settlementService().allocate(creator, receipt, receivable,
                TradeAmount.ofYuan("100.00"), key("aralloc"));
        long returnId = createReturn(false, source,
                List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(source).get(0).id(), Quantity.of("3"))));
        trade.returnService().submit(returnId, creator, key("s"));
        trade.returnService().approve(returnId, approver, key("a"));
        trade.returnService().post(returnId, creator, key("p"));
        var refund = trade.refunds().findByReturnDocument(returnId).orElseThrow();
        assertEquals(3_000L, refund.amountMinor());
        trade.refundService().refund(refund.id(), creator, fundAccountId,
                TradeAmount.ofYuan("10.00"), "部分退款", key("ref"));
        assertThrows(BusinessException.class, () -> trade.returnService().voidPosted(
                returnId, approver, "退货录错", key("early")));
        assertEquals(130_000L, trade.stock().balance(skuId, warehouseId));

        trade.reversalService().reverseRefund(creator, refund.id(), "退款冲正", key("revref"));
        trade.returnService().voidPosted(returnId, approver, "退货录错", key("v"));
        var restored = trade.settlements().findReceivable(receivable).orElseThrow();
        assertEquals(10_000L, restored.originalAmountMinor());
        assertEquals(10_000L, restored.receivedMinor());
        assertEquals(0L, restored.returnedMinor());
        assertEquals("CANCELLED", trade.refunds().find(refund.id()).orElseThrow().status());
        assertEquals(100_000L, trade.stock().balance(skuId, warehouseId));
    }

    @Test
    @DisplayName("销售退货质量处置：待检进独立处置仓，可售回原仓，成本随仓隔离")
    void saleReturnQualityDispositionUsesSeparateWarehouse() {
        purchaseReceipt("20", "5.00");
        long qcWarehouse = trade.masterData().insertWarehouse(new Warehouse(0, "QC01", "待检仓",
                null, null, null, false, "ACTIVE"));
        long order = salesOrder("10", "10.00");
        long source = trade.orders().fulfillments(order).get(0).documentId();
        long sourceLine = trade.documents().lines(source).get(0).id();
        assertThrows(BusinessException.class, () -> trade.returnService().createSaleReturn(
                creator, source, DATE, "待检退货",
                TradeReturnService.QualityDisposition.PENDING_INSPECTION, warehouseId,
                List.of(new TradeReturnService.ReturnLine(sourceLine, Quantity.of("3"))),
                key("same-wh")));

        long pending = trade.returnService().createSaleReturn(creator, source, DATE, "待检退货",
                TradeReturnService.QualityDisposition.PENDING_INSPECTION, qcWarehouse,
                List.of(new TradeReturnService.ReturnLine(sourceLine, Quantity.of("3"))),
                key("pending"));
        trade.returnService().submit(pending, creator, key("ps"));
        trade.returnService().approve(pending, approver, key("pa"));
        trade.returnService().post(pending, creator, key("pp"));
        assertEquals(100_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(30_000L, trade.stock().balance(skuId, qcWarehouse));
        assertEquals(5_000L, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
        assertEquals(1_500L, com.billing.support.CostEngineFixture.from(database).pool(skuId, qcWarehouse).orElseThrow()
                .amountMinor());

        long sellable = trade.returnService().createSaleReturn(creator, source, DATE, "可售退货",
                List.of(new TradeReturnService.ReturnLine(sourceLine, Quantity.of("2"))),
                key("sellable"));
        trade.returnService().submit(sellable, creator, key("ss"));
        trade.returnService().approve(sellable, approver, key("sa"));
        trade.returnService().post(sellable, creator, key("sp"));
        assertEquals(120_000L, trade.stock().balance(skuId, warehouseId));
        assertEquals(6_000L, com.billing.support.CostEngineFixture.from(database).pool(skuId, warehouseId).orElseThrow()
                .amountMinor());
        assertEquals(30_000L, trade.stock().balance(skuId, qcWarehouse));
    }

    @Test
    @DisplayName("退货异常：零/负数/超量/跨来源行/停用 SKU/停用主体；重复退货累计受控")
    void returnExceptions() {
        long purchase = purchaseReceipt("10", "5.00");
        long line = trade.documents().lines(purchase).get(0).id();
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("0")))));
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("-1")))));
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("11")))));
        long other = purchaseReceipt("5", "5.00");
        long otherLine = trade.documents().lines(other).get(0).id();
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(otherLine, Quantity.of("1")))));

        trade.masterDataService().setSkuStatus("operator:" + creator, skuId, "INACTIVE");
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("1")))));
        trade.masterDataService().setSkuStatus("operator:" + creator, skuId, "ACTIVE");
        trade.masterDataService().setPartyStatus("operator:" + creator, supplierId, "INACTIVE");
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("1")))));
        trade.masterDataService().setPartyStatus("operator:" + creator, supplierId, "ACTIVE");

        long first = createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("3"))));
        trade.returnService().submit(first, creator, key("s1"));
        trade.returnService().approve(first, approver, key("a1"));
        trade.returnService().post(first, creator, key("p1"));
        long second = createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("7"))));
        trade.returnService().submit(second, creator, key("s2"));
        trade.returnService().approve(second, approver, key("a2"));
        trade.returnService().post(second, creator, key("p2"));
        assertEquals(50_000L, trade.stock().balance(skuId, warehouseId));
        assertThrows(BusinessException.class, () -> createReturn(true, purchase,
                List.of(new TradeReturnService.ReturnLine(line, Quantity.of("1")))));
    }

    private long purchaseReceipt(String quantity, String price) {
        String key = key("purchase");
        long doc = trade.documentService().createDraft(creator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplierId, warehouseId, null,
                        "退货测试入库",
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(doc, creator, key + "-submit");
        trade.documentService().approve(doc, approver, key + "-approve");
        trade.documentService().post(doc, creator, key + "-post");
        return doc;
    }

    private long salesOrder(String quantity, String price) {
        long order = trade.orderService().create(creator, new TradeOrderService.Create(false,
                customerId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of(quantity), UnitPrice.of(price), 0, "销售", null))),
                key("sale-order"));
        trade.orderService().submit(order, creator);
        trade.orderService().approve(order, approver, "同意");
        long line = trade.orders().lines(order).get(0).id();
        trade.fulfillmentService().ship(order, creator, DATE,
                List.of(new com.billing.trade.service.TradeOrderFulfillmentService.FulfillLine(
                        line, Quantity.of(quantity))), key("ship"));
        return order;
    }

    private long createReturn(boolean purchase, long source,
                              List<TradeReturnService.ReturnLine> lines) {
        return purchase
                ? trade.returnService().createPurchaseReturn(creator, source, DATE, "退货测试",
                        lines, key("pret"))
                : trade.returnService().createSaleReturn(creator, source, DATE, "退货测试",
                        lines, key("sret"));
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

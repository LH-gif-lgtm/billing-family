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
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradePayableRefundTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);

    @TempDir
    Path temp;
    private Database database;
    private TradeServices trade;
    private long operator;
    private long supplier;
    private long customer;
    private long warehouse;
    private long sku;
    private long unit;
    private long fund;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP1", "验收操作员", null);
        for (TradeModule module : List.of(TradeModule.PURCHASE, TradeModule.SALES,
                TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.MASTER_DATA)) {
            for (TradeOperation op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", null, unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = party("SUP001", "供应商", "SUPPLIER");
        customer = party("CUS001", "客户", "CUSTOMER");
        fund = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("采购过账生成唯一应付；付款部分/全额核销，超额/重复拒绝")
    void purchasePayableAndDisbursement() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", null, null);
        TradePayableRepository.Payable payable = trade.payables()
                .findPayableByDocument(purchase).orElseThrow();
        assertEquals(5_000, payable.originalAmountMinor());
        assertEquals(5_000, payable.balanceMinor());

        long disbursement = trade.payableService().recordDisbursement(operator, supplier, fund,
                TradeAmount.ofYuan("30.00"), DATE, key("pay"));
        trade.payableService().allocate(operator, disbursement, payable.id(),
                TradeAmount.ofYuan("30.00"), key("alloc1"));
        assertEquals(2_000, trade.payables().findPayable(payable.id()).orElseThrow().balanceMinor());
        assertEquals("PARTIAL", trade.payables().findPayable(payable.id()).orElseThrow().status());

        assertThrows(BusinessException.class, () -> trade.payableService().allocate(
                operator, disbursement, payable.id(), TradeAmount.ofYuan("1.00"), key("over")));
        long second = trade.payableService().recordDisbursement(operator, supplier, fund,
                TradeAmount.ofYuan("20.00"), DATE, key("pay2"));
        trade.payableService().allocate(operator, second, payable.id(),
                TradeAmount.ofYuan("20.00"), key("alloc2"));
        assertEquals("CLOSED",
                trade.payables().findPayable(payable.id()).orElseThrow().status());
        assertEquals(2_000, trade.payables().findDisbursement(second).orElseThrow().allocatedMinor());
    }

    @Test
    @DisplayName("采购退货冲减应付；已付款部分生成供应商退款义务（IN）")
    void purchaseReturnAdjustsPayable() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", null, null);
        long sourceLine = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN, supplier,
                "5.00", "3", purchase, sourceLine);
        TradePayableRepository.Payable after = trade.payables()
                .findPayableByDocument(purchase).orElseThrow();
        assertEquals(5_000, after.grossAmountMinor(), "退货不得覆盖原始应付金额");
        assertEquals(1_500, after.returnedMinor());
        assertEquals(3_500, after.originalAmountMinor());
        assertEquals(3_500, after.balanceMinor());

        long purchase2 = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "2", null, null);
        TradePayableRepository.Payable p2 = trade.payables()
                .findPayableByDocument(purchase2).orElseThrow();
        long disb = trade.payableService().recordDisbursement(operator, supplier, fund,
                TradeAmount.ofYuan("10.00"), DATE, key("paid"));
        trade.payableService().allocate(operator, disb, p2.id(),
                TradeAmount.ofYuan("10.00"), key("paid-alloc"));
        long line2 = trade.documents().find(purchase2).orElseThrow().lines().get(0).id();
        long ret = draft(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN,
                supplier, "5.00", "1", purchase2, line2, key("ret"));
        trade.documentService().submit(ret, operator, key("ret-submit"));
        trade.documentService().approve(ret, operator, key("ret-approve"));
        trade.documentService().post(ret, operator, key("ret-post"));

        TradePayableRepository.Payable reduced = trade.payables()
                .findPayableByDocument(purchase2).orElseThrow();
        assertEquals(1_000, reduced.grossAmountMinor(), "原始应付金额必须保留");
        assertEquals(500, reduced.returnedMinor(), "退货金额必须单独留痕");
        assertEquals(500, reduced.originalAmountMinor());
        assertEquals(0, reduced.balanceMinor());
        assertEquals("CLOSED", reduced.status());
        var supplierRefund = trade.refunds().findByReturnDocument(ret).orElseThrow();
        assertEquals("IN", supplierRefund.refundDirection());
        assertEquals("SUPPLIER", supplierRefund.refundType());
        assertEquals(500, supplierRefund.amountMinor(), "只应退多付的部分");
        assertEquals("PENDING", supplierRefund.status());
    }

    @Test
    @DisplayName("已收款销售退货生成退款义务；部分/全额退款、超额与重复拒绝")
    void paidSaleReturnCreatesRefundObligation() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "2", null, null);
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("20.00"), DATE, key("receipt"));
        trade.settlementService().allocate(operator, receipt, receivable,
                TradeAmount.ofYuan("20.00"), key("receipt-alloc"));
        long line = trade.documents().find(sale).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN, customer,
                "10.00", "1", sale, line);

        TradeSettlementRepository.Receivable ar = trade.settlements()
                .findReceivableByDocument(sale).orElseThrow();
        assertEquals(1_000, ar.originalAmountMinor());
        assertEquals(1_000, ar.receivedMinor());
        assertEquals(0, ar.balanceMinor());
        var refund = trade.refunds().findByReturnDocument(returned).orElseThrow();
        assertEquals(1_000, refund.amountMinor());
        assertEquals(0, refund.refundedMinor());

        trade.refundService().refund(refund.id(), operator, fund, TradeAmount.ofYuan("4.00"),
                key("refund1"));
        assertEquals(400, trade.refunds().find(refund.id()).orElseThrow().refundedMinor());
        assertEquals("PARTIAL", trade.refunds().find(refund.id()).orElseThrow().status());
        trade.refundService().refund(refund.id(), operator, fund, TradeAmount.ofYuan("6.00"),
                key("refund2"));
        assertEquals("POSTED", trade.refunds().find(refund.id()).orElseThrow().status());
        assertThrows(BusinessException.class, () -> trade.refundService().refund(
                refund.id(), operator, fund, TradeAmount.ofYuan("0.01"), key("refund-over")));
    }

    @Test
    @DisplayName("部分收款销售退货：不生成退款义务，只冲减应收")
    void partiallyPaidReturnAdjustsReceivableWithoutRefund() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "10", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "2", null, null);
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long receipt = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("10.00"), DATE, key("partial-receipt"));
        trade.settlementService().allocate(operator, receipt, receivable,
                TradeAmount.ofYuan("10.00"), key("partial-alloc"));
        long line = trade.documents().find(sale).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN, customer,
                "10.00", "1", sale, line);
        TradeSettlementRepository.Receivable ar = trade.settlements()
                .findReceivableByDocument(sale).orElseThrow();
        assertEquals(1_000, ar.originalAmountMinor());
        assertEquals(1_000, ar.receivedMinor());
        assertEquals(0, ar.balanceMinor());
        assertTrue(trade.refunds().findByReturnDocument(returned).isEmpty());
    }

    private long party(String code, String name, String role) {
        long id = trade.masterData().insertParty(new Party(0, code, name, null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(id, role);
        return id;
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, Long sourceDoc, Long sourceLine) {
        String k = key("flow");
        long id = draft(type, subtype, party, price, quantity, sourceDoc, sourceLine, k + "-create");
        trade.documentService().submit(id, operator, k + "-submit");
        trade.documentService().approve(id, operator, k + "-approve");
        trade.documentService().post(id, operator, k + "-post");
        return id;
    }

    private long draft(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                       String price, String quantity, Long sourceDoc, Long sourceLine,
                       String idempotencyKey) {
        return trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, warehouse,
                        sourceDoc, "P2-R 验收",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", sourceLine))),
                idempotencyKey);
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

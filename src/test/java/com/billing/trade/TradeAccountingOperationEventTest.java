package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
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

/** P3-A：无单据行业务必须独立生成会计事件，不能强塞进单据行事件表。 */
class TradeAccountingOperationEventTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);

    @TempDir
    Path temp;
    private Database database;
    private TradeServices trade;
    private long operator;
    private long supplier;
    private long customer;
    private long both;
    private long wh;
    private long sku;
    private long unit;
    private long cash;
    private long bank;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OPE1", "事件操作员", null);
        for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                TradeModule.SALES, TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.FUND)) {
            for (TradeOperation op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        wh = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓", null,
                null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", null, unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = party("SUP001", "供应商", "SUPPLIER");
        customer = party("CUS001", "客户", "CUSTOMER");
        both = party("BOTH01", "客户兼供应商", "CUSTOMER");
        trade.masterData().addPartyRole(both, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        bank = trade.masterData().insertFundAccount(new FundAccount(0, "BANK01", "银行",
                "BANK", "CNY", false, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("收款→核销→冲正：收款、核销、核销冲回、资金冲正四类事件齐全")
    void receiptAllocationAndReversalEmitEvents() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "1", key("op-stock"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("op-receipt"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "100.00", "1", key("op-sale"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("60.00"),
                key("op-alloc"));
        long allocation = trade.settlements().allocations(receipt).get(0).id();
        long reversal = trade.reversalService().reverseReceipt(operator, receipt, "事件测试",
                key("op-reverse"));

        var receiptEvents = trade.operationEventService().findBySource("PAYMENT", receipt);
        assertEquals(1, receiptEvents.size());
        assertEquals("FUND_RECEIPT", receiptEvents.get(0).eventType());
        assertEquals("IN", receiptEvents.get(0).direction());
        assertEquals(100_00, receiptEvents.get(0).amountMinor());

        var allocationEvents = trade.operationEventService().findBySource(
                "SETTLEMENT_ALLOCATION", allocation);
        assertEquals(2, allocationEvents.size());
        assertEquals("RECEIVABLE_ALLOCATION", allocationEvents.get(0).eventType());
        assertEquals("RECEIVABLE_ALLOCATION_REVERSAL", allocationEvents.get(1).eventType());
        assertEquals(allocationEvents.get(0).id(), allocationEvents.get(1).reversalOfEventId());

        var reversalEvents = trade.operationEventService().findBySource("REVERSAL", reversal);
        assertEquals(1, reversalEvents.size());
        assertEquals("FUND_REVERSAL_RECEIPT", reversalEvents.get(0).eventType());
        assertEquals("OUT", reversalEvents.get(0).direction());
        assertEquals(receiptEvents.get(0).id(), reversalEvents.get(0).reversalOfEventId());
        assertTrue(reversalEvents.get(0).payload().contains("\"reason\""));
    }

    @Test
    @DisplayName("付款→核销→冲正：付款、付款核销、核销冲回、资金冲正事件齐全")
    void disbursementAllocationAndReversalEmitEvents() {
        long purchase = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "100.00", "1", key("op-purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("op-disb"));
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("80.00"),
                key("op-pay-alloc"));
        long allocation = trade.payables().allocations(disb).get(0).id();
        long reversal = trade.reversalService().reverseDisbursement(operator, disb,
                "付款事件测试", key("op-pay-reverse"));

        var disbEvents = trade.operationEventService().findBySource("DISBURSEMENT", disb);
        assertEquals(1, disbEvents.size());
        assertEquals("FUND_DISBURSEMENT", disbEvents.get(0).eventType());
        assertEquals("OUT", disbEvents.get(0).direction());

        var allocationEvents = trade.operationEventService().findBySource(
                "PAYABLE_ALLOCATION", allocation);
        assertEquals(2, allocationEvents.size());
        assertEquals("PAYABLE_ALLOCATION_REVERSAL", allocationEvents.get(1).eventType());
        assertEquals(allocationEvents.get(0).id(), allocationEvents.get(1).reversalOfEventId());

        var reversalEvents = trade.operationEventService().findBySource("REVERSAL", reversal);
        assertEquals("FUND_REVERSAL_DISBURSEMENT", reversalEvents.get(0).eventType());
        assertEquals("IN", reversalEvents.get(0).direction());
        assertEquals(disbEvents.get(0).id(), reversalEvents.get(0).reversalOfEventId());
    }

    @Test
    @DisplayName("退款、抵销、内部转账各自生成独立事件，不进入单据行事件")
    void refundOffsetAndTransferEmitDistinctEvents() {
        long purchase = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "100.00", "1", key("ev-purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("ev-pay"));
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("100.00"),
                key("ev-alloc"));
        long line = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN,
                supplier, "50.00", "1", key("ev-return"), purchase, line);
        var refund = trade.refunds().findByReturnDocument(returned).orElseThrow();
        trade.refundService().refund(refund.id(), operator, cash, TradeAmount.ofYuan("50.00"),
                key("ev-refund"));
        long refundLedgerId = findRefundLedgerId(refund.id());
        var refundEvents = trade.operationEventService().findBySource("REFUND_LEDGER",
                refundLedgerId);
        assertEquals(1, refundEvents.size());
        assertEquals("REFUND_EXECUTED", refundEvents.get(0).eventType());
        assertEquals("IN", refundEvents.get(0).direction());

        long bothPurchase = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, both, "10.00", "1", key("ev-both-purchase"));
        long bothAp = trade.payables().findPayableByDocument(bothPurchase).orElseThrow().id();
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, both,
                "100.00", "1", key("ev-sale"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long offset = trade.offsetService().offset(operator, ar, bothAp,
                TradeAmount.ofYuan("1.00"), key("ev-offset"));
        var offsetEvents = trade.operationEventService().findBySource("OFFSET", offset);
        assertEquals("AR_AP_OFFSET", offsetEvents.get(0).eventType());

        long transfer = trade.fundTransferService().transfer(operator, cash, bank,
                TradeAmount.ofYuan("10.00"), DATE, key("ev-transfer"));
        var transferEvents = trade.operationEventService().findBySource("FUND_TRANSFER", transfer);
        assertEquals("INTERNAL_FUND_TRANSFER", transferEvents.get(0).eventType());
        assertEquals(1, transferEvents.size());
    }

    @Test
    @DisplayName("同键重放不重复生成非单据事件")
    void replayDoesNotDuplicateOperationEvents() {
        String k = key("dup");
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("10.00"), DATE, k);
        trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("10.00"), DATE, k);
        assertEquals(1, trade.operationEventService().findBySource("PAYMENT", receipt).size());

        String transferKey = key("dup-transfer");
        long transfer = trade.fundTransferService().transfer(operator, cash, bank,
                TradeAmount.ofYuan("5.00"), DATE, transferKey);
        trade.fundTransferService().transfer(operator, cash, bank,
                TradeAmount.ofYuan("5.00"), DATE, transferKey);
        assertEquals(1, trade.operationEventService().findBySource("FUND_TRANSFER", transfer)
                .size());
    }

    // ============================ helpers ============================

    private long findRefundLedgerId(long refundId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT id FROM biz_refund_fund_ledger WHERE refund_id=? ORDER BY id DESC LIMIT 1")) {
            ps.setLong(1, refundId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, String key) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh, null, "P3A",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
        return id;
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, String key, long sourceDoc, long sourceLine) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh, sourceDoc, "P3A",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", sourceLine))),
                key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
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

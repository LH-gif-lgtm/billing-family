package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.trade.security.TradeAccessDeniedException;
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
import com.billing.trade.repository.TradeFundTransferRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeFundTransferService;
import com.billing.trade.service.TradeOffsetService;
import com.billing.trade.service.TradeReversalService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeF2Test {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);
    private static final LocalDate CLOSED_DATE = LocalDate.of(2026, 10, 15);

    @TempDir
    Path temp;
    private Database database;
    private TradeServices trade;
    private TradeOffsetService offsets;
    private TradeFundTransferService fundTransfers;
    private TradeReversalService reversals;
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
        operator = trade.operators().insert("OP1", "验收操作员", null);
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
        offsets = trade.offsetService();
        fundTransfers = trade.fundTransferService();
        reversals = trade.reversalService();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ============================ F2-A 预收预付 ============================

    @Test
    @DisplayName("预收款先收后销，后续分配；不重复确认收入")
    void prepaymentAllocatesToFutureSale() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "10", key("pre-stock"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("30.00"), DATE, key("pre"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "2", key("sale"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("20.00"),
                key("pre-alloc"));
        assertEquals("CLOSED", trade.settlements().findReceivable(ar).orElseThrow().status());
        assertEquals(1_000, trade.settlements().findPayment(receipt).orElseThrow().amountMinor()
                - trade.settlements().findPayment(receipt).orElseThrow().allocatedMinor());
    }

    @Test
    @DisplayName("预付款先付后采，后续分配；不重复确认费用")
    void prepaymentAllocatesToFuturePurchase() {
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("30.00"), DATE, key("prepay"));
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "2", key("purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("10.00"),
                key("prepay-alloc"));
        assertEquals("CLOSED", trade.payables().findPayable(ap).orElseThrow().status());
        assertEquals(2_000, trade.payables().findDisbursement(disb).orElseThrow().amountMinor()
                - trade.payables().findDisbursement(disb).orElseThrow().allocatedMinor());
    }

    // ============================ F2-B 供应商退款 / 原额留痕 ============================

    @Test
    @DisplayName("已付款采购退货生成供应商退款（IN），退款不记经营收入")
    void supplierRefundForPaidPurchaseReturn() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "2", key("paid-purchase"));
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("10.00"), DATE, key("paid-disb"));
        trade.payableService().allocate(operator, disb, payable, TradeAmount.ofYuan("10.00"),
                key("paid-alloc"));
        long line = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN,
                supplier, "5.00", "1", key("paid-return"), purchase, line);
        var refund = trade.refunds().findByReturnDocument(returned).orElseThrow();
        assertEquals("IN", refund.refundDirection());
        assertEquals("SUPPLIER", refund.refundType());
        assertEquals(500, refund.amountMinor());
        trade.refundService().refund(refund.id(), operator, cash, TradeAmount.ofYuan("5.00"),
                key("supplier-refund"));
        assertEquals("POSTED", trade.refunds().find(refund.id()).orElseThrow().status());
        assertEquals(1_000, trade.payables().findPayableByDocument(purchase).orElseThrow()
                .grossAmountMinor(), "原始应付金额不得被退货覆盖");
    }

    @Test
    @DisplayName("销售退货保留 gross/returned 原额轨迹，不覆盖原始应收")
    void saleReturnPreservesGrossReceivable() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "2", key("gross-stock"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "50.00", "2", key("gross-sale"));
        long saleLine = trade.documents().find(sale).orElseThrow().lines().get(0).id();
        post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN, customer,
                "50.00", "1", key("gross-return"), sale, saleLine);
        TradeSettlementRepository.Receivable ar = trade.settlements()
                .findReceivableByDocument(sale).orElseThrow();
        assertEquals(10_000, ar.grossAmountMinor(), "退货不得覆盖原始应收账款");
        assertEquals(5_000, ar.returnedMinor(), "退货金额必须单独累计");
        assertEquals(5_000, ar.originalAmountMinor());
        assertEquals(5_000, ar.balanceMinor());
    }

    @Test
    @DisplayName("采购退货撤销：取消未执行的供应商退款，恢复应付原额、已付与退货轨迹")
    void voidPurchaseReturnCancelsPendingSupplierRefund() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "100.00", "1", key("void-return-purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("void-return-pay"));
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("100.00"),
                key("void-return-alloc"));
        long line = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN,
                supplier, "50.00", "1", key("void-return-return"), purchase, line);
        var refund = trade.refunds().findByReturnDocument(returned).orElseThrow();
        assertEquals("PENDING", refund.status());

        trade.documentService().voidPosted(returned, operator, "退货取消",
                key("void-return-void"));

        var after = trade.payables().findPayableByDocument(purchase).orElseThrow();
        assertEquals(10_000, after.grossAmountMinor());
        assertEquals(10_000, after.originalAmountMinor());
        assertEquals(10_000, after.paidMinor());
        assertEquals(0, after.returnedMinor());
        assertEquals(0, after.balanceMinor());
        assertEquals("CLOSED", after.status());
        assertEquals("CANCELLED", trade.refunds().find(refund.id()).orElseThrow().status());
    }

    @Test
    @DisplayName("供应商退款已执行时禁止撤销退货，依赖单据不被悬空")
    void executedSupplierRefundBlocksReturnVoid() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "100.00", "1", key("block-void-purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("block-void-pay"));
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("100.00"),
                key("block-void-alloc"));
        long line = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN,
                supplier, "50.00", "1", key("block-void-return"), purchase, line);
        var refund = trade.refunds().findByReturnDocument(returned).orElseThrow();
        trade.refundService().refund(refund.id(), operator, cash, TradeAmount.ofYuan("50.00"),
                key("block-void-refund"));

        assertThrows(BusinessException.class, () -> trade.documentService().voidPosted(
                returned, operator, "不应允许", key("block-void")));
        assertEquals("POSTED", trade.documents().find(returned).orElseThrow().status().name());
        assertEquals("POSTED", trade.refunds().find(refund.id()).orElseThrow().status());
        assertEquals(5_000, trade.payables().findPayableByDocument(purchase).orElseThrow()
                .originalAmountMinor());
    }

    @Test
    @DisplayName("已执行供应商退款可冲正，随后退货撤销恢复应付；原退款流水保留")
    void supplierRefundReversalUnblocksReturnVoid() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "100.00", "1", key("refund-rev-purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("refund-rev-pay"));
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("100.00"),
                key("refund-rev-alloc"));
        long line = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long returned = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RETURN,
                supplier, "50.00", "1", key("refund-rev-return"), purchase, line);
        var refund = trade.refunds().findByReturnDocument(returned).orElseThrow();
        trade.refundService().refund(refund.id(), operator, cash, TradeAmount.ofYuan("50.00"),
                key("refund-rev-execute"));
        assertEquals("POSTED", trade.refunds().find(refund.id()).orElseThrow().status());

        String k = key("refund-rev-reverse");
        long reversal = reversals.reverseRefund(operator, refund.id(), "退款账户错误", k);
        long replay = reversals.reverseRefund(operator, refund.id(), "退款账户错误", k);
        assertEquals(reversal, replay);
        assertEquals("PENDING", trade.refunds().find(refund.id()).orElseThrow().status());
        assertEquals(0, trade.refunds().find(refund.id()).orElseThrow().refundedMinor());
        assertEquals(-5_000, reversalLedgerNet(cash));
        assertEquals(1, refundLedgerCount(), "原退款资金流水不得删除");
        assertThrows(BusinessException.class, () -> reversals.reverseRefund(operator, refund.id(),
                "退款账户错误", key("refund-rev-other")));

        trade.documentService().voidPosted(returned, operator, "退款已冲正，取消退货",
                key("refund-rev-void"));
        var after = trade.payables().findPayableByDocument(purchase).orElseThrow();
        assertEquals(10_000, after.grossAmountMinor());
        assertEquals(10_000, after.originalAmountMinor());
        assertEquals(10_000, after.paidMinor());
        assertEquals(0, after.returnedMinor());
        assertEquals(0, after.balanceMinor());
        assertEquals("CANCELLED", trade.refunds().find(refund.id()).orElseThrow().status());
    }

    // ============================ F2-D 应收应付抵销 ============================

    @Test
    @DisplayName("同一主体应收应付人工抵销；不产生资金流水，双侧余额减少")
    void offsetReducesBothSidesWithoutFundLedger() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                both, "5.00", "2", key("both-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, both,
                "10.00", "1", key("both-sale"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long id = offsets.offset(operator, ar, ap, TradeAmount.ofYuan("5.00"), key("offset"));
        assertTrue(id > 0);
        var arAfter = trade.settlements().findReceivable(ar).orElseThrow();
        var apAfter = trade.payables().findPayable(ap).orElseThrow();
        assertEquals(1_000, arAfter.grossAmountMinor());
        assertEquals(500, arAfter.offsetMinor());
        assertEquals(500, arAfter.balanceMinor());
        assertEquals(1_000, apAfter.grossAmountMinor());
        assertEquals(500, apAfter.offsetMinor());
        assertEquals(500, apAfter.balanceMinor());
        assertEquals(0, fundNet(cash), "抵销不能产生资金流水");
    }

    @Test
    @DisplayName("抵销拒绝跨主体、超余额与重复不同键")
    void offsetRejectsInvalidRequests() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                both, "5.00", "2", key("off-bad-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "1", key("off-bad-sale"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        assertThrows(BusinessException.class, () -> offsets.offset(operator, ar, ap,
                TradeAmount.ofYuan("1.00"), key("off-cross-party")));

        long saleSame = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, both,
                "10.00", "1", key("off-same-sale"));
        long arSame = trade.settlements().findReceivableByDocument(saleSame).orElseThrow().id();
        assertThrows(BusinessException.class, () -> offsets.offset(operator, arSame, ap,
                TradeAmount.ofYuan("11.00"), key("off-over")));
        offsets.offset(operator, arSame, ap, TradeAmount.ofYuan("5.00"), key("off-ok"));
        assertThrows(BusinessException.class, () -> offsets.offset(operator, arSame, ap,
                TradeAmount.ofYuan("1.00"), key("off-duplicate")));
        assertThrows(BusinessException.class, () -> offsets.offset(operator, arSame, ap,
                TradeAmount.ZERO, key("off-zero")));
    }

    @Test
    @DisplayName("抵销幂等、权限与关账拒绝")
    void offsetIdempotencyPermissionAndClosedPeriod() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                both, "5.00", "2", key("off-idem-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, both,
                "10.00", "1", key("off-idem-sale"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        String k = key("off-idem");
        long first = offsets.offset(operator, ar, ap, TradeAmount.ofYuan("1.00"), k);
        long replay = offsets.offset(operator, ar, ap, TradeAmount.ofYuan("1.00"), k);
        assertEquals(first, replay);
        assertEquals(100, trade.settlements().findReceivable(ar).orElseThrow().offsetMinor());

        long denied = trade.operators().insert("OP2", "无权限", null);
        assertThrows(TradeAccessDeniedException.class, () -> offsets.offset(denied, ar, ap,
                TradeAmount.ofYuan("1.00"), key("off-denied")));

        long purchase2 = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                both, "5.00", "1", key("off-closed-purchase"));
        long sale2 = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, both,
                "10.00", "1", key("off-closed-sale"));
        long ap2 = trade.payables().findPayableByDocument(purchase2).orElseThrow().id();
        long ar2 = trade.settlements().findReceivableByDocument(sale2).orElseThrow().id();
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "CLOSED"));
        assertThrows(BusinessException.class, () -> offsets.offset(operator, ar2, ap2,
                TradeAmount.ofYuan("1.00"), key("off-closed")));
    }

    // ============================ F2-E 内部转账 ============================

    @Test
    @DisplayName("商贸内部转账：转出/转入等额，同一关联，金额守恒")
    void internalTransferConservesAmount() {
        TradeFundTransferRepository repo = new TradeFundTransferRepository(database.connections());
        fundTransfers.transfer(operator, cash, bank, TradeAmount.ofYuan("30.00"), DATE,
                key("fund-transfer"));
        assertEquals(-3_000, repo.netForAccount(cash));
        assertEquals(3_000, repo.netForAccount(bank));
        assertEquals(0, repo.netForAccount(cash) + repo.netForAccount(bank));
    }

    @Test
    @DisplayName("内部转账：同账户/非正金额/关账/权限拒绝，幂等键重放同一笔")
    void internalTransferValidationAndIdempotency() {
        String k = key("ft-idem");
        long first = fundTransfers.transfer(operator, cash, bank, TradeAmount.ofYuan("10.00"),
                DATE, k);
        long replay = fundTransfers.transfer(operator, cash, bank, TradeAmount.ofYuan("10.00"),
                DATE, k);
        assertEquals(first, replay);
        assertThrows(BusinessException.class, () -> fundTransfers.transfer(operator, cash, cash,
                TradeAmount.ofYuan("10.00"), DATE, key("ft-same")));
        assertThrows(BusinessException.class, () -> fundTransfers.transfer(operator, cash, bank,
                TradeAmount.ZERO, DATE, key("ft-zero")));
        assertThrows(BusinessException.class, () -> fundTransfers.transfer(operator, cash, bank,
                TradeAmount.ofYuan("10.00"), CLOSED_DATE, key("ft-closed")));
        long denied = trade.operators().insert("OP3", "无权限", null);
        assertThrows(TradeAccessDeniedException.class, () -> fundTransfers.transfer(denied, cash, bank,
                TradeAmount.ofYuan("10.00"), DATE, key("ft-denied")));
    }

    // ============================ F2-C 收付款冲正 ============================

    @Test
    @DisplayName("未分配收款/付款冲正：原流水保留，状态 VOID，方向相反")
    void unallocatedFundReversal() {
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("30.00"), DATE, key("rev-receipt"));
        long reversal = reversals.reverseReceipt(operator, receipt, "收款错误",
                key("rev-receipt-run"));
        assertTrue(reversal > 0);
        assertEquals("VOID", trade.settlements().findPayment(receipt).orElseThrow().status());
        assertEquals(-3_000, reversalLedgerNet(cash));

        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("20.00"), DATE, key("rev-disb"));
        reversals.reverseDisbursement(operator, disb, "付款错误", key("rev-disb-run"));
        assertEquals("VOID", trade.payables().findDisbursement(disb).orElseThrow().status());
        assertEquals(-1_000, reversalLedgerNet(cash));
    }

    @Test
    @DisplayName("部分核销收款冲正：分配只追加冲回额，应收恢复到未收状态")
    void partiallyAllocatedReceiptReversalRestoresReceivable() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "1", key("part-stock"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("part-receipt"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "100.00", "1", key("part-sale"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("40.00"),
                key("part-alloc"));
        assertEquals(4_000, trade.settlements().findReceivable(ar).orElseThrow().receivedMinor());

        reversals.reverseReceipt(operator, receipt, "预收错账", key("part-reverse"));

        var payment = trade.settlements().findPayment(receipt).orElseThrow();
        assertEquals("VOID", payment.status());
        assertEquals(0, payment.allocatedMinor());
        var after = trade.settlements().findReceivable(ar).orElseThrow();
        assertEquals(0, after.receivedMinor());
        assertEquals(10_000, after.balanceMinor());
        assertEquals("OPEN", after.status());
        var allocation = trade.settlements().allocations(receipt).get(0);
        assertEquals(4_000, allocation.reversedMinor());
        assertEquals(-10_000, reversalLedgerNet(cash));
    }

    @Test
    @DisplayName("全额核销收款冲正：已关闭应收恢复 OPEN，不删除原分配")
    void fullyAllocatedReceiptReversalRestoresReceivable() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "1", key("full-stock"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("full-receipt"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "100.00", "1", key("full-sale"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("100.00"),
                key("full-alloc"));
        assertEquals("CLOSED", trade.settlements().findReceivable(ar).orElseThrow().status());

        reversals.reverseReceipt(operator, receipt, "整笔收入冲正", key("full-reverse"));

        var after = trade.settlements().findReceivable(ar).orElseThrow();
        assertEquals("OPEN", after.status());
        assertEquals(0, after.receivedMinor());
        assertEquals(10_000, after.balanceMinor());
        assertEquals("VOID", trade.settlements().findPayment(receipt).orElseThrow().status());
        assertEquals(1, trade.settlements().allocations(receipt).size(), "历史分配行不得删除");
        assertEquals(10_000,
                trade.settlements().allocations(receipt).get(0).reversedMinor());
    }

    @Test
    @DisplayName("已核销付款冲正：应付已付额恢复，分配保留冲回轨迹")
    void allocatedDisbursementReversalRestoresPayable() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "100.00", "1", key("disb-purchase"));
        long ap = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        long disb = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("disb-pay"));
        trade.payableService().allocate(operator, disb, ap, TradeAmount.ofYuan("60.00"),
                key("disb-part-alloc"));
        assertEquals(6_000, trade.payables().findPayable(ap).orElseThrow().paidMinor());

        reversals.reverseDisbursement(operator, disb, "付款错账", key("disb-reverse"));

        var after = trade.payables().findPayable(ap).orElseThrow();
        assertEquals(0, after.paidMinor());
        assertEquals(10_000, after.balanceMinor());
        assertEquals("OPEN", after.status());
        assertEquals("VOID", trade.payables().findDisbursement(disb).orElseThrow().status());
        assertEquals(6_000,
                trade.payables().allocations(disb).get(0).reversedMinor());
        assertEquals(10_000, reversalLedgerNet(cash));
    }

    @Test
    @DisplayName("冲正幂等：同键重放同一笔，异键拒绝重复；权限不足拒绝")
    void reversalIdempotentAndDuplicateRejected() {
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("10.00"), DATE, key("rev-idem-receipt"));
        String k = key("rev-idem");
        long first = reversals.reverseReceipt(operator, receipt, "重复测试", k);
        long replay = reversals.reverseReceipt(operator, receipt, "重复测试", k);
        assertEquals(first, replay);
        assertThrows(BusinessException.class, () -> reversals.reverseReceipt(operator, receipt,
                "重复测试", key("rev-idem-other")));
        assertEquals(1, countReversals());

        long otherReceipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("10.00"), DATE, key("rev-denied-receipt"));
        long denied = trade.operators().insert("OP4", "无权限", null);
        assertThrows(TradeAccessDeniedException.class, () -> reversals.reverseReceipt(denied,
                otherReceipt, "权限", key("rev-denied")));
        assertEquals("OPEN", trade.settlements().findPayment(otherReceipt).orElseThrow().status());
    }

    @Test
    @DisplayName("跨期冲正拒绝：原收款日期所在期间已关闭")
    void reversalRejectsClosedPeriod() {
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("10.00"), CLOSED_DATE, key("rev-closed-receipt"));
        assertThrows(BusinessException.class, () -> reversals.reverseReceipt(operator, receipt,
                "跨期", key("rev-closed")));
        assertEquals("OPEN", trade.settlements().findPayment(receipt).orElseThrow().status());
        assertEquals(0, countReversals());
    }

    @Test
    @DisplayName("部分分配冲正失败时整笔回滚；修复后可重试，不留半截状态")
    void reversalFailureRollsBackAllAllocations() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "2", key("fault-stock"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("100.00"), DATE, key("fault-receipt"));
        long firstSale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "50.00", "1", key("fault-sale1"));
        long secondSale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "50.00", "1", key("fault-sale2"));
        long firstAr = trade.settlements().findReceivableByDocument(firstSale).orElseThrow().id();
        long secondAr = trade.settlements().findReceivableByDocument(secondSale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, firstAr,
                TradeAmount.ofYuan("50.00"), key("fault-alloc1"));
        trade.settlementService().allocate(operator, receipt, secondAr,
                TradeAmount.ofYuan("50.00"), key("fault-alloc2"));
        var allocations = trade.settlements().allocations(receipt);
        assertEquals(2, allocations.size());
        setAllocationReversed(allocations.get(1).id(), 5_000);

        String k = key("fault-reverse");
        assertThrows(BusinessException.class, () -> reversals.reverseReceipt(operator, receipt,
                "故障注入", k));

        assertEquals(0, trade.settlements().allocations(receipt).get(0).reversedMinor(),
                "第一笔分配的冲回必须随事务回滚");
        assertEquals(5_000, trade.settlements().findReceivable(firstAr).orElseThrow()
                .receivedMinor(), "应收恢复也必须回滚");
        assertEquals("ALLOCATED", trade.settlements().findPayment(receipt).orElseThrow().status());
        assertEquals(0, countReversals());

        setAllocationReversed(allocations.get(1).id(), 0);
        reversals.reverseReceipt(operator, receipt, "故障修复后重试", k);
        assertEquals("VOID", trade.settlements().findPayment(receipt).orElseThrow().status());
        assertEquals(10_000, trade.settlements().allocations(receipt).get(0).reversedMinor()
                + trade.settlements().allocations(receipt).get(1).reversedMinor());
        assertEquals("OPEN", trade.settlements().findReceivable(firstAr).orElseThrow().status());
        assertEquals("OPEN", trade.settlements().findReceivable(secondAr).orElseThrow().status());
    }

    // ============================ helpers ============================

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, String key) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh, null, "F2",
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
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh, sourceDoc, "F2",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", sourceLine))),
                key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
        return id;
    }

    private long fundNet(long accountId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(amount_minor),0) FROM biz_fund_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, accountId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long reversalLedgerNet(long accountId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) FROM biz_fund_reversal_ledger WHERE fund_account_id=?")) {
            ps.setLong(1, accountId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long countReversals() {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_fund_reversal");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long refundLedgerCount() {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_refund_fund_ledger");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private void setAllocationReversed(long allocationId, long amountMinor) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "UPDATE biz_settlement_allocation SET reversed_minor=? WHERE id=?")) {
            ps.setLong(1, amountMinor);
            ps.setLong(2, allocationId);
            ps.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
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

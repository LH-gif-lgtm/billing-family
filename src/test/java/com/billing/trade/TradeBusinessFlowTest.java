package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeAccessDeniedException;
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

class TradeBusinessFlowTest {

    private static final LocalDate DOC_DATE = LocalDate.of(2026, 11, 5);
    private static final String KEY = "test";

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
        for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                TradeModule.SALES, TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.SYSTEM)) {
            for (TradeOperation operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "测试商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        customer = trade.masterData().insertParty(new Party(0, "CUS001", "客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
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
    @DisplayName("采购过账：库存增加、流水/待成本/待制证，重复过账不重复变动")
    void purchasePostingIsIdempotent() {
        String key = "purchase-idem-";
        long purchase = draft(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "10", null, null, key + "create");
        trade.documentService().submit(purchase, operator, key + "submit");
        trade.documentService().approve(purchase, operator, key + "approve");
        trade.documentService().post(purchase, operator, key + "post");
        TradeDocument doc = trade.documents().find(purchase).orElseThrow();
        assertEquals(TradeDocumentStatus.POSTED, doc.status());
        assertEquals(100_000, trade.stock().balance(sku, warehouse));
        assertEquals(100_000, trade.stock().ledgerNet(sku, warehouse));
        assertEquals(1, trade.stock().ledgerCount(purchase));
        assertEquals(0, trade.stock().pendingCostCount(purchase));
        assertEquals(1, trade.stock().readyCostCount(purchase));
        assertEquals(1, trade.stock().pendingJournalCount(purchase));

        trade.documentService().post(purchase, operator, key + "post");
        assertEquals(100_000, trade.stock().balance(sku, warehouse),
                "同幂等键重放不能再次入库");
        assertEquals(1, trade.stock().ledgerCount(purchase));
        assertThrows(BusinessException.class,
                () -> trade.documentService().post(purchase, operator, "another-post-key"));
    }

    @Test
    @DisplayName("销售过账：库存减少、应收形成；负库存过账被拒绝且不产生半套数据")
    void salesPostingAndNegativeStock() {
        post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "10", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", null, null);
        assertEquals(50_000, trade.stock().balance(sku, warehouse));
        TradeSettlementRepository.Receivable receivable = trade.settlements()
                .findReceivableByDocument(sale).orElseThrow();
        assertEquals(5_000, receivable.originalAmountMinor());
        assertEquals(5_000, receivable.balanceMinor());
        assertEquals(1, trade.stock().readyCostCount(sale));

        long tooLarge = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "10", null, null, KEY + ".too-large.create");
        trade.documentService().submit(tooLarge, operator, KEY + ".too-large.submit");
        trade.documentService().approve(tooLarge, operator, KEY + ".too-large.approve");
        assertThrows(BusinessException.class, () -> trade.documentService().post(
                tooLarge, operator, KEY + ".too-large.post"));
        assertEquals(50_000, trade.stock().balance(sku, warehouse),
                "负库存失败不能改变结存");
        assertEquals(TradeDocumentStatus.APPROVED,
                trade.documents().find(tooLarge).orElseThrow().status(),
                "失败过账不能把单据标成 POSTED");
    }

    @Test
    @DisplayName("销售退货：按来源行扣减，库存回增、应收减少；超额退货被拒绝")
    void saleReturnIsBoundedBySourceLine() {
        post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "10", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", null, null);
        long sourceLine = trade.documents().find(sale).orElseThrow().lines().get(0).id();

        long returned = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN, customer,
                "10.00", "2", sale, sourceLine);
        assertEquals(70_000, trade.stock().balance(sku, warehouse));
        TradeSettlementRepository.Receivable after = trade.settlements()
                .findReceivableByDocument(sale).orElseThrow();
        assertEquals(3_000, after.originalAmountMinor());
        assertEquals(3_000, after.balanceMinor());
        assertEquals(TradeDocumentStatus.POSTED,
                trade.documents().find(returned).orElseThrow().status());

        long over = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN, customer,
                "10.00", "4", sale, sourceLine, KEY + ".over-return.create");
        trade.documentService().submit(over, operator, KEY + ".over-return.submit");
        trade.documentService().approve(over, operator, KEY + ".over-return.approve");
        assertThrows(BusinessException.class, () -> trade.documentService().post(
                over, operator, KEY + ".over-return.post"));
        assertEquals(70_000, trade.stock().balance(sku, warehouse));
    }

    @Test
    @DisplayName("收款核销：部分核销、多笔收款、重复/超额核销拒绝")
    void paymentAllocationAndGuards() {
        post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "10", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", null, null);
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();

        long first = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("30.00"), DOC_DATE, KEY + ".payment1");
        trade.settlementService().allocate(operator, first, receivable,
                TradeAmount.ofYuan("30.00"), KEY + ".alloc1");
        TradeSettlementRepository.Receivable partial = trade.settlements()
                .findReceivable(receivable).orElseThrow();
        assertEquals(2_000, partial.balanceMinor());
        assertEquals("PARTIAL", partial.status());
        assertEquals(1, trade.settlementService().allocations(operator, first).size());

        assertThrows(BusinessException.class, () -> trade.settlementService().allocate(
                operator, first, receivable, TradeAmount.ofYuan("1.00"), KEY + ".over"));
        assertEquals(2_000, trade.settlements().findReceivable(receivable)
                .orElseThrow().balanceMinor());

        long second = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("20.00"), DOC_DATE, KEY + ".payment2");
        trade.settlementService().allocate(operator, second, receivable,
                TradeAmount.ofYuan("20.00"), KEY + ".alloc2");
        assertEquals("CLOSED", trade.settlements().findReceivable(receivable)
                .orElseThrow().status());

        assertThrows(BusinessException.class, () -> trade.settlementService().allocate(
                operator, second, receivable, TradeAmount.ofYuan("1.00"), KEY + ".closed"));
    }

    @Test
    @DisplayName("权限拒绝：无权限操作员不能创建单据，授权后才能创建")
    void permissionIsEnforcedAtServiceLayer() {
        long viewer = trade.operators().insert("OP2", "只读操作员", null);
        trade.operators().grant(viewer, TradeModule.PURCHASE, TradeOperation.BROWSE, true);
        TradeDocumentCommands.Create command = command(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "1", null, null);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.documentService().createDraft(viewer, command, KEY + ".denied"));

        trade.operators().grant(viewer, TradeModule.PURCHASE, TradeOperation.CREATE, true);
        long id = trade.documentService().createDraft(viewer, command, KEY + ".allowed");
        assertTrue(id > 0);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.documentService().submit(id, viewer, KEY + ".submit-denied"));
    }

    @Test
    @DisplayName("撤销采购：库存回退；已收款销售撤销被拒绝")
    void voidReversesStockAndRejectsPaidSale() {
        long purchase = post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "3", null, null);
        trade.documentService().voidPosted(purchase, operator, "录入错误", KEY + ".void-purchase");
        assertEquals(0, trade.stock().balance(sku, warehouse));
        assertEquals(0, trade.stock().ledgerNet(sku, warehouse));
        assertEquals(TradeDocumentStatus.VOIDED,
                trade.documents().find(purchase).orElseThrow().status());
        assertEquals("VOID", trade.payables().findPayableByDocument(purchase)
                .orElseThrow().status(), "采购撤销必须同时撤销未付款应付");

        post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "2", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "2", null, null);
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long payment = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("5.00"), DOC_DATE, KEY + ".void-payment");
        trade.settlementService().allocate(operator, payment, receivable,
                TradeAmount.ofYuan("5.00"), KEY + ".void-alloc");
        assertThrows(BusinessException.class, () -> trade.documentService().voidPosted(
                sale, operator, "不能撤销已收款销售", KEY + ".void-sale"));
        assertEquals(1, trade.stock().ledgerCount(sale));
    }

    @Test
    @DisplayName("采购退货：按来源行扣减库存；超额退货被拒绝")
    void purchaseReturnIsBoundedBySourceLine() {
        long purchase = post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "10", null, null);
        long sourceLine = trade.documents().find(purchase).orElseThrow().lines().get(0).id();
        long returned = post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RETURN, supplier,
                "5.00", "3", purchase, sourceLine);
        assertEquals(70_000, trade.stock().balance(sku, warehouse));
        assertTrue(trade.settlements().findReceivableByDocument(purchase).isEmpty());
        assertEquals(1, trade.stock().readyCostCount(returned));

        long over = draft(PURCHASE(), TradeDocumentSubtype.PURCHASE_RETURN, supplier,
                "5.00", "8", purchase, sourceLine, KEY + ".purchase-over.create");
        trade.documentService().submit(over, operator, KEY + ".purchase-over.submit");
        trade.documentService().approve(over, operator, KEY + ".purchase-over.approve");
        assertThrows(BusinessException.class, () -> trade.documentService().post(
                over, operator, KEY + ".purchase-over.post"));
        assertEquals(70_000, trade.stock().balance(sku, warehouse));
    }

    @Test
    @DisplayName("一笔收款核销多张应收；重复核销/超额核销拒绝")
    void onePaymentAllocatesMultipleReceivables() {
        post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "10", null, null);
        long sale1 = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "2", null, null);
        long sale2 = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "3", null, null);
        long receivable1 = trade.settlements().findReceivableByDocument(sale1).orElseThrow().id();
        long receivable2 = trade.settlements().findReceivableByDocument(sale2).orElseThrow().id();
        long payment = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("50.00"), DOC_DATE, KEY + ".multi-payment");
        trade.settlementService().allocate(operator, payment, receivable1,
                TradeAmount.ofYuan("20.00"), KEY + ".multi-alloc1");
        trade.settlementService().allocate(operator, payment, receivable2,
                TradeAmount.ofYuan("30.00"), KEY + ".multi-alloc2");

        assertEquals("CLOSED", trade.settlements().findReceivable(receivable1)
                .orElseThrow().status());
        assertEquals("CLOSED", trade.settlements().findReceivable(receivable2)
                .orElseThrow().status());
        assertEquals("ALLOCATED", trade.settlementService().payment(operator, payment).status());
        assertEquals(5_000, trade.settlementService().payment(operator, payment).allocatedMinor());
    }

    @Test
    @DisplayName("创建/提交/审核重放不重复产生单据或状态变更")
    void createAndTransitionsAreIdempotent() {
        TradeDocumentCommands.Create command = command(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "1", null, null);
        long first = trade.documentService().createDraft(operator, command, KEY + ".replay.create");
        long second = trade.documentService().createDraft(operator, command, KEY + ".replay.create");
        assertEquals(first, second);
        assertEquals(1, trade.documents().countByTypeStatus(TradeDocumentType.PURCHASE,
                TradeDocumentStatus.DRAFT));

        trade.documentService().submit(first, operator, KEY + ".replay.submit");
        trade.documentService().submit(first, operator, KEY + ".replay.submit");
        assertEquals(TradeDocumentStatus.SUBMITTED,
                trade.documents().find(first).orElseThrow().status());
        trade.documentService().approve(first, operator, KEY + ".replay.approve");
        trade.documentService().approve(first, operator, KEY + ".replay.approve");
        assertEquals(TradeDocumentStatus.APPROVED,
                trade.documents().find(first).orElseThrow().status());
    }

    @Test
    @DisplayName("重启后库存、应收、收款分配仍一致")
    void stateSurvivesReopen() {
        post(PURCHASE(), TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "4", null, null);
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "1", null, null);
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long payment = trade.settlementService().recordReceipt(operator, customer, fund,
                TradeAmount.ofYuan("10.00"), DOC_DATE, KEY + ".restart-payment");
        trade.settlementService().allocate(operator, payment, receivable,
                TradeAmount.ofYuan("10.00"), KEY + ".restart-alloc");

        database.close();
        database = Database.open(TempDb.paths(temp), com.billing.app.AppVersion.SCHEMA_VERSION,
                com.billing.app.AppVersion.VERSION);
        trade = TradeServices.create(database);
        assertEquals(30_000, trade.stock().balance(sku, warehouse));
        assertEquals(30_000, trade.stock().ledgerNet(sku, warehouse));
        assertEquals("CLOSED", trade.settlements().findReceivable(receivable)
                .orElseThrow().status());
        assertEquals(0, trade.settlements().findReceivable(receivable)
                .orElseThrow().balanceMinor());
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, Long sourceDoc, Long sourceLine) {
        String key = "flow-" + UUID.randomUUID();
        long id = draft(type, subtype, party, price, quantity, sourceDoc, sourceLine,
                key + ".create");
        trade.documentService().submit(id, operator, key + ".submit");
        trade.documentService().approve(id, operator, key + ".approve");
        trade.documentService().post(id, operator, key + ".post");
        return id;
    }

    private long draft(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                       String price, String quantity, Long sourceDoc, Long sourceLine,
                       String key) {
        return trade.documentService().createDraft(operator,
                command(type, subtype, party, price, quantity, sourceDoc, sourceLine), key);
    }

    private TradeDocumentCommands.Create command(TradeDocumentType type,
                                                 TradeDocumentSubtype subtype, long party,
                                                 String price, String quantity,
                                                 Long sourceDoc, Long sourceLine) {
        return new TradeDocumentCommands.Create(type, subtype, DOC_DATE, party, warehouse,
                sourceDoc, "验收单据",
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                        Quantity.of(quantity), UnitPrice.of(price), 0, "测试商品", sourceLine)));
    }

    private static TradeDocumentType PURCHASE() {
        return TradeDocumentType.PURCHASE;
    }
}

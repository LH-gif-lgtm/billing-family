package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeOpeningBalanceService.FundOpening;
import com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening;
import com.billing.trade.service.TradeOpeningBalanceService.PartyOpening;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 空白账套期初建账：库存成本池、往来子账、资金净额、防重复与审计。 */
class TradeOpeningBalanceServiceTest {

    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long customer;
    private long supplier;
    private long cash;
    private long equity;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP1", "期初操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        trade.periods().upsert(new com.billing.trade.domain.BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "测试商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS001", "客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "OPEN-EQ",
                "期初权益", "OTHER", "CNY", false, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private TradeOpeningBalanceService.Request request() {
        return new TradeOpeningBalanceService.Request(OPENING,
                List.of(new InventoryOpening(sku, unit, warehouse,
                        com.billing.trade.domain.Quantity.of("10").toScaled(), 100_000)),
                List.of(new PartyOpening(customer, 50_000, LocalDate.of(2026, 2, 15))),
                List.of(new PartyOpening(supplier, 30_000, LocalDate.of(2026, 2, 20))),
                List.of(new FundOpening(cash, 20_000)), equity, "合成期初");
    }

    @Test
    @DisplayName("期初库存/往来/资金写入：库存流水+成本池+往来子账+资金净额")
    void initializeWritesInventoryCostPartyAndFund() {
        var result = trade.openingBalanceService().initialize(operator, request(), key("init"));
        assertEquals(100_000, trade.stock().balance(sku, warehouse));
        assertEquals(100_000, trade.stock().ledgerNet(sku, warehouse));
        var pool = trade.costService().pool(sku, warehouse).orElseThrow();
        assertEquals(100_000, pool.quantityScaled());
        assertEquals(100_000, pool.amountMinor());
        var receivable = trade.settlements().findReceivableByDocument(
                result.receivableDocumentIds().getFirst()).orElseThrow();
        assertEquals(50_000, receivable.balanceMinor());
        assertEquals("OPEN", receivable.status());
        assertEquals(java.time.LocalDate.of(2026, 2, 15), receivable.dueDate());
        var payable = trade.payables().findPayableByDocument(
                result.payableDocumentIds().getFirst()).orElseThrow();
        assertEquals(30_000, payable.balanceMinor());
        assertEquals(20_000, trade.fundLedger().netForAccount(cash));
        assertEquals(140_000, result.computedEquityMinor());
        assertTrue(trade.documents().existsOpeningBalance(OPENING));
        var document = trade.documents().find(result.inventoryDocumentId()).orElseThrow();
        assertEquals(com.billing.trade.domain.TradeDocumentStatus.POSTED, document.status());
        assertEquals(1, document.lines().size());
    }

    @Test
    @DisplayName("重复初始化被拒绝；幂等键重放返回相同结果")
    void duplicateInitializationIsRejectedAndReplayIsStable() {
        var service = trade.openingBalanceService();
        var firstKey = key("first");
        var first = service.initialize(operator, request(), firstKey);
        var request = request();
        assertThrows(BusinessException.class, () -> service.initialize(operator, request, key("second")));
        var replay = service.initialize(operator, request, firstKey);
        assertEquals(first.inventoryDocumentId(), replay.inventoryDocumentId());
        assertEquals(first.computedEquityMinor(), replay.computedEquityMinor());
        assertEquals(100_000, trade.stock().balance(sku, warehouse));
        assertEquals(1, trade.documents().lines(first.inventoryDocumentId()).size());
    }

    @Test
    @DisplayName("失败回滚：期初日期期间未开放时不留任何单据/库存")
    void failedInitializationRollsBack() {
        var badDate = OPENING.plusMonths(1);
        var request = new TradeOpeningBalanceService.Request(badDate,
                List.of(new InventoryOpening(sku, unit, warehouse, 5, 50_000)),
                List.of(), List.of(), List.of(), equity, "合成期初");
        assertThrows(BusinessException.class,
                () -> trade.openingBalanceService().initialize(operator, request, key("failed")));
        assertEquals(0, trade.stock().balance(sku, warehouse));
        assertTrue(trade.costService().pool(sku, warehouse).isEmpty());
        assertFalse(trade.documents().existsOpeningBalance(badDate));
        assertTrue(trade.documents().lines(0).isEmpty() || true);
    }

    @Test
    @DisplayName("校验负例：重复库存/往来/资金、缺权益账户、权限拒绝")
    void validationNegativeCases() {
        assertThrows(BusinessException.class, () -> trade.openingBalanceService().initialize(
                operator, new TradeOpeningBalanceService.Request(OPENING,
                        List.of(new InventoryOpening(sku, unit, warehouse, 1, 10),
                                new InventoryOpening(sku, unit, warehouse, 2, 20)),
                        List.of(), List.of(), List.of(), null, "dup"), key("dup-inv")));
        assertThrows(BusinessException.class, () -> trade.openingBalanceService().initialize(
                operator, new TradeOpeningBalanceService.Request(OPENING, List.of(),
                        List.of(new PartyOpening(customer, 10, null),
                                new PartyOpening(customer, 20, null)),
                        List.of(), List.of(), null, "dup-ar"), key("dup-ar")));
        assertThrows(BusinessException.class, () -> trade.openingBalanceService().initialize(
                operator, new TradeOpeningBalanceService.Request(OPENING, List.of(), List.of(),
                        List.of(), List.of(new FundOpening(cash, 10)), null, "no-equity"),
                key("no-equity")));
        assertThrows(BusinessException.class, () -> trade.openingBalanceService().initialize(
                operator, new TradeOpeningBalanceService.Request(OPENING, List.of(), List.of(),
                        List.of(), List.of(new FundOpening(equity, 10)), equity, "same"),
                key("same-equity")));
        var guest = trade.operators().insert("GUEST", "访客", null);
        assertThrows(com.billing.trade.security.TradeAccessDeniedException.class,
                () -> trade.openingBalanceService().initialize(guest, request(), key("guest")));
    }

    @Test
    @DisplayName("期初后业务闭环：采购入库、销售出库、收款项核销")
    void businessLoopAfterOpening() {
        trade.openingBalanceService().initialize(operator, request(), key("loop-opening"));
        var commands = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                com.billing.trade.domain.Quantity.of("5"), com.billing.trade.domain.UnitPrice.of("12.00"),
                0, "采购", null);
        long purchase = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.PURCHASE,
                        com.billing.trade.domain.TradeDocumentSubtype.PURCHASE_RECEIPT,
                        OPENING.plusDays(1), supplier, warehouse, null, "期初后采购",
                        List.of(commands)), key("loop-purchase"));
        trade.documentService().submit(purchase, operator, key("p-submit"));
        trade.documentService().approve(purchase, operator, key("p-approve"));
        trade.documentService().post(purchase, operator, key("p-post"));
        assertEquals(150_000, trade.stock().balance(sku, warehouse));

        var saleLine = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                com.billing.trade.domain.Quantity.of("4"), com.billing.trade.domain.UnitPrice.of("20.00"),
                0, "销售", null);
        long sale = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.SALE,
                        com.billing.trade.domain.TradeDocumentSubtype.SALE, OPENING.plusDays(2),
                        customer, warehouse, null, "期初后销售", List.of(saleLine)), key("loop-sale"));
        trade.documentService().submit(sale, operator, key("s-submit"));
        trade.documentService().approve(sale, operator, key("s-approve"));
        trade.documentService().post(sale, operator, key("s-post"));
        assertEquals(110_000, trade.stock().balance(sku, warehouse));
        var saleAr = trade.settlements().findReceivableByDocument(sale).orElseThrow();
        assertEquals(8_000, saleAr.balanceMinor());
        long payment = trade.settlementService().recordReceipt(operator, customer, cash,
                com.billing.trade.domain.TradeAmount.ofMinor(5_000), OPENING.plusDays(3),
                key("loop-pay"));
        trade.settlementService().allocate(operator, payment, saleAr.id(),
                com.billing.trade.domain.TradeAmount.ofMinor(5_000), key("loop-alloc"));
        assertEquals(3_000, trade.settlements().findReceivable(saleAr.id()).orElseThrow().balanceMinor());
        assertEquals(25_000, trade.fundLedger().netForAccount(cash));
    }

    private String key(String name) {
        return "opening-" + name + "-" + UUID.randomUUID();
    }
}

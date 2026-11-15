package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.service.TradeVoucherTraceService.VoucherTrace;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * D3 凭证溯源：业务 → 凭证 → 来源单据的全链路追溯 + 异常/权限边界。
 */
class TradeVoucherTraceServiceTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long guest;
    private long sku;
    private long unit;
    private long warehouse;
    private long customer;
    private long supplier;
    private long cash;
    private long equity;
    private LocalDate cutoff;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP-TRACE", "溯源操作员", null);
        guest = trade.operators().insert("GUEST-TRACE", "无权访客", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        LocalDate today = LocalDate.now();
        cutoff = today;
        String monthKey = today.getYear() + "-" + (today.getMonthValue() < 10 ? "0" : "")
                + today.getMonthValue();
        trade.periods().upsert(new BusinessPeriod(0, monthKey, today.withDayOfMonth(1),
                today.withDayOfMonth(today.lengthOfMonth()), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G-T", "溯源商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU-T", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS-T", "溯源客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        supplier = trade.masterData().insertParty(new Party(0, "SUP-T", "溯源供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH-T", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "EQ-T", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private String key(String name) {
        return "trace-" + name + "-" + UUID.randomUUID();
    }

    private long sale(LocalDate date, String yuan) {
        var line = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                Quantity.of("1"), UnitPrice.of(yuan), 0, "溯源销售", null);
        long sale = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.SALE,
                        com.billing.trade.domain.TradeDocumentSubtype.SALE, date, customer,
                        warehouse, null, "溯源销售", List.of(line)), key("trace-sale"));
        trade.documentService().submit(sale, operator, key("submit"));
        trade.documentService().approve(sale, operator, key("approve"));
        trade.documentService().post(sale, operator, key("post"));
        return sale;
    }

    @Test
    @DisplayName("全链路溯源：期初/采购/销售/收款/转账凭证均能追溯到来源单据与状态")
    void allVoucherKindsTraceToSources() {
        // 期初（库存+应收+应付+资金）。
        var opening = trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(cutoff,
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse, Quantity.of("10").toScaled(), 100_000)),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.PartyOpening(
                                customer, 50_000, cutoff.plusDays(10))),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.PartyOpening(
                                supplier, 30_000, cutoff.plusDays(12))),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.FundOpening(
                                cash, 200_000)),
                        equity, "溯源期初"),
                key("trace-opening"));
        // 采购 + 销售。
        var purchaseLine = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                Quantity.of("5"), UnitPrice.of("12.00"), 0, "溯源采购", null);
        long purchase = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.PURCHASE,
                        com.billing.trade.domain.TradeDocumentSubtype.PURCHASE_RECEIPT,
                        cutoff, supplier, warehouse, null, "溯源采购",
                        List.of(purchaseLine)), key("trace-purchase"));
        trade.documentService().submit(purchase, operator, key("p-submit"));
        trade.documentService().approve(purchase, operator, key("p-approve"));
        trade.documentService().post(purchase, operator, key("p-post"));
        long sale = sale(cutoff, "20.00");
        // 收款 + 核销。
        long saleArId = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        long payment = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofMinor(8_000), cutoff, key("trace-receipt"));
        trade.settlementService().allocate(operator, payment, saleArId,
                TradeAmount.ofMinor(2_000), key("trace-alloc"));
        trade.voucherService().processAndPostPending(operator, 100);

        var traceService = trade.voucherTraceService();
        var allVouchers = trade.voucherRepository();

        // 期初库存凭证 → 期初单据。
        long openingInvVoucher = allVouchers.findVoucherId("DOCUMENT",
                opening.inventoryDocumentId(), "OPENING_BALANCE",
                "DOC_OPENING_INVENTORY_V1", 1).orElseThrow();
        VoucherTrace trace = traceService.trace(operator, openingInvVoucher);
        assertEquals("业务单据：OPENING_BALANCE/OPENING_BALANCE", trace.sourceLabel());
        assertEquals("POSTED", trace.sourceDocumentStatus(), "期初单据状态为 POSTED");
        assertEquals(2, trace.lines().size());
        assertEquals("1201", trace.lines().get(0).accountCode());
        assertEquals(warehouse, trace.lines().get(0).warehouseId());

        // 采购凭证 → 采购单据 POSTED。
        long purchaseVoucher = allVouchers.findVoucherId("DOCUMENT", purchase,
                "PURCHASE_RECEIPT", "DOC_PURCHASE_V1", 1).orElseThrow();
        var purchaseTrace = traceService.trace(operator, purchaseVoucher);
        assertEquals("业务单据：PURCHASE/PURCHASE_RECEIPT", purchaseTrace.sourceLabel());
        assertEquals("POSTED", purchaseTrace.sourceDocumentStatus());
        assertNotNull(purchaseTrace.sourceDocumentNo());

        // 收款核销凭证 → 非单据业务事件（凭证 source_id 是事件 id，需先查事件表）。
        long allocEventId;
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT id FROM biz_accounting_operation_event WHERE event_type=? ORDER BY id DESC LIMIT 1")) {
            ps.setString(1, "RECEIVABLE_ALLOCATION");
            try (var rs = ps.executeQuery()) {
                rs.next();
                allocEventId = rs.getLong(1);
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        long allocVoucher = allVouchers.findVoucherId("OPERATION_EVENT", allocEventId,
                "RECEIVABLE_ALLOCATION", "OP_AR_ALLOC_V1", 1).orElseThrow();
        var allocTrace = traceService.trace(operator, allocVoucher);
        assertEquals("非单据业务事件：RECEIVABLE_ALLOCATION", allocTrace.sourceLabel());
        assertNull(allocTrace.sourceDocumentNo());

        // 期初资金转账凭证 → 内部转账。
        long fundVoucher = allVouchers.findVoucherId("FUND_TRANSFER",
                opening.fundTransferIds().getFirst(), "OPENING_BALANCE",
                "OP_OPENING_FUND_V1", 1).orElseThrow();
        var fundTrace = traceService.trace(operator, fundVoucher);
        assertEquals("内部资金转账", fundTrace.sourceLabel());

        // 无 BROWSE 权限拒绝。
        assertThrows(com.billing.trade.security.TradeAccessDeniedException.class,
                () -> traceService.trace(guest, purchaseVoucher));
    }

    @Test
    @DisplayName("冲销链溯源：冲销凭证回指原凭证，原凭证回指冲销凭证")
    void reversalChainTracesBothWays() {
        trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(cutoff,
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse, Quantity.of("10").toScaled(), 100_000)),
                        List.of(), List.of(), List.of(), equity, "溯源冲销期初"),
                key("rev-opening"));
        var reversal = trade.openingBalanceService().reverse(operator, cutoff,
                "溯源冲销", key("rev-reverse"));
        var vouchers = trade.voucherRepository();
        long originalVoucher = vouchers.findVoucherId("DOCUMENT",
                reversal.reversedDocumentIds().getFirst(), "OPENING_BALANCE",
                "DOC_OPENING_INVENTORY_V1", 1).orElseThrow();
        long reversalVoucher = reversal.reversalVoucherIds().getFirst();

        var originalTrace = trade.voucherTraceService().trace(operator, originalVoucher);
        assertEquals("REVERSED", originalTrace.status());
        assertEquals(reversalVoucher, originalTrace.reversedByVoucherId());
        assertEquals("业务单据：OPENING_BALANCE/OPENING_BALANCE", originalTrace.sourceLabel());

        var reversalTrace = trade.voucherTraceService().trace(operator, reversalVoucher);
        assertEquals(originalVoucher, reversalTrace.reversalOfVoucherId());
        assertEquals(2, reversalTrace.lines().size());
        assertEquals(originalTrace.lines().get(0).amountMinor(),
                reversalTrace.lines().get(0).amountMinor(), "冲销分录金额应与原分录镜像");
    }

    @Test
    @DisplayName("异常：凭证不存在拒绝；伪造来源 id 以「来源不存在」呈现不抛异常")
    void traceMissingSourcesAreHonest() {
        var traceService = trade.voucherTraceService();
        assertThrows(BusinessException.class, () -> traceService.trace(operator, 999_999));
        // 直接向仓库插入一条指向不存在单据的凭证（模拟历史损坏），溯源应诚实呈现。
        long orphanVoucherId = seedOrphanVoucher();
        VoucherTrace orphanTrace = traceService.trace(operator, orphanVoucherId);
        assertTrue(orphanTrace.sourceLabel().contains("来源不存在"),
                "孤儿凭证应诚实呈现来源不存在：" + orphanTrace.sourceLabel());
    }

    /** 通过正式仓库插入一条指向不存在单据的凭证（模拟历史数据损坏）。 */
    private long seedOrphanVoucher() {
        long opening = trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(cutoff,
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse, Quantity.of("1").toScaled(), 100)),
                        List.of(), List.of(), List.of(), equity, "孤儿凭证底账"),
                key("orphan-opening")).inventoryDocumentId();
        long voucherId = trade.voucherRepository()
                .findVoucherId("DOCUMENT", opening, "OPENING_BALANCE",
                        "DOC_OPENING_INVENTORY_V1", 1).orElseThrow();
        // 直接把 biz_voucher.source_id 指向不存在的单据 id（仅测试设施，模拟损坏）。
        try (var ps = database.connections().writeConnection().prepareStatement(
                "UPDATE biz_voucher SET source_id=99999999 WHERE id=?")) {
            ps.setLong(1, voucherId);
            ps.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        return voucherId;
    }
}

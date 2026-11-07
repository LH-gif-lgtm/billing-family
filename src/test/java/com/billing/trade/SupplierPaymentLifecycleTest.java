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
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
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

class SupplierPaymentLifecycleTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long approver;
    private long supplierId;
    private long secondSupplierId;
    private long warehouseId;
    private long unitId;
    private long skuId;
    private long fundAccountId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("AP-OP", "应付操作员", null);
        approver = trade.operators().insert("AP-AUD", "应付复核员", null);
        for (long op : List.of(operator, approver)) {
            for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                    TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE, TradeModule.FUND)) {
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
        supplierId = party("SUP01", "供应商甲", "SUPPLIER");
        secondSupplierId = party("SUP02", "供应商乙", "SUPPLIER");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goods, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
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
    @DisplayName("两次付款分配到两张采购应付；部分付款、结清、未分配付款与预付款")
    void partialPaymentsAndPrepayment() {
        long ap1 = payableFor(supplierId, "1000.00");
        long ap2 = payableFor(supplierId, "500.00");
        long pay1 = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("800.00"), DATE, "第一次付款", key("p1"));
        trade.payableService().allocate(operator, pay1, ap1,
                TradeAmount.ofYuan("800.00"), key("a1"));
        long pay2 = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("500.00"), DATE, "第二次付款", key("p2"));
        trade.payableService().allocate(operator, pay2, ap1,
                TradeAmount.ofYuan("200.00"), key("a2"));
        trade.payableService().allocate(operator, pay2, ap2,
                TradeAmount.ofYuan("300.00"), key("a3"));

        assertEquals("CLOSED", trade.payables().findPayable(ap1).orElseThrow().status());
        assertEquals(20_000L, trade.payables().findPayable(ap2).orElseThrow().balanceMinor());
        assertEquals(20_000L, trade.payables().sumOpenPayableBalance());
        assertEquals(0L, trade.payables().sumUnallocatedDisbursements());
        assertEquals(-130_000L, trade.fundLedger().netForAccount(fundAccountId));
        assertEquals(2, trade.payableService().countDisbursements(operator, supplierId,
                null, null, null, null));
        assertEquals(1, trade.payableService().countPayables(operator, supplierId,
                null, "PARTIAL", null, null));
        assertTrue(trade.audit().history("DISBURSEMENT", Long.toString(pay1)).stream()
                .anyMatch(event -> event.changeSummary() != null
                        && event.changeSummary().contains("第一次付款")));

        long prepayment = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, "预付款", key("pre"));
        assertEquals(10_000L, trade.payables().sumUnallocatedDisbursements());
        assertEquals(-140_000L, trade.fundLedger().netForAccount(fundAccountId));
        trade.payableService().allocate(operator, prepayment, ap2,
                TradeAmount.ofYuan("100.00"), key("a4"));
        assertEquals(10_000L, trade.payables().findPayable(ap2).orElseThrow().balanceMinor());
        assertEquals(0L, trade.payables().sumUnallocatedDisbursements());

        trade.reversalService().reverseDisbursement(operator, prepayment, "预付款退回",
                key("rev"));
        assertEquals("VOID", trade.payables().findDisbursement(prepayment)
                .orElseThrow().status());
        assertEquals(20_000L, trade.payables().findPayable(ap2).orElseThrow().balanceMinor());
        assertEquals(-130_000L, trade.fundLedger().netForAccount(fundAccountId));
        assertEquals(0L, trade.payables().sumUnallocatedDisbursements());
    }

    @Test
    @DisplayName("零/负数/超额/跨供应商/停用主体/重复幂等/并发核销")
    void invalidAndConcurrentPayments() throws Exception {
        long ap = payableFor(supplierId, "300.00");
        assertThrows(BusinessException.class, () -> trade.payableService()
                .recordDisbursement(operator, supplierId, fundAccountId,
                        TradeAmount.ofYuan("0.00"), DATE, key("zero")));
        assertThrows(BusinessException.class, () -> trade.payableService()
                .recordDisbursement(operator, supplierId, fundAccountId,
                        TradeAmount.ofYuan("-1.00"), DATE, key("negative")));
        long payment = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("100.00"), DATE, null, key("p"));
        assertThrows(BusinessException.class, () -> trade.payableService().allocate(
                operator, payment, ap, TradeAmount.ofYuan("101.00"), key("over")));
        assertThrows(BusinessException.class, () -> trade.payableService().allocate(
                operator, payment, ap, TradeAmount.ofYuan("0.00"), key("alloc-zero")));
        long otherAp = payableFor(secondSupplierId, "100.00");
        assertThrows(BusinessException.class, () -> trade.payableService().allocate(
                operator, payment, otherAp, TradeAmount.ofYuan("1.00"), key("cross")));

        String sameKey = key("same-payment");
        long first = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("10.00"), DATE, null, sameKey);
        long replay = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("10.00"), DATE, null, sameKey);
        assertEquals(first, replay);
        assertEquals(11_000L, trade.payables().sumUnallocatedDisbursements());

        trade.masterDataService().setPartyStatus("operator:" + operator, supplierId, "INACTIVE");
        assertThrows(BusinessException.class, () -> trade.payableService()
                .recordDisbursement(operator, supplierId, fundAccountId,
                        TradeAmount.ofYuan("1.00"), DATE, key("inactive-party")));
        trade.masterDataService().setPartyStatus("operator:" + operator, supplierId, "ACTIVE");

        long concurrentAp = payableFor(supplierId, "300.00");
        long p1 = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("300.00"), DATE, null, key("cp1"));
        long p2 = trade.payableService().recordDisbursement(operator, supplierId,
                fundAccountId, TradeAmount.ofYuan("300.00"), DATE, null, key("cp2"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (long paymentId : List.of(p1, p2)) {
            String k = key("ca-" + paymentId);
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    trade.payableService().allocate(operator, paymentId, concurrentAp,
                            TradeAmount.ofYuan("300.00"), k);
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
        assertEquals(0L, trade.payables().findPayable(concurrentAp).orElseThrow().balanceMinor());
    }

    @Test
    @DisplayName("应付按供应商/订单/状态数据库分页")
    void payableSearchAndPagination() {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            ids.add(payableFor(supplierId, "1.00"));
        }
        assertEquals(25, trade.payableService().countPayables(operator, supplierId,
                null, null, null, null));
        assertEquals(20, trade.payableService().payables(operator, supplierId,
                null, null, null, null, 0, 20).size());
        assertEquals(5, trade.payableService().payables(operator, supplierId,
                null, null, null, null, 20, 20).size());
        assertEquals(25, trade.payableService().countPayables(operator, supplierId,
                null, "OPEN", null, null));
    }

    private long payableFor(long supplier, String amount) {
        String key = key("purchase");
        long doc = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, warehouseId, null,
                        "应付测试",
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of("1"), UnitPrice.of(amount), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(doc, operator, key + "-submit");
        trade.documentService().approve(doc, operator, key + "-approve");
        trade.documentService().post(doc, operator, key + "-post");
        return trade.payables().findPayableByDocument(doc).orElseThrow().id();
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

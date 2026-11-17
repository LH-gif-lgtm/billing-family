package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.trade.domain.BusinessPeriod;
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
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.9 P2：并发、重复提交与事务安全。
 *
 * <p>所有写入经正式 Service 与 {@code TxManager} 串行化写事务；并发用例真实起线程，
 * 断言业务结果（不超卖、不重复应收/库存/凭证、核销不超额），不断言 SQL 文本。
 */
class ConcurrencySafetyAcceptanceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final long Q = 10_000L;

    @TempDir Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long customer;
    private long supplier;
    private long cash;

    @BeforeEach
    void setUp() {
        var paths = AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP1", "并发验收员", null);
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "并发商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS001", "客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new com.billing.trade.domain.FundAccount(0,
                "CASH01", "现金", "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String qty, String key) {
        long id = trade.documentService().createDraft(operator, new TradeDocumentCommands.Create(
                type, subtype, TODAY, party, warehouse, null, "并发验收",
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                        UnitPrice.of(price), 0, "并发验收行", null))), key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
        return id;
    }

    /** 并发执行；每个任务返回 true=成功，false=业务拒绝。 */
    private List<Boolean> runConcurrently(int threads, Callable<Void> action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    try {
                        action.call();
                        return true;
                    } catch (com.billing.infra.BusinessException | com.billing.db.DbException expected) {
                        return false;
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "所有线程必须就绪");
            start.countDown();
            List<Boolean> results = new ArrayList<>();
            for (var future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("P2 库存 5 件、10 个并发销售：恰好 5 单成功，不超卖、不重复扣减")
    void concurrentSalesCannotOversell() throws Exception {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "10.00", "5", "seed-stock");
        assertEquals(5 * Q, trade.stock().balance(sku, warehouse));

        var results = runConcurrently(10, () -> {
            long id = trade.documentService().createDraft(operator,
                    new TradeDocumentCommands.Create(TradeDocumentType.SALE,
                            TradeDocumentSubtype.SALE, TODAY, customer, warehouse, null,
                            "并发销售", List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                            Quantity.of("1"), UnitPrice.of("20.00"), 0, "并发销售行", null))),
                    UUID.randomUUID().toString());
            trade.documentService().submit(id, operator, UUID.randomUUID().toString());
            trade.documentService().approve(id, operator, UUID.randomUUID().toString());
            trade.documentService().post(id, operator, UUID.randomUUID().toString());
            return null;
        });

        long success = results.stream().filter(Boolean::booleanValue).count();
        assertEquals(5, success, "库存只有 5 件，成功销售必须恰好 5 单");
        assertEquals(10 - success, results.stream().filter(v -> !v).count(), "其余必须业务拒绝");
        assertEquals(0, trade.stock().balance(sku, warehouse), "库存必须归零且不得为负");
        assertEquals(0, trade.stock().ledgerNet(sku, warehouse), "库存流水净额必须归零");
        // 应收：每单 20.00 × 5 = 100.00（采购不产生应收）
        assertEquals(5 * 2_000L, trade.settlements().sumOpenReceivableBalance(),
                "成功销售必须一单一条应收，不得重复");
        assertEquals(5L, trade.settlements().countReceivables(null, null, null, null, null,
                null, null), "应收明细必须恰好 5 条");

        // 凭证：处理事件 → 借贷平衡；重复处理不新增
        var processed = trade.voucherService().processAndPostPending(operator, 200);
        assertFalse(processed.hasErrors(), String.join("\n", processed.errors()));
        long vouchers = trade.voucherRepository().countByPeriod("2026-11");
        var again = trade.voucherService().processAndPostPending(operator, 200);
        assertEquals(0, again.created(), "重复处理不得新增凭证");
        assertEquals(vouchers, trade.voucherRepository().countByPeriod("2026-11"));
        var rows = trade.voucherRepository().trialBalance("2026-11");
        assertEquals(rows.stream().mapToLong(r -> r.debitMinor()).sum(),
                rows.stream().mapToLong(r -> r.creditMinor()).sum(), "并发后试算必须平衡");
    }

    @Test
    @Timeout(60)
    @DisplayName("P2 同一幂等键 8 线程并发创建订单：只产生一张订单")
    void sameIdempotencyKeyCreatesExactlyOneOrder() throws Exception {
        String key = "same-key-" + UUID.randomUUID();
        List<Long> ids = java.util.Collections.synchronizedList(new ArrayList<>());
        var results = runConcurrently(8, () -> {
            long id = trade.orderService().create(operator, new TradeOrderService.Create(
                    false, customer, warehouse, TODAY, List.of(new TradeDocumentCommands.Line(
                    sku, unit, 1, 1, Quantity.of("1"), UnitPrice.of("88.00"), 0,
                    "并发订单行", null))), key);
            ids.add(id);
            return null;
        });
        assertEquals(8, results.stream().filter(Boolean::booleanValue).count(),
                "同键同内容重放应全部返回既有结果");
        assertEquals(1, ids.stream().distinct().count(), "所有线程必须得到同一订单 ID");
        assertEquals(1, trade.orders().listRecent(100).size(), "数据库中只能存在一张订单");
    }

    @Test
    @Timeout(60)
    @DisplayName("P2 重复过账/重复核销/并发核销：不重复库存与应收应付，核销不超额")
    void duplicatePostAndConcurrentAllocationStayExact() throws Exception {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "10.00", "5", "dup-purchase");
        // 同键重复过账：无副作用
        trade.documentService().post(purchase, operator, "dup-purchase-post");
        assertEquals(5 * Q, trade.stock().balance(sku, warehouse));
        // 不同键重复过账：拒绝
        assertThrows(com.billing.infra.BusinessException.class,
                () -> trade.documentService().post(purchase, operator,
                        UUID.randomUUID().toString()));
        assertEquals(5 * Q, trade.stock().balance(sku, warehouse),
                "重复过账不得重复入库");
        assertEquals(1, trade.stock().ledgerCount(purchase));

        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE,
                customer, "20.00", "5", "dup-sale");
        assertEquals(10_000, trade.settlements().sumOpenReceivableBalance());

        // 两张收款各 60.00，并发全额核销同一应收 100.00：只能成功一次
        long receiptA = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("60.00"), TODAY, "dup-receipt-a");
        long receiptB = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("60.00"), TODAY, "dup-receipt-b");
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();

        // 两个任务分别用不同收款核销同一应收
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = List.of(
                    pool.submit(() -> allocateOrReject(start, receiptA, receivable)),
                    pool.submit(() -> allocateOrReject(start, receiptB, receivable)));
            start.countDown();
            long success = 0;
            for (var future : futures) {
                if (future.get(30, TimeUnit.SECONDS)) success++;
            }
            assertEquals(1, success, "同一应收不得被两张收款并发重复核销");
        } finally {
            pool.shutdownNow();
        }
        assertEquals(4_000, trade.settlements().sumOpenReceivableBalance(),
                "核销 60.00 后应收余额必须精确为 40.00（100 - 60）");
        assertEquals(10_000, trade.settlements().sumUnallocatedReceipts() + 4_000,
                "未分配收款必须为未核销的 60.00");

        // 再尝试核销 40.00 与 1.00：40 成功，1 拒绝
        long receiptC = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("40.00"), TODAY, "dup-receipt-c");
        trade.settlementService().allocate(operator, receiptC, receivable,
                TradeAmount.ofYuan("40.00"), "dup-alloc-c");
        assertEquals(0, trade.settlements().sumOpenReceivableBalance());
        assertThrows(com.billing.infra.BusinessException.class,
                () -> trade.settlementService().allocate(operator, receiptC, receivable,
                        TradeAmount.ofYuan("0.01"), "dup-alloc-over"),
                "超过应收余额的核销必须拒绝");

        // 凭证一次处理、重复处理不重复
        var first = trade.voucherService().processAndPostPending(operator, 200);
        assertFalse(first.hasErrors(), String.join("\n", first.errors()));
        long count = trade.voucherRepository().countByPeriod("2026-11");
        trade.voucherService().processAndPostPending(operator, 200);
        assertEquals(count, trade.voucherRepository().countByPeriod("2026-11"));
        var trialRows = trade.voucherRepository().trialBalance("2026-11");
        assertEquals(trialRows.stream().mapToLong(r -> r.debitMinor()).sum(),
                trialRows.stream().mapToLong(r -> r.creditMinor()).sum(), "并发后试算必须平衡");
    }

    private Boolean allocateOrReject(CountDownLatch start, long receipt, long receivable)
            throws Exception {
        start.await(10, TimeUnit.SECONDS);
        try {
            trade.settlementService().allocate(operator, receipt, receivable,
                    TradeAmount.ofYuan("60.00"), "concurrent-alloc-" + receipt);
            return true;
        } catch (com.billing.infra.BusinessException | com.billing.db.DbException expected) {
            return false;
        }
    }
}

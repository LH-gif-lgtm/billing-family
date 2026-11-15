package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.Warehouse;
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
 * D2 空账本不变量：空态查询全归零、期初→不变量→重启持久化→冲销归零→重建完整。
 */
class EmptyLedgerInvariantsTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long cash;
    private long equity;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP-EMPTY", "空账本操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G-E", "空账本商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU-E", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH-E", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "EQ-E", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));
        trade.periods().upsert(new BusinessPeriod(0, "2026-01", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31), "OPEN"));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private String key(String name) {
        return "empty-" + name + "-" + UUID.randomUUID();
    }

    private boolean trialBalanced(TradeServices services, String periodKey) {
        long debit = 0;
        long credit = 0;
        for (var balance : services.voucherRepository().trialBalance(periodKey)) {
            debit += balance.debitMinor();
            credit += balance.creditMinor();
        }
        return debit == credit;
    }

    @Test
    @DisplayName("空账本基线：所有商贸报表服务查询无异常且全部归零")
    void emptyLedgerQueriesAreAllZero() {
        assertTrue(trade.documents().findPostedOpeningBalanceDocumentIds(LocalDate.now())
                .isEmpty());
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1201"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1101"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("2001"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("3001"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1001"));
        assertEquals(0, trade.receivableAgingService().dualAging(operator, LocalDate.now())
                .totalRemainingMinor());
        var ap = trade.payableAgingService().overdueAging(operator, LocalDate.now());
        assertEquals(0, ap.totalRemainingMinor());
        assertEquals(0, ap.rows().stream().mapToLong(row -> row.amountMinor()).sum());
        assertTrue(trade.costService().pool(sku, warehouse).isEmpty());
        assertEquals(0, trade.receivableAgingService().dualAging(operator, LocalDate.now())
                .invoiceAging().openItems());
    }

    @Test
    @DisplayName("期初→不变量→重启持久化→冲销归零→重建完整")
    void openingInvariantsRestartReversalReinit() throws Exception {
        // 1) 期初：库存 1000.00 / 资金 2000.00 → 权益 3000.00，试算平衡。
        var request = new com.billing.trade.service.TradeOpeningBalanceService.Request(
                LocalDate.of(2026, 1, 1),
                List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                        sku, unit, warehouse,
                        Quantity.of("10").toScaled(), 100_000)),
                List.of(), List.of(),
                List.of(new com.billing.trade.service.TradeOpeningBalanceService.FundOpening(
                        cash, 200_000)),
                equity, "D2 期初");
        var opening = trade.openingBalanceService().initialize(operator, request, key("d2-open"));
        assertEquals(300_000, opening.computedEquityMinor());
        assertEquals(100_000, trade.stock().balance(sku, warehouse));
        assertEquals(-300_000, trade.voucherRepository().accountSignedBalance("3001"));
        var pool = trade.costService().pool(sku, warehouse).orElseThrow();
        assertEquals(100_000, pool.quantityScaled());
        assertEquals(100_000, pool.amountMinor());
        assertTrue(trialBalanced(trade, "2026-01"));

        // 2) 重启持久化：关闭并重新打开数据库，全部不变量仍在。
        database.close();
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        assertTrue(trialBalanced(trade, "2026-01"));
        assertEquals(100_000, trade.stock().balance(sku, warehouse));
        assertEquals(-300_000, trade.voucherRepository().accountSignedBalance("3001"));
        assertTrue(trade.costService().pool(sku, warehouse).orElseThrow().amountMinor() == 100_000);

        // 3) 冲销 → 全部归零（库存/权益/资金/成本池），试算仍平衡。
        var reversal = trade.openingBalanceService().reverse(operator, LocalDate.of(2026, 1, 1),
                "D2 冲销", key("d2-reverse"));
        assertEquals(1, reversal.reversedDocumentIds().size());
        assertEquals(0, trade.stock().balance(sku, warehouse));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("3001"));
        assertEquals(0, trade.fundLedger().netForAccount(cash));
        var emptiedPool = trade.costService().pool(sku, warehouse);
        assertTrue(emptiedPool.isEmpty() || (emptiedPool.orElseThrow().quantityScaled() == 0
                && emptiedPool.orElseThrow().amountMinor() == 0),
                "冲销后成本池应归零（行可保留作审计）");
        assertTrue(trialBalanced(trade, "2026-01"));

        // 4) 重新建账 → 新单据新凭证，不变量重现。
        var reinit = trade.openingBalanceService().initialize(operator, request, key("d2-reinit"));
        assertTrue(reinit.inventoryDocumentId() != opening.inventoryDocumentId());
        assertEquals(100_000, trade.stock().balance(sku, warehouse));
        assertEquals(-300_000, trade.voucherRepository().accountSignedBalance("3001"));
        assertTrue(trialBalanced(trade, "2026-01"));
    }

    @Test
    @DisplayName("首启默认：空账本无任何商贸单据与往来，报表口径为零而非虚假数据")
    void firstRunHasNoFakeBusinessData() {
        assertTrue(trade.documents()
                .findPostedOpeningBalanceDocumentIds(LocalDate.of(2026, 1, 1)).isEmpty()
                && trade.documents()
                        .existsBusinessDocumentOnOrAfter(LocalDate.of(2026, 1, 1)) == false,
                "空账本不应有任何商贸单据");
        assertEquals(0, trade.settlements().sumOpenReceivableBalance(), "空账本不应有应收余额");
        assertEquals(0, trade.payables().sumOpenPayableBalance(), "空账本不应有应付余额");
        assertEquals(0, trade.fundLedger().netForAccount(cash), "空账本资金净额应为零");
    }
}

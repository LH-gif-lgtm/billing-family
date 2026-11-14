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
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import java.math.BigDecimal;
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
 * D-08=A / D-09=A / D-10=A 正式侧金向量。
 *
 * <p>场景：期初库存 10 件 × 100.00 = 1000.00 元；1 月销售 5 件 × 200.00 =
 * 1000.00 元（成本 500.00 元）；2 月销售 3 件 × 200.00 = 600.00 元（成本 300.00 元）。
 * 与 p5-modern `TradeProfitGoldenVectorTest` 同一场景逐项对账。
 */
class TradeGrossProfitServiceTest {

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
        operator = trade.operators().insert("OP1", "毛利操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-01", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31), "OPEN"));
        trade.periods().upsert(new BusinessPeriod(0, "2026-02", LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 2, 28), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G-GP", "毛利商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU-GP", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS-GP", "毛利客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        supplier = trade.masterData().insertParty(new Party(0, "SUP-GP", "毛利供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH-GP", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "GP-EQ", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));
        trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 1, 1),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse, Quantity.of("10").toScaled(), 100_000)),
                        List.of(), List.of(), List.of(), equity, "毛利场景期初"),
                key("gp-opening"));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private long sale(LocalDate date, long quantity, String unitYuan) {
        var line = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                Quantity.of(String.valueOf(quantity)), UnitPrice.of(unitYuan), 0, "毛利销售", null);
        long sale = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.SALE,
                        com.billing.trade.domain.TradeDocumentSubtype.SALE, date, customer,
                        warehouse, null, "毛利销售", List.of(line)), key("gp-sale"));
        trade.documentService().submit(sale, operator, key("submit"));
        trade.documentService().approve(sale, operator, key("approve"));
        trade.documentService().post(sale, operator, key("post"));
        // 销售凭证由 P3-C 自动制证生成；毛利报表读 GL，需先制证。
        trade.voucherService().processAndPostPending(operator, 100);
        return sale;
    }

    private String key(String name) {
        return "gp-" + name + "-" + UUID.randomUUID();
    }

    @Test
    @DisplayName("1 月金向量：净销售 1000/成本 500/毛利 500；平均库存 750，周转 0.6667")
    void januaryPeriodMatchesGoldenVector() {
        sale(LocalDate.of(2026, 1, 10), 5, "200.00");
        var pending = trade.voucherService().processAndPostPending(operator, 100);
        assertTrue(pending.errors().isEmpty(),
                "自动制证失败：" + String.join("; ", pending.errors()));
        var report = trade.grossProfitService().report(operator,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertEquals(31, report.days());
        // D-09=A：净销售 = 4001 期间净贷方。
        assertEquals(100_000L, report.netSalesMinor());
        assertEquals(0L, report.returnsMinor());
        // D-08=A：销售成本 = 5001 期间净额（加权平均 100.00/件 × 5）。
        assertEquals(50_000L, report.salesCostMinor());
        assertEquals(50_000L, report.grossProfitMinor());
        // D-10=A：期初 1000.00（12-31 截至净额），期末 500.00，平均 750.00。
        assertEquals(100_000L, report.inventoryOpeningMinor());
        assertEquals(50_000L, report.inventoryClosingMinor());
        assertEquals(0, new BigDecimal("750.00").compareTo(report.averageInventory()));
        assertEquals(0, new BigDecimal("0.6667").compareTo(report.turnover()));
        assertTrue(report.turnoverDefined());
        assertEquals(0, new BigDecimal("46.50").compareTo(report.daysPerTurn()));
        assertTrue(report.policyNote().contains("D-08=A"));
    }

    @Test
    @DisplayName("2 月金向量：净销售 600/成本 300/毛利 300；平均库存 350，周转 0.8571")
    void februaryPeriodMatchesGoldenVector() {
        sale(LocalDate.of(2026, 1, 10), 5, "200.00");
        sale(LocalDate.of(2026, 2, 5), 3, "200.00");
        var january = trade.grossProfitService().report(operator,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertEquals(100_000L, january.netSalesMinor());
        assertEquals(50_000L, january.salesCostMinor());
        var february = trade.grossProfitService().report(operator,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertEquals(28, february.days());
        assertEquals(60_000L, february.netSalesMinor());
        assertEquals(30_000L, february.salesCostMinor());
        assertEquals(30_000L, february.grossProfitMinor());
        assertEquals(50_000L, february.inventoryOpeningMinor());
        assertEquals(20_000L, february.inventoryClosingMinor());
        assertEquals(0, new BigDecimal("350.00").compareTo(february.averageInventory()));
        assertEquals(0, new BigDecimal("0.8571").compareTo(february.turnover()));
    }

    @Test
    @DisplayName("负例：期间无效拒绝；无授权拒绝；空期间全零且周转未定义")
    void grossProfitNegativeCases() {
        assertThrows(BusinessException.class, () -> trade.grossProfitService().report(operator,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 31)));
        var guest = trade.operators().insert("GUEST3", "访客", null);
        assertThrows(com.billing.trade.security.TradeAccessDeniedException.class,
                () -> trade.grossProfitService().report(guest,
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        // 无销售活动的 2 月：净销售/成本为零，但期初库存存在 → 平均库存>0、周转率 0。
        var empty = trade.grossProfitService().report(operator,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertEquals(0L, empty.netSalesMinor());
        assertEquals(0L, empty.salesCostMinor());
        assertTrue(empty.turnoverDefined());
        assertEquals(0, new BigDecimal("0.0000").compareTo(empty.turnover()));
    }

    @Test
    @DisplayName("D-08=A 退货负向恢复：销售退货在退货过账期贷记 5001")
    void salesReturnReversesCostInReturnPeriod() {
        long januarySale = sale(LocalDate.of(2026, 1, 10), 5, "200.00");
        long sourceLineId = trade.documents().lines(januarySale).getFirst().id();
        long approver = trade.operators().insert("APP1", "退货审核员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(approver, module, operation, true);
            }
        }
        // 1 月退回 1 件（成本 100.00）：退货单据 2026-01-20 过账。
        long ret = trade.returnService().createSaleReturn(operator, januarySale,
                LocalDate.of(2026, 1, 20), "毛利退货",
                List.of(new com.billing.trade.service.TradeReturnService.ReturnLine(
                        sourceLineId, Quantity.of("1"))), key("gp-return"));
        trade.returnService().submit(ret, operator, key("r-submit"));
        trade.returnService().approve(ret, approver, key("r-approve"));
        trade.returnService().post(ret, operator, key("r-post"));
        // 退货凭证同样由 P3-C 自动制证生成。
        var returnPending = trade.voucherService().processAndPostPending(operator, 100);
        assertTrue(returnPending.errors().isEmpty(),
                "退货制证失败：" + String.join("; ", returnPending.errors()));
        var january = trade.grossProfitService().report(operator,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        // 净销售扣退货：4001 1000.00 − 4101 200.00 = 800.00；成本 500.00 − 100.00 = 400.00。
        assertEquals(100_000L, january.netSalesMinor());
        assertEquals(20_000L, january.returnsMinor());
        assertEquals(40_000L, january.salesCostMinor());
        assertEquals(40_000L, january.grossProfitMinor());
        assertEquals(60_000L, january.inventoryClosingMinor());
    }
}

package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
import com.billing.trade.service.TradePayableAgingService.AgingRow;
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
 * D-11=B 到期逾期口径（应付对称，正式实现）金向量。
 *
 * <p>场景（截止 2026-03-10）：期初应付 50.00 无到期日；4 张采购（到期=记账+30 天）
 * 100.00/200.00/400.00/800.00，其中 100.00 部分付款 40.00 → 未结 60.00。
 * 与 p5-modern `TradePayableAgingGoldenVectorTest` 同一场景逐桶对账。
 */
class TradePayableAgingServiceTest {

    private static final LocalDate CUTOFF = LocalDate.of(2026, 3, 10);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long supplier;
    private long cash;
    private long equity;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP1", "应付账龄操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        for (String[] period : new String[][]{{"2025-10", "2025-10-01", "2025-10-31"},
                {"2026-01", "2026-01-01", "2026-01-31"}, {"2026-02", "2026-02-01", "2026-02-28"},
                {"2026-03", "2026-03-01", "2026-03-31"}}) {
            trade.periods().upsert(new BusinessPeriod(0, period[0],
                    LocalDate.parse(period[1]), LocalDate.parse(period[2]), "OPEN"));
        }
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G-AP", "应付商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU-AP", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = trade.masterData().insertParty(new Party(0, "SUP-A", "应付供应商A", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH-AP", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "AP-EQ", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private long newSupplier(String code, String name) {
        long id = trade.masterData().insertParty(new Party(0, code, name, null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(id, "SUPPLIER");
        return id;
    }

    private long purchase(LocalDate date, long supplierId, String yuan, String tag) {
        var line = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                Quantity.of("1"), UnitPrice.of(yuan), 0, "应付采购", null);
        long purchase = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.PURCHASE,
                        com.billing.trade.domain.TradeDocumentSubtype.PURCHASE_RECEIPT, date,
                        supplierId, warehouse, null, "应付采购" + tag, List.of(line)),
                key("ap-" + tag));
        trade.documentService().submit(purchase, operator, key(tag + "-submit"));
        trade.documentService().approve(purchase, operator, key(tag + "-approve"));
        trade.documentService().post(purchase, operator, key(tag + "-post"));
        return purchase;
    }

    private String key(String name) {
        return "ap-" + name + "-" + UUID.randomUUID();
    }

    private static long bucket(List<AgingRow> rows, String label) {
        return rows.stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().amountMinor();
    }

    private static int bucketCount(List<AgingRow> rows, String label) {
        return rows.stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().count();
    }

    @Test
    @DisplayName("应付逾期金向量：全桶覆盖、无到期日单列、部分付款后未结 60.00")
    void payableOverdueGoldenVector() {
        // 期初应付：无到期日 50.00。
        trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 2, 20), List.of(),
                        List.of(), List.of(new com.billing.trade.service.TradeOpeningBalanceService.PartyOpening(
                                supplier, 5_000, null)),
                        List.of(), equity, "应付场景期初"),
                key("ap-opening"));
        // 采购 100.00（2026-03-01，到期 03-31）+ 部分付款 40.00 → 未结 60.00。
        long payableId = trade.payables().findPayableByDocument(
                purchase(LocalDate.of(2026, 3, 1), supplier, "100.00", "p1")).orElseThrow().id();
        long disbursement = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("40.00"), LocalDate.of(2026, 3, 5), key("ap-pay"));
        trade.payableService().allocate(operator, disbursement, payableId,
                TradeAmount.ofYuan("40.00"), key("ap-alloc"));
        purchase(LocalDate.of(2026, 2, 1), newSupplier("SUP-B", "应付供应商B"), "200.00", "p2");
        purchase(LocalDate.of(2026, 1, 1), newSupplier("SUP-C", "应付供应商C"), "400.00", "p3");
        purchase(LocalDate.of(2025, 10, 15), newSupplier("SUP-D", "应付供应商D"), "800.00", "p4");

        var report = trade.payableAgingService().overdueAging(operator, CUTOFF);
        assertEquals(CUTOFF, report.cutoff());
        assertEquals(151_000L, report.totalRemainingMinor());
        assertEquals(5, report.openItems());
        assertEquals(1, report.missingDueDate());
        var rows = report.rows();
        assertEquals(6_000L, bucket(rows, "未到期"));
        assertEquals(1, bucketCount(rows, "未到期"));
        assertEquals(20_000L, bucket(rows, "逾期 1-30 天"));
        assertEquals(40_000L, bucket(rows, "逾期 31-60 天"));
        assertEquals(0L, bucket(rows, "逾期 61-90 天"));
        assertEquals(80_000L, bucket(rows, "逾期 90 天以上"));
        assertEquals(5_000L, bucket(rows, "无到期日"));
    }

    @Test
    @DisplayName("负例：无授权拒绝；记账日晚于截止日拒绝")
    void payableAgingNegativeCases() {
        var guest = trade.operators().insert("GUEST-AP", "访客", null);
        assertThrows(com.billing.trade.security.TradeAccessDeniedException.class,
                () -> trade.payableAgingService().overdueAging(guest, CUTOFF));
        purchase(LocalDate.of(2026, 3, 1), supplier, "100.00", "late");
        assertThrows(BusinessException.class,
                () -> trade.payableAgingService().overdueAging(operator,
                        CUTOFF.minusDays(20)));
    }
}

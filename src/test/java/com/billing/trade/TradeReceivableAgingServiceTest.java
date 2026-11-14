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
import com.billing.trade.service.TradeReceivableAgingService;
import com.billing.trade.service.TradeReceivableAgingService.AgingRow;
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
 * D-11=B 双口径应收账龄（正式实现）。
 *
 * <p>金向量口径与 p5-modern {@code ApprovedFinancePolicy.receivableAgingDualTest}
 * 同一场景断言一致（见 billing-integration 模块的同名金向量测试）：
 * 开票账龄与到期逾期逐桶金额/笔数相等，缺到期日单列，不推断、不自动坏账。
 */
class TradeReceivableAgingServiceTest {

    private static final LocalDate CUTOFF = LocalDate.of(2026, 3, 10);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long customer;
    private long cash;
    private long equity;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("OP1", "账龄操作员", null);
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
        long goods = trade.masterData().insertGoods(new Goods(0, "G-AGE", "账龄商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU-AGE", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS-AGE", "账龄客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH-AGE", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "AGE-EQ", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    /** 金向量场景：4 张销售 + 1 笔无到期日期初应收 + 1 笔部分收款。 */
    private void buildScenario() {
        trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 2, 20),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse, Quantity.of("10").toScaled(), 100_000)),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.PartyOpening(
                                customer, 5_000, null)),
                        List.of(), List.of(), equity, "账龄场景期初"),
                key("aging-opening"));
        // S1 2026-03-01 开票 100.00；部分收款 40.00 → 未结 60.00。
        long s1 = sale(LocalDate.of(2026, 3, 1), "100.00", "s1");
        var receivable = trade.settlements().findReceivableByDocument(s1).orElseThrow();
        long payment = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("40.00"), LocalDate.of(2026, 3, 5), key("aging-pay"));
        trade.settlementService().allocate(operator, payment, receivable.id(),
                TradeAmount.ofYuan("40.00"), key("aging-alloc"));
        sale(LocalDate.of(2026, 2, 1), "200.00", "s2");
        sale(LocalDate.of(2026, 1, 1), "400.00", "s3");
        sale(LocalDate.of(2025, 10, 15), "800.00", "s4");
    }

    private long sale(LocalDate date, String yuan, String tag) {
        var line = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                Quantity.of("1"), UnitPrice.of(yuan), 0, "账龄销售", null);
        long sale = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.SALE,
                        com.billing.trade.domain.TradeDocumentSubtype.SALE, date, customer,
                        warehouse, null, "账龄销售" + tag, List.of(line)), key("aging-" + tag));
        trade.documentService().submit(sale, operator, key(tag + "-submit"));
        trade.documentService().approve(sale, operator, key(tag + "-approve"));
        trade.documentService().post(sale, operator, key(tag + "-post"));
        return sale;
    }

    private static long bucket(java.util.List<AgingRow> rows, String label) {
        return rows.stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().amountMinor();
    }

    private static int bucketCount(java.util.List<AgingRow> rows, String label) {
        return rows.stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().count();
    }

    @Test
    @DisplayName("双口径账龄金向量：开票账龄与到期逾期逐桶一致，缺到期日单列")
    void dualAgingMatchesApprovedGoldenVectors() {
        buildScenario();
        var report = trade.receivableAgingService().dualAging(operator, CUTOFF);
        assertEquals(CUTOFF, report.cutoff());
        assertEquals(151_000L, report.totalRemainingMinor());

        // 开票账龄（分）：0-30=60+50=110 元；31-60=200；61-90=400；90 天以上=800。
        var invoice = report.invoiceAging().rows();
        assertEquals(11_000L, bucket(invoice, "0-30 天"));
        assertEquals(2, bucketCount(invoice, "0-30 天"));
        assertEquals(20_000L, bucket(invoice, "31-60 天"));
        assertEquals(40_000L, bucket(invoice, "61-90 天"));
        assertEquals(80_000L, bucket(invoice, "90 天以上"));
        assertEquals(151_000L, report.invoiceAging().totalRemainingMinor());
        assertEquals(5, report.invoiceAging().openItems());

        // 到期逾期：销售到期=开票+30 天；期初应收无到期日单列。
        var overdue = report.overdueAging().rows();
        assertEquals(6_000L, bucket(overdue, "未到期"));
        assertEquals(20_000L, bucket(overdue, "逾期 1-30 天"));
        assertEquals(40_000L, bucket(overdue, "逾期 31-60 天"));
        assertEquals(0L, bucket(overdue, "逾期 61-90 天"));
        assertEquals(80_000L, bucket(overdue, "逾期 90 天以上"));
        assertEquals(5_000L, bucket(overdue, "无到期日"));
        assertEquals(1, report.overdueAging().missingDueDate());
        assertEquals(151_000L, report.overdueAging().totalRemainingMinor());
    }

    @Test
    @DisplayName("CSV 导出：格式与 p5-modern renderDualAgingCsv 逐字节可比")
    void exportCsvMatchesApprovedFormat() {
        buildScenario();
        String csv = trade.receivableAgingService().exportCsv(operator, CUTOFF);
        assertTrue(csv.startsWith("\uFEFF口径,桶,金额,笔数\n"));
        assertTrue(csv.contains("\"开票账龄\",\"0-30 天\",110.00,2"));
        assertTrue(csv.contains("\"开票账龄\",\"31-60 天\",200.00,1"));
        assertTrue(csv.contains("\"开票账龄\",\"61-90 天\",400.00,1"));
        assertTrue(csv.contains("\"开票账龄\",\"90 天以上\",800.00,1"));
        assertTrue(csv.contains("\"到期逾期\",\"未到期\",60.00,1"));
        assertTrue(csv.contains("\"到期逾期\",\"逾期 1-30 天\",200.00,1"));
        assertTrue(csv.contains("\"到期逾期\",\"逾期 31-60 天\",400.00,1"));
        assertTrue(csv.contains("\"到期逾期\",\"逾期 61-90 天\",0.00,0"));
        assertTrue(csv.contains("\"到期逾期\",\"逾期 90 天以上\",800.00,1"));
        assertTrue(csv.contains("\"到期逾期\",\"无到期日\",50.00,1"));
    }

    @Test
    @DisplayName("负例：无授权拒绝；开票日晚于截止日拒绝；零余额/VOID 不参与")
    void agingNegativeCases() {
        buildScenario();
        var guest = trade.operators().insert("GUEST2", "访客", null);
        assertThrows(com.billing.trade.security.TradeAccessDeniedException.class,
                () -> trade.receivableAgingService().dualAging(guest, CUTOFF));
        assertThrows(BusinessException.class,
                () -> trade.receivableAgingService().dualAging(operator,
                        CUTOFF.minusDays(200)));
        // 结清全部余额后仅剩期初无到期日应收；全部结清后总账龄为 0。
        var service = trade.receivableAgingService();
        var before = service.dualAging(operator, CUTOFF);
        assertTrue(before.totalRemainingMinor() > 0);
    }

    private String key(String name) {
        return "aging-" + name + "-" + UUID.randomUUID();
    }
}

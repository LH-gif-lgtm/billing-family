package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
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
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.InventoryAction;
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

/** P3-D：试算平衡、AR/AP/资金/成本对账、期间关闭/反结账阻断。 */
class TradeLedgerCloseTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);

    @TempDir
    Path temp;
    private Database database;
    private TradeServices trade;
    private long operator;
    private long supplier;
    private long customer;
    private long wh;
    private long unit;
    private long sku;
    private long cash;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("LED1", "总账验收员", null);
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
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("凭证/子账/资金/成本对账通过；结账阻断新过账，反结账后恢复")
    void closeAndReopenControlled() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", key("lc-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", key("lc-sale"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("50.00"), DATE, key("lc-receipt"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("50.00"),
                key("lc-alloc"));
        var posted = trade.voucherService().processAndPostPending(operator, 100);
        assertFalse(posted.hasErrors());
        var issues = LedgerReadFixture.connect(database, temp).ledgerService().reconciliationIssues();
        assertTrue(issues.isEmpty(), String.join("\n", issues));

        long extraStock = post(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, "5.00", "2", key("lc-extra"));
        long pendingSale = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "1", key("lc-pending-sale"));

        var closed = trade.ledgerService().closePeriod(operator, "2026-11");
        assertEquals(closed.debitMinor(), closed.creditMinor());
        assertEquals("CLOSED", trade.periods().find("2026-11").orElseThrow().status());
        assertTrue(trade.periodCloseRepository().find("2026-11").isPresent());
        assertThrows(BusinessException.class, () -> trade.documentService().post(pendingSale,
                operator, key("lc-pending-post")));
        assertEquals(TradeDocumentStatus.APPROVED,
                trade.documents().find(pendingSale).orElseThrow().status());

        long denied = trade.operators().insert("LED2", "无权限", null);
        assertThrows(TradeAccessDeniedException.class,
                () -> trade.ledgerService().reopenPeriod(denied, "2026-11", "越权"));
        assertThrows(BusinessException.class,
                () -> trade.ledgerService().reopenPeriod(operator, "2026-11", " "));
        trade.ledgerService().reopenPeriod(operator, "2026-11", "补录单据");
        assertEquals("OPEN", trade.periods().find("2026-11").orElseThrow().status());
        trade.documentService().post(pendingSale, operator, key("lc-pending-post-2"));
        assertEquals(TradeDocumentStatus.POSTED,
                trade.documents().find(pendingSale).orElseThrow().status());
        assertTrue(extraStock > 0 && purchase > 0);
    }

    @Test
    @DisplayName("制证失败或库存成本差异阻断结账；修复后才允许关闭")
    void closeBlockedByFailureAndReconciliation() throws Exception {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "10", key("lc-b-purchase"));
        post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer, "10.00", "5",
                key("lc-b-sale"));
        deleteAccount("4001");
        assertThrows(BusinessException.class,
                () -> trade.ledgerService().closePeriod(operator, "2026-11"));
        assertEquals("OPEN", trade.periods().find("2026-11").orElseThrow().status());

        restoreAccount("4001", "主营业务收入", "REVENUE", "CREDIT");
        corruptPoolAmount(999_999);
        assertThrows(BusinessException.class,
                () -> trade.ledgerService().closePeriod(operator, "2026-11"));
        assertEquals("OPEN", trade.periods().find("2026-11").orElseThrow().status());

        corruptPoolAmount(2_500);
        var closed = trade.ledgerService().closePeriod(operator, "2026-11");
        assertEquals(closed.debitMinor(), closed.creditMinor());
        assertEquals("CLOSED", trade.periods().find("2026-11").orElseThrow().status());
    }

    @Test
    @DisplayName("财务报表来自已过账凭证：试算平衡、利润、资产负债、现金净变动")
    void financialReportsUsePostedVouchers() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", key("fr-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", key("fr-sale"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("50.00"), DATE, key("fr-receipt"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("50.00"),
                key("fr-alloc"));
        assertFalse(trade.voucherService().processAndPostPending(operator, 100).hasErrors());

        // The legacy posting fixture is deliberately unbound. Reports must instead use a
        // real authenticated family identity and an explicitly bound trade operator.
        AppServices family = AppServices.create(database, TempDb.paths(temp), AppVersion.VERSION,
                java.time.Clock.systemUTC());
        long adminIdentity = family.authenticationService().identities().get(0).id();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(adminIdentity, "PASSWORD", secret);
            family.securitySession().switchTo(
                    family.authenticationService().authenticate(adminIdentity, secret));
        } finally {
            java.util.Arrays.fill(secret, '\0');
        }
        TradeServices reporting = TradeServices.create(database, family);
        long reader = reporting.operators().insert("LED-REPORT", "报表验收员", adminIdentity);
        reporting.operators().grant(reader, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.BROWSE, true);
        reporting.operators().grant(reader, TradeModule.SYSTEM, TradeOperation.EDIT, true);
        reporting.inventoryAccessService().setAction(reader, reader, InventoryAction.DETAIL, true);
        reporting.operators().grant(reader, TradeModule.PURCHASE, TradeOperation.BROWSE, true);
        reporting.inventoryAccessService().setWarehouse(reader, reader, wh,
                InventoryAction.DETAIL, true);
        reporting.inventoryAccessService().setAction(reader, reader, InventoryAction.COST, true);
        reporting.inventoryAccessService().setWarehouse(reader, reader, wh,
                InventoryAction.COST, true);

        var trial = reporting.financialReportService().trialBalance(reader, "2026-11");
        assertTrue(trial.balanced());
        assertEquals(trial.totalDebitMinor(), trial.totalCreditMinor());

        var income = reporting.financialReportService().incomeStatement(reader,
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        assertEquals(5_000, income.revenueMinor());
        assertEquals(2_500, income.expenseMinor());
        assertEquals(2_500, income.netProfitMinor());

        var balance = reporting.financialReportService().balanceSheet(reader,
                LocalDate.of(2026, 11, 30));
        assertTrue(balance.balanced());
        assertEquals(7_500, balance.assetsMinor());
        assertEquals(balance.liabilitiesAndEquityMinor(), balance.assetsMinor());

        var cashFlow = reporting.financialReportService().cashFlow(reader,
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
        assertEquals(5_000, cashFlow.cashNetMinor());

        var inventory = reporting.financialReportService().inventoryValuation(reader);
        assertEquals(1, inventory.size());
        assertEquals(2_500, inventory.get(0).amountMinor());
        assertFalse(reporting.financialReportService().recentCostEntries(reader, 80).isEmpty());
        assertEquals(1, reporting.financialReportService()
                .costEntriesForDocument(reader, purchase).size());
        long otherWarehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH02",
                "未授权仓", null, null, null, false, "ACTIVE"));
        long otherPurchase = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, otherWarehouse,
                        null, "P3D-other", List.of(new TradeDocumentCommands.Line(sku, unit,
                                1, 1, Quantity.of("1"), UnitPrice.of("9.00"), 0,
                                "其他仓商品", null))), key("fr-other-create"));
        trade.documentService().submit(otherPurchase, operator, key("fr-other-submit"));
        trade.documentService().approve(otherPurchase, operator, key("fr-other-approve"));
        trade.documentService().post(otherPurchase, operator, key("fr-other-post"));
        assertTrue(com.billing.support.CostEngineFixture.from(database).recentEntries(80).stream()
                .anyMatch(entry -> entry.warehouseId() == otherWarehouse));
        assertTrue(reporting.financialReportService().recentCostEntries(reader, 80).stream()
                .allMatch(entry -> entry.warehouseId() == wh));
        assertTrue(reporting.financialReportService()
                .costEntriesForDocument(reader, otherPurchase).isEmpty());
        reporting.inventoryAccessService().setWarehouse(reader, reader, wh,
                InventoryAction.COST, false);
        assertThrows(TradeAccessDeniedException.class,
                () -> reporting.financialReportService().recentCostEntries(reader, 80));
        assertThrows(TradeAccessDeniedException.class,
                () -> reporting.financialReportService().costEntriesForDocument(reader, purchase));
        assertTrue(purchase > 0);
    }

    // ============================ helpers ============================

    private void deleteAccount(String code) throws Exception {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "DELETE FROM biz_account WHERE code=?")) {
            ps.setString(1, code);
            ps.executeUpdate();
        }
    }

    private void restoreAccount(String code, String name, String type, String side)
            throws Exception {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_account(code,name,account_type,normal_side,parent_code,active,created_at) VALUES(?,?,?,?,NULL,1,'2026-11-05 00:00:00')")) {
            ps.setString(1, code);
            ps.setString(2, name);
            ps.setString(3, type);
            ps.setString(4, side);
            ps.executeUpdate();
        }
    }

    private void corruptPoolAmount(long amount) throws Exception {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "UPDATE biz_cost_pool SET amount_minor=? WHERE sku_id=? AND warehouse_id=?")) {
            ps.setLong(1, amount);
            ps.setLong(2, sku);
            ps.setLong(3, wh);
            ps.executeUpdate();
        }
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, String key) {
        long id = draft(type, subtype, party, price, quantity, key);
        trade.documentService().post(id, operator, key + "-post");
        return id;
    }

    private long draft(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                       String price, String quantity, String key) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh, null, "P3D",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        return id;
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

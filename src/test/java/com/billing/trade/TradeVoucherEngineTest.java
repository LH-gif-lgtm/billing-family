package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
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

/** P3-C：事件 → 平衡凭证；重复处理、失败记录与恢复。 */
class TradeVoucherEngineTest {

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
    private long bank;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("VCH1", "凭证验收员", null);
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
        bank = trade.masterData().insertFundAccount(new FundAccount(0, "BANK01", "银行",
                "BANK", "CNY", false, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("采购/销售/收款/核销生成平衡凭证，试算平衡且事件清零")
    void eventsProduceBalancedVouchers() {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", key("v-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", key("v-sale"));
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("50.00"), DATE, key("v-receipt"));
        long ar = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, ar, TradeAmount.ofYuan("50.00"),
                key("v-alloc"));

        var result = trade.voucherService().processAndPostPending(operator, 100);
        assertFalse(result.hasErrors(), String.join("\n", result.errors()));
        assertEquals(4, trade.voucherRepository().countByPeriod("2026-11"));
        assertEquals(0, trade.periodCloseRepository().pendingDocumentEvents());
        assertEquals(0, trade.periodCloseRepository().pendingOperationEvents());
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1101"));

        var trial = trade.voucherRepository().trialBalance("2026-11");
        long debit = trial.stream().mapToLong(r -> r.debitMinor()).sum();
        long credit = trial.stream().mapToLong(r -> r.creditMinor()).sum();
        assertEquals(debit, credit);
        assertEquals(22_500, debit);
        assertEquals(2_500, trade.voucherRepository().accountSignedBalance("5001"));
        assertEquals(-5_000, trade.voucherRepository().accountSignedBalance("4001"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1101"));
        assertEquals(2_500, trade.voucherRepository().accountSignedBalance("1201"));

        var again = trade.voucherService().processAndPostPending(operator, 100);
        assertEquals(0, again.created());
        assertEquals(4, trade.voucherRepository().countByPeriod("2026-11"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1101"));
    }

    @Test
    @DisplayName("制证失败可发现、事件保持 PENDING；补回科目后重试成功并关闭失败")
    void voucherFailureIsRecoverable() throws Exception {
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "10", key("vf-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", key("vf-sale"));
        deleteAccount("4001");

        var failed = trade.voucherService().processAndPostPending(operator, 100);
        assertTrue(failed.hasErrors());
        assertEquals(1, trade.voucherRepository().countByPeriod("2026-11"),
                "采购凭证仍应成功，销售失败");
        assertEquals(1, openVoucherFailures());
        assertTrue(trade.periodCloseRepository().pendingDocumentEvents() > 0);

        restoreAccount("4001", "主营业务收入", "REVENUE", "CREDIT");
        var recovered = trade.voucherService().processAndPostPending(operator, 100);
        assertFalse(recovered.hasErrors(), String.join("\n", recovered.errors()));
        assertEquals(2, trade.voucherRepository().countByPeriod("2026-11"));
        assertEquals(0, openVoucherFailures());
        assertEquals(0, trade.periodCloseRepository().pendingDocumentEvents());
        assertEquals(5_000, trade.voucherRepository().accountSignedBalance("1101"));
        assertTrue(purchase > 0 && sale > 0);
    }

    @Test
    @DisplayName("内部资金转账只生成资金科目分录，不产生收入/成本/损益")
    void internalTransferDoesNotCreateProfitOrLoss() {
        long transfer = trade.fundTransferService().transfer(operator, cash, bank,
                TradeAmount.ofYuan("10.00"), DATE, key("vt"));
        assertFalse(trade.voucherService().processAndPostPending(operator, 100).hasErrors());
        var trial = trade.voucherRepository().trialBalance("2026-11");
        assertEquals(1_000, trial.stream().mapToLong(r -> r.debitMinor()).sum());
        assertEquals(1_000, trial.stream().mapToLong(r -> r.creditMinor()).sum());
        for (var row : trial) {
            assertFalse(row.accountCode().equals("4001"));
            assertFalse(row.accountCode().equals("5001"));
            assertFalse(row.accountCode().equals("4101"));
            assertFalse(row.accountCode().equals("5101"));
            assertFalse(row.accountCode().equals("5201"));
        }
        assertTrue(transfer > 0);
    }

    @Test
    @DisplayName("已过账单据撤销生成反向凭证，指回原凭证，科目净额归零")
    void documentVoidCreatesReversalVoucher() {
        post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT, supplier,
                "5.00", "10", key("vr-purchase"));
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "5", key("vr-sale"));
        assertFalse(trade.voucherService().processAndPostPending(operator, 100).hasErrors());
        long original = trade.voucherRepository().findVoucherId("DOCUMENT", sale, "SALE",
                "DOC_SALE_V1", 1).orElseThrow();

        trade.documentService().voidPosted(sale, operator, "凭证撤销", key("vr-void"));
        assertFalse(trade.voucherService().processAndPostPending(operator, 100).hasErrors());

        long reversal = trade.voucherRepository().findVoucherId("DOCUMENT_REVERSAL", sale,
                "SALE.reversal", "REV_DOC_SALE_V1", 1).orElseThrow();
        var reversalVoucher = trade.voucherRepository().findById(reversal).orElseThrow();
        assertEquals(original, reversalVoucher.reversalOfVoucherId());
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1101"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("4001"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("5001"));
        assertEquals(5_000, trade.voucherRepository().accountSignedBalance("1201"));
        assertEquals(3, trade.voucherRepository().countByPeriod("2026-11"));
    }

    // ============================ helpers ============================

    private long openVoucherFailures() throws Exception {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_voucher_failure WHERE status='OPEN'");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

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

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String quantity, String key) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh, null, "P3C",
                        List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of(quantity), UnitPrice.of(price), 0, "商品", null))),
                key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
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

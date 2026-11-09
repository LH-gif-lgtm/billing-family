package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeManualVoucherService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P3-FINAL F1/F2：凭证生命周期、职责分离、手工/调整凭证与冲销。 */
class TradeVoucherLifecycleTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);

    @TempDir
    Path temp;
    private Database database;
    private TradeServices trade;
    private long preparer;
    private long approver;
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
        preparer = operator("PREP", "制单人");
        approver = operator("APPR", "审核人");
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
    @DisplayName("直接过账模式：自动凭证直接 POSTED，状态历史含创建与自动过账")
    void directModeAutoPosts() {
        long purchase = purchase();
        assertFalse(trade.voucherService().processAndPostPending(preparer, 100).hasErrors());
        long voucher = voucher("DOCUMENT", purchase, "PURCHASE_RECEIPT", "DOC_PURCHASE_V1");
        var record = trade.voucherRepository().findById(voucher).orElseThrow();
        assertEquals("POSTED", record.status());
        assertEquals("DIRECT", record.workflowMode());
        var history = trade.voucherRepository().history(voucher);
        assertEquals(2, history.size());
        assertEquals("CREATE", history.get(0).action());
        assertEquals("AUTO_POST", history.get(1).action());
        assertEquals(0, trade.periodCloseRepository().pendingDocumentEvents());
    }

    @Test
    @DisplayName("职责分离：制单人不能审核自己的凭证；不同审核人通过后才能过账")
    void separationRequiresDifferentApprover() {
        trade.accountingSettingRepository().set("voucher.workflow.mode", "SEPARATION");
        long purchase = purchase();
        assertFalse(trade.voucherService().processAndPostPending(preparer, 100).hasErrors());
        long voucher = voucher("DOCUMENT", purchase, "PURCHASE_RECEIPT", "DOC_PURCHASE_V1");
        assertEquals("DRAFT", trade.voucherRepository().findById(voucher).orElseThrow().status());
        assertTrue(trade.periodCloseRepository().pendingDocumentEvents() > 0);

        assertThrows(BusinessException.class,
                () -> trade.voucherWorkflowService().post(preparer, voucher));
        trade.voucherWorkflowService().submit(preparer, voucher);
        assertEquals("PENDING_APPROVAL",
                trade.voucherRepository().findById(voucher).orElseThrow().status());
        assertThrows(BusinessException.class,
                () -> trade.voucherWorkflowService().approve(preparer, voucher, "自审"));
        trade.voucherWorkflowService().approve(approver, voucher, "同意");
        trade.voucherWorkflowService().post(approver, voucher);

        var posted = trade.voucherRepository().findById(voucher).orElseThrow();
        assertEquals("POSTED", posted.status());
        assertEquals(approver, posted.approvedBy());
        assertEquals(0, trade.periodCloseRepository().pendingDocumentEvents());
        assertEquals(4, trade.voucherRepository().history(voucher).size());
    }

    @Test
    @DisplayName("退回/撤回：退回后回草稿；撤回只能由制单人")
    void rejectReturnAndWithdrawControlled() {
        trade.accountingSettingRepository().set("voucher.workflow.mode", "SEPARATION");
        long purchase = purchase();
        assertFalse(trade.voucherService().processAndPostPending(preparer, 100).hasErrors());
        long voucher = voucher("DOCUMENT", purchase, "PURCHASE_RECEIPT", "DOC_PURCHASE_V1");
        trade.voucherWorkflowService().submit(preparer, voucher);
        trade.voucherWorkflowService().reject(approver, voucher, "附件不全");
        assertEquals("REJECTED", trade.voucherRepository().findById(voucher).orElseThrow()
                .status());
        trade.voucherWorkflowService().returnToDraft(approver, voucher, "补齐后重提");
        assertEquals("DRAFT", trade.voucherRepository().findById(voucher).orElseThrow().status());

        trade.voucherWorkflowService().submit(preparer, voucher);
        assertThrows(BusinessException.class,
                () -> trade.voucherWorkflowService().withdraw(approver, voucher, "越权撤回"));
        trade.voucherWorkflowService().withdraw(preparer, voucher, "制单人撤回");
        assertEquals("DRAFT", trade.voucherRepository().findById(voucher).orElseThrow().status());
        assertTrue(trade.voucherRepository().history(voucher).stream()
                .anyMatch(h -> "WITHDRAW".equals(h.action())));
    }

    @Test
    @DisplayName("手工凭证：多借多贷、修改、附件、审核过账与冲销关联")
    void manualVoucherLifecycle() {
        trade.accountingSettingRepository().set("voucher.workflow.mode", "SEPARATION");
        long id = trade.manualVoucherService().create(preparer, DATE, "手工测试",
                "ADJUSTMENT", "测试调整", List.of(
                        new TradeManualVoucherService.Line("5201", "DEBIT", 1_000, null,
                                null, null, "费用"),
                        new TradeManualVoucherService.Line("3001", "CREDIT", 1_000, null,
                                null, null, "权益")), key("manual"));
        assertEquals("DRAFT", trade.voucherRepository().findById(id).orElseThrow().status());
        assertEquals("ADJUSTMENT", trade.voucherRepository().findById(id).orElseThrow()
                .voucherType());

        trade.manualVoucherService().updateDraft(preparer, id, "手工测试-已修改", "测试调整",
                List.of(
                        new TradeManualVoucherService.Line("5201", "DEBIT", 1_200, null,
                                null, null, "费用"),
                        new TradeManualVoucherService.Line("3001", "CREDIT", 1_200, null,
                                null, null, "权益")));
        assertEquals(1_200, trade.voucherRepository().findById(id).orElseThrow()
                .totalDebitMinor());
        trade.manualVoucherService().attach(preparer, id, "invoice.pdf", "application/pdf",
                100L, "test://invoice.pdf");
        assertEquals(1, trade.manualVoucherService().attachments(id).size());

        trade.voucherWorkflowService().submit(preparer, id);
        assertThrows(BusinessException.class,
                () -> trade.voucherWorkflowService().approve(preparer, id, "自审"));
        trade.voucherWorkflowService().approve(approver, id, "同意");
        trade.voucherWorkflowService().post(approver, id);
        long reversal = trade.voucherWorkflowService().reverse(approver, id, "手工冲销");
        trade.voucherWorkflowService().submit(approver, reversal);
        trade.voucherWorkflowService().approve(preparer, reversal, "复核");
        trade.voucherWorkflowService().post(preparer, reversal);
        assertEquals("REVERSED", trade.voucherRepository().findById(id).orElseThrow().status());
        assertEquals(id, trade.voucherRepository().findById(reversal).orElseThrow()
                .reversalOfVoucherId());
        assertEquals(0, trade.voucherRepository().accountSignedBalance("5201"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("3001"));
    }

    @Test
    @DisplayName("控制科目手工凭证缺原因拒绝；有原因才允许，并由对账暴露差异")
    void controlAccountRequiresReason() {
        assertThrows(BusinessException.class, () -> trade.manualVoucherService().create(
                preparer, DATE, "现金调整", "ADJUSTMENT", null, List.of(
                        new TradeManualVoucherService.Line("5201", "DEBIT", 1_000, null,
                                null, null, "费用"),
                        new TradeManualVoucherService.Line("1001", "CREDIT", 1_000, null,
                                cash, null, "现金")), key("control")));
        long id = trade.manualVoucherService().create(preparer, DATE, "现金调整",
                "ADJUSTMENT", "盘点差异经批准", List.of(
                        new TradeManualVoucherService.Line("5201", "DEBIT", 1_000, null,
                                null, null, "费用"),
                        new TradeManualVoucherService.Line("1001", "CREDIT", 1_000, null,
                                cash, null, "现金")), key("control-ok"));
        assertTrue(trade.voucherRepository().findById(id).orElseThrow().controlAccountUsed());
        assertFalse(LedgerReadFixture.connect(database, temp).ledgerService().reconciliationIssues().isEmpty(),
                "手工现金凭证必须由对账暴露资金差异");
    }

    @Test
    @DisplayName("TEST_POLICY 不得冒充正式政策；只有 CONFIRMED 才允许法定报表声明")
    void testPolicyCannotClaimStatutoryCompliance() {
        var policy = trade.accountingPolicyService().current();
        assertEquals("TEST_POLICY_V1", policy.version());
        assertEquals("TEST", policy.status().name());
        assertFalse(policy.statutoryAllowed());
        assertThrows(BusinessException.class,
                () -> trade.accountingPolicyService().requireConfirmedForStatutory());
        trade.accountingSettingRepository().set("accounting.policy.status", "CONFIRMED");
        trade.accountingPolicyService().requireConfirmedForStatutory();
        assertTrue(trade.accountingPolicyService().current().statutoryAllowed());
    }

    // ============================ helpers ============================

    private long operator(String code, String name) {
        long id = trade.operators().insert(code, name, null);
        for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE,
                TradeModule.SALES, TradeModule.INVENTORY, TradeModule.RECEIVABLE_PAYABLE,
                TradeModule.FUND)) {
            for (TradeOperation op : TradeOperation.values()) {
                trade.operators().grant(id, module, op, true);
            }
        }
        return id;
    }

    private long purchase() {
        long id = trade.documentService().createDraft(preparer,
                new TradeDocumentCommands.Create(TradeDocumentType.PURCHASE,
                        TradeDocumentSubtype.PURCHASE_RECEIPT, DATE, supplier, wh, null,
                        "LIFECYCLE", List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                                Quantity.of("10"), UnitPrice.of("5.00"), 0, "商品", null))),
                key("life-create"));
        trade.documentService().submit(id, preparer, key("life-submit"));
        trade.documentService().approve(id, preparer, key("life-approve"));
        trade.documentService().post(id, preparer, key("life-post"));
        return id;
    }

    private long voucher(String sourceType, long sourceId, String eventType, String rule) {
        return trade.voucherRepository().findVoucherId(sourceType, sourceId, eventType, rule, 1)
                .orElseThrow();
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

package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.platform.event.BusinessEventId;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentStatus;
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
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** F3 多事件与 P3 准入：每行一事件、撤销关联、过账事务原子性。 */
class TradeAccountingEventTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 5);

    @TempDir
    Path temp;
    private Database database;
    private TradeServices trade;
    private long operator;
    private long supplier;
    private long customer;
    private long wh;
    private long sku;
    private long unit;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("EV1", "事件验收员", null);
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
        trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("过账按行生成会计事件：父事件、行金额/数量、PENDING 状态")
    void postingCreatesOneEventPerLine() {
        long purchase = draft(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, true,
                line("5.00", "1", null), line("5.00", "2", null));
        post(purchase, key("post"));

        TradeDocument doc = trade.documents().find(purchase).orElseThrow();
        var events = trade.accountingEventService().findByDocument(purchase);
        assertEquals(2, events.size());
        assertEquals(1_500, doc.totalAmountMinor());
        assertEquals(doc.businessEventId(), events.get(0).parentEventId());
        for (var event : events) {
            assertEquals("PURCHASE_RECEIPT.line", event.eventType());
            assertEquals(1, event.payloadVersion());
            assertEquals("PENDING", event.costStatus());
            assertEquals("PENDING", event.journalStatus());
            assertNotNull(event.payload());
            assertTrue(event.payload().contains("\"documentNo\""));
        }
        assertEquals(10_000, events.get(0).quantityScaled());
        assertEquals(500, events.get(0).amountMinor());
        assertEquals(20_000, events.get(1).quantityScaled());
        assertEquals(1_000, events.get(1).amountMinor());
    }

    @Test
    @DisplayName("销售退货事件带来源单据/行；事件父 ID 为退货过账事件")
    void returnEventsCarrySourceDocumentAndLine() {
        post(draft(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, false, line("5.00", "2", null)), key("stock"));
        long sale = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer, false,
                line("50.00", "2", null));
        post(sale, key("sale"));
        TradeDocument saleDoc = trade.documents().find(sale).orElseThrow();
        long saleLine = saleDoc.lines().get(0).id();
        long returned = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE_RETURN,
                customer, false, sale, line("50.00", "1", saleLine));
        post(returned, key("return"));

        var events = trade.accountingEventService().findByDocument(returned);
        assertEquals(1, events.size());
        assertEquals("SALE_RETURN.line", events.get(0).eventType());
        assertEquals(sale, events.get(0).sourceDocumentId());
        assertEquals(saleLine, events.get(0).sourceLineId());
        assertEquals(5_000, events.get(0).amountMinor());
    }

    @Test
    @DisplayName("幂等重放不重复生成会计事件")
    void replayDoesNotDuplicateEvents() {
        long purchase = draft(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, false, line("5.00", "1", null));
        String k = key("replay");
        post(purchase, k);
        int count = trade.accountingEventService().findByDocument(purchase).size();
        post(purchase, k);
        assertEquals(count, trade.accountingEventService().findByDocument(purchase).size());
        assertThrows(com.billing.infra.BusinessException.class,
                () -> post(purchase, key("replay-other")));
        assertEquals(count, trade.accountingEventService().findByDocument(purchase).size());
    }

    @Test
    @DisplayName("撤销过账生成逐行反向事件，并指回原事件")
    void voidCreatesLinkedReversalEvents() {
        long purchase = draft(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, false,
                line("5.00", "1", null), line("5.00", "2", null));
        post(purchase, key("void-post"));
        var originals = trade.accountingEventService().findByDocument(purchase);
        assertEquals(2, originals.size());
        trade.documentService().voidPosted(purchase, operator, "事件撤销测试", key("void"));

        var all = trade.accountingEventService().findByDocument(purchase);
        assertEquals(4, all.size());
        for (int i = 2; i < 4; i++) {
            assertEquals("PURCHASE_RECEIPT.reversal", all.get(i).eventType());
            assertEquals(Long.toString(originals.get(i - 2).id()),
                    all.get(i).reversalOfEventId());
            assertEquals("PENDING", all.get(i).costStatus());
            assertEquals("PENDING", all.get(i).journalStatus());
        }
        assertTrue(all.get(2).payload().contains("\"reversal\":true"));
        assertEquals(TradeDocumentStatus.VOIDED,
                trade.documents().find(purchase).orElseThrow().status());
    }

    @Test
    @DisplayName("任一事件写入失败：过账、库存、应收、事件全部回滚，修复后可重试")
    void eventFailureRollsBackWholePosting() {
        post(draft(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, false, line("5.00", "2", null)), key("fault-stock"));
        assertEquals(20_000, trade.stock().balance(sku, wh));

        long sale = draft(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer, false,
                line("10.00", "1", null), line("10.00", "1", null));
        TradeDocument approved = trade.documents().find(sale).orElseThrow();
        long secondLine = approved.lines().get(1).id();
        BusinessEventId injectedParent = trade.audit().beginEvent("test", "event.inject",
                "trade.test", "TEST", "1", null, null, Map.of("purpose", "f3-fault"));
        long injected = insertAccountingEvent(injectedParent.value(), sale, secondLine,
                "SALE.line");

        String postKey = key("fault-post");
        assertThrows(DbException.class, () -> post(sale, postKey));

        assertEquals(TradeDocumentStatus.APPROVED,
                trade.documents().find(sale).orElseThrow().status());
        assertEquals(20_000, trade.stock().balance(sku, wh), "库存出库必须回滚");
        assertTrue(trade.settlements().findReceivableByDocument(sale).isEmpty(),
                "应收必须回滚");
        assertEquals(1, trade.accountingEventService().findByDocument(sale).size(),
                "失败过账不得留下部分事件");

        deleteAccountingEvent(injected);
        post(sale, postKey);
        assertEquals(TradeDocumentStatus.POSTED,
                trade.documents().find(sale).orElseThrow().status());
        assertEquals(0, trade.stock().balance(sku, wh));
        assertTrue(trade.settlements().findReceivableByDocument(sale).isPresent());
        assertEquals(2, trade.accountingEventService().findByDocument(sale).size());
    }

    @Test
    @DisplayName("缺少原事件时撤销被拒绝，单据保持 POSTED")
    void voidRejectsMissingOriginalEvent() {
        long purchase = draft(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, false, line("5.00", "1", null));
        post(purchase, key("missing-original"));
        var events = trade.accountingEventService().findByDocument(purchase);
        assertEquals(1, events.size());
        deleteAccountingEvent(events.get(0).id());

        assertThrows(com.billing.infra.BusinessException.class, () ->
                trade.documentService().voidPosted(purchase, operator, "缺少原事件",
                        key("missing-void")));
        assertEquals(TradeDocumentStatus.POSTED,
                trade.documents().find(purchase).orElseThrow().status());
        assertTrue(trade.accountingEventService().findByDocument(purchase).isEmpty());
    }

    @Test
    @DisplayName("P3 准入：成本已 READY，制证队列仍 PENDING，不提前生成凭证")
    void p3QueuesRemainPending() {
        long purchase = draft(TradeDocumentType.PURCHASE,
                TradeDocumentSubtype.PURCHASE_RECEIPT, supplier, false,
                line("5.00", "1", null), line("5.00", "2", null));
        post(purchase, key("p3-post"));
        assertEquals(0, countPendingCost(purchase));
        assertEquals(2, countReadyCost(purchase));
        assertEquals(1, countPendingJournal(purchase));
        assertEquals(0, countReadyJournal(purchase));
    }

    // ============================ helpers ============================

    private long countPendingCost(long documentId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_cost_pending WHERE document_id=? AND status='PENDING'")) {
            ps.setLong(1, documentId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long countPendingJournal(long documentId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_journal_pending WHERE document_id=? AND status='PENDING'")) {
            ps.setLong(1, documentId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long countReadyCost(long documentId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_cost_pending WHERE document_id=? AND status='READY'")) {
            ps.setLong(1, documentId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long countReadyJournal(long documentId) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM biz_journal_pending WHERE document_id=? AND status='READY'")) {
            ps.setLong(1, documentId);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private long draft(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                       boolean twoLines, TradeDocumentCommands.Line... lines) {
        return draft(type, subtype, party, twoLines, null, lines);
    }

    private long draft(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                       boolean twoLines, Long sourceDocument,
                       TradeDocumentCommands.Line... lines) {
        long id = trade.documentService().createDraft(operator,
                new TradeDocumentCommands.Create(type, subtype, DATE, party, wh,
                        sourceDocument, "F3", List.of(lines)), key("draft"));
        trade.documentService().submit(id, operator, key("submit"));
        trade.documentService().approve(id, operator, key("approve"));
        return id;
    }

    private TradeDocumentCommands.Line line(String price, String qty, Long sourceLine) {
        return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                UnitPrice.of(price), 0, "商品", sourceLine);
    }

    private void post(long documentId, String key) {
        trade.documentService().post(documentId, operator, key);
    }

    private long insertAccountingEvent(String parentEventId, long documentId, long lineId,
                                       String eventType) {
        String now = Formatters.toDb(Formatters.now());
        try (var ps = database.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_accounting_event(parent_event_id,document_id,document_line_id,event_type,payload_version,quantity_scaled,amount_minor,cost_status,journal_status,payload,created_at) VALUES(?,?,?,?,1,10000,10000,'PENDING','PENDING','{}',?)")) {
            ps.setString(1, parentEventId);
            ps.setLong(2, documentId);
            ps.setLong(3, lineId);
            ps.setString(4, eventType);
            ps.setString(5, now);
            ps.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
        try (var ps = database.connections().writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private void deleteAccountingEvent(long id) {
        try (var ps = database.connections().writeConnection().prepareStatement(
                "DELETE FROM biz_accounting_event WHERE id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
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

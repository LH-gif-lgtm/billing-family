package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeOrderManagementTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long partyId;
    private long warehouseId;
    private long skuId;
    private long unitId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("OM-CREATOR", "制单人", null);
        approver = trade.operators().insert("OM-APPROVER", "审核人", null);
        for (long op : List.of(creator, approver)) {
            for (TradeOperation operation : TradeOperation.values()) {
                trade.operators().grant(op, TradeModule.MASTER_DATA, operation, true);
                trade.operators().grant(op, TradeModule.PURCHASE, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unitId = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        partyId = trade.masterData().insertParty(new Party(0, "S001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(partyId, "SUPPLIER");
        long goodsId = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unitId, 0, "ACTIVE", null));
        skuId = trade.masterData().insertSku(new Sku(0, goodsId, "G001", null, unitId, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuId, unitId, 1, 1, true);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("草稿可改表头和明细；提交后禁止编辑；退回后可再改再提交")
    void draftEditAndReturnWorkflow() {
        long orderId = trade.orderService().create(creator, command("10", "5.00"), key("create"));
        TradeOrderRepository.Order created = trade.orders().find(orderId).orElseThrow();
        assertEquals("DRAFT", created.status());
        assertEquals(50_00L, created.totalAmountMinor());
        assertEquals(1, trade.orders().lines(orderId).size());

        trade.orderService().updateDraft(orderId, creator, command("12", "6.50"), key("edit"));
        TradeOrderRepository.Order edited = trade.orders().find(orderId).orElseThrow();
        assertEquals(78_00L, edited.totalAmountMinor());
        TradeOrderRepository.OrderLine line = trade.orders().lines(orderId).get(0);
        assertEquals(Quantity.of("12").toScaled(), line.orderedQuantityScaled());
        assertEquals(UnitPrice.of("6.50").toScaled(), line.unitPriceScaled());

        trade.orderService().submit(orderId, creator);
        TradeOrderRepository.Order submitted = trade.orders().find(orderId).orElseThrow();
        assertNotNull(submitted.submittedBy());
        assertNotNull(submitted.submittedAt());
        assertThrows(BusinessException.class, () -> trade.orderService().updateDraft(
                orderId, creator, command("1", "1.00"), key("edit-submitted")));

        assertThrows(BusinessException.class, () -> trade.orderService().returnForRevision(
                orderId, creator, "制单人退回"));
        trade.orderService().returnForRevision(orderId, approver, "价格需要复核");
        TradeOrderRepository.Order returned = trade.orders().find(orderId).orElseThrow();
        assertEquals("DRAFT", returned.status());
        assertNull(returned.submittedBy());
        assertTrue(trade.audit().history("PURCHASE_ORDER", Long.toString(orderId)).stream()
                .anyMatch(event -> "order.return".equals(event.action())
                        && event.changeSummary() != null
                        && event.changeSummary().contains("价格需要复核")));

        trade.orderService().updateDraft(orderId, creator, command("8", "6.50"), key("edit-returned"));
        trade.orderService().submit(orderId, creator);
        assertThrows(BusinessException.class, () -> trade.orderService().approve(
                orderId, creator, "自审"));
        trade.orderService().approve(orderId, approver, "复核通过");
        TradeOrderRepository.Order approved = trade.orders().find(orderId).orElseThrow();
        assertEquals("APPROVED", approved.status());
        assertEquals(creator, approved.submittedBy());
        assertEquals(approver, approved.approvedBy());
        assertEquals("复核通过", approved.approvalNote());
        assertTrue(trade.audit().history("PURCHASE_ORDER", Long.toString(orderId)).stream()
                .anyMatch(event -> "order.submit".equals(event.action())));
        assertTrue(trade.audit().history("PURCHASE_ORDER", Long.toString(orderId)).stream()
                .anyMatch(event -> "order.approve".equals(event.action())));
    }

    @Test
    @DisplayName("订单可按编号、供应商、状态、日期、制单人、审核人筛选并分页")
    void searchFiltersAndPagination() {
        long first = trade.orderService().create(creator, command("1", "1.00"), key("s1"));
        for (int i = 0; i < 24; i++) {
            trade.orderService().create(creator, command("1", "1.00"), key("page-" + i));
        }
        trade.orderService().submit(first, creator);
        trade.orderService().approve(first, approver, "同意");

        String orderNo = trade.orders().find(first).orElseThrow().orderNo();
        List<TradeOrderRepository.Order> byNo = trade.orders().search("PURCHASE", orderNo,
                null, null, null, null, null, null, 0, 20);
        assertEquals(1, byNo.size());
        assertEquals(first, byNo.get(0).id());

        assertEquals(1, trade.orders().search("PURCHASE", null, partyId, "APPROVED",
                DATE, DATE, null, null, 0, 20).size());
        assertEquals(1, trade.orders().search("PURCHASE", null, null, null,
                DATE, DATE, creator, approver, 0, 20).size());
        assertEquals(25, trade.orders().countSearch("PURCHASE", null, partyId, null,
                DATE, DATE, creator, null));
        assertEquals(20, trade.orders().search("PURCHASE", null, null, null,
                DATE, DATE, null, null, 0, 20).size());
        assertEquals(5, trade.orders().search("PURCHASE", null, null, null,
                DATE, DATE, null, null, 20, 20).size());
        assertEquals(0, trade.orders().search("PURCHASE", null, null, null,
                DATE, LocalDate.of(2026, 10, 31), null, null, 0, 20).size());
    }

    private TradeOrderService.Create command(String quantity, String price) {
        return new TradeOrderService.Create(true, partyId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of(quantity), UnitPrice.of(price), 0, "订单", null)));
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

class SalesOrderManagementTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 7);

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long customerId;
    private long warehouseId;
    private long skuId;
    private long unitId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("SO-CREATOR", "销售制单人", null);
        approver = trade.operators().insert("SO-APPROVER", "销售审核人", null);
        for (long op : List.of(creator, approver)) {
            for (TradeOperation operation : TradeOperation.values()) {
                trade.operators().grant(op, TradeModule.MASTER_DATA, operation, true);
                trade.operators().grant(op, TradeModule.SALES, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unitId = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        customerId = trade.masterData().insertParty(new Party(0, "C001", "客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customerId, "CUSTOMER");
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
    @DisplayName("销售草稿编辑、提交、退回、再提交、异人审核、筛选与分页")
    void salesDraftReturnAndApproval() {
        long orderId = trade.orderService().create(creator, command("10", "10.00"), key("create"));
        assertEquals("SALES", trade.orders().find(orderId).orElseThrow().orderType());
        assertEquals(100_00L, trade.orders().find(orderId).orElseThrow().totalAmountMinor());
        trade.orderService().updateDraft(orderId, creator, command("12", "10.00"), key("edit"));
        assertEquals(120_00L, trade.orders().find(orderId).orElseThrow().totalAmountMinor());
        trade.orderService().submit(orderId, creator);
        assertThrows(BusinessException.class, () -> trade.orderService().updateDraft(
                orderId, creator, command("1", "1.00"), key("edit-submitted")));
        assertThrows(BusinessException.class, () -> trade.orderService().returnForRevision(
                orderId, creator, "自退"));
        trade.orderService().returnForRevision(orderId, approver, "客户价格需复核");
        assertEquals("DRAFT", trade.orders().find(orderId).orElseThrow().status());
        assertTrue(trade.audit().history("SALES_ORDER", Long.toString(orderId)).stream()
                .anyMatch(event -> "order.return".equals(event.action())));
        trade.orderService().updateDraft(orderId, creator, command("10", "10.00"), key("edit2"));
        trade.orderService().submit(orderId, creator);
        assertThrows(BusinessException.class, () -> trade.orderService().approve(
                orderId, creator, "自审"));
        trade.orderService().approve(orderId, approver, "销售审核通过");
        assertEquals("APPROVED", trade.orders().find(orderId).orElseThrow().status());
        assertEquals(approver, trade.orders().find(orderId).orElseThrow().approvedBy());
        assertEquals(creator, trade.orders().find(orderId).orElseThrow().submittedBy());

        String no = trade.orders().find(orderId).orElseThrow().orderNo();
        assertEquals(1, trade.orders().search("SALES", no, customerId, "APPROVED",
                DATE, DATE, creator, approver, 0, 20).size());
        for (int i = 0; i < 24; i++) {
            trade.orderService().create(creator, command("1", "1.00"), key("page-" + i));
        }
        assertEquals(25, trade.orders().countSearch("SALES", null, customerId, null,
                DATE, DATE, creator, null));
        assertEquals(20, trade.orders().search("SALES", null, null, null, DATE, DATE,
                null, null, 0, 20).size());
        assertEquals(5, trade.orders().search("SALES", null, null, null, DATE, DATE,
                null, null, 20, 20).size());

        trade.masterDataService().setPartyStatus("operator:" + creator, customerId, "INACTIVE");
        assertThrows(BusinessException.class, () -> trade.orderService().create(creator,
                command("1", "1.00"), key("inactive-customer")));
        assertEquals(orderId, trade.orders().find(orderId).orElseThrow().id());
        trade.masterDataService().setPartyStatus("operator:" + creator, customerId, "ACTIVE");
    }

    private TradeOrderService.Create command(String quantity, String price) {
        return new TradeOrderService.Create(false, customerId, warehouseId, DATE,
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of(quantity), UnitPrice.of(price), 0, "销售", null)));
    }

    private static String key(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}

package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.domain.FamilyRole;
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
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeOrderApprovalSeparationTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long creator;
    private long approver;
    private long warehouse;
    private long party;
    private long sku;
    private long unit;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        creator = trade.operators().insert("P4-CREATOR", "制单人", null);
        approver = trade.operators().insert("P4-APPROVER", "审核人", null);
        for (long op : List.of(creator, approver)) {
            for (TradeOperation operation : TradeOperation.values()) {
                trade.operators().grant(op, TradeModule.PURCHASE, operation, true);
                trade.operators().grant(op, TradeModule.MASTER_DATA, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        party = trade.masterData().insertParty(new Party(0, "S001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(party, "SUPPLIER");
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "G001", null, unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("提交后制单人不能自审，另一审核人可以通过")
    void creatorCannotApproveOwnOrder() {
        long order = trade.orderService().create(creator, new TradeOrderService.Create(
                true, party, warehouse, LocalDate.of(2026, 11, 7),
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                        Quantity.of("10"), UnitPrice.of("50.00"), 0, null, null))),
                "P4-SEP-1");
        trade.orderService().submit(order, creator);

        assertThrows(BusinessException.class,
                () -> trade.orderService().approve(order, creator, "自审"));
        trade.orderService().approve(order, approver, "同意");
        var saved = trade.orders().find(order).orElseThrow();
        assertEquals("APPROVED", saved.status());
        assertEquals(approver, saved.approvedBy());
        assertEquals(creator, saved.submittedBy());
    }
}

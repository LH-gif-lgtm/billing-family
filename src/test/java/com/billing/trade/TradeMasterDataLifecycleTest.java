package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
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

class TradeMasterDataLifecycleTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long operator;
    private long unitId;
    private long goodsId;
    private long skuId;
    private long partyId;
    private long warehouseId;
    private String actor;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operator = trade.operators().insert("MD-OP", "主数据操作员", null);
        for (TradeModule module : List.of(TradeModule.MASTER_DATA, TradeModule.PURCHASE)) {
            for (TradeOperation operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        actor = "operator:" + operator;
        unitId = trade.masterDataService().createUnit(actor, "PCS", "个", 0);
        goodsId = trade.masterDataService().createGoods(actor, "G001", "商品一", unitId,
                "规格A", "690000000001");
        skuId = trade.masterData().findSkuByCode("G001").orElseThrow().id();
        partyId = trade.masterDataService().createParty(actor, "S001", "供应商一", "BOTH",
                "张三", "13800000000", "本地");
        warehouseId = trade.masterDataService().createWarehouse(actor, "WH01", "主仓",
                "一号库", false);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("单位、商品、SKU、供应商、仓库可编辑且编码唯一")
    void editMasterDataAndRejectDuplicateCodes() {
        trade.masterDataService().updateUnit(actor, unitId, "PCS2", "件", 2);
        Unit unit = trade.masterData().findUnitById(unitId).orElseThrow();
        assertEquals("PCS2", unit.code());
        assertEquals("件", unit.name());
        assertEquals(2, unit.decimalPlaces());

        trade.masterDataService().updateGoods(actor, goodsId, "G002", "商品二", 1300, "备注");
        Goods goods = trade.masterData().findGoodsById(goodsId).orElseThrow();
        assertEquals("G002", goods.code());
        assertEquals("商品二", goods.name());
        assertEquals(1300, goods.taxRateBp());

        trade.masterDataService().updateSku(actor, skuId, "SKU002", "规格B");
        Sku sku = trade.masterData().findSkuById(skuId).orElseThrow();
        assertEquals("SKU002", sku.skuCode());
        assertEquals("规格B", sku.spec());

        trade.masterDataService().updateParty(actor, partyId, "S002", "供应商二", "李四",
                "13900000000", "新地址", "TAX-1");
        Party party = trade.masterData().findPartyById(partyId).orElseThrow();
        assertEquals("S002", party.code());
        assertEquals("供应商二", party.name());
        assertEquals("李四", party.contact());
        assertTrue(trade.masterData().partyRoles(partyId).contains("SUPPLIER"));
        assertTrue(trade.masterData().partyRoles(partyId).contains("CUSTOMER"));

        trade.masterDataService().updateWarehouse(actor, warehouseId, "WH02", "分仓",
                "二号库", "王五", "13700000000");
        Warehouse warehouse = trade.masterData().findWarehouseById(warehouseId).orElseThrow();
        assertEquals("WH02", warehouse.code());
        assertEquals("分仓", warehouse.name());

        long otherUnit = trade.masterDataService().createUnit(actor, "BOX", "箱", 0);
        assertThrows(BusinessException.class, () -> trade.masterDataService().updateUnit(
                actor, otherUnit, "PCS2", "重复", 0));
        long otherGoods = trade.masterDataService().createGoods(actor, "G003", "商品三", unitId,
                null, null);
        assertThrows(BusinessException.class, () -> trade.masterDataService().updateGoods(
                actor, otherGoods, "G002", "重复", 0, null));
    }

    @Test
    @DisplayName("停用主数据不删除历史；停用商品/SKU后禁止新采购")
    void deactivatePreservesHistoryAndBlocksNewPurchase() {
        long orderId = trade.orderService().create(operator, new TradeOrderService.Create(
                true, partyId, warehouseId, LocalDate.of(2026, 11, 7),
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of("10"), UnitPrice.of("5.00"), 0, "历史订单", null))),
                "MD-ORDER-1");
        long lineId = trade.orderService().lines(orderId).get(0).id();

        trade.masterDataService().setGoodsStatus(actor, goodsId, "INACTIVE");
        trade.masterDataService().setSkuStatus(actor, skuId, "INACTIVE");
        trade.masterDataService().setPartyStatus(actor, partyId, "INACTIVE");
        trade.masterDataService().setWarehouseStatus(actor, warehouseId, "INACTIVE");
        trade.masterDataService().setUnitStatus(actor, unitId, "INACTIVE");

        assertEquals("INACTIVE", trade.masterData().findGoodsById(goodsId).orElseThrow().status());
        assertEquals("INACTIVE", trade.masterData().findSkuById(skuId).orElseThrow().status());
        assertTrue(trade.masterData().findGoodsById(goodsId).isPresent(),
                "停用不得物理删除商品");
        assertTrue(trade.masterData().findSkuById(skuId).isPresent(),
                "停用不得物理删除 SKU");

        assertEquals(orderId, trade.orderService().require(orderId).id());
        assertEquals(lineId, trade.orderService().lines(orderId).get(0).id(),
                "历史订单行必须仍可读取");

        assertThrows(BusinessException.class, () -> trade.orderService().create(operator,
                new TradeOrderService.Create(true, partyId, warehouseId,
                        LocalDate.of(2026, 11, 7),
                        List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                                Quantity.of("1"), UnitPrice.of("5.00"), 0, null, null))),
                "MD-ORDER-2"));

        trade.masterDataService().setGoodsStatus(actor, goodsId, "ACTIVE");
        trade.masterDataService().setSkuStatus(actor, skuId, "ACTIVE");
        trade.masterDataService().setPartyStatus(actor, partyId, "ACTIVE");
        trade.masterDataService().setWarehouseStatus(actor, warehouseId, "ACTIVE");
        trade.masterDataService().setUnitStatus(actor, unitId, "ACTIVE");
        long second = trade.orderService().create(operator, new TradeOrderService.Create(
                true, partyId, warehouseId, LocalDate.of(2026, 11, 7),
                List.of(new TradeDocumentCommands.Line(skuId, unitId, 1, 1,
                        Quantity.of("1"), UnitPrice.of("5.00"), 0, null, null))),
                "MD-ORDER-3");
        assertTrue(second > 0);
        assertFalse(trade.masterData().findGoodsById(goodsId).isEmpty());
    }
}

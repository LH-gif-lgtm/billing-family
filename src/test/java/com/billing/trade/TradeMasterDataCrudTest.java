package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeAuditRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.service.TradeMasterDataService;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeMasterDataCrudTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeMasterDataRepository repository;
    private TradeMasterDataService service;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        repository = new TradeMasterDataRepository(database.connections());
        TradeAuditService audit = new TradeAuditService(
                new TradeAuditRepository(database.connections()), database.transactions(),
                Clock.systemDefaultZone());
        service = new TradeMasterDataService(repository, database.transactions(), audit);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("创建单位、商品/SKU、供应商、仓库")
    void createsMasterData() {
        long unit = service.createUnit("identity:1", "PCS", "个", 0);
        long goods = service.createGoods("identity:1", "G001", "测试商品", unit,
                "500ml", "690000000001");
        long supplier = service.createParty("identity:1", "S001", "测试供应商",
                "SUPPLIER", "张三", "13800000000", "南昌");
        long warehouse = service.createWarehouse("identity:1", "WH01", "主仓", null, true);

        assertTrue(unit > 0 && goods > 0 && supplier > 0 && warehouse > 0);
        assertEquals("测试商品", repository.findGoodsByCode("G001").orElseThrow().name());
        assertEquals(goods, repository.findSkuByCode("G001").orElseThrow().goodsId());
        assertEquals("测试供应商", repository.findPartyByCode("S001").orElseThrow().name());
        assertTrue(repository.partyRoles(supplier).contains("SUPPLIER"));
    }

    @Test
    @DisplayName("重复商品编码失败且不留下半条 SKU")
    void duplicateGoodsRejected() {
        long unit = service.createUnit("identity:1", "PCS", "个", 0);
        service.createGoods("identity:1", "G001", "测试商品", unit, null, null);
        assertThrows(BusinessException.class,
                () -> service.createGoods("identity:1", "G001", "重复", unit, null, null));
        assertEquals(1, repository.listGoods().size());
        assertEquals(1, repository.listSkus().size());
    }
}

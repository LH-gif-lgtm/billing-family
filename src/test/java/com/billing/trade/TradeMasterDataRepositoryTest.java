package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessEntity;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitConversion;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeMasterDataRepository;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeMasterDataRepositoryTest {

    @TempDir
    Path temp;

    private Database database;
    private TradeMasterDataRepository repository;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        repository = new TradeMasterDataRepository(database.connections());
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("经营主体可保存/更新，仍只有一行")
    void entityRoundTrip() {
        repository.saveEntity(BusinessEntity.create("测试商贸主体"));
        assertEquals("测试商贸主体", repository.entity().orElseThrow().name());

        repository.saveEntity(new BusinessEntity(1, "改名后的主体", "CNY", "GENERAL", 4, "ACTIVE"));
        BusinessEntity updated = repository.entity().orElseThrow();
        assertEquals("改名后的主体", updated.name());
        assertEquals(4, updated.fiscalYearStartMonth());
        assertEquals("GENERAL", updated.accountingStandard());
    }

    @Test
    @DisplayName("仓库编码唯一；默认仓最多一个")
    void warehouseCodesAndDefaultAreConstrained() {
        long main = repository.insertWarehouse(new Warehouse(0, "WH01", "主仓", null,
                null, null, true, "ACTIVE"));
        assertTrue(main > 0);
        assertEquals("主仓", repository.findWarehouseByCode("WH01").orElseThrow().name());
        assertEquals(2, repository.listWarehouses().size());
        assertTrue(repository.findWarehouseByCode("SYS-TRANSIT").isPresent());

        assertThrows(DbException.class, () -> repository.insertWarehouse(
                new Warehouse(0, "WH01", "重复编码", null, null, null, false, "ACTIVE")));
        assertThrows(DbException.class, () -> repository.insertWarehouse(
                new Warehouse(0, "WH02", "第二个默认仓", null, null, null, true, "ACTIVE")));
    }

    @Test
    @DisplayName("单位/换算：1 箱 = 12 个，唯一且不能用自换算")
    void unitConversionRoundTrip() {
        long pcs = repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        long box = repository.insertUnit(new Unit(0, "BOX", "箱", 0, "ACTIVE"));
        repository.insertConversion(new UnitConversion(0, box, pcs, 12, 1));

        UnitConversion conversion = repository.findConversion(box, pcs).orElseThrow();
        assertEquals(12, conversion.numerator());
        assertEquals(1, conversion.denominator());
        assertEquals(com.billing.trade.domain.Quantity.of("12"),
                conversion.convert(com.billing.trade.domain.Quantity.of("1"),
                        java.math.RoundingMode.HALF_UP));

        assertThrows(DbException.class, () -> repository.insertConversion(
                new UnitConversion(0, box, pcs, 12, 1)));
        assertThrows(DbException.class, () -> repository.insertConversion(
                new UnitConversion(0, pcs, pcs, 1, 1)));
    }

    @Test
    @DisplayName("单位换算的 64 位整数往返不丢精度")
    void conversionKeepsSixtyFourBitValues() {
        long pcs = repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        long box = repository.insertUnit(new Unit(0, "BOX", "箱", 0, "ACTIVE"));
        long large = 9_000_000_000_000L;
        repository.insertConversion(new UnitConversion(0, box, pcs, large, 7));

        UnitConversion loaded = repository.findConversion(box, pcs).orElseThrow();
        assertEquals(large, loaded.numerator());
        assertEquals(7, loaded.denominator());
    }

    @Test
    @DisplayName("商品/SKU/条码：外键、唯一键与多条码结构可用")
    void goodsSkuAndBarcodeRoundTrip() {
        long pcs = repository.insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        long box = repository.insertUnit(new Unit(0, "BOX", "箱", 0, "ACTIVE"));
        long goodsId = repository.insertGoods(new Goods(0, "G001", "测试商品", "GOODS", pcs,
                1300, "ACTIVE", "备注"));
        long skuId = repository.insertSku(new Sku(0, goodsId, "SKU001", "红色", pcs, "ACTIVE"));
        repository.insertSkuUnit(skuId, pcs, 1, 1, true);
        repository.insertSkuUnit(skuId, box, 12, 1, false);
        repository.insertBarcode(skuId, "690000000001", null, true);

        Goods goods = repository.findGoodsByCode("G001").orElseThrow();
        assertEquals("测试商品", goods.name());
        assertEquals(1300, goods.taxRateBp());
        Sku sku = repository.findSkuByCode("SKU001").orElseThrow();
        assertEquals(goodsId, sku.goodsId());
        assertEquals(pcs, sku.baseUnitId());

        assertThrows(DbException.class, () -> repository.insertBarcode(
                skuId, "690000000001", null, false));
        assertThrows(DbException.class, () -> repository.insertGoods(
                new Goods(0, "G002", "坏商品", "GOODS", 99999, 0, "ACTIVE", null)));
    }

    @Test
    @DisplayName("往来单位可同时是客户与供应商；角色唯一")
    void partyRolesAreMultiValued() {
        long partyId = repository.insertParty(new Party(0, "P001", "测试客户", "张三",
                "13800000000", "地址", null, "ACTIVE"));
        repository.addPartyRole(partyId, "CUSTOMER");
        repository.addPartyRole(partyId, "SUPPLIER");

        assertEquals(Set.of("CUSTOMER", "SUPPLIER"), repository.partyRoles(partyId));
        assertEquals("测试客户", repository.findPartyByCode("P001").orElseThrow().name());
        assertThrows(DbException.class, () -> repository.addPartyRole(partyId, "CUSTOMER"));
    }

    @Test
    @DisplayName("商贸资金账户编码唯一，默认账户最多一个")
    void fundAccountsAreConstrained() {
        long cash = repository.insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        assertTrue(cash > 0);
        assertEquals("现金", repository.findFundAccountByCode("CASH01").orElseThrow().name());

        assertThrows(DbException.class, () -> repository.insertFundAccount(
                new FundAccount(0, "CASH01", "重复", "CASH", "CNY", false, "ACTIVE", null)));
        assertThrows(DbException.class, () -> repository.insertFundAccount(
                new FundAccount(0, "BANK01", "第二个默认", "BANK", "CNY", true, "ACTIVE", null)));
    }
}

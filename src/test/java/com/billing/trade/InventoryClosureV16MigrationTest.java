package com.billing.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Unit;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeOperatorRepository;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InventoryClosureV16MigrationTest {
    @TempDir Path temp;

    @Test void v15UpgradePreservesDataAndGrantsNothing() throws Exception {
        var paths = TempDb.paths(temp);
        long goods, operator;
        try (var db = Database.open(paths, 15, AppVersion.VERSION)) {
            var master = new TradeMasterDataRepository(db.connections());
            long unit = master.insertUnit(new Unit(0, "OLD-U", "旧单位", 0, "ACTIVE"));
            goods = master.insertGoods(new Goods(0, "OLD-G", "旧商品", "GOODS", unit, 0, "ACTIVE", "保留原字段"));
            var operators = new TradeOperatorRepository(db.connections());
            operator = operators.insert("OLD-OP", "旧操作员", null);
            operators.grant(operator, TradeModule.INVENTORY, TradeOperation.BROWSE, true);
        }
        try (var db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(17, db.schemaVersion());
            assertEquals(93, db.integrity().quickCheck().profile().tables());
            assertEquals(java.util.List.of(16, 17), db.migration().appliedVersions());
            assertTrue(Files.exists(db.migration().preMigrationBackup()));
            try (var ps = db.connections().writeConnection().prepareStatement(
                    "SELECT name,remark,category_id FROM biz_goods WHERE id=?")) {
                ps.setLong(1, goods);
                try (var rs = ps.executeQuery()) {
                    assertTrue(rs.next()); assertEquals("旧商品", rs.getString(1));
                    assertEquals("保留原字段", rs.getString(2)); assertNull(rs.getObject(3));
                }
            }
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM biz_goods_category"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM biz_operator_warehouse_permission"));
            assertEquals(4, scalar(db, "SELECT COUNT(*) FROM biz_operator_permission"));
            assertTrue(new TradeOperatorRepository(db.connections()).hasPermission(operator,
                    TradeModule.INVENTORY, TradeOperation.BROWSE));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM biz_operator_permission "
                    + "WHERE module='INVENTORY' AND operation IN ('COST','EXPORT')"));
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM sqlite_master WHERE type='view' AND name='v_inventory_overview'"));
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM sqlite_master WHERE type='view' AND name='v_inventory_ledger'"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM sqlite_master WHERE name='ux_biz_quality_scrap_active'"));
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM sqlite_master WHERE name='ix_biz_quality_scrap_active_quantity'"));
            try (var ps = db.connections().writeConnection().prepareStatement("PRAGMA foreign_key_check"); var rs = ps.executeQuery()) {
                assertFalse(rs.next());
            }
        }
        try (var db = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertTrue(db.migration().isNoOp());
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM biz_goods"));
        }
        var denied = assertThrows(com.billing.security.LedgerOwnershipException.class,
                () -> Database.open(paths, 15, AppVersion.VERSION));
        assertTrue(denied.getMessage().contains("17"));
        assertTrue(denied.getMessage().contains("15"));
    }

    @Test void categoryAndScopeForeignKeysRejectInvalidLinks() throws Exception {
        try (var db = TempDb.freshDatabase(temp)) {
            assertThrows(java.sql.SQLException.class, () -> {
                try (var ps = db.connections().writeConnection().prepareStatement(
                        "INSERT INTO biz_operator_warehouse_permission(operator_id,warehouse_id,operation,allowed,updated_at) VALUES(999,999,'DETAIL',1,'2026-11-08 12:00:00')")) { ps.executeUpdate(); }
            });
            var master = new TradeMasterDataRepository(db.connections());
            long unit = master.insertUnit(new Unit(0, "U", "件", 0, "ACTIVE"));
            long goods = master.insertGoods(new Goods(0, "G", "商品", "GOODS", unit, 0, "ACTIVE", null));
            assertThrows(java.sql.SQLException.class, () -> {
                try (var ps = db.connections().writeConnection().prepareStatement("UPDATE biz_goods SET category_id=999 WHERE id=?")) {
                    ps.setLong(1, goods); ps.executeUpdate();
                }
            });
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM biz_operator_warehouse_permission"));
        }
    }

    private long scalar(Database db, String sql) throws Exception {
        try (var ps = db.connections().writeConnection().prepareStatement(sql); var rs = ps.executeQuery()) {
            assertTrue(rs.next()); return rs.getLong(1);
        }
    }
}

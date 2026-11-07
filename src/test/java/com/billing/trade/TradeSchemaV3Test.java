package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.db.DbException;
import com.billing.infra.Formatters;
import com.billing.support.DbFixture;
import com.billing.support.DbStats;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessEntity;
import com.billing.trade.repository.TradeMasterDataRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TradeSchemaV3Test {

    private static final List<String> V3_TABLES = List.of(
            "biz_entity", "biz_warehouse", "biz_unit", "biz_unit_conversion",
            "biz_goods", "biz_sku", "biz_sku_unit", "biz_sku_barcode",
            "biz_party", "biz_party_role", "biz_fund_account",
            "platform_idempotency", "biz_business_event", "biz_audit_event");

    private static final List<String> V4_TABLES = List.of(
            "biz_operator", "biz_operator_permission", "biz_period",
            "biz_document_number_sequence", "biz_document", "biz_document_line",
            "biz_document_status_history", "biz_document_link", "biz_stock_ledger",
            "biz_stock_balance", "biz_cost_pending", "biz_journal_pending",
            "biz_receivable", "biz_payment", "biz_settlement_allocation", "biz_fund_ledger",
            "biz_payable", "biz_disbursement", "biz_payable_allocation", "biz_refund",
            "biz_refund_fund_ledger", "biz_disbursement_fund_ledger");

    private static final Pattern REFERENCES = Pattern.compile("REFERENCES\\s+([A-Za-z0-9_]+)");

    @TempDir
    Path temp;

    @Test
    @DisplayName("全新数据库：schema v14，87 张表，V3/V4 表存在，家庭表保留")
    void freshDatabaseHasV4Tables() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            assertEquals(14, database.schemaVersion());
            assertEquals(87, database.integrity().quickCheck().profile().tables());
            for (String table : V3_TABLES) {
                assertTrue(tableExists(database, table), "缺少表：" + table);
            }
            for (String table : V4_TABLES) {
                assertTrue(tableExists(database, table), "缺少表：" + table);
            }
            assertTrue(tableExists(database, "txn"), "家庭表 txn 不能被替换");
            assertTrue(tableExists(database, "user_identity"), "家庭身份表不能被替换");
        }
    }

    @Test
    @DisplayName("V2→V7：保留家庭数据，迁移前有备份，重复打开不重复迁移")
    void v2ToV4PreservesFamilyDataAndIsIdempotent() throws SQLException {
        var paths = TempDb.paths(temp);
        try (Database v2 = Database.open(paths, 2, "2.1.0")) {
            assertEquals(2, v2.schemaVersion());
            long accountId = DbFixture.accountIdByName(v2, "现金");
            long categoryId = DbFixture.categoryIdByNameAndType(v2, "买菜", "EXPENSE");
            DbFixture.insertTxn(v2, DbFixture.expense(1234, accountId, categoryId));
        }

        try (Database v4 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(14, v4.schemaVersion());
            assertEquals(1, DbStats.txnCount(v4));
            assertNotNull(v4.migration().preMigrationBackup());
            assertTrue(Files.exists(v4.migration().preMigrationBackup()));
            assertTrue(tableExists(v4, "biz_entity"));
            assertTrue(tableExists(v4, "platform_idempotency"));
            assertTrue(tableExists(v4, "biz_document"));
            assertTrue(tableExists(v4, "biz_payable"));
            assertTrue(tableExists(v4, "biz_refund"));
            assertTrue(tableExists(v4, "biz_receivable"));
        }

        try (Database again = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertTrue(again.migration().isNoOp(), "V5 已应用时不应重复迁移");
            assertEquals(1, DbStats.txnCount(again), "重复打开不能改变家庭数据");
        }
    }

    @Test
    @DisplayName("V3→V7：保留 V3 主数据并新增单据/库存/往来/应付退款表")
    void v3ToV4PreservesMasterData() throws SQLException {
        var paths = TempDb.paths(temp);
        try (Database v3 = Database.open(paths, 3, "3.0.0")) {
            assertEquals(3, v3.schemaVersion());
            TradeMasterDataRepository repository = new TradeMasterDataRepository(v3.connections());
            repository.insertUnit(new com.billing.trade.domain.Unit(0, "PCS", "个", 0, "ACTIVE"));
        }
        try (Database v4 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(14, v4.schemaVersion());
            assertTrue(tableExists(v4, "biz_document"));
            assertTrue(tableExists(v4, "biz_payable"));
            assertTrue(tableExists(v4, "biz_refund"));
            assertEquals("个", new TradeMasterDataRepository(v4.connections())
                    .findUnitByCode("PCS").orElseThrow().name());
        }
    }

    @Test
    @DisplayName("V4→V7：保留 V4 数据并追加应付/退款/事件契约")
    void v4ToV5PreservesData() throws SQLException {
        var paths = TempDb.paths(temp);
        try (Database v4 = Database.open(paths, 4, "4.0.0")) {
            assertEquals(4, v4.schemaVersion());
            new TradeMasterDataRepository(v4.connections())
                    .insertUnit(new com.billing.trade.domain.Unit(0, "BOX", "箱", 0, "ACTIVE"));
        }
        try (Database v5 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(14, v5.schemaVersion());
            assertTrue(tableExists(v5, "biz_payable"));
            assertTrue(tableExists(v5, "biz_refund"));
            assertEquals("箱", new TradeMasterDataRepository(v5.connections())
                    .findUnitByCode("BOX").orElseThrow().name());
        }
    }

    @Test
    @DisplayName("经营主体只能有一行；第二行被数据库拒绝")
    void entityIsSingleRow() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            TradeMasterDataRepository repository = new TradeMasterDataRepository(database.connections());
            repository.saveEntity(BusinessEntity.create("测试经营主体"));
            assertEquals("测试经营主体", repository.entity().orElseThrow().name());

            assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                        "INSERT INTO biz_entity(id,name,base_currency,accounting_standard,fiscal_year_start_month,status,created_at,updated_at) VALUES(2,'second','CNY','SMALL_BUSINESS',1,'ACTIVE',?,?)")) {
                    String now = Formatters.toDb(Formatters.now());
                    ps.setString(1, now);
                    ps.setString(2, now);
                    ps.executeUpdate();
                }
            });
        }
    }

    @Test
    @DisplayName("幂等表拒绝非法指纹；审计表拒绝未知结果")
    void persistenceConstraintsAreEnforced() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            String now = Formatters.toDb(Formatters.now());
            assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                        "INSERT INTO platform_idempotency(scope,idempotency_key,operation,request_fingerprint,status,created_at,updated_at) VALUES('trade','k1','op','NOT-A-SHA', 'PENDING',?,?)")) {
                    ps.setString(1, now);
                    ps.setString(2, now);
                    ps.executeUpdate();
                }
            });
            assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                        "INSERT INTO biz_audit_event(actor,action,domain,result,created_at) VALUES('identity:1','x','trade','MAYBE',?)")) {
                    ps.setString(1, now);
                    ps.executeUpdate();
                }
            });
        }
    }

    @Test
    @DisplayName("商贸外键只指向商贸表，不出现跨域外键")
    void tradeForeignKeysStayInTradeNamespace() throws SQLException {
        try (Database database = TempDb.freshDatabase(temp)) {
            try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                    "SELECT name,sql FROM sqlite_master WHERE type='table' AND name IN ('biz_goods','biz_sku','biz_sku_unit','biz_sku_barcode','biz_party_role','biz_audit_event')")) {
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String table = rs.getString("name");
                        String sql = rs.getString("sql");
                        Matcher matcher = REFERENCES.matcher(sql == null ? "" : sql);
                        while (matcher.find()) {
                            String parent = matcher.group(1);
                            assertTrue(parent.startsWith("biz_"),
                                    table + " 出现了跨域外键：" + parent);
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("V3 迁移中断：冲突对象导致整版回滚，不留下半套商贸表")
    void failedMigrationRollsBackEntireV3() throws SQLException {
        var paths = TempDb.paths(temp);
        try (Database v2 = Database.open(paths, 2, "2.1.0")) {
            try (PreparedStatement ps = v2.connections().writeConnection().prepareStatement(
                    "CREATE TABLE biz_entity(id INTEGER PRIMARY KEY)")) {
                ps.executeUpdate();
            }
        }

        assertThrows(DbException.class, () -> Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION));

        try (Database stillV2 = Database.open(paths, 2, "2.1.0")) {
            assertEquals(2, stillV2.schemaVersion(), "失败迁移不能记录 V3");
            assertFalse(tableExists(stillV2, "biz_warehouse"),
                    "V3 前半段建表必须随事务回滚");
            assertTrue(tableExists(stillV2, "biz_entity"),
                    "冲突表是测试预先创建的，不属于成功 V3");
        }
    }

    private boolean tableExists(Database database, String tableName) throws SQLException {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?")) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        }
    }
}

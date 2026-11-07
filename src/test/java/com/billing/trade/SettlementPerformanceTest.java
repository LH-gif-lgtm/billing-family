package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradePayableRepository;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 结算中心大数据量查询基线。
 *
 * <p>数据使用固定 SQL 批量插入临时测试库，不连接真实账本；验证的是现有数据库分页/索引路径，
 * 不是 GUI 像素级性能。结果写入 P4_R3_PERFORMANCE_REPORT。
 */
class SettlementPerformanceTest {

    private static final int RECEIVABLES = 5_000;
    private static final int PAYABLES = 5_000;
    private static final int PAYMENTS = 1_000;

    @TempDir
    Path temp;

    private Database database;
    private TradeServices trade;
    private long partyId;
    private long warehouseId;
    private long fundAccountId;
    private long operatorId;

    @BeforeEach
    void setUp() {
        database = TempDb.freshDatabase(temp);
        trade = TradeServices.create(database);
        operatorId = trade.operators().insert("PERF-OP", "性能操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operatorId, module, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-11", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), "OPEN"));
        long unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouseId = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, false, "ACTIVE"));
        partyId = trade.masterData().insertParty(new Party(0, "P001", "性能客户", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(partyId, "CUSTOMER");
        trade.masterData().addPartyRole(partyId, "SUPPLIER");
        fundAccountId = trade.masterData().insertFundAccount(new FundAccount(0, "PERF-CASH",
                "性能现金", "CASH", "CNY", false, "ACTIVE", null));
        trade.audit().beginEvent("operator:" + operatorId, "perf.seed", "trade.perf",
                "PERF", "1", null, null, java.util.Map.of("kind", "performance"));
        seed();
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    @DisplayName("10000 应收应付 + 1000 资金流水分页查询基线")
    void largeSettlementQueries() {
        long t0 = System.nanoTime();
        long arCount = trade.settlements().countReceivables(null, null, null, null, null,
                null, null);
        var arPage = trade.settlements().searchReceivables(null, null, null, null, null,
                null, null, 4_980, 20);
        long arMs = (System.nanoTime() - t0) / 1_000_000;
        assertTrue(arCount >= RECEIVABLES);
        assertTrue(arPage.size() == 20);

        t0 = System.nanoTime();
        long apCount = trade.payables().countPayables(null, null, null, null, null);
        var apPage = trade.payables().searchPayables(null, null, null, null, null,
                4_980, 20);
        long apMs = (System.nanoTime() - t0) / 1_000_000;
        assertTrue(apCount >= PAYABLES);
        assertTrue(apPage.size() == 20);

        t0 = System.nanoTime();
        var entries = trade.fundLedger().listEntries(null, null, null, null,
                980, 20);
        long fundMs = (System.nanoTime() - t0) / 1_000_000;
        assertTrue(entries.size() == 20);

        System.out.printf("PERF arCount=%d ms=%d apCount=%d ms=%d fundPage=%d ms=%d%n",
                arCount, arMs, apCount, apMs, entries.size(), fundMs);
        assertTrue(arMs < 3_000, "应收分页超过 3s：" + arMs);
        assertTrue(apMs < 3_000, "应付分页超过 3s：" + apMs);
        assertTrue(fundMs < 3_000, "资金流水分页超过 3s：" + fundMs);
    }

    private void seed() {
        database.transactions().inTransaction(() -> {
            try {
                seedDocumentsAndBalances();
                seedPayments();
                return null;
            } catch (Exception e) {
                throw new IllegalStateException("性能数据准备失败", e);
            }
        });
    }

    private void seedDocumentsAndBalances() throws Exception {
        String now = "2026-11-07 12:00:00";
        try (PreparedStatement doc = database.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_document(document_no,document_type,document_subtype,status,document_date,party_id,warehouse_id,currency,total_amount_minor,total_quantity_scaled,operator_id,version,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)");
             PreparedStatement ar = database.connections().writeConnection().prepareStatement(
                     "INSERT INTO biz_receivable(document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)");
             PreparedStatement ap = database.connections().writeConnection().prepareStatement(
                     "INSERT INTO biz_payable(document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")) {
            for (int i = 0; i < RECEIVABLES; i++) {
                long id = insertDocument(doc, "PERF-AR-" + i, "SALE", "SALE",
                        LocalDate.of(2026, 11, 7), now);
                ar.setLong(1, id);
                ar.setLong(2, partyId);
                ar.setLong(3, 100_00);
                ar.setLong(4, 100_00);
                ar.setLong(5, 0);
                ar.setLong(6, 0);
                ar.setLong(7, 0);
                ar.setLong(8, 100_00);
                ar.setString(9, "OPEN");
                ar.setString(10, "2026-12-07");
                ar.setString(11, now);
                ar.setString(12, now);
                ar.addBatch();
                if (i % 500 == 0) ar.executeBatch();
            }
            ar.executeBatch();
            for (int i = 0; i < PAYABLES; i++) {
                long id = insertDocument(doc, "PERF-AP-" + i, "PURCHASE", "PURCHASE_RECEIPT",
                        LocalDate.of(2026, 11, 7), now);
                ap.setLong(1, id);
                ap.setLong(2, partyId);
                ap.setLong(3, 100_00);
                ap.setLong(4, 100_00);
                ap.setLong(5, 0);
                ap.setLong(6, 0);
                ap.setLong(7, 0);
                ap.setLong(8, 100_00);
                ap.setString(9, "OPEN");
                ap.setString(10, "2026-12-07");
                ap.setString(11, now);
                ap.setString(12, now);
                ap.addBatch();
                if (i % 500 == 0) ap.executeBatch();
            }
            ap.executeBatch();
        }
    }

    private long insertDocument(PreparedStatement ps, String no, String type, String subtype,
                                LocalDate date, String now) throws Exception {
        ps.setString(1, no);
        ps.setString(2, type);
        ps.setString(3, subtype);
        ps.setString(4, "APPROVED");
        ps.setString(5, date.toString());
        ps.setLong(6, partyId);
        ps.setLong(7, warehouseId);
        ps.setString(8, "CNY");
        ps.setLong(9, 100_00);
        ps.setLong(10, 1);
        ps.setLong(11, operatorId);
        ps.setInt(12, 0);
        ps.setString(13, now);
        ps.setString(14, now);
        ps.executeUpdate();
        try (PreparedStatement id = database.connections().writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             var rs = id.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private void seedPayments() throws Exception {
        String now = "2026-11-07 12:00:00";
        String event = firstEvent();
        try (PreparedStatement payment = database.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_payment(payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)");
             PreparedStatement ledger = database.connections().writeConnection().prepareStatement(
                     "INSERT INTO biz_fund_ledger(fund_account_id,direction,amount_minor,payment_id,business_event_id,created_at) VALUES(?,?,?,?,?,?)")) {
            for (int i = 0; i < PAYMENTS; i++) {
                payment.setString(1, "PERF-PAY-" + i);
                payment.setLong(2, partyId);
                payment.setLong(3, fundAccountId);
                payment.setLong(4, 100);
                payment.setLong(5, 0);
                payment.setString(6, "OPEN");
                payment.setString(7, "2026-11-07");
                payment.setLong(8, operatorId);
                payment.setString(9, event);
                payment.setString(10, now);
                payment.setString(11, now);
                payment.executeUpdate();
                long paymentId = lastId();
                ledger.setLong(1, fundAccountId);
                ledger.setString(2, "IN");
                ledger.setLong(3, 100);
                ledger.setLong(4, paymentId);
                ledger.setString(5, event);
                ledger.setString(6, now);
                ledger.addBatch();
                if (i % 500 == 0) ledger.executeBatch();
            }
            ledger.executeBatch();
        }
    }

    private long lastId() throws Exception {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             var rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private String firstEvent() throws Exception {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT event_id FROM biz_business_event LIMIT 1");
             var rs = ps.executeQuery()) {
            if (rs.next()) return rs.getString(1);
        }
        throw new IllegalStateException("性能数据缺少业务事件");
    }
}

package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Party;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 1000/5000/10000 笔资金流水的真实 Repository 查询基线。 */
class FundFlowPerformanceTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("1000/5000/10000 笔资金流水：首页/中间页/末页查询与内存")
    void fundFlowScales() throws Exception {
        measure(1_000);
        measure(5_000);
        measure(10_000);
    }

    private void measure(int count) throws Exception {
        Path dir = temp.resolve("fund-" + count);
        Files.createDirectories(dir);
        try (Database database = TempDb.freshDatabase(dir)) {
            TradeServices trade = TradeServices.create(database);
            long operator = trade.operators().insert("FUND-PERF-" + count, "资金性能", null);
            trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                    LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
            long party = trade.masterData().insertParty(new Party(0, "FP" + count,
                    "资金性能客户", null, null, null, null, "ACTIVE"));
            trade.masterData().addPartyRole(party, "CUSTOMER");
            long fund = trade.masterData().insertFundAccount(new FundAccount(0,
                    "FP-CASH-" + count, "性能现金", "CASH", "CNY", false, "ACTIVE", null));
            String event = trade.audit().beginEvent("operator:" + operator, "perf.seed",
                    "trade.perf", "PERF", Integer.toString(count), null, null,
                    java.util.Map.of("kind", "fund-flow")).value();
            seed(database, count, party, fund, operator, event);

            long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            long t0 = System.nanoTime();
            var first = trade.fundLedger().listEntries(fund, "CUSTOMER_RECEIPT",
                    LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), 0, 20);
            long firstMs = (System.nanoTime() - t0) / 1_000_000;
            t0 = System.nanoTime();
            var middle = trade.fundLedger().listEntries(fund, "CUSTOMER_RECEIPT",
                    null, null, count / 2, 20);
            long middleMs = (System.nanoTime() - t0) / 1_000_000;
            t0 = System.nanoTime();
            var last = trade.fundLedger().listEntries(fund, "CUSTOMER_RECEIPT",
                    null, null, count - 20, 20);
            long lastMs = (System.nanoTime() - t0) / 1_000_000;
            long heapAfter = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            assertEquals(20, first.size());
            if (count >= 40) {
                assertEquals(20, middle.size());
                assertEquals(20, last.size());
            }
            assertTrue(firstMs < 3_000, "首页查询超过 3s：" + firstMs);
            assertTrue(middleMs < 3_000, "中间页查询超过 3s：" + middleMs);
            assertTrue(lastMs < 3_000, "末页查询超过 3s：" + lastMs);
            System.out.printf("PERF_FUND rows=%d firstMs=%d middleMs=%d lastMs=%d "
                            + "heapDeltaBytes=%d%n", count, firstMs, middleMs, lastMs,
                    heapAfter - heapBefore);
        }
    }

    private void seed(Database database, int count, long party, long fund, long operator,
                      String event) {
        database.transactions().inTransaction(() -> {
            String now = "2026-11-07 12:00:00";
            try (PreparedStatement payment = database.connections().writeConnection()
                    .prepareStatement("INSERT INTO biz_payment(payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,0,'OPEN',?,?,?,?,?)");
                 PreparedStatement ledger = database.connections().writeConnection()
                    .prepareStatement("INSERT INTO biz_fund_ledger(fund_account_id,direction,amount_minor,payment_id,business_event_id,created_at) VALUES(?, 'IN',?,?,?,?)");
                 PreparedStatement last = database.connections().writeConnection()
                    .prepareStatement("SELECT last_insert_rowid()")) {
                for (int i = 0; i < count; i++) {
                    payment.setString(1, "FP-" + count + "-" + i);
                    payment.setLong(2, party);
                    payment.setLong(3, fund);
                    payment.setLong(4, 100);
                    payment.setString(5, "2026-11-07");
                    payment.setLong(6, operator);
                    payment.setString(7, event);
                    payment.setString(8, now);
                    payment.setString(9, now);
                    payment.executeUpdate();
                    long paymentId;
                    try (ResultSet rs = last.executeQuery()) {
                        paymentId = rs.next() ? rs.getLong(1) : 0L;
                    }
                    ledger.setLong(1, fund);
                    ledger.setLong(2, 100);
                    ledger.setLong(3, paymentId);
                    ledger.setString(4, event);
                    ledger.setString(5, now);
                    ledger.executeUpdate();
                }
            } catch (Exception e) {
                throw new IllegalStateException("资金流水性能数据准备失败", e);
            }
            return null;
        });
    }
}

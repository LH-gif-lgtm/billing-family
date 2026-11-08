package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.infra.Formatters;
import com.billing.support.TempDb;
import com.billing.trade.repository.TradeOperatorRepository;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** V10→V11：历史已过账凭证不得被伪造审核人/审核时间。 */
class TradeVoucherLifecycleMigrationTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("历史 POSTED 凭证迁移后保持 POSTED、approved_by/submitted_at 为空、无伪造历史")
    void historicalPostedVoucherHasNoFakeApproval() throws Exception {
        var paths = TempDb.paths(temp);
        long operator;
        try (Database v10 = Database.open(paths, 10, "2.1.0")) {
            assertEquals(10, v10.schemaVersion());
            operator = new TradeOperatorRepository(v10.connections()).insert("HIST1", "历史操作员",
                    null);
            String eventId = "00000000-0000-0000-0000-000000000111";
            String now = Formatters.toDb(Formatters.now());
            try (PreparedStatement ps = v10.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_business_event(event_id,event_type,aggregate_type,aggregate_id,actor,occurred_at,status,summary) VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setString(1, eventId);
                ps.setString(2, "history.test");
                ps.setString(3, "VOUCHER");
                ps.setString(4, "1");
                ps.setString(5, "operator:" + operator);
                ps.setString(6, now);
                ps.setString(7, "COMMITTED");
                ps.setString(8, "{}");
                ps.executeUpdate();
            }
            try (PreparedStatement ps = v10.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_voucher(voucher_no,voucher_date,period_key,status,source_type,source_id,event_type,rule_code,rule_version,description,total_debit_minor,total_credit_minor,operator_id,business_event_id,created_at) VALUES(?,?,?, 'POSTED', 'DOCUMENT',1,'SALE','DOC_SALE_V1',1,'历史凭证',1000,1000,?,?,?)")) {
                ps.setString(1, "PV-HIST-1");
                ps.setString(2, Formatters.toDb(LocalDate.of(2026, 11, 1)));
                ps.setString(3, "2026-11");
                ps.setLong(4, operator);
                ps.setString(5, eventId);
                ps.setString(6, now);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = v10.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_voucher_line(voucher_id,line_no,account_id,account_code,side,amount_minor,created_at) SELECT id,1,(SELECT id FROM biz_account WHERE code='1001'),'1001','DEBIT',1000,? FROM biz_voucher WHERE voucher_no='PV-HIST-1'")) {
                ps.setString(1, now);
                ps.executeUpdate();
            }
        }

        try (Database v11 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(16, v11.schemaVersion());
            try (PreparedStatement ps = v11.connections().writeConnection().prepareStatement(
                    "SELECT status,voucher_type,workflow_mode,approved_by,approved_at,submitted_at,submitted_by,rejected_by FROM biz_voucher WHERE voucher_no='PV-HIST-1'");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("POSTED", rs.getString("status"));
                assertEquals("AUTO", rs.getString("voucher_type"));
                assertEquals("DIRECT", rs.getString("workflow_mode"));
                assertNull(rs.getObject("approved_by"));
                assertNull(rs.getString("approved_at"));
                assertNull(rs.getString("submitted_at"));
                assertNull(rs.getObject("submitted_by"));
                assertNull(rs.getObject("rejected_by"));
            }
            try (PreparedStatement ps = v11.connections().writeConnection().prepareStatement(
                    "SELECT COUNT(*) FROM biz_voucher_status_history")) {
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, rs.getLong(1), "历史凭证不得伪造状态历史/审核人");
                }
            }
        }
    }
}

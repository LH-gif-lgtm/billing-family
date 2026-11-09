package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.Party;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** V13 → V14：只追加退款/质量表和可空列，旧数据保持不变。 */
class ClosureV14MigrationTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("V13 数据升级到 V14：旧数据保留，新表/列可用")
    void v13ToV14PreservesData() throws Exception {
        var paths = TempDb.paths(temp);
        long partyId;
        try (Database v13 = Database.open(paths, 13, "2.1.0")) {
            assertEquals(13, v13.schemaVersion());
            Party party = new Party(0, "V14-P", "旧数据", null, null, null, null, "ACTIVE");
            partyId = new com.billing.trade.repository.TradeMasterDataRepository(
                    v13.connections()).insertParty(party);
            long partyIdLocal = partyId;
            try (PreparedStatement ps = v13.connections().writeConnection().prepareStatement(
                    "SELECT code FROM biz_party WHERE id=?")) {
                ps.setLong(1, partyIdLocal);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                }
            }
        }
        try (Database v14 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(17, v14.schemaVersion());
            assertEquals(93, v14.integrity().quickCheck().profile().tables());
            try (PreparedStatement ps = v14.connections().writeConnection().prepareStatement(
                    "SELECT code,name FROM biz_party WHERE id=?")) {
                ps.setLong(1, partyId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("V14-P", rs.getString("code"));
                    assertEquals("旧数据", rs.getString("name"));
                }
            }
            try (PreparedStatement ps = v14.connections().writeConnection().prepareStatement(
                    "SELECT quality_disposition FROM biz_document LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(!rs.next() || rs.getString(1) == null);
            }
            try (PreparedStatement ps = v14.connections().writeConnection().prepareStatement(
                    "SELECT refund_payment_id,refund_payment_reversal_id FROM biz_refund_fund_ledger LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(!rs.next() || (rs.getObject(1) == null && rs.getObject(2) == null));
            }
            assertTrue(tableExists(v14, "biz_refund_payment"));
            assertTrue(tableExists(v14, "biz_refund_payment_allocation"));
            assertTrue(tableExists(v14, "biz_return_quality"));
        }
    }

    private static boolean tableExists(Database database, String name) throws Exception {
        try (PreparedStatement ps = database.connections().writeConnection().prepareStatement(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) == 1;
            }
        }
    }
}

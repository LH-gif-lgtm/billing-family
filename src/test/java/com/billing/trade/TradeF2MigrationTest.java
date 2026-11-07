package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.infra.Formatters;
import com.billing.support.TempDb;
import com.billing.trade.domain.Party;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeOperatorRepository;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** V6→V7 迁移：已有退货必须还原为 gross/returned，不能把净额当成原额。 */
class TradeF2MigrationTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("V6 已有销售/采购退货：V7 迁移后 gross 与 returned 可还原，余额不变")
    void migratesHistoricalReturnsWithoutLosingGross() throws Exception {
        var paths = TempDb.paths(temp);
        long operator;
        long party;
        try (Database v6 = Database.open(paths, 6, "2.1.0")) {
            assertEquals(6, v6.schemaVersion());
            TradeMasterDataRepository master = new TradeMasterDataRepository(v6.connections());
            party = master.insertParty(new Party(0, "P001", "往来单位", null, null,
                    null, null, "ACTIVE"));
            operator = new TradeOperatorRepository(v6.connections())
                    .insert("MIG1", "迁移操作员", null);
            long sale = insertDocument(v6, "XS-MIG-1", "SALE", "SALE", party, operator,
                    1_000, null);
            insertDocument(v6, "XT-MIG-1", "SALE", "SALE_RETURN", party, operator,
                    300, sale);
            long purchase = insertDocument(v6, "CG-MIG-1", "PURCHASE", "PURCHASE_RECEIPT",
                    party, operator, 2_000, null);
            insertDocument(v6, "CT-MIG-1", "PURCHASE", "PURCHASE_RETURN", party, operator,
                    500, purchase);
            insertReceivable(v6, sale, party, 700);
            insertPayable(v6, purchase, party, 1_500);
        }

        try (Database v7 = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION)) {
            assertEquals(13, v7.schemaVersion());
            try (PreparedStatement ps = v7.connections().writeConnection().prepareStatement(
                    "SELECT gross_amount_minor,original_amount_minor,returned_minor,offset_minor,balance_minor FROM biz_receivable");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1_000, rs.getLong("gross_amount_minor"));
                assertEquals(700, rs.getLong("original_amount_minor"));
                assertEquals(300, rs.getLong("returned_minor"));
                assertEquals(0, rs.getLong("offset_minor"));
                assertEquals(700, rs.getLong("balance_minor"));
            }
            try (PreparedStatement ps = v7.connections().writeConnection().prepareStatement(
                    "SELECT gross_amount_minor,original_amount_minor,returned_minor,offset_minor,balance_minor FROM biz_payable");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2_000, rs.getLong("gross_amount_minor"));
                assertEquals(1_500, rs.getLong("original_amount_minor"));
                assertEquals(500, rs.getLong("returned_minor"));
                assertEquals(0, rs.getLong("offset_minor"));
                assertEquals(1_500, rs.getLong("balance_minor"));
            }
        }
    }

    private long insertDocument(Database db, String no, String type, String subtype,
                                long party, long operator, long amount, Long source)
            throws Exception {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_document(document_no,document_type,document_subtype,status,document_date,party_id,currency,total_amount_minor,total_quantity_scaled,operator_id,source_document_id,posted_at,posted_by,created_at,updated_at) VALUES(?,?,?, 'POSTED', ?,?, 'CNY', ?,0,?,?,?,?,?,?)")) {
            ps.setString(1, no);
            ps.setString(2, type);
            ps.setString(3, subtype);
            ps.setString(4, Formatters.toDb(LocalDate.of(2026, 11, 1)));
            ps.setLong(5, party);
            ps.setLong(6, amount);
            ps.setLong(7, operator);
            if (source == null) {
                ps.setNull(8, java.sql.Types.INTEGER);
            } else {
                ps.setLong(8, source);
            }
            ps.setString(9, now);
            ps.setLong(10, operator);
            ps.setString(11, now);
            ps.setString(12, now);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                "SELECT last_insert_rowid()");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private void insertReceivable(Database db, long document, long party, long amount)
            throws Exception {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_receivable(document_id,party_id,original_amount_minor,received_minor,balance_minor,status,created_at,updated_at) VALUES(?,?,?,0,?, 'OPEN', ?,?)")) {
            ps.setLong(1, document);
            ps.setLong(2, party);
            ps.setLong(3, amount);
            ps.setLong(4, amount);
            ps.setString(5, now);
            ps.setString(6, now);
            ps.executeUpdate();
        }
    }

    private void insertPayable(Database db, long document, long party, long amount)
            throws Exception {
        String now = Formatters.toDb(Formatters.now());
        try (PreparedStatement ps = db.connections().writeConnection().prepareStatement(
                "INSERT INTO biz_payable(document_id,party_id,original_amount_minor,paid_minor,balance_minor,status,created_at,updated_at) VALUES(?,?,?,0,?, 'OPEN', ?,?)")) {
            ps.setLong(1, document);
            ps.setLong(2, party);
            ps.setLong(3, amount);
            ps.setLong(4, amount);
            ps.setString(5, now);
            ps.setString(6, now);
            ps.executeUpdate();
        }
    }
}

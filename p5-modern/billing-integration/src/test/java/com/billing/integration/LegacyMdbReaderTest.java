package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.migration.LegacyMigration;
import com.billing.integration.migration.mdb.FixtureMdbReader;
import com.billing.integration.migration.mdb.JackcessMdbReader;
import com.billing.integration.migration.mdb.LegacyMdbMapper;
import com.billing.integration.migration.mdb.MdbAccessException;
import com.billing.integration.migration.mdb.MdbFormat;
import com.billing.integration.migration.mdb.MdbMappingProfile;
import com.billing.integration.migration.mdb.MdbTable;
import com.billing.integration.migration.mdb.ReadOnlyMdbFiles;
import com.billing.integration.migration.mdb.SyntheticMdbFixture;
import com.billing.integration.migration.mdb.UnavailableMdbReader;
import com.healthmarketscience.jackcess.ColumnBuilder;
import com.healthmarketscience.jackcess.DataType;
import com.healthmarketscience.jackcess.Database;
import com.healthmarketscience.jackcess.DatabaseBuilder;
import com.healthmarketscience.jackcess.TableBuilder;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.NonWritableChannelException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** R12-06b：只读 MDB SPI、合成夹具、结构映射与失败关闭。 */
class LegacyMdbReaderTest {
    @TempDir Path temp;

    private Path fixture() throws Exception {
        return SyntheticMdbFixture.write(temp.resolve("synthetic-fixture.mdb"));
    }

    private Path fakeJet() throws Exception {
        var bytes = new byte[512];
        bytes[0] = 0x00;
        bytes[1] = 0x01;
        bytes[2] = 0x00;
        bytes[3] = 0x00;
        byte[] signature = "Standard Jet DB".getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(signature, 0, bytes, 4, signature.length);
        bytes[20] = 0x01;
        var file = temp.resolve("real-looking.mdb");
        Files.write(file, bytes);
        return file;
    }

    @Test void fixtureProbeSchemaAndTables() throws Exception {
        var file = fixture();
        var probe = new FixtureMdbReader().probe(file);
        assertEquals(MdbFormat.JET4, probe.format());
        assertTrue(probe.syntheticFixture());

        var schema = new FixtureMdbReader().describe(file);
        assertEquals(List.of("商品资料", "往来单位", "库存余额", "应收应付", "记账凭证"), schema.tables());
        assertTrue(schema.columnsOf("商品资料").contains("商品编码"));

        var tables = new FixtureMdbReader().read(file, List.of("往来单位"));
        assertEquals(1, tables.size());
        assertEquals(2, tables.getFirst().rows().size());
        var all = new FixtureMdbReader().read(file, List.of());
        assertEquals(List.of(4, 2, 5, 3, 2), all.stream().map(table -> table.rows().size()).toList());
    }

    @Test void unavailableDecoderFailsClosedAndLeavesFileUntouched() throws Exception {
        var file = fakeJet();
        var before = Files.readAllBytes(file);
        var probe = new UnavailableMdbReader().probe(file);
        assertEquals(MdbFormat.JET4, probe.format());
        assertFalse(probe.syntheticFixture());

        var read = assertThrows(MdbAccessException.class,
                () -> new UnavailableMdbReader().read(file, List.of("商品资料")));
        assertEquals(UnavailableMdbReader.CODE, read.code());
        var describe = assertThrows(MdbAccessException.class, () -> new UnavailableMdbReader().describe(file));
        assertEquals(UnavailableMdbReader.CODE, describe.code());
        assertArrayEquals(before, Files.readAllBytes(file), "失败关闭不得修改源文件");
    }

    @Test void fixtureReaderRejectsRealLookingFile() throws Exception {
        var file = fakeJet();
        var error = assertThrows(MdbAccessException.class,
                () -> new FixtureMdbReader().read(file, List.of()));
        assertEquals("SYNTHETIC_FIXTURE_REQUIRED", error.code());
    }

    @Test void readOnlyChannelRejectsWrites() throws Exception {
        var file = fixture();
        try (var channel = ReadOnlyMdbFiles.openReadOnly(file)) {
            assertThrows(NonWritableChannelException.class,
                    () -> channel.write(ByteBuffer.wrap(new byte[] {1, 2, 3})));
        }
    }

    @Test void probeRejectsMissingOrNonFileTargets() {
        assertEquals(MdbFormat.NOT_A_DATABASE, ReadOnlyMdbFiles.probe(temp.resolve("missing.mdb")).format());
        assertEquals(MdbFormat.NOT_A_DATABASE, ReadOnlyMdbFiles.probe(temp).format());
    }

    @Test void fixtureFileIsDeterministic() throws Exception {
        var first = fixture();
        var second = SyntheticMdbFixture.write(temp.resolve("second.mdb"));
        assertArrayEquals(Files.readAllBytes(first), Files.readAllBytes(second));
    }

    @Test void mappingProducesSameEightBusinessIsolations() throws Exception {
        var fixture = fixture();
        var tables = new FixtureMdbReader().read(fixture, List.of());
        var mapping = LegacyMdbMapper.map(tables, MdbMappingProfile.XGJ_V1);
        assertTrue(mapping.clean(), "完整夹具不应有结构问题：" + mapping.issues());

        var plan = LegacyMigration.plan(mapping.source());
        assertEquals(8, plan.issues().size());
        Set<String> types = plan.issues().stream().map(LegacyMigration.Issue::type).collect(Collectors.toSet());
        assertEquals(Set.of("DUPLICATE_OR_EMPTY_KEY", "INVALID_MONEY", "NEGATIVE_STOCK", "ORPHAN_SKU",
                "UNKNOWN_WAREHOUSE", "ORPHAN_PARTY", "INVALID_DATE", "UNBALANCED"), types);
        assertEquals(2, plan.skus().size());
        assertEquals(2, plan.parties().size());
        assertEquals(2, plan.stocks().size());
        assertEquals(1, plan.openItems().size());
        assertEquals(1, plan.vouchers().size());
    }

    @Test void nullCellsAreNormalizedToEmptyInsteadOfCrashingMapping() {
        var row = new java.util.HashMap<String, String>();
        row.put("商品编码", "S1");
        row.put("商品名称", null);
        var table = new MdbTable("商品资料", List.of("商品编码", "商品名称"), List.of(row));
        assertEquals("", table.rows().getFirst().get("商品名称"));
        assertEquals("S1", table.rows().getFirst().get("商品编码"));
    }

    @Test void jackcessReaderDecodesGeneratedJetDatabaseReadOnly() throws Exception {
        var file = temp.resolve("generated-real.mdb");
        try (var database = new DatabaseBuilder(file).setFileFormat(Database.FileFormat.V2000).create()) {
            new TableBuilder("商品资料")
                    .addColumn(new ColumnBuilder("商品编码", DataType.TEXT))
                    .addColumn(new ColumnBuilder("商品名称", DataType.TEXT))
                    .addColumn(new ColumnBuilder("单位", DataType.TEXT))
                    .addColumn(new ColumnBuilder("成本价", DataType.MONEY))
                    .addColumn(new ColumnBuilder("售价", DataType.MONEY))
                    .toTable(database)
                    .addRow("S1", "折叠周转箱", "件", new BigDecimal("10.00"), new BigDecimal("15.00"));
            new TableBuilder("往来单位")
                    .addColumn(new ColumnBuilder("单位编码", DataType.TEXT))
                    .addColumn(new ColumnBuilder("单位名称", DataType.TEXT))
                    .addColumn(new ColumnBuilder("单位类型", DataType.TEXT))
                    .toTable(database)
                    .addRow("P1", "客户甲", "CUSTOMER");
            new TableBuilder("库存余额")
                    .addColumn(new ColumnBuilder("商品编码", DataType.TEXT))
                    .addColumn(new ColumnBuilder("仓库编码", DataType.TEXT))
                    .addColumn(new ColumnBuilder("数量", DataType.LONG))
                    .addColumn(new ColumnBuilder("单位成本", DataType.MONEY))
                    .toTable(database)
                    .addRow("S1", "A", 10, new BigDecimal("10.00"));
            new TableBuilder("应收应付")
                    .addColumn(new ColumnBuilder("单据编号", DataType.TEXT))
                    .addColumn(new ColumnBuilder("单位编码", DataType.TEXT))
                    .addColumn(new ColumnBuilder("方向", DataType.TEXT))
                    .addColumn(new ColumnBuilder("原始金额", DataType.MONEY))
                    .addColumn(new ColumnBuilder("未结金额", DataType.MONEY))
                    .addColumn(new ColumnBuilder("单据日期", DataType.SHORT_DATE_TIME))
                    .toTable(database)
                    .addRow("AR-1", "P1", "应收", new BigDecimal("100.00"), new BigDecimal("60.00"),
                            LocalDateTime.of(2026, 10, 1, 0, 0));
            new TableBuilder("记账凭证")
                    .addColumn(new ColumnBuilder("凭证号", DataType.TEXT))
                    .addColumn(new ColumnBuilder("日期", DataType.SHORT_DATE_TIME))
                    .addColumn(new ColumnBuilder("借方金额", DataType.MONEY))
                    .addColumn(new ColumnBuilder("贷方金额", DataType.MONEY))
                    .toTable(database)
                    .addRow("V1", LocalDateTime.of(2026, 11, 1, 0, 0),
                            new BigDecimal("100.00"), new BigDecimal("100.00"));
        }
        var before = Files.readAllBytes(file);
        var probe = new JackcessMdbReader().probe(file);
        assertEquals(MdbFormat.JET4, probe.format());
        assertFalse(probe.syntheticFixture());

        var reader = new JackcessMdbReader();
        var schema = reader.describe(file);
        assertTrue(schema.tables().contains("商品资料"));
        var tables = reader.read(file, List.of("商品资料", "往来单位", "库存余额", "应收应付", "记账凭证"));
        var mapping = LegacyMdbMapper.map(tables, MdbMappingProfile.XGJ_V1);
        assertTrue(mapping.clean(), mapping.issues().toString());
        var plan = LegacyMigration.plan(mapping.source());
        assertTrue(plan.clean(), plan.issues().toString());
        assertEquals(1, plan.skus().size());
        assertEquals(1, plan.vouchers().size());
        assertArrayEquals(before, Files.readAllBytes(file), "真实库读取不得修改源文件");
        var missing = assertThrows(MdbAccessException.class,
                () -> reader.read(file, List.of("不存在的表")));
        assertEquals("TABLE_NOT_FOUND", missing.code());

        var unavailable = assertThrows(MdbAccessException.class,
                () -> new UnavailableMdbReader().read(file, List.of("商品资料")));
        assertEquals(UnavailableMdbReader.CODE, unavailable.code(), "默认读取器仍须失败关闭");
    }

    @Test void missingTableAndColumnAreReportedWithoutGuessing() {
        var stockOnly = new MdbTable("库存余额", List.of("商品编码", "仓库编码", "单位成本"),
                List.of(Map.of("商品编码", "S1", "仓库编码", "A", "单位成本", "10.00")));
        var mapping = LegacyMdbMapper.map(List.of(stockOnly), MdbMappingProfile.XGJ_V1);

        var types = mapping.issues().stream().map(LegacyMigration.Issue::type).toList();
        assertTrue(types.contains("MISSING_TABLE"), "缺少商品/往来/应收/凭证表必须报告");
        assertTrue(types.contains("MISSING_COLUMN"), "缺数量列必须报告");
        assertTrue(mapping.source().stocks().isEmpty(), "结构不完整时不得猜测数量");
        assertTrue(mapping.source().skus().isEmpty());
    }
}

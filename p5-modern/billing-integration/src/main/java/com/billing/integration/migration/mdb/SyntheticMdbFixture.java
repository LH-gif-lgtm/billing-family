package com.billing.integration.migration.mdb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 合成 MDB 夹具：与 Jet 文件头同形的测试文件 + 固定表数据。
 * 仅用于验证只读 SPI、映射、校验与预演链路；不是真实小管家旧库，也不代表格式兼容。
 */
public final class SyntheticMdbFixture {
    public static final int HEADER_SIZE = 256;
    private static final List<String> SKU_COLUMNS = List.of("商品编码", "商品名称", "单位", "成本价", "售价");
    private static final List<String> PARTY_COLUMNS = List.of("单位编码", "单位名称", "单位类型");
    private static final List<String> STOCK_COLUMNS = List.of("商品编码", "仓库编码", "数量", "单位成本");
    private static final List<String> ITEM_COLUMNS =
            List.of("单据编号", "单位编码", "方向", "原始金额", "未结金额", "单据日期");
    private static final List<String> VOUCHER_COLUMNS = List.of("凭证号", "日期", "借方金额", "贷方金额");

    private SyntheticMdbFixture() {}

    /** 固定表快照（内存），供 UI/映射测试直接使用。 */
    public static List<MdbTable> tables() {
        var list = new ArrayList<MdbTable>();
        list.add(new MdbTable("商品资料", SKU_COLUMNS,
                List.of(row(SKU_COLUMNS, "S1", "折叠周转箱", "件", "10.00", "15.00"),
                        row(SKU_COLUMNS, "S1", "重复编码", "件", "10.00", "15.00"),
                        row(SKU_COLUMNS, "S2", "标签纸", "卷", "3.5", "5"),
                        row(SKU_COLUMNS, "S3", "坏金额", "件", "abc", "5"))));
        list.add(new MdbTable("往来单位", PARTY_COLUMNS,
                List.of(row(PARTY_COLUMNS, "P1", "客户甲", "CUSTOMER"),
                        row(PARTY_COLUMNS, "P2", "供应商乙", "SUPPLIER"))));
        list.add(new MdbTable("库存余额", STOCK_COLUMNS,
                List.of(row(STOCK_COLUMNS, "S1", "A", "10", "10.00"),
                        row(STOCK_COLUMNS, "S2", "B", "5", "3.50"),
                        row(STOCK_COLUMNS, "S1", "A", "-2", "10.00"),
                        row(STOCK_COLUMNS, "S9", "A", "5", "10.00"),
                        row(STOCK_COLUMNS, "S1", "Z", "5", "10.00"))));
        list.add(new MdbTable("应收应付", ITEM_COLUMNS,
                List.of(row(ITEM_COLUMNS, "AR-1", "P1", "应收", "100.00", "60.00", "2026-10-01"),
                        row(ITEM_COLUMNS, "AR-2", "P9", "应收", "10", "5", "2026-10-01"),
                        row(ITEM_COLUMNS, "AR-3", "P1", "应收", "10", "5", "2026-13-40"))));
        list.add(new MdbTable("记账凭证", VOUCHER_COLUMNS,
                List.of(row(VOUCHER_COLUMNS, "V1", "2026-11-01", "100.00", "100.00"),
                        row(VOUCHER_COLUMNS, "V2", "2026-11-02", "90", "100"))));
        return List.copyOf(list);
    }

    /** 写出确定性夹具文件；重复写出字节一致。 */
    public static Path write(Path target) throws IOException {
        if (target.getParent() != null) Files.createDirectories(target.getParent());
        var header = new byte[HEADER_SIZE];
        header[0] = 0x00;
        header[1] = 0x01;
        header[2] = 0x00;
        header[3] = 0x00;
        byte[] signature = "Standard Jet DB".getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(signature, 0, header, 4, signature.length);
        header[20] = 0x01;
        byte[] marker = ReadOnlyMdbFiles.FIXTURE_MARKER.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(marker, 0, header, 32, marker.length);
        var body = new StringBuilder();
        for (var table : tables()) {
            body.append("#table|").append(table.name()).append('|')
                    .append(String.join(",", table.columns())).append('\n');
            for (var row : table.rows()) {
                body.append(String.join("\t", table.columns().stream()
                        .map(column -> row.getOrDefault(column, "")).toList())).append('\n');
            }
        }
        var payload = body.toString().getBytes(StandardCharsets.UTF_8);
        var bytes = new byte[HEADER_SIZE + payload.length];
        System.arraycopy(header, 0, bytes, 0, HEADER_SIZE);
        System.arraycopy(payload, 0, bytes, HEADER_SIZE, payload.length);
        Files.write(target, bytes);
        return target;
    }

    private static Map<String, String> row(List<String> columns, String... values) {
        if (columns.size() != values.length) {
            throw new IllegalArgumentException("夹具行列数不符：" + columns + " vs " + values.length);
        }
        var map = new LinkedHashMap<String, String>();
        for (int index = 0; index < values.length; index++) map.put(columns.get(index), values[index]);
        return map;
    }
}

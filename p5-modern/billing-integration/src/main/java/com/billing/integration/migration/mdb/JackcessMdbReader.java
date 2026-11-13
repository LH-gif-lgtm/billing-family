package com.billing.integration.migration.mdb;

import com.healthmarketscience.jackcess.Column;
import com.healthmarketscience.jackcess.Database;
import com.healthmarketscience.jackcess.DatabaseBuilder;
import com.healthmarketscience.jackcess.complex.ComplexValueForeignKey;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R12-06b 真实 Jet/ACE 只读读取器（Jackcess 4.0.8，Apache-2.0）。
 *
 * <p>只以 READ 通道打开，不写源文件；合成夹具不由本读取器处理。
 * 真实小管家字段映射仍需获准样本验证；本读取器证明文件格式可解析，不证明业务兼容。</p>
 */
public final class JackcessMdbReader implements LegacyMdbReader {
    @Override
    public MdbProbe probe(Path file) {
        return ReadOnlyMdbFiles.probe(file);
    }

    @Override
    public MdbSchema describe(Path file) {
        try (var database = open(file)) {
            var names = new ArrayList<>(database.getTableNames());
            var columns = new LinkedHashMap<String, List<String>>();
            for (var name : names) {
                var table = database.getTable(name);
                columns.put(name, table.getColumns().stream().map(Column::getName).toList());
            }
            return new MdbSchema(file.getFileName().toString(), names, columns);
        } catch (IOException error) {
            throw new MdbAccessException("CORRUPT_OR_UNSUPPORTED", "旧库结构读取失败：" + file, error);
        }
    }

    @Override
    public List<MdbTable> read(Path file, Collection<String> tables) {
        try (var database = open(file)) {
            var requested = tables == null || tables.isEmpty()
                    ? new ArrayList<>(database.getTableNames()) : List.copyOf(tables);
            var available = database.getTableNames();
            var result = new ArrayList<MdbTable>();
            for (var name : requested) {
                if (!available.contains(name)) {
                    throw new MdbAccessException("TABLE_NOT_FOUND", "旧库中不存在表：" + name);
                }
                var table = database.getTable(name);
                var columns = table.getColumns().stream().map(Column::getName).toList();
                var rows = new ArrayList<Map<String, String>>();
                for (var row : table) {
                    var values = new LinkedHashMap<String, String>();
                    for (var column : columns) {
                        values.put(column, text(row.get(column), name, column));
                    }
                    rows.add(values);
                }
                result.add(new MdbTable(name, columns, rows));
            }
            return List.copyOf(result);
        } catch (IOException error) {
            throw new MdbAccessException("CORRUPT_OR_UNSUPPORTED", "旧库数据读取失败：" + file, error);
        }
    }

    private static Database open(Path file) throws IOException {
        var probe = ReadOnlyMdbFiles.probe(file);
        if (probe.syntheticFixture()) {
            throw new MdbAccessException("SYNTHETIC_FIXTURE_NOT_SUPPORTED",
                    "合成夹具不能由真实读取器解析：" + file);
        }
        if (!probe.format().jet()) {
            throw new MdbAccessException("UNSUPPORTED_FORMAT", "仅支持 Jet MDB：" + probe.format());
        }
        FileChannel channel = ReadOnlyMdbFiles.openReadOnly(file);
        try {
            return new DatabaseBuilder(file).setChannel(channel).setReadOnly(true).open();
        } catch (IOException | RuntimeException error) {
            channel.close();
            throw error;
        }
    }

    private static String text(Object value, String table, String column) {
        if (value == null) return "";
        if (value instanceof LocalDateTime dateTime) return dateTime.toLocalDate().toString();
        if (value instanceof java.util.Date date) {
            return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toString();
        }
        if (value instanceof BigDecimal number) return number.toPlainString();
        if (value instanceof byte[] || value instanceof ComplexValueForeignKey) {
            throw new MdbAccessException("UNSUPPORTED_COLUMN_TYPE",
                    "不支持二进制/复杂列，禁止静默截断：" + table + "." + column);
        }
        return String.valueOf(value);
    }
}

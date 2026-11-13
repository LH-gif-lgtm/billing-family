package com.billing.integration.migration.mdb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 合成夹具读取器：只接受带夹具标记的文件，按只读方式载入文本表。
 * 任何非夹具文件都拒绝，绝不把真实 MDB 当作夹具格式解析。
 */
public final class FixtureMdbReader implements LegacyMdbReader {
    @Override
    public MdbProbe probe(Path file) {
        return ReadOnlyMdbFiles.probe(file);
    }

    @Override
    public MdbSchema describe(Path file) {
        var tables = read(file, List.of());
        var columns = new LinkedHashMap<String, List<String>>();
        for (var table : tables) columns.put(table.name(), table.columns());
        return new MdbSchema(file.getFileName().toString(), tables.stream().map(MdbTable::name).toList(), columns);
    }

    @Override
    public List<MdbTable> read(Path file, Collection<String> tables) {
        var probe = ReadOnlyMdbFiles.probe(file);
        if (!probe.syntheticFixture()) {
            throw new MdbAccessException("SYNTHETIC_FIXTURE_REQUIRED",
                    "仅合成夹具可读（探测：" + probe.format() + "）；真实旧库解码未验证。");
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException error) {
            throw new MdbAccessException("READ_FAILED", "夹具读取失败：" + file, error);
        }
        if (bytes.length <= SyntheticMdbFixture.HEADER_SIZE) {
            throw new MdbAccessException("CORRUPT_FIXTURE", "夹具正文缺失：" + file);
        }
        var text = new String(bytes, SyntheticMdbFixture.HEADER_SIZE, bytes.length - SyntheticMdbFixture.HEADER_SIZE,
                StandardCharsets.UTF_8);
        var parsed = parse(text);
        if (tables == null || tables.isEmpty()) return parsed;
        var wanted = new LinkedHashSet<>(tables);
        var selected = new ArrayList<MdbTable>();
        for (var name : wanted) {
            parsed.stream().filter(table -> table.name().equals(name)).findFirst().ifPresentOrElse(selected::add,
                    () -> { throw new MdbAccessException("TABLE_NOT_FOUND", "夹具中不存在表：" + name); });
        }
        return List.copyOf(selected);
    }

    private static List<MdbTable> parse(String text) {
        var result = new ArrayList<MdbTable>();
        String name = null;
        List<String> columns = null;
        var rows = new ArrayList<Map<String, String>>();
        for (var line : text.split("\\R", -1)) {
            if (line.isBlank()) continue;
            if (line.startsWith("#table|")) {
                if (name != null) result.add(new MdbTable(name, columns, rows));
                var parts = line.split("\\|", 3);
                if (parts.length != 3) throw new MdbAccessException("CORRUPT_FIXTURE", "表头格式错误：" + line);
                name = parts[1];
                columns = List.of(parts[2].split(","));
                rows = new ArrayList<>();
                continue;
            }
            if (name == null) throw new MdbAccessException("CORRUPT_FIXTURE", "数据行出现在表头之前：" + line);
            var cells = line.split("\t", -1);
            if (cells.length != columns.size()) {
                throw new MdbAccessException("CORRUPT_FIXTURE",
                        "表 " + name + " 行列数不符：期望 " + columns.size() + "，实际 " + cells.length);
            }
            var row = new LinkedHashMap<String, String>();
            for (int index = 0; index < cells.length; index++) row.put(columns.get(index), cells[index]);
            rows.add(row);
        }
        if (name != null) result.add(new MdbTable(name, columns, rows));
        return List.copyOf(result);
    }
}

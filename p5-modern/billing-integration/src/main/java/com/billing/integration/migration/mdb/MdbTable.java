package com.billing.integration.migration.mdb;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 只读表快照：列名有序，每行按列补齐为字符串。
 * 数值/日期/货币的解码由读取器负责；本层不猜测类型。
 */
public record MdbTable(String name, List<String> columns, List<Map<String, String>> rows) {
    public MdbTable {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("表名不能为空");
        columns = List.copyOf(columns);
        if (new HashSet<>(columns).size() != columns.size()) {
            throw new IllegalArgumentException("列名重复：" + name);
        }
        var copy = new java.util.ArrayList<Map<String, String>>(rows.size());
        for (var row : rows) {
            var normalized = new LinkedHashMap<String, String>();
            for (var column : columns) {
                var value = row.get(column);
                normalized.put(column, value == null ? "" : value);
            }
            for (var key : row.keySet()) {
                if (!columns.contains(key)) throw new IllegalArgumentException("未声明的列：" + name + "." + key);
            }
            copy.add(java.util.Collections.unmodifiableMap(normalized));
        }
        rows = List.copyOf(copy);
    }

    public String value(Map<String, String> row, String column) {
        return row.getOrDefault(column, "");
    }
}

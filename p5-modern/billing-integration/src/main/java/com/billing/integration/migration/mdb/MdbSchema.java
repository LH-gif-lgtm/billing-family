package com.billing.integration.migration.mdb;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只读结构描述：表名与列名，不含数据。 */
public record MdbSchema(String source, List<String> tables, Map<String, List<String>> columns) {
    public MdbSchema {
        tables = List.copyOf(tables);
        var copy = new LinkedHashMap<String, List<String>>();
        columns.forEach((table, names) -> copy.put(table, List.copyOf(names)));
        columns = Map.copyOf(copy);
    }

    public boolean hasTable(String table) {
        return tables.contains(table);
    }

    public List<String> columnsOf(String table) {
        return columns.getOrDefault(table, List.of());
    }
}

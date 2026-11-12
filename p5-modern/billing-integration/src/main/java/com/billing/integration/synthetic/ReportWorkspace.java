package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * R12-01b/e 报表设计器模型：方案以稳定字段 ID 保存；过滤/排序/分组/小计/合计/分页。
 * 行数据全部来自 ReportAdapter（R12-01a 执行器）；本类不访问世界或数据库。
 * 兼容策略：旧方案中的显示名称只有唯一映射时才迁移，否则明确拒绝。
 */
public final class ReportWorkspace {
    public record Condition(String label, String op, String value) {}

    public record Plan(String reportId, List<String> fields, List<Condition> conditions, boolean anyMatch,
                       String sortLabel, boolean descending, String groupLabel, boolean subtotal,
                       boolean total, int pageSize, java.util.Map<String, Integer> widths) {
        public Plan {
            fields = List.copyOf(fields); conditions = List.copyOf(conditions);
            widths = java.util.Map.copyOf(widths);
            pageSize = Math.max(1, pageSize);
        }
        public Plan(String reportId, List<String> fields, List<Condition> conditions, boolean anyMatch,
                    String sortLabel, boolean descending, String groupLabel, boolean subtotal,
                    boolean total, int pageSize) {
            this(reportId, fields, conditions, anyMatch, sortLabel, descending, groupLabel,
                    subtotal, total, pageSize, java.util.Map.of());
        }
        public int width(String key) {
            Integer value = widths.get(key);
            return value == null ? 120 : Math.max(50, Math.min(480, value));
        }
    }

    public record Scheme(String id, String name, Plan plan) {}

    public record Group(String key, List<List<String>> rows, BigDecimal subtotal) {}

    public record Preview(List<String> columns, List<String> columnKeys, List<Group> groups,
                          List<List<String>> pageRows, BigDecimal grandTotal, long matchedRows,
                          int page, int pages, boolean subtotalIncluded, boolean totalIncluded,
                          List<String> warnings) {
        public Preview {
            columns = List.copyOf(columns); columnKeys = List.copyOf(columnKeys);
            warnings = List.copyOf(warnings);
        }
    }

    private final SyntheticAdapters.ReportAdapter reports;
    private final List<Scheme> schemes = new ArrayList<>();
    private long sequence;

    public ReportWorkspace(SyntheticAdapters.ReportAdapter reports) { this.reports = reports; }

    public List<Scheme> schemes() { return List.copyOf(schemes); }

    public Scheme save(String name, Plan plan, String existingId) {
        requireName(name);
        var normalized = normalize(plan);
        boolean conflict = schemes.stream().anyMatch(item -> item.name().equals(name.strip())
                && !item.id().equals(existingId));
        if (conflict) throw new IllegalArgumentException("方案名称已存在。");
        if (existingId != null && !existingId.isBlank()
                && schemes.stream().noneMatch(item -> item.id().equals(existingId))) {
            throw new IllegalArgumentException("方案不存在。");
        }
        var scheme = new Scheme(existingId == null || existingId.isBlank() ? "RPT-" + (++sequence) : existingId,
                name.strip(), normalized);
        if (existingId != null && !existingId.isBlank()) schemes.removeIf(item -> item.id().equals(existingId));
        schemes.addFirst(scheme);
        return scheme;
    }

    public Scheme rename(String id, String name) {
        requireName(name);
        if (schemes.stream().anyMatch(item -> item.name().equals(name.strip()) && !item.id().equals(id))) {
            throw new IllegalArgumentException("方案名称已存在。");
        }
        var current = schemes.stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("方案不存在。"));
        var renamed = new Scheme(current.id(), name.strip(), current.plan());
        schemes.set(schemes.indexOf(current), renamed);
        return renamed;
    }

    public void delete(String id) {
        if (schemes.stream().noneMatch(item -> item.id().equals(id))) {
            throw new IllegalArgumentException("方案不存在。");
        }
        schemes.removeIf(item -> item.id().equals(id));
    }

    public Preview preview(Plan plan, int page) {
        var definition = definition(plan.reportId());
        if (definition.costSensitive()) reports.run(plan.reportId(), BusinessQuery.all());
        var result = reports.run(plan.reportId(), new BusinessQuery("", "", null, PageRequest.first(200)));
        var maps = maps(definition);
        var warnings = new ArrayList<String>();
        var selectedKeys = new ArrayList<String>();
        for (var token : plan.fields()) {
            String key = resolveKey(token, maps, "字段", warnings);
            if (key != null && !selectedKeys.contains(key)) selectedKeys.add(key);
        }
        if (selectedKeys.isEmpty()) selectedKeys.addAll(maps.labelByKey.keySet());
        var columns = selectedKeys.stream().map(maps.labelByKey::get).toList();
        var labelIndex = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < result.columns().size(); i++) labelIndex.put(result.columns().get(i), i);
        var rows = new ArrayList<List<String>>();
        for (var row : result.rows()) {
            if (!matches(row, labelIndex, plan.conditions(), plan.anyMatch())) continue;
            rows.add(selectedKeys.stream().map(key -> row.get(labelIndex.get(maps.labelByKey.get(key)))).toList());
        }
        String sortKey = resolveKey(plan.sortLabel(), maps, "排序", warnings);
        String groupKey = resolveKey(plan.groupLabel(), maps, "分组", warnings);
        int sortIndex = selectedKeys.indexOf(sortKey);
        if (sortKey != null && sortIndex < 0) {
            warnings.add("排序字段未显示，已忽略排序。");
            sortKey = null;
        }
        int groupIndex = selectedKeys.indexOf(groupKey);
        if (groupKey != null && groupIndex < 0) {
            warnings.add("分组字段未显示，已忽略分组。");
            groupKey = null;
        }
        if (sortIndex >= 0) {
            int index = sortIndex;
            Comparator<List<String>> comparator = Comparator.comparing(row -> row.get(index));
            if (plan.descending()) comparator = comparator.reversed();
            rows.sort(comparator);
        }
        var groups = new ArrayList<Group>();
        BigDecimal grand = BigDecimal.ZERO;
        if (groupIndex >= 0) {
            var buckets = new LinkedHashMap<String, List<List<String>>>();
            for (var row : rows) buckets.computeIfAbsent(row.get(groupIndex), unused -> new ArrayList<>()).add(row);
            for (var entry : buckets.entrySet()) {
                BigDecimal sum = moneySum(entry.getValue());
                groups.add(new Group(entry.getKey(), entry.getValue(), sum));
                grand = grand.add(sum);
            }
        }
        if (groups.isEmpty()) {
            groups.add(new Group("全部记录", rows, moneySum(rows)));
            grand = moneySum(rows);
        }
        int size = Math.max(1, plan.pageSize());
        int pages = Math.max(1, (rows.size() + size - 1) / size);
        int current = Math.max(0, Math.min(page, pages - 1));
        int from = Math.min(current * size, rows.size());
        int to = Math.min(from + size, rows.size());
        return new Preview(columns, selectedKeys, List.copyOf(groups), List.copyOf(rows.subList(from, to)),
                grand, rows.size(), current, pages, plan.subtotal(), plan.total(), warnings);
    }

    private Schematic maps(ReportDefinition definition) {
        var maps = new Schematic();
        for (var field : definition.fields()) {
            maps.labelByKey.put(field.key(), field.label());
            maps.keyByLabel.put(field.label(), field.key());
        }
        return maps;
    }

    private static final class Schematic {
        final LinkedHashMap<String, String> labelByKey = new LinkedHashMap<>();
        final LinkedHashMap<String, String> keyByLabel = new LinkedHashMap<>();
    }

    private ReportDefinition definition(String reportId) {
        return reports.definitions().stream().filter(item -> item.id().equals(reportId))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("数据集不存在。"));
    }

    private Plan normalize(Plan plan) {
        var definition = definition(plan.reportId());
        var maps = maps(definition);
        var warnings = new ArrayList<String>();
        var keys = plan.fields().stream().map(token -> resolveKey(token, maps, "字段", warnings)).toList();
        if (keys.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("方案包含无法识别的字段，拒绝保存。");
        }
        var widths = new LinkedHashMap<String, Integer>();
        for (var entry : plan.widths().entrySet()) {
            String key = maps.labelByKey.containsKey(entry.getKey()) ? entry.getKey()
                    : maps.keyByLabel.get(entry.getKey());
            if (key != null) widths.put(key, Math.max(50, Math.min(480, entry.getValue())));
        }
        return new Plan(plan.reportId(), keys, plan.conditions(), plan.anyMatch(), plan.sortLabel(),
                plan.descending(), plan.groupLabel(), plan.subtotal(), plan.total(), plan.pageSize(), widths);
    }

    private static String resolveKey(String token, Schematic maps, String kind, List<String> warnings) {
        if (token == null || token.isBlank()) return null;
        if (maps.labelByKey.containsKey(token)) return token;
        String key = maps.keyByLabel.get(token);
        if (key != null) {
            warnings.add(kind + "字段使用了旧名称「" + token + "」，已唯一迁移。");
            return key;
        }
        warnings.add(kind + "字段无法识别：「" + token + "」，已忽略。");
        return null;
    }

    private static boolean matches(List<String> row, LinkedHashMap<String, Integer> indices,
                                   List<Condition> conditions, boolean anyMatch) {
        if (conditions.isEmpty()) return true;
        boolean any = false, all = true;
        for (var condition : conditions) {
            Integer index = indices.get(condition.label());
            if (index == null || condition.value() == null || condition.value().isBlank()) continue;
            String actual = row.get(index);
            String expected = condition.value().strip();
            boolean hit = switch (condition.op()) {
                case "等于" -> actual.equals(expected);
                case "不等于" -> !actual.equals(expected);
                case "大于", "大于等于", "小于", "小于等于" -> {
                    int comparison = compare(actual, expected);
                    yield switch (condition.op()) {
                        case "大于" -> comparison > 0;
                        case "大于等于" -> comparison >= 0;
                        case "小于" -> comparison < 0;
                        default -> comparison <= 0;
                    };
                }
                default -> actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
            };
            any |= hit;
            all &= hit;
        }
        return anyMatch ? any : all;
    }

    private static int compare(String left, String right) {
        try {
            return new BigDecimal(left.replace(",", "")).compareTo(new BigDecimal(right.replace(",", "")));
        } catch (NumberFormatException ignored) {
            return left.compareTo(right);
        }
    }

    private static BigDecimal moneySum(List<List<String>> rows) {
        BigDecimal sum = BigDecimal.ZERO;
        for (var row : rows) {
            for (int i = row.size() - 1; i >= Math.max(0, row.size() - 2); i--) {
                try {
                    sum = sum.add(new BigDecimal(row.get(i).replace("¥", "").replace(",", "")));
                    break;
                } catch (NumberFormatException ignored) {
                    // 非金额列不计入小计。
                }
            }
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    private static void requireName(String name) {
        if (name == null || name.strip().isEmpty()) throw new IllegalArgumentException("请填写方案名称。");
    }
}

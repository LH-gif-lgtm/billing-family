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
 * R12-01b 报表设计器模型：方案管理 + 过滤/排序/分组/小计/合计/分页。
 * 行数据全部来自 ReportAdapter（R12-01a 执行器）；本类不访问世界或数据库。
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
        public int width(String label) {
            Integer value = widths.get(label);
            return value == null ? 120 : Math.max(50, Math.min(480, value));
        }
    }

    public record Scheme(String id, String name, Plan plan) {}

    public record Group(String key, List<List<String>> rows, BigDecimal subtotal) {}

    public record Preview(List<String> columns, List<Group> groups, List<List<String>> pageRows,
                          BigDecimal grandTotal, long matchedRows, int page, int pages,
                          boolean subtotalIncluded, boolean totalIncluded) {}

    private final SyntheticAdapters.ReportAdapter reports;
    private final List<Scheme> schemes = new ArrayList<>();
    private long sequence;

    public ReportWorkspace(SyntheticAdapters.ReportAdapter reports) { this.reports = reports; }

    public List<Scheme> schemes() { return List.copyOf(schemes); }

    public Scheme save(String name, Plan plan, String existingId) {
        requireName(name);
        var scheme = new Scheme(existingId == null || existingId.isBlank()
                ? "RPT-" + (++sequence) : existingId, name.strip(), plan);
        if (existingId != null && !existingId.isBlank()) {
            schemes.removeIf(item -> item.id().equals(existingId));
            schemes.addFirst(scheme);
        } else {
            schemes.addFirst(scheme);
        }
        return scheme;
    }

    public Scheme rename(String id, String name) {
        requireName(name);
        var current = schemes.stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("方案不存在。"));
        var renamed = new Scheme(current.id(), name.strip(), current.plan());
        schemes.set(schemes.indexOf(current), renamed);
        return renamed;
    }

    public void delete(String id) { schemes.removeIf(item -> item.id().equals(id)); }

    public Preview preview(Plan plan, int page) {
        var definition = reports.definitions().stream().filter(item -> item.id().equals(plan.reportId()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("数据集不存在。"));
        if (definition.costSensitive()) {
            // 适配器会在读取时抛 COST_DENIED；此处不缓存任何已授权数据。
            reports.run(plan.reportId(), BusinessQuery.all());
        }
        var result = reports.run(plan.reportId(), new BusinessQuery("", "", null, PageRequest.first(200)));
        var labels = result.columns();
        var indices = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < labels.size(); i++) indices.put(labels.get(i), i);
        var selected = plan.fields().stream().filter(indices::containsKey).toList();
        if (selected.isEmpty()) selected = labels;
        int sortIndex = indices.getOrDefault(plan.sortLabel(), -1);
        int groupIndex = indices.getOrDefault(plan.groupLabel(), -1);
        int searchIndex = -1;
        for (int i = 0; i < labels.size(); i++) {
            if (definition.fields().get(i).type().equals("TEXT")) { searchIndex = i; break; }
        }
        var rows = new ArrayList<List<String>>();
        for (var row : result.rows()) {
            if (!matches(row, indices, plan.conditions(), plan.anyMatch())) continue;
            var projected = selected.stream().map(label -> row.get(indices.get(label))).toList();
            rows.add(projected);
        }
        int selectedSort = selected.indexOf(plan.sortLabel());
        if (selectedSort >= 0) {
            int index = selectedSort;
            Comparator<List<String>> comparator = Comparator.comparing(row -> row.get(index));
            if (plan.descending()) comparator = comparator.reversed();
            rows.sort(comparator);
        }
        var groups = new ArrayList<Group>();
        BigDecimal grand = BigDecimal.ZERO;
        int selectedGroup = selected.indexOf(plan.groupLabel());
        if (selectedGroup >= 0) {
            var buckets = new LinkedHashMap<String, List<List<String>>>();
            for (var row : rows) buckets.computeIfAbsent(row.get(selectedGroup), unused -> new ArrayList<>()).add(row);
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
        return new Preview(List.copyOf(selected), List.copyOf(groups), List.copyOf(rows.subList(from, to)),
                grand, rows.size(), current, pages, plan.subtotal(), plan.total());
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

package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * R12-01b/e 报表设计器模型：方案以稳定字段 ID 保存；过滤/排序/分组/小计/合计/分页。
 *
 * <p>V4.0 正确性约束：
 * <ul>
 *   <li>授权范围 → 筛选 → 聚合/分组 → 完整结果排序 → 分页；分页只影响展示，不缩小聚合范围；</li>
 *   <li>所有行都通过 {@link ReportReadPort#run} 的完整分页读取，不截断 200 条；</li>
 *   <li>聚合语义来自 {@link FieldMeta#aggregation()}，禁止按列位置猜测；</li>
 *   <li>比率/单价/账龄/占比等显式标记 NONE，不参与 SUM；金额使用 BigDecimal。</li>
 * </ul>
 */
public final class ReportWorkspace {
    /** ReportReadPort 的单页上限为 200；读取全量时按该粒度翻页。 */
    private static final int FETCH_PAGE_SIZE = 200;
    private static final int MAX_ROWS = 100_000;

    public record Condition(String label, String op, String value) {}

    public record Plan(String reportId, List<String> fields, List<Condition> conditions, boolean anyMatch,
                       String sortLabel, boolean descending, String groupLabel, boolean subtotal,
                       boolean total, int pageSize, Map<String, Integer> widths) {
        public Plan {
            fields = List.copyOf(fields); conditions = List.copyOf(conditions);
            widths = Map.copyOf(widths);
            pageSize = Math.max(1, pageSize);
        }
        public Plan(String reportId, List<String> fields, List<Condition> conditions, boolean anyMatch,
                    String sortLabel, boolean descending, String groupLabel, boolean subtotal,
                    boolean total, int pageSize) {
            this(reportId, fields, conditions, anyMatch, sortLabel, descending, groupLabel,
                    subtotal, total, pageSize, Map.of());
        }
        public int width(String key) {
            Integer value = widths.get(key);
            return value == null ? 120 : Math.max(50, Math.min(480, value));
        }
    }

    public record Scheme(String id, String name, Plan plan) {}

    public record Group(String key, List<List<String>> rows, BigDecimal subtotal,
                        Map<String, BigDecimal> subtotals) {
        public Group {
            rows = rows.stream().map(List::copyOf).toList();
            subtotals = Map.copyOf(subtotals);
        }
    }

    public record Preview(List<String> columns, List<String> columnKeys, List<Group> groups,
                          List<List<String>> pageRows, BigDecimal grandTotal, long matchedRows,
                          int page, int pages, boolean subtotalIncluded, boolean totalIncluded,
                          List<String> warnings, Map<String, BigDecimal> totals) {
        public Preview {
            columns = List.copyOf(columns); columnKeys = List.copyOf(columnKeys);
            warnings = List.copyOf(warnings);
            totals = Map.copyOf(totals);
        }
    }

    private record Full(List<String> columns, List<List<String>> rows) {}

    private record Selected(FieldMeta meta, int index) {}

    private final ReportReadPort reports;
    private final List<Scheme> schemes = new ArrayList<>();
    private long sequence;

    public ReportWorkspace(ReportReadPort reports) { this.reports = reports; }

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

    private record Prepared(ReportDefinition definition, List<String> keys, List<Selected> selected,
                            List<List<String>> projected, List<Group> groups,
                            Map<String, BigDecimal> totals, BigDecimal grand,
                            List<String> warnings) {}

    public Preview preview(Plan plan, int page) {
        var prepared = prepare(plan);
        int size = Math.max(1, plan.pageSize());
        int pages = Math.max(1, (prepared.projected().size() + size - 1) / size);
        int current = Math.max(0, Math.min(page, pages - 1));
        int from = Math.min(current * size, prepared.projected().size());
        int to = Math.min(from + size, prepared.projected().size());
        var columns = prepared.selected().stream().map(item -> item.meta().label()).toList();
        return new Preview(columns, prepared.keys(), prepared.groups(),
                List.copyOf(prepared.projected().subList(from, to)),
                prepared.grand(), prepared.projected().size(), current, pages,
                plan.subtotal(), plan.total(), prepared.warnings(), prepared.totals());
    }

    /**
     * 按当前方案导出完整结果集（与预览同一筛选/排序/列投影语义）。
     * EXPORT 权限由适配器边界强制：先调用一次 export 作为权限探测，失败即拒绝。
     */
    public String exportCsv(Plan plan) {
        reports.export(plan.reportId(), new BusinessQuery("", "", null, PageRequest.first(1)));
        var prepared = prepare(plan);
        var out = new StringBuilder();
        out.append(Csv.line(prepared.selected().stream().map(item -> item.meta().label()).toList()))
                .append(System.lineSeparator());
        for (var row : prepared.projected()) {
            out.append(Csv.line(row)).append(System.lineSeparator());
        }
        return out.toString();
    }

    private Prepared prepare(Plan plan) {
        var definition = definition(plan.reportId());
        // 权限探测：成本敏感报表在读取任何行之前失败关闭。
        if (definition.costSensitive()) reports.run(plan.reportId(), BusinessQuery.all());
        var full = readAll(plan.reportId());
        requireColumnContract(definition, full);

        var warnings = new ArrayList<String>();
        var selectedKeys = selectedKeys(plan, definition, warnings);
        var selected = selectedFields(definition, selectedKeys);

        var rows = full.rows().stream()
                .filter(row -> matches(row, definition, plan.conditions(), plan.anyMatch(), warnings))
                .toList();

        var sort = resolve(plan.sortLabel(), definition.fields());
        if (sort != null && indexOfSelected(selected, sort.key()) < 0) {
            warnings.add("排序字段未显示，已忽略排序。");
            sort = null;
        }
        var sorted = new ArrayList<>(rows);
        if (sort != null) {
            var meta = sort;
            Comparator<List<String>> comparator = (left, right) ->
                    compareValues(left.get(metaIndex(definition, meta)), right.get(metaIndex(definition, meta)), meta.type());
            if (plan.descending()) comparator = comparator.reversed();
            // List.sort 是稳定排序；相等值保持引擎返回顺序，保证跨页稳定。
            sorted.sort(comparator);
        }
        var projected = project(sorted, selected);

        var group = resolve(plan.groupLabel(), definition.fields());
        if (group != null && indexOfSelected(selected, group.key()) < 0) {
            warnings.add("分组字段未显示，已忽略分组。");
            group = null;
        }

        var grandTotals = aggregate(sorted, selected);
        BigDecimal grand = primaryTotal(grandTotals, selected);

        var groups = new ArrayList<Group>();
        if (group != null) {
            int rawGroupIndex = metaIndex(definition, group);
            var buckets = new LinkedHashMap<String, List<List<String>>>();
            for (var row : sorted) buckets.computeIfAbsent(row.get(rawGroupIndex), unused -> new ArrayList<>()).add(row);
            for (var entry : buckets.entrySet()) {
                var subtotals = aggregate(entry.getValue(), selected);
                groups.add(new Group(entry.getKey(), project(entry.getValue(), selected),
                        primaryTotal(subtotals, selected), subtotals));
            }
        }
        if (groups.isEmpty()) {
            groups.add(new Group("全部记录", projected, grand, grandTotals));
        }
        if ((plan.total() || plan.subtotal()) && selected.stream()
                .anyMatch(item -> item.meta().aggregation() == Aggregation.NONE)) {
            warnings.add("存在不可加总字段（单价/比率/账龄/占比等），其列不参与小计与合计。");
        }
        return new Prepared(definition, selectedKeys, selected, List.copyOf(projected),
                List.copyOf(groups), grandTotals, grand, warnings);
    }

    private static List<List<String>> project(List<List<String>> rows, List<Selected> selected) {
        var projected = new ArrayList<List<String>>(rows.size());
        for (var row : rows) {
            var values = new ArrayList<String>(selected.size());
            for (var item : selected) values.add(row.get(item.index()));
            projected.add(List.copyOf(values));
        }
        return projected;
    }

    private static int metaIndex(ReportDefinition definition, FieldMeta field) {
        return definition.fields().indexOf(field);
    }

    /**
     * 读取报表的完整授权结果集：按 ReportReadPort 的单页上限翻页，直到 total。
     * 任何分页不完整、列契约变化或超过安全上限都失败关闭。
     */
    private Full readAll(String reportId) {
        var rows = new ArrayList<List<String>>();
        List<String> columns = null;
        long total = -1;
        for (int page = 0; ; page++) {
            if (page > MAX_ROWS / FETCH_PAGE_SIZE + 1) {
                throw new IllegalStateException("报表数据量超过读取上限：" + MAX_ROWS + " 行。");
            }
            var result = reports.run(reportId,
                    new BusinessQuery("", "", null, new PageRequest(page, FETCH_PAGE_SIZE, "", false)));
            if (columns == null) {
                columns = result.columns();
                total = result.total();
                if (total < 0) throw new IllegalStateException("报表返回了非法总数。");
            } else if (!columns.equals(result.columns())) {
                throw new IllegalStateException("报表分页期间列契约发生变化，拒绝继续。");
            }
            rows.addAll(result.rows());
            if (rows.size() >= total) break;
            if (result.rows().isEmpty()) {
                throw new IllegalStateException("报表分页提前结束：" + rows.size() + "/" + total + " 行。");
            }
            if (rows.size() > MAX_ROWS) {
                throw new IllegalStateException("报表数据量超过读取上限：" + MAX_ROWS + " 行。");
            }
        }
        if (rows.size() != total) {
            throw new IllegalStateException("报表行数与总数不一致：" + rows.size() + "/" + total + " 行。");
        }
        return new Full(columns == null ? List.of() : columns, rows);
    }

    private static void requireColumnContract(ReportDefinition definition, Full full) {
        var expected = definition.fields().stream().map(FieldMeta::label).toList();
        if (!expected.equals(full.columns())) {
            throw new IllegalStateException("报表列契约不一致：定义 " + expected + "，实际 " + full.columns());
        }
        for (var row : full.rows()) {
            if (row.size() != expected.size()) {
                throw new IllegalStateException("报表行宽与列契约不一致：" + row.size() + "/" + expected.size());
            }
        }
    }

    private List<String> selectedKeys(Plan plan, ReportDefinition definition, List<String> warnings) {
        var keys = new LinkedHashSet<String>();
        for (var token : plan.fields()) {
            var field = resolve(token, definition.fields());
            if (field == null) {
                warnings.add("字段无法识别：「" + token + "」，已忽略。");
            } else {
                if (!field.key().equals(token)) {
                    warnings.add("字段使用了旧名称「" + token + "」，已唯一迁移。");
                }
                keys.add(field.key());
            }
        }
        if (keys.isEmpty()) definition.fields().forEach(field -> keys.add(field.key()));
        return List.copyOf(keys);
    }

    private static List<Selected> selectedFields(ReportDefinition definition, List<String> keys) {
        var selected = new ArrayList<Selected>();
        for (var key : keys) {
            for (int index = 0; index < definition.fields().size(); index++) {
                if (definition.fields().get(index).key().equals(key)) {
                    selected.add(new Selected(definition.fields().get(index), index));
                    break;
                }
            }
        }
        return selected;
    }

    private static int indexOfSelected(List<Selected> selected, String key) {
        for (int index = 0; index < selected.size(); index++) {
            if (selected.get(index).meta().key().equals(key)) return index;
        }
        return -1;
    }

    private ReportDefinition definition(String reportId) {
        return reports.definitions().stream().filter(item -> item.id().equals(reportId))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("数据集不存在。"));
    }

    /** 统一解析字段：稳定 key 优先，旧显示名称仅在唯一映射时可用。 */
    private static FieldMeta resolve(String token, List<FieldMeta> fields) {
        if (token == null || token.isBlank()) return null;
        String stripped = token.strip();
        for (var field : fields) if (field.key().equals(stripped)) return field;
        FieldMeta match = null;
        for (var field : fields) {
            if (field.label().equals(stripped)) {
                if (match != null) return null;
                match = field;
            }
        }
        return match;
    }

    private Plan normalize(Plan plan) {
        var definition = definition(plan.reportId());
        var warnings = new ArrayList<String>();
        var keys = new ArrayList<String>();
        for (var token : plan.fields()) {
            var field = resolve(token, definition.fields());
            if (field == null) throw new IllegalArgumentException("方案包含无法识别的字段，拒绝保存。");
            keys.add(field.key());
            if (!field.key().equals(token)) warnings.add("字段已迁移：" + token + " → " + field.key());
        }
        var widths = new LinkedHashMap<String, Integer>();
        for (var entry : plan.widths().entrySet()) {
            var field = resolve(entry.getKey(), definition.fields());
            if (field != null) widths.put(field.key(), Math.max(50, Math.min(480, entry.getValue())));
        }
        return new Plan(plan.reportId(), keys, plan.conditions(), plan.anyMatch(), plan.sortLabel(),
                plan.descending(), plan.groupLabel(), plan.subtotal(), plan.total(), plan.pageSize(), widths);
    }

    private boolean matches(List<String> row, ReportDefinition definition, List<Condition> conditions,
                            boolean anyMatch, List<String> warnings) {
        if (conditions.isEmpty()) return true;
        boolean any = false, all = true;
        for (var condition : conditions) {
            var field = resolve(condition.label(), definition.fields());
            if (field == null) {
                warnings.add("条件字段无法识别：「" + condition.label() + "」，已忽略。");
                continue;
            }
            if (condition.value() == null || condition.value().isBlank()) continue;
            int index = definition.fields().indexOf(field);
            String actual = row.get(index);
            String expected = condition.value().strip();
            boolean hit = switch (condition.op()) {
                case "等于" -> actual.equals(expected);
                case "不等于" -> !actual.equals(expected);
                case "大于", "大于等于", "小于", "小于等于" -> {
                    int comparison = compareValues(actual, expected, field.type());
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

    private static int compareValues(String left, String right, String type) {
        if (isNumeric(type)) {
            BigDecimal a = parseNumber(left);
            BigDecimal b = parseNumber(right);
            if (a != null && b != null) return a.compareTo(b);
        }
        return left.compareTo(right);
    }

    private static Map<String, BigDecimal> aggregate(List<List<String>> rows, List<Selected> selected) {
        var totals = new LinkedHashMap<String, BigDecimal>();
        for (var item : selected) {
            var policy = item.meta().aggregation();
            if (policy == Aggregation.NONE) continue;
            totals.put(item.meta().key(), aggregateField(rows, item, policy));
        }
        return totals;
    }

    private static BigDecimal aggregateField(List<List<String>> rows, Selected item, Aggregation policy) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        var distinct = new LinkedHashSet<String>();
        BigDecimal min = null, max = null;
        for (var row : rows) {
            String raw = row.get(item.index());
            if (raw == null || raw.isBlank()) continue;
            distinct.add(raw);
            BigDecimal value = parseNumber(raw);
            if (value != null) {
                sum = sum.add(value);
                count++;
                min = min == null || value.compareTo(min) < 0 ? value : min;
                max = max == null || value.compareTo(max) > 0 ? value : max;
            } else if (policy == Aggregation.SUM || policy == Aggregation.AVERAGE) {
                throw new IllegalStateException("字段「" + item.meta().label() + "」含非数值内容，无法聚合：" + raw);
            }
        }
        return switch (policy) {
            case SUM -> scale(sum, item.meta().type());
            case COUNT -> BigDecimal.valueOf(count);
            case COUNT_DISTINCT -> BigDecimal.valueOf(distinct.size());
            case AVERAGE -> count == 0 ? BigDecimal.ZERO
                    : sum.divide(BigDecimal.valueOf(count), 4, RoundingMode.HALF_UP);
            case MIN -> {
                if (!isNumeric(item.meta().type())) {
                    throw new IllegalStateException("MIN 仅支持数值字段：" + item.meta().label());
                }
                yield min == null ? BigDecimal.ZERO : min;
            }
            case MAX -> {
                if (!isNumeric(item.meta().type())) {
                    throw new IllegalStateException("MAX 仅支持数值字段：" + item.meta().label());
                }
                yield max == null ? BigDecimal.ZERO : max;
            }
            case NONE -> throw new IllegalStateException("NONE 不参与聚合。");
        };
    }

    private static BigDecimal primaryTotal(Map<String, BigDecimal> totals, List<Selected> selected) {
        for (var item : selected) {
            if (item.meta().aggregation() == Aggregation.SUM) {
                BigDecimal value = totals.get(item.meta().key());
                return value == null ? BigDecimal.ZERO : value;
            }
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal parseNumber(String raw) {
        if (raw == null) return null;
        String cleaned = raw.replace("¥", "").replace(",", "").replace("%", "").strip();
        if (cleaned.isEmpty() || cleaned.equals("-")) return null;
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static BigDecimal scale(BigDecimal value, String type) {
        return switch (type) {
            case "MONEY" -> value.setScale(2, RoundingMode.HALF_UP);
            case "INT" -> value.setScale(0, RoundingMode.HALF_UP);
            default -> value.setScale(4, RoundingMode.HALF_UP);
        };
    }

    private static boolean isNumeric(String type) {
        return "MONEY".equals(type) || "INT".equals(type) || "DECIMAL".equals(type);
    }

    private static void requireName(String name) {
        if (name == null || name.strip().isEmpty()) throw new IllegalArgumentException("请填写方案名称。");
    }
}

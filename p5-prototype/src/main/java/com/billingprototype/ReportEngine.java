package com.billingprototype;

import static com.billingprototype.Model.*;

import com.billingprototype.ReportDatasets.Dataset;
import com.billingprototype.ReportDatasets.Field;
import com.billingprototype.ReportDatasets.Type;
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
 * 报表查询引擎：过滤、排序、分组、小计与合计都在当前可见合成数据上实时计算。
 * 不缓存结果、不写文件；分页由界面层用 {@link Result#page} 完成。
 */
final class ReportEngine {
    private ReportEngine() {}

    static final List<String> OPS = List.of("包含", "等于", "不等于", "大于", "大于等于", "小于", "小于等于");

    record Group(String key, List<LinkedHashMap<String, Object>> rows, Map<String, BigDecimal> subtotals) {
        Group { rows = List.copyOf(rows); subtotals = Map.copyOf(subtotals); }
    }

    record Result(Dataset dataset, List<Field> fields, List<LinkedHashMap<String, Object>> rows,
                  List<Group> groups, Map<String, BigDecimal> totals, int matched) {
        Result {
            fields = List.copyOf(fields); rows = List.copyOf(rows); groups = List.copyOf(groups);
            totals = Map.copyOf(totals);
        }

        int groupCount() { return groups.size(); }

        /** 把结果按配置展开为可直接渲染的行；小计/合计行以专用标记开头。 */
        List<DisplayRow> displayRows(boolean subtotal, boolean total) {
            var display = new ArrayList<DisplayRow>();
            if (subtotal && groups.size() > 1) {
                for (var group : groups) {
                    group.rows().forEach(row -> display.add(new DisplayRow(text(row), false)));
                    display.add(new DisplayRow(text(subtotalRow(group)), true));
                }
            } else {
                rows.forEach(row -> display.add(new DisplayRow(text(row), false)));
            }
            if (total) display.add(new DisplayRow(text(totalRow()), true));
            return display;
        }

        private LinkedHashMap<String, Object> subtotalRow(Group group) {
            var row = new LinkedHashMap<String, Object>();
            boolean first = true;
            for (var field : fields) {
                if (first) { row.put(field.key(), "小计 · " + group.key()); first = false; }
                else if (field.type() == Type.MONEY) row.put(field.key(), group.subtotals().get(field.key()));
                else row.put(field.key(), null);
            }
            return row;
        }

        private LinkedHashMap<String, Object> totalRow() {
            var row = new LinkedHashMap<String, Object>();
            boolean first = true;
            for (var field : fields) {
                if (first) { row.put(field.key(), "合计 · " + matched + " 条"); first = false; }
                else if (field.type() == Type.MONEY) row.put(field.key(), totals.get(field.key()));
                else row.put(field.key(), null);
            }
            return row;
        }

        private List<String> text(LinkedHashMap<String, Object> row) {
            var values = new ArrayList<String>(fields.size());
            for (var field : fields) values.add(format(field, row.get(field.key())));
            return values;
        }
    }

    record DisplayRow(List<String> values, boolean summary) {
        DisplayRow { values = List.copyOf(values); }
    }

    static Result run(SyntheticBusinessRepository repo, ReportPlan plan) {
        if (plan == null) throw new IllegalArgumentException("请选择报表配置。");
        var dataset = ReportDatasets.byId(plan.dataset());
        if (!repo.readable(dataset.center())) {
            throw new SecurityException("当前演示身份没有「" + dataset.title() + "」的数据权限。");
        }
        if (dataset.requiresCost() && !repo.costsVisible()) {
            throw new SecurityException("当前演示身份无 COST 权限，不能查询估值类报表。");
        }
        return run(ReportDatasets.visibleFields(dataset, repo), dataset.loader().apply(repo), plan, dataset);
    }

    /** 核心查询；独立于仓库，便于在万级合成行上做性能验证。 */
    static Result run(List<Field> available, List<LinkedHashMap<String, Object>> source, ReportPlan plan) {
        return run(available, source, plan, null);
    }

    private static Result run(List<Field> available, List<LinkedHashMap<String, Object>> source,
                              ReportPlan plan, Dataset dataset) {
        var fieldMap = new LinkedHashMap<String, Field>();
        available.forEach(field -> fieldMap.put(field.key(), field));
        var fields = plan.fields().stream().map(fieldMap::get).filter(java.util.Objects::nonNull).toList();
        if (fields.isEmpty()) throw new IllegalArgumentException("请选择至少一个有效字段。");
        var conditions = plan.conditions().stream().filter(c -> c != null && c.field() != null
                && fieldMap.containsKey(c.field())).toList();
        var matched = new ArrayList<LinkedHashMap<String, Object>>();
        for (var row : source) {
            boolean any = false;
            boolean all = true;
            for (var condition : conditions) {
                boolean hit = matches(row, condition, fieldMap.get(condition.field()));
                any |= hit;
                all &= hit;
            }
            boolean keep = conditions.isEmpty() || (plan.anyMatch() ? any : all);
            if (keep) matched.add(row);
        }
        var sortField = fieldMap.get(plan.sortField());
        if (sortField != null && !plan.sortField().isBlank()) {
            Comparator<LinkedHashMap<String, Object>> comparator = (a, b) ->
                    compareValues(sortField, a.get(sortField.key()), b.get(sortField.key()));
            if (plan.descending()) comparator = comparator.reversed();
            matched.sort(comparator);
        }
        var groups = new ArrayList<Group>();
        var groupField = fieldMap.get(plan.groupField());
        if (groupField == null || plan.groupField().isBlank()) {
            groups.add(new Group("全部记录", matched, sums(matched, fields)));
        } else {
            var keys = new LinkedHashSet<String>();
            for (var row : matched) keys.add(asText(row.get(groupField.key())));
            for (var key : keys) {
                var rows = matched.stream().filter(row -> asText(row.get(groupField.key())).equals(key)).toList();
                groups.add(new Group(key.isBlank() ? "（空白）" : key, rows, sums(rows, fields)));
            }
        }
        return new Result(dataset, fields, matched, groups, sums(matched, fields), matched.size());
    }

    private static Map<String, BigDecimal> sums(List<LinkedHashMap<String, Object>> rows, List<Field> fields) {
        var totals = new LinkedHashMap<String, BigDecimal>();
        for (var field : fields) {
            if (field.type() != Type.MONEY) continue;
            BigDecimal sum = BigDecimal.ZERO;
            for (var row : rows) {
                var value = row.get(field.key());
                if (value instanceof BigDecimal amount) sum = sum.add(amount);
            }
            totals.put(field.key(), sum);
        }
        return totals;
    }

    private static boolean matches(LinkedHashMap<String, Object> row, ReportCondition condition, Field field) {
        String expected = condition.value() == null ? "" : condition.value().strip();
        if (expected.isEmpty()) return true;
        Object raw = row.get(field.key());
        String actual = asText(raw);
        String op = condition.op() == null ? "包含" : condition.op();
        if (op.equals("包含")) return actual.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
        boolean numeric = field.type() == Type.INT || field.type() == Type.MONEY || field.type() == Type.DECIMAL;
        if (numeric) {
            BigDecimal left;
            BigDecimal right;
            try {
                left = raw == null ? BigDecimal.ZERO : new BigDecimal(asText(raw).replace(",", ""));
                right = new BigDecimal(expected.replace(",", ""));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("「" + field.label() + "」需要填写有效数字。");
            }
            int comparison = left.compareTo(right);
            return switch (op) {
                case "等于" -> comparison == 0;
                case "不等于" -> comparison != 0;
                case "大于" -> comparison > 0;
                case "大于等于" -> comparison >= 0;
                case "小于" -> comparison < 0;
                case "小于等于" -> comparison <= 0;
                default -> true;
            };
        }
        int comparison = actual.compareTo(expected);
        return switch (op) {
            case "等于" -> comparison == 0;
            case "不等于" -> comparison != 0;
            case "大于" -> comparison > 0;
            case "大于等于" -> comparison >= 0;
            case "小于" -> comparison < 0;
            case "小于等于" -> comparison <= 0;
            default -> true;
        };
    }

    private static int compareValues(Field field, Object left, Object right) {
        boolean numeric = field.type() == Type.INT || field.type() == Type.MONEY || field.type() == Type.DECIMAL;
        if (numeric) {
            BigDecimal a = left == null ? BigDecimal.ZERO : new BigDecimal(asText(left).replace(",", "").replace("¥", ""));
            BigDecimal b = right == null ? BigDecimal.ZERO : new BigDecimal(asText(right).replace(",", "").replace("¥", ""));
            return a.compareTo(b);
        }
        return asText(left).compareTo(asText(right));
    }

    static String format(Field field, Object value) {
        if (value == null) return "—";
        return switch (field.type()) {
            case MONEY -> value instanceof BigDecimal amount ? "¥" + String.format(Locale.ROOT, "%,.2f", amount)
                    : "¥" + value;
            case DECIMAL -> value instanceof BigDecimal decimal
                    ? decimal.setScale(2, RoundingMode.HALF_UP).toPlainString() : String.valueOf(value);
            case INT -> String.valueOf(value);
            case DATE, TEXT -> String.valueOf(value);
        };
    }

    private static String asText(Object value) {
        if (value == null) return "";
        if (value instanceof BigDecimal decimal) return decimal.toPlainString();
        return String.valueOf(value);
    }
}

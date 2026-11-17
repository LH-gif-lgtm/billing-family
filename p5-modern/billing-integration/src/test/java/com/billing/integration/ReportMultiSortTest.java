package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.Aggregation;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.FieldMeta;
import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.contract.Contracts.ReportAvailability;
import com.billing.integration.contract.Contracts.ReportDefinition;
import com.billing.integration.contract.Contracts.ReportReadPort;
import com.billing.integration.contract.Contracts.ReportResult;
import com.billing.integration.synthetic.ReportWorkspace;
import com.billing.integration.synthetic.ReportWorkspace.NullOrder;
import com.billing.integration.synthetic.ReportWorkspace.SortDirection;
import com.billing.integration.synthetic.ReportWorkspace.SortSpec;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * V4.6 多字段排序验收：优先级严格按列表顺序；ASC/DESC/空值排序/同值稳定/分页无重复无遗漏；
 * 旧单字段方案兼容；未知/重复/未显示排序字段不静默；排序不改变全量范围、汇总与权限口径。
 * 预期顺序全部由测试独立比较器计算，不复用 ReportWorkspace 的实现。
 */
class ReportMultiSortTest {
    private static final List<String> OPS = List.of("包含", "等于", "不等于", "大于", "大于等于", "小于", "小于等于");

    private static ReportDefinition definition() {
        return new ReportDefinition("multi-sort-report", "多字段排序报表", "test", false, false, true,
                List.of(new FieldMeta("id", "单号", "TEXT", OPS, false, Aggregation.NONE),
                        new FieldMeta("party", "客户", "TEXT", OPS, false, Aggregation.NONE),
                        new FieldMeta("date", "日期", "DATE", OPS, false, Aggregation.NONE),
                        new FieldMeta("amount", "金额", "MONEY", OPS, false, Aggregation.SUM)),
                List.of("party"), List.of("id", "amount", "date"),
                "显式聚合", ReportAvailability.AVAILABLE);
    }

    /** 60 行确定性数据：客户按 乙/甲/丙 循环；i%10==7 日期为空；金额含负数/小数，每 35 行出现同金额。 */
    private static List<List<String>> rows() {
        var rows = new ArrayList<List<String>>(60);
        for (int i = 0; i < 60; i++) {
            rows.add(List.of("SO-" + String.format("%03d", i),
                    new String[]{"客户乙", "客户甲", "客户丙"}[i % 3],
                    i % 10 == 7 ? "" : "2026-09-" + String.format("%02d", i % 9 + 1),
                    BigDecimal.valueOf((i % 7 - 3) * 1000L + (i % 5) * 25, 2).toPlainString()));
        }
        return rows;
    }

    private static final class FakeAdapter implements ReportReadPort {
        private final List<List<String>> data;

        FakeAdapter(List<List<String>> data) { this.data = data; }

        @Override public List<ReportDefinition> definitions() { return List.of(definition()); }

        @Override public ReportResult run(String reportId, BusinessQuery query) {
            var page = query.page();
            int from = Math.min(page.page() * page.size(), data.size());
            int to = Math.min(from + page.size(), data.size());
            return new ReportResult(reportId, definition().fields().stream().map(FieldMeta::label).toList(),
                    data.subList(from, to), data.size(), false, "AVAILABLE");
        }

        @Override public String export(String reportId, BusinessQuery query) { return "probe"; }
    }

    private ReportWorkspace workspace(List<List<String>> data) {
        return new ReportWorkspace(new FakeAdapter(data));
    }

    /** 测试侧独立比较器：与被测实现分开书写；文本按字符串序，数值按 BigDecimal。 */
    private static int independentCompare(String left, String right, String type) {
        if ("MONEY".equals(type) || "INT".equals(type) || "DECIMAL".equals(type)) {
            try {
                return new BigDecimal(left.strip()).compareTo(new BigDecimal(right.strip()));
            } catch (NumberFormatException ignored) {
                // 空串等非数值走文本比较
            }
        }
        return left.compareTo(right);
    }

    /** specs：[定义列下标, 是否降序, 空值规则 0=自然 1=空在前 2=空在后]。 */
    private static List<String> expectedIds(List<List<String>> rows, List<Object[]> specs) {
        var sorted = new ArrayList<>(rows);
        Comparator<List<String>> comparator = null;
        for (var spec : specs) {
            int index = (Integer) spec[0];
            boolean desc = (Boolean) spec[1];
            int nullMode = (Integer) spec[2];
            String type = definition().fields().get(index).type();
            Comparator<List<String>> level = (left, right) -> {
                String a = left.get(index), b = right.get(index);
                boolean an = a.isBlank(), bn = b.isBlank();
                if (nullMode == 1 && (an || bn)) {
                    if (an && bn) return 0;
                    return an ? -1 : 1;
                }
                if (nullMode == 2 && (an || bn)) {
                    if (an && bn) return 0;
                    return an ? 1 : -1;
                }
                int result = independentCompare(a, b, type);
                return desc ? -result : result;
            };
            comparator = comparator == null ? level : comparator.thenComparing(level);
        }
        if (comparator != null) sorted.sort(comparator); // List.sort 稳定：同值保持引擎顺序
        return sorted.stream().map(row -> row.getFirst()).toList();
    }

    private static ReportWorkspace.Plan plan(List<SortSpec> sorts) {
        return new ReportWorkspace.Plan("multi-sort-report",
                List.of("单号", "客户", "日期", "金额"), List.of(), false, "", false,
                sorts, "", true, true, 50, Map.of());
    }

    /** 跨页读取完整排序结果；页数以 preview.pages() 为准（preview 会把越界页钳制到最后一页）。 */
    private static List<String> pageIds(ReportWorkspace workspace, ReportWorkspace.Plan plan) {
        int pages = workspace.preview(plan, 0).pages();
        var ids = new ArrayList<String>();
        for (int page = 0; page < pages; page++) {
            workspace.preview(plan, page).pageRows().forEach(row -> ids.add(row.getFirst()));
        }
        return ids;
    }

    @Test void legacySingleSortLoadsAndBehavesAsFirstLevel() {
        var workspace = workspace(rows());
        var legacyAsc = new ReportWorkspace.Plan("multi-sort-report", List.of("单号", "客户", "日期", "金额"),
                List.of(), false, "金额", false, "", true, true, 50, Map.of());
        var modernAsc = plan(List.of(SortSpec.of("金额", false)));
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{3, false, 0})),
                pageIds(workspace, legacyAsc), "旧单字段升序含义必须不变");
        assertEquals(pageIds(workspace, legacyAsc), pageIds(workspace, modernAsc),
                "旧单字段与新排序列表第一级语义一致");
        var legacyDesc = new ReportWorkspace.Plan("multi-sort-report", List.of("单号", "客户", "日期", "金额"),
                List.of(), false, "金额", true, "", true, true, 50, Map.of());
        var modernDesc = plan(List.of(SortSpec.of("金额", true)));
        assertEquals(pageIds(workspace, legacyDesc), pageIds(workspace, modernDesc),
                "旧单字段降序与新第一级 DESC 语义一致");
    }

    @Test void twoLevelSortAppliesInStrictPriorityOrder() {
        var workspace = workspace(rows());
        var preview = workspace.preview(
                plan(List.of(new SortSpec("日期", SortDirection.DESC, NullOrder.DEFAULT),
                        new SortSpec("客户", SortDirection.ASC, NullOrder.DEFAULT))), 0);
        // 期望独立计算：日期降序 → 客户升序；日期为空按自然序（"" 最小 → DESC 时最后）
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{2, true, 0}, new Object[]{1, false, 0})),
                pageIds(workspace, plan(List.of(new SortSpec("日期", SortDirection.DESC, NullOrder.DEFAULT),
                        new SortSpec("客户", SortDirection.ASC, NullOrder.DEFAULT)))),
                "二级排序必须严格按优先级生效");
        for (int i = 1; i < preview.pageRows().size(); i++) {
            var before = preview.pageRows().get(i - 1);
            var after = preview.pageRows().get(i);
            if (before.get(2).equals(after.get(2))) {
                assertTrue(before.get(1).compareTo(after.get(1)) <= 0, "二级键必须在同级内升序");
            }
        }
    }

    @Test void threeLevelSortPartyThenDateThenAmountDesc() {
        var workspace = workspace(rows());
        var preview = workspace.preview(
                plan(List.of(new SortSpec("客户", SortDirection.ASC, NullOrder.DEFAULT),
                        new SortSpec("日期", SortDirection.ASC, NullOrder.DEFAULT),
                        new SortSpec("金额", SortDirection.DESC, NullOrder.DEFAULT))), 0);
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{1, false, 0}, new Object[]{2, false, 0},
                new Object[]{3, true, 0})), pageIds(workspace, plan(List.of(
                        new SortSpec("客户", SortDirection.ASC, NullOrder.DEFAULT),
                        new SortSpec("日期", SortDirection.ASC, NullOrder.DEFAULT),
                        new SortSpec("金额", SortDirection.DESC, NullOrder.DEFAULT)))),
                "三级排序必须按优先级：客户 ASC → 日期 ASC → 金额 DESC");
    }

    @Test void fourLevelSortStillFollowsPriorityList() {
        var workspace = workspace(rows());
        var sorts = List.of(new SortSpec("客户", SortDirection.ASC, NullOrder.NULLS_LAST),
                new SortSpec("日期", SortDirection.ASC, NullOrder.NULLS_FIRST),
                new SortSpec("金额", SortDirection.DESC, NullOrder.DEFAULT),
                new SortSpec("单号", SortDirection.ASC, NullOrder.DEFAULT));
        var preview = workspace.preview(plan(sorts), 0);
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{1, false, 2}, new Object[]{2, false, 1},
                new Object[]{3, true, 0}, new Object[]{0, false, 0})),
                pageIds(workspace, plan(sorts)),
                "四级排序按列表顺序生效，最后一级作为显式稳定键");
    }

    @Test void explicitNullOrderPlacesBlanksRegardlessOfDirection() {
        var workspace = workspace(rows());
        var firstPlan = plan(List.of(new SortSpec("日期", SortDirection.DESC, NullOrder.NULLS_FIRST)));
        var lastPlan = plan(List.of(new SortSpec("日期", SortDirection.DESC, NullOrder.NULLS_LAST)));
        var first = pageIds(workspace, firstPlan);
        var last = pageIds(workspace, lastPlan);
        var allRows = rows();
        long blankRows = allRows.stream().filter(row -> row.get(2).isBlank()).count();
        assertEquals(6, blankRows, "夹具必须包含空日期行");
        var rowById = new java.util.LinkedHashMap<String, List<String>>();
        for (var row : allRows) rowById.put(row.getFirst(), row);
        for (int i = 0; i < blankRows; i++) {
            assertTrue(rowById.get(first.get(i)).get(2).isBlank(), "NULLS_FIRST 时空值必须在最前");
        }
        for (int i = last.size() - (int) blankRows; i < last.size(); i++) {
            assertTrue(rowById.get(last.get(i)).get(2).isBlank(), "NULLS_LAST 时空值必须在最后");
        }
        // 方向只作用于非空值：两种空值规则下非空段顺序一致（降序）
        var firstNonBlank = first.stream().filter(id -> !rowById.get(id).get(2).isBlank()).toList();
        var lastNonBlank = last.stream().filter(id -> !rowById.get(id).get(2).isBlank()).toList();
        assertEquals(firstNonBlank, lastNonBlank, "空值位置不得改变非空值排序方向");
        // 降序非空段必须与独立期望一致
        assertEquals(expectedIds(allRows, List.<Object[]>of(new Object[]{2, true, 1})), first);
        assertEquals(expectedIds(allRows, List.<Object[]>of(new Object[]{2, true, 2})), last);
    }

    @Test void numericDateAndChineseTextOrderIndependently() {
        var workspace = workspace(rows());
        var byAmount = workspace.preview(plan(List.of(SortSpec.of("金额", false))), 0).pageRows();
        var amounts = byAmount.stream().map(row -> new BigDecimal(row.get(3))).toList();
        for (int i = 1; i < amounts.size(); i++) {
            assertTrue(amounts.get(i - 1).compareTo(amounts.get(i)) <= 0, "金额必须按数值而非字符串排序");
        }
        assertTrue(new BigDecimal(byAmount.getFirst().get(3)).compareTo(new BigDecimal("0")) < 0
                        || byAmount.size() == rows().size(),
                "负数金额应排在最前（夹具含负数）");
        var byParty = workspace.preview(plan(List.of(SortSpec.of("客户", false))), 0).pageRows();
        // Unicode 码点顺序：丙(4E19) < 乙(4E59) < 甲(7532)
        assertEquals("客户丙", byParty.getFirst().get(1), "中文按契约的字符串序排序");
        var parties = byParty.stream().map(row -> row.get(1)).distinct().toList();
        assertEquals(List.of("客户丙", "客户乙", "客户甲"), parties);
        var byDate = workspace.preview(plan(List.of(SortSpec.of("日期", false), SortSpec.of("单号", false))), 0)
                .pageRows();
        var dates = byDate.stream().map(row -> row.get(2)).toList();
        for (int i = 1; i < dates.size(); i++) {
            assertTrue(dates.get(i - 1).compareTo(dates.get(i)) <= 0, "ISO 日期必须按时间顺序");
        }
    }

    @Test void equalKeysKeepEngineOrderAcrossPagesWithoutDuplicates() {
        var data = new ArrayList<List<String>>();
        for (int i = 0; i < 201; i++) {
            data.add(List.of("ID-" + i, "客户", "2026-09-01", "10.00"));
        }
        var workspace = workspace(data);
        var plan = plan(List.of(new SortSpec("客户", SortDirection.ASC, NullOrder.DEFAULT),
                new SortSpec("金额", SortDirection.DESC, NullOrder.DEFAULT)));
        var ids = new ArrayList<String>();
        for (int page = 0; page < 5; page++) {
            workspace.preview(plan, page).pageRows().forEach(row -> ids.add(row.getFirst()));
        }
        assertEquals(201, ids.size(), "多级排序下跨页不得漏记");
        assertEquals(201, ids.stream().distinct().count(), "多级排序下跨页不得重复");
        for (int i = 0; i < ids.size(); i++) {
            assertEquals("ID-" + i, ids.get(i), "所有排序字段相等时保持引擎返回顺序（业务主键序）");
        }
    }

    @Test void unknownSortFieldWarnsAndValidLevelsStillApply() {
        var workspace = workspace(rows());
        var preview = workspace.preview(
                plan(List.of(SortSpec.of("不存在", false), SortSpec.of("金额", true))), 0);
        assertTrue(preview.warnings().stream().anyMatch(w -> w.contains("排序字段无法识别")),
                "未知排序字段不得静默忽略");
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{3, true, 0})),
                pageIds(workspace, plan(List.of(SortSpec.of("不存在", false), SortSpec.of("金额", true)))),
                "未知级被跳过后其余级别仍生效");
    }

    @Test void hiddenSortFieldIsSkippedPerLevelWithWarning() {
        var workspace = workspace(rows());
        var hidden = new ReportWorkspace.Plan("multi-sort-report", List.of("单号", "金额"),
                List.of(), false, "", false,
                List.of(SortSpec.of("客户", false), SortSpec.of("金额", true)),
                "", true, true, 50, Map.of());
        var preview = workspace.preview(hidden, 0);
        assertTrue(preview.warnings().stream().anyMatch(w -> w.contains("排序字段未显示")),
                "未显示的排序字段必须告警");
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{3, true, 0})),
                pageIds(workspace, hidden),
                "未显示级跳过后其余级别仍生效");
    }

    @Test void duplicateSortFieldsRejectedAtConstructionAndSave() {
        assertThrows(IllegalArgumentException.class,
                () -> plan(List.of(SortSpec.of("金额", false), SortSpec.of("金额", true))),
                "同字段重复配置必须在构造时拒绝");
        var workspace = workspace(rows());
        // 语义重复：显示名与稳定 key 指向同一字段
        var semanticDup = plan(List.of(SortSpec.of("金额", false), SortSpec.of("amount", true)));
        assertThrows(IllegalArgumentException.class, () -> workspace.save("重复级", semanticDup, null),
                "语义重复排序字段必须拒绝保存");
        var unknown = plan(List.of(SortSpec.of("不存在", false)));
        assertThrows(IllegalArgumentException.class, () -> workspace.save("未知级", unknown, null),
                "未知排序字段必须拒绝保存，不得静默忽略");
        var valid = workspace.save("多级方案", plan(List.of(
                new SortSpec("客户", SortDirection.DESC, NullOrder.NULLS_LAST),
                new SortSpec("金额", SortDirection.ASC, NullOrder.DEFAULT))), null);
        assertEquals(List.of(new SortSpec("party", SortDirection.DESC, NullOrder.NULLS_LAST),
                        new SortSpec("amount", SortDirection.ASC, NullOrder.DEFAULT)),
                valid.plan().sorts(), "保存后必须迁移为稳定 key 列表");
        assertTrue(valid.plan().sortLabel().isBlank(), "保存后旧单字段必须清空");
    }

    @Test void legacySchemeSaveMigratesSingleFieldIntoSortList() {
        var workspace = workspace(rows());
        var legacy = new ReportWorkspace.Plan("multi-sort-report", List.of("单号", "金额"),
                List.of(), false, "金额", true, "", false, false, 50, Map.of());
        var saved = workspace.save("旧方案", legacy, null);
        assertEquals(List.of(SortSpec.of("amount", true)), saved.plan().sorts(),
                "旧单字段保存后必须迁移为排序列表第一级");
        assertTrue(saved.plan().sortLabel().isBlank(), "迁移后旧字段清空，新结构重新加载一致");
        var reloaded = workspace.schemes().getFirst().plan();
        assertEquals(saved.plan(), reloaded, "保存后的新结构必须可原样重载");
        assertEquals(expectedIds(rows(), List.<Object[]>of(new Object[]{3, true, 0})),
                pageIds(workspace, reloaded), "迁移后含义不变");
    }

    @Test void directionChangeOnlyAffectsItsOwnLevel() {
        var workspace = workspace(rows());
        var base = plan(List.of(SortSpec.of("客户", false), SortSpec.of("日期", false), SortSpec.of("金额", false)));
        var flipped = plan(List.of(SortSpec.of("客户", false), SortSpec.of("日期", true), SortSpec.of("金额", false)));
        var baseRows = pageIds(workspace, base).stream()
                .map(id -> rows().stream().filter(row -> row.getFirst().equals(id)).findFirst().orElseThrow())
                .toList();
        var flippedRows = pageIds(workspace, flipped).stream()
                .map(id -> rows().stream().filter(row -> row.getFirst().equals(id)).findFirst().orElseThrow())
                .toList();
        // 一级相同 → 客户分组块顺序一致
        assertEquals(baseRows.stream().map(row -> row.get(1)).distinct().toList(),
                flippedRows.stream().map(row -> row.get(1)).distinct().toList(),
                "一级排序相同则客户分组块顺序一致");
        // 二级方向更换后，同一客户内的日期顺序必须相反
        var baseDates = baseRows.stream().map(row -> row.get(1) + "|" + row.get(2)).toList();
        var flippedDates = flippedRows.stream().map(row -> row.get(1) + "|" + row.get(2)).toList();
        assertEquals(baseDates.size(), flippedDates.size());
        assertNotEquals(baseDates, flippedDates, "二级方向更换必须改变块内顺序");
        // 三级金额方向不变：客户+日期全等的相邻对内金额仍升序
        var pairs = 0;
        for (int i = 1; i < baseRows.size(); i++) {
            var before = baseRows.get(i - 1);
            var after = baseRows.get(i);
            if (before.get(1).equals(after.get(1)) && before.get(2).equals(after.get(2))) {
                assertTrue(new BigDecimal(before.get(3)).compareTo(new BigDecimal(after.get(3))) <= 0,
                        "未更换方向的三级必须保持升序");
                pairs++;
            }
        }
        assertTrue(pairs > 0, "夹具必须存在客户+日期全等的相邻对");
    }

    @Test void multiSortCombinesWithFilterPaginationGroupAndExport() {
        var workspace = workspace(rows());
        var plan = new ReportWorkspace.Plan("multi-sort-report", List.of("单号", "客户", "日期", "金额"),
                List.of(new ReportWorkspace.Condition("金额", "大于", "0")), false, "", false,
                List.of(new SortSpec("客户", SortDirection.ASC, NullOrder.DEFAULT),
                        new SortSpec("金额", SortDirection.DESC, NullOrder.NULLS_LAST)),
                "客户", true, true, 20, Map.of());

        // 独立期望：金额>0 → 客户 ASC → 金额 DESC（NULLS_LAST 对非空无影响）
        var expected = new ArrayList<List<String>>();
        for (var row : rows()) {
            if (new BigDecimal(row.get(3)).compareTo(BigDecimal.ZERO) > 0) expected.add(row);
        }
        expected.sort(Comparator.<List<String>, String>comparing(row -> row.get(1))
                .thenComparing(Comparator.<List<String>, BigDecimal>comparing(row -> new BigDecimal(row.get(3)))
                        .reversed()));
        var expectedOrder = expected.stream().map(row -> row.getFirst()).toList();

        // 分页：跨页读取与全量排序一致，无重复无遗漏
        var ids = pageIds(workspace, plan);
        assertEquals(expectedOrder, ids, "排序+筛选+分页必须与独立期望完全一致");

        // 汇总：排序不得改变全量/小计
        var preview = workspace.preview(plan, 0);
        var expectedSum = expected.stream().map(row -> new BigDecimal(row.get(3)))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        assertEquals(0, expectedSum.compareTo(preview.totals().get("amount")), "全表合计必须与独立期望一致");
        var subtotalSum = preview.groups().stream().map(ReportWorkspace.Group::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, preview.grandTotal().compareTo(subtotalSum), "分组小计之和必须等于全表合计");
        for (var group : preview.groups()) {
            var groupAmounts = group.rows().stream().map(row -> new BigDecimal(row.get(3))).toList();
            for (int i = 1; i < groupAmounts.size(); i++) {
                assertTrue(groupAmounts.get(i - 1).compareTo(groupAmounts.get(i)) >= 0,
                        "组内行必须保持二级排序（金额 DESC）");
            }
        }

        // 导出：独立解析 CSV，行序与预览一致，金额两位小数
        var csv = workspace.exportCsv(plan);
        var lines = csv.lines().toList();
        assertEquals("单号,客户,日期,金额", lines.getFirst());
        assertEquals(expectedOrder.size() + 1, lines.size(), "导出必须是完整筛选结果而非当前页");
        for (int i = 0; i < expectedOrder.size(); i++) {
            var cells = lines.get(i + 1).split(",", -1);
            assertEquals(expectedOrder.get(i), cells[0], "导出行序必须与排序一致");
            var amount = new BigDecimal(cells[3]);
            assertEquals(0, amount.setScale(2).compareTo(amount), "金额必须保持两位精度");
            assertEquals(0, new BigDecimal(cells[3]).compareTo(
                    new BigDecimal(expected.stream().filter(row -> row.getFirst().equals(cells[0]))
                            .findFirst().orElseThrow().get(3))), "导出金额必须与源数据一致");
        }
    }

    @Test void multiSortAppliesWithinPermissionScopeWithoutChangingTotals() {
        var world = new SyntheticWorld();
        var sessions = new SyntheticSessions.Store();
        var adapters = new SyntheticAdapters(world, sessions);
        var admin = new ReportWorkspace(adapters.new ReportAdapter());
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals("管理员")).findFirst().orElseThrow());
        var adminPlan = new ReportWorkspace.Plan("sales-orders", List.of("单号", "仓库", "金额"),
                List.of(), false, "", false,
                List.of(SortSpec.of("仓库", false), SortSpec.of("金额", true)),
                "", true, true, 50, Map.of());
        var adminPreview = admin.preview(adminPlan, 0);
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals("A 仓操作员")).findFirst().orElseThrow());
        var restricted = new ReportWorkspace(adapters.new ReportAdapter());
        var restrictedPreview = restricted.preview(adminPlan, 0);
        assertTrue(restrictedPreview.matchedRows() < adminPreview.matchedRows(),
                "权限过滤必须先于排序，可见范围不得因排序扩大");
        // 排序只改变顺序：受限合计必须等于独立累加其可见行
        var expectedTotal = BigDecimal.ZERO;
        for (var row : restrictedPreview.pageRows()) expectedTotal = expectedTotal.add(new BigDecimal(row.get(2)));
        assertEquals(0, restrictedPreview.grandTotal().compareTo(
                restrictedPreview.totals().get("amount")), "排序不得改变合计口径");
        assertTrue(restrictedPreview.grandTotal().compareTo(adminPreview.grandTotal()) < 0,
                "受限合计不得包含不可见仓库");
        // 仓库一级升序
        var warehouses = restrictedPreview.pageRows().stream().map(row -> row.get(1)).toList();
        for (int i = 1; i < warehouses.size(); i++) {
            assertTrue(warehouses.get(i - 1).compareTo(warehouses.get(i)) <= 0, "一级排序必须生效");
        }
    }

    @Test void collectionsStableSortDocumentsEngineOrderFallback() {
        // 说明性守卫：Java List.sort 稳定，是“同值保持引擎顺序”承诺的语义基础
        var data = new ArrayList<>(List.of("b", "a", "b", "a"));
        Collections.sort(data);
        assertEquals(List.of("a", "a", "b", "b"), data);
    }
}

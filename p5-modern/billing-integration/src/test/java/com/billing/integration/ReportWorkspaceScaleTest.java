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
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/**
 * V4.0 报表正确性 P0：超过 200 条时筛选/聚合/分组/分页必须完整一致。
 * 预期值由测试独立累加原始行得到，不复用 ReportWorkspace 的聚合实现。
 */
class ReportWorkspaceScaleTest {
    private static final List<String> OPS = List.of("包含", "等于", "不等于", "大于", "大于等于", "小于", "小于等于");

    private static ReportDefinition definition() {
        return new ReportDefinition("scale-report", "规模报表", "test", false, false, true,
                List.of(new FieldMeta("id", "编号", "TEXT", OPS, false, Aggregation.NONE),
                        new FieldMeta("party", "往来单位", "TEXT", OPS, false, Aggregation.NONE),
                        new FieldMeta("warehouse", "仓库", "TEXT", OPS, false, Aggregation.NONE),
                        new FieldMeta("date", "日期", "DATE", OPS, false, Aggregation.NONE),
                        new FieldMeta("amount", "金额", "MONEY", OPS, false, Aggregation.SUM),
                        new FieldMeta("qty", "数量", "INT", OPS, false, Aggregation.SUM),
                        new FieldMeta("price", "单价", "MONEY", OPS, false, Aggregation.NONE),
                        new FieldMeta("ratio", "占比", "DECIMAL", OPS, false, Aggregation.NONE)),
                List.of("warehouse", "party"), List.of("id", "amount", "qty"),
                "显式聚合", ReportAvailability.AVAILABLE);
    }

    /** 行数据：金额含正数、负数、零与小数；数量含零；单价/占比不可加总。 */
    private static List<List<String>> rows(int count) {
        var rows = new ArrayList<List<String>>(count);
        for (int i = 0; i < count; i++) {
            int amountCents = (i % 7 - 3) * 1000 + (i % 5) * 25;
            int qty = i % 4 == 0 ? 0 : (i % 11) - 5;
            rows.add(List.of("ID-" + i, "客户" + (i % 6), "仓库" + (i % 3),
                    "2026-09-" + String.format("%02d", (i % 28) + 1),
                    BigDecimal.valueOf(amountCents, 2).toPlainString(),
                    String.valueOf(qty),
                    BigDecimal.valueOf(1000 + i, 2).toPlainString(),
                    BigDecimal.valueOf(i % 9, 2).toPlainString()));
        }
        return rows;
    }

    private static final class FakeAdapter implements ReportReadPort {
        private final List<List<String>> data;
        private final boolean shortPages;
        private final boolean wrongColumns;
        private boolean exportAllowed = true;
        private int exportCalls;

        FakeAdapter(List<List<String>> data, boolean shortPages, boolean wrongColumns) {
            this.data = data;
            this.shortPages = shortPages;
            this.wrongColumns = wrongColumns;
        }

        @Override public List<ReportDefinition> definitions() { return List.of(definition()); }

        @Override public ReportResult run(String reportId, BusinessQuery query) {
            var page = query.page();
            int from = Math.min(page.page() * page.size(), data.size());
            int to = Math.min(from + page.size(), data.size());
            var selected = shortPages && page.page() > 0 ? List.<List<String>>of()
                    : data.subList(from, to);
            var columns = wrongColumns ? List.of("错误列") : definition().fields().stream()
                    .map(FieldMeta::label).toList();
            return new ReportResult(reportId, columns, selected, data.size(), false, "AVAILABLE");
        }

        @Override public String export(String reportId, BusinessQuery query) {
            exportCalls++;
            if (!exportAllowed) {
                throw new com.billing.integration.contract.Contracts.AccessDeniedException(
                        com.billing.integration.contract.Contracts.ErrorCode.EXPORT_DENIED,
                        "无导出权限。");
            }
            return "probe";
        }
    }

    private static final class Fixture {
        final ReportWorkspace workspace;
        Fixture(int count, boolean shortPages, boolean wrongColumns) {
            this.workspace = new ReportWorkspace(new FakeAdapter(rows(count), shortPages, wrongColumns));
        }
    }

    private static ReportWorkspace.Plan plan(List<String> fields, String sort, String group, int pageSize) {
        return new ReportWorkspace.Plan("scale-report", fields, List.of(), false, sort, false,
                group, true, true, pageSize);
    }

    @ParameterizedTest(name = "{0} 行")
    @ValueSource(ints = {0, 1, 199, 200, 201, 500, 1000, 1200})
    void fullDatasetIsAggregatedBeyondTwoHundredRows(int count) {
        var workspace = new Fixture(count, false, false).workspace;
        var preview = workspace.preview(plan(List.of("编号", "金额", "数量", "单价", "占比"), "", "", 50), 0);

        assertEquals(count, preview.matchedRows(), "全量行数不得被 200 截断");
        assertEquals(Math.max(1, (count + 49) / 50), preview.pages());
        var expectedAmount = BigDecimal.ZERO;
        var expectedQty = BigDecimal.ZERO;
        for (var row : rows(count)) {
            expectedAmount = expectedAmount.add(new BigDecimal(row.get(4)));
            expectedQty = expectedQty.add(new BigDecimal(row.get(5)));
        }
        assertEquals(0, expectedAmount.setScale(2).compareTo(preview.totals().get("amount")),
                "金额合计必须覆盖完整授权数据");
        assertEquals(0, expectedQty.compareTo(preview.totals().get("qty")), "数量合计必须覆盖完整数据");
        assertEquals(0, preview.grandTotal().compareTo(expectedAmount.setScale(2)), "主合计必须与金额一致");
        assertFalse(preview.totals().containsKey("price"), "单价不可加总");
        assertFalse(preview.totals().containsKey("ratio"), "占比不可加总");
        assertTrue(preview.pageRows().size() <= 50);
        if (count > 50) assertEquals(50, preview.pageRows().size());
    }

    @Test
    void conditionsFilterBeforeAggregationAcrossAllRows() {
        int count = 1000;
        var workspace = new Fixture(count, false, false).workspace;
        var filtered = new ReportWorkspace.Plan("scale-report", List.of("编号", "金额"),
                List.of(new ReportWorkspace.Condition("金额", "大于", "0")), false, "", false, "",
                true, true, 100);
        var preview = workspace.preview(filtered, 0);
        var expectedCount = 0;
        var expectedSum = BigDecimal.ZERO;
        for (var row : rows(count)) {
            var amount = new BigDecimal(row.get(4));
            if (amount.compareTo(BigDecimal.ZERO) > 0) {
                expectedCount++;
                expectedSum = expectedSum.add(amount);
            }
        }
        assertEquals(expectedCount, preview.matchedRows());
        assertEquals(0, expectedSum.setScale(2).compareTo(preview.totals().get("amount")));
    }

    @Test
    void groupingSubtotalsUseDeclaredAggregationAndReconcile() {
        int count = 500;
        var workspace = new Fixture(count, false, false).workspace;
        var preview = workspace.preview(plan(List.of("仓库", "金额", "数量", "占比"), "", "仓库", 50), 0);
        var amount = BigDecimal.ZERO;
        var qty = BigDecimal.ZERO;
        for (var group : preview.groups()) {
            amount = amount.add(group.subtotals().get("amount"));
            qty = qty.add(group.subtotals().get("qty"));
            assertFalse(group.subtotals().containsKey("ratio"));
            assertTrue(group.rows().size() > 0);
        }
        assertEquals(0, amount.compareTo(preview.totals().get("amount")), "分组小计之和必须等于全表合计");
        assertEquals(0, qty.compareTo(preview.totals().get("qty")));
        assertEquals(3, preview.groups().size());
    }

    @Test
    void numericSortingAndPagingAreStableWithoutDuplicates() {
        int count = 500;
        var workspace = new Fixture(count, false, false).workspace;
        var ascending = workspace.preview(plan(List.of("编号", "金额"), "金额", "", 50), 0);
        var amounts = ascending.pageRows().stream().map(row -> new BigDecimal(row.get(1))).toList();
        for (int i = 1; i < amounts.size(); i++) {
            assertTrue(amounts.get(i - 1).compareTo(amounts.get(i)) <= 0, "金额升序必须按数值而非字符串");
        }
        var ids = new ArrayList<String>();
        for (int page = 0; page < ascending.pages(); page++) {
            workspace.preview(plan(List.of("编号", "金额"), "金额", "", 50), page)
                    .pageRows().forEach(row -> ids.add(row.get(0)));
        }
        assertEquals(count, ids.size(), "跨页不得漏记");
        assertEquals(count, ids.stream().distinct().count(), "跨页不得重复");
        var descending = workspace.preview(new ReportWorkspace.Plan("scale-report", List.of("编号", "金额"),
                List.of(), false, "金额", true, "", true, true, 50), 0);
        assertTrue(descending.pageRows().getFirst().get(1).compareTo(
                ascending.pageRows().getFirst().get(1)) >= 0);
    }

    @Test
    void columnOrderDoesNotChangeBusinessTotals() {
        var workspace = new Fixture(300, false, false).workspace;
        var first = workspace.preview(plan(List.of("占比", "金额", "数量"), "", "", 50), 0);
        var second = workspace.preview(plan(List.of("数量", "金额", "占比"), "", "", 50), 0);
        assertEquals(first.totals(), second.totals(), "列顺序不得改变聚合结果");
        assertEquals(List.of("占比", "金额", "数量"), first.columns());
        assertEquals(List.of("数量", "金额", "占比"), second.columns());
    }

    @Test
    void incompleteAdapterPagingFailsClosed() {
        var workspace = new Fixture(201, true, false).workspace;
        assertThrows(IllegalStateException.class,
                () -> workspace.preview(plan(List.of("编号", "金额"), "", "", 50), 0),
                "分页不完整必须失败，不得静默返回部分数据");
    }

    @Test
    void columnContractMismatchFailsClosed() {
        var workspace = new Fixture(10, false, true).workspace;
        assertThrows(IllegalStateException.class,
                () -> workspace.preview(plan(List.of("编号", "金额"), "", "", 50), 0));
    }

    @Test
    void zeroAndNegativeAmountsAreSummedExactly() {
        var workspace = new Fixture(10, false, false).workspace;
        var preview = workspace.preview(plan(List.of("编号", "金额"), "", "", 50), 0);
        var expected = rows(10).stream().map(row -> new BigDecimal(row.get(4)))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        assertEquals(0, expected.compareTo(preview.totals().get("amount")));
    }

    @Test
    void exportUsesSameFilteredFullResultSetAsPreview() {
        int count = 500;
        var workspace = new Fixture(count, false, false).workspace;
        var filtered = new ReportWorkspace.Plan("scale-report", List.of("编号", "金额"),
                List.of(new ReportWorkspace.Condition("金额", "大于", "0")), false, "", false, "",
                true, true, 50);
        var preview = workspace.preview(filtered, 0);
        var csv = workspace.exportCsv(filtered);
        var lines = csv.lines().toList();
        assertEquals("编号,金额", lines.getFirst());
        assertEquals(preview.matchedRows() + 1, lines.size(), "导出必须与预览使用同一完整筛选结果");
        assertTrue(lines.stream().skip(1).allMatch(line ->
                new BigDecimal(line.split(",")[1]).compareTo(BigDecimal.ZERO) > 0));
    }

    @Test
    void exportIsDeniedWithoutExportPermission() {
        int count = 10;
        var adapter = new FakeAdapter(rows(count), false, false);
        adapter.exportAllowed = false;
        var workspace = new ReportWorkspace(adapter);
        var error = assertThrows(com.billing.integration.contract.Contracts.AccessDeniedException.class,
                () -> workspace.exportCsv(plan(List.of("编号", "金额"), "", "", 50)));
        assertEquals(com.billing.integration.contract.Contracts.ErrorCode.EXPORT_DENIED, error.code());
        assertEquals(1, adapter.exportCalls, "无权限时不得继续读取数据");
    }

    @Test
    void equalSortValuesPreserveEngineOrderAcrossPages() {
        var data = new ArrayList<List<String>>();
        for (int i = 0; i < 201; i++) {
            data.add(List.of("ID-" + i, "客户", "仓库0", "2026-09-01", "10.00", "1", "1.00", "0.10"));
        }
        var workspace = new ReportWorkspace(new FakeAdapter(data, false, false));
        var ids = new ArrayList<String>();
        for (int page = 0; page < 5; page++) {
            workspace.preview(plan(List.of("编号", "金额"), "金额", "", 50), page)
                    .pageRows().forEach(row -> ids.add(row.get(0)));
        }
        assertEquals(201, ids.size());
        for (int i = 0; i < ids.size(); i++) {
            assertEquals("ID-" + i, ids.get(i), "相等排序值必须保持引擎返回顺序，跨页不得乱序或重复");
        }
    }
}

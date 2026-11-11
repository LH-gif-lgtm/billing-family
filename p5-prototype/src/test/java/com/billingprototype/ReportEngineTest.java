package com.billingprototype;

import static com.billingprototype.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** R9 主线 B：报表数据集与查询引擎离线验收。全部内存合成数据。 */
class ReportEngineTest {
    private final SyntheticSessionProvider session = new SyntheticSessionProvider();
    private final SyntheticBusinessRepository repo = open(Role.ADMIN);

    private SyntheticBusinessRepository open(Role role) {
        session.switchTo(role);
        return new SyntheticBusinessRepository(new SyntheticDataProvider(), new SyntheticPermissionProvider(), session);
    }

    private ReportPlan plan(String dataset, List<String> fields) {
        return new ReportPlan(dataset, fields, List.of(), false, "", false, "", true, true, Map.of());
    }

    @Test void inventoryBalanceMatchesVisibleStock() {
        var result = ReportEngine.run(repo, plan("inventory-balance",
                List.of("sku", "warehouse", "available", "physical", "unitCost", "costValue")));
        assertEquals(repo.stock().size(), result.matched());
        var expected = repo.stock().getFirst();
        var row = result.rows().getFirst();
        assertEquals(expected.sku(), row.get("sku"));
        assertEquals(expected.physical(), row.get("physical"));
        assertNotNull(row.get("unitCost"));
        assertEquals(0, new BigDecimal(String.valueOf(row.get("costValue")))
                .compareTo(expected.unitCost().multiply(BigDecimal.valueOf(expected.physical()))));
    }

    @Test void flowDatasetDerivesInOutAndClosing() {
        var result = ReportEngine.run(repo, plan("inventory-flow", List.of("sku", "warehouse", "inQty", "outQty", "net", "closing")));
        assertEquals(repo.stock().size(), result.matched());
        for (var row : result.rows()) {
            int in = (int) row.get("inQty");
            int out = (int) row.get("outQty");
            assertEquals(in - out, (int) row.get("net"));
            int closing = (int) row.get("closing");
            var stock = repo.stock().stream().filter(s -> s.sku().equals(row.get("sku"))
                    && s.warehouse().title.equals(row.get("warehouse"))).findFirst().orElseThrow();
            assertEquals(stock.physical(), closing);
        }
    }

    @Test void valuationIsDeniedWithoutCostPermission() {
        var noCost = open(Role.NO_COST);
        assertTrue(ReportDatasets.visible(noCost).stream().noneMatch(d -> d.id().equals("inventory-valuation")));
        assertThrows(SecurityException.class, () -> ReportEngine.run(noCost, plan("inventory-valuation",
                List.of("sku", "costValue"))));
        var balance = ReportEngine.run(noCost, plan("inventory-balance",
                List.of("sku", "available", "unitCost", "costValue")));
        assertTrue(balance.fields().stream().noneMatch(f -> f.key().equals("unitCost")));
        assertTrue(balance.fields().stream().noneMatch(f -> f.key().equals("costValue")));
        assertThrows(SecurityException.class, () -> ReportEngine.run(open(Role.A),
                plan("funds-flows", List.of("id"))));
    }

    @Test void warehouseRolesOnlySeeTheirWarehouse() {
        var warehouseA = open(Role.A);
        var result = ReportEngine.run(warehouseA, plan("inventory-balance", List.of("sku", "warehouse")));
        assertFalse(result.rows().isEmpty());
        assertTrue(result.rows().stream().allMatch(row -> row.get("warehouse").equals(Warehouse.A.title)));
        assertEquals(warehouseA.stock().size(), result.matched());
    }

    @Test void writeoffAndAgingUseRealOpenItemData() {
        var writeoff = ReportEngine.run(repo, plan("funds-writeoff",
                List.of("id", "original", "settled", "remaining", "progress")));
        for (var row : writeoff.rows()) {
            BigDecimal original = (BigDecimal) row.get("original");
            BigDecimal settled = (BigDecimal) row.get("settled");
            BigDecimal remaining = (BigDecimal) row.get("remaining");
            assertEquals(0, settled.add(remaining).compareTo(original));
        }
        var aging = ReportEngine.run(repo, plan("party-aging", List.of("id", "ageDays", "bucket")));
        var ar106 = aging.rows().stream().filter(row -> row.get("id").equals("DEMO-AR-106")).findFirst().orElseThrow();
        assertEquals(46, ar106.get("ageDays"));
        assertEquals("31-60 天", ar106.get("bucket"));
        assertTrue(aging.rows().stream().allMatch(row -> List.of("0-30 天", "31-60 天", "61-90 天", "90 天以上")
                .contains(row.get("bucket"))));
    }

    @Test void multiConditionFiltersAndOr() {
        var both = new ReportPlan("sales-orders", List.of("id", "status", "amount"),
                List.of(new ReportCondition("status", "等于", "已完成"),
                        new ReportCondition("amount", "大于", "1000")), false, "", false, "", false, false, Map.of());
        var result = ReportEngine.run(repo, both);
        for (var row : result.rows()) {
            assertEquals("已完成", row.get("status"));
            assertTrue(((BigDecimal) row.get("amount")).compareTo(BigDecimal.valueOf(1000)) > 0);
        }
        var either = new ReportPlan("sales-orders", List.of("id", "status", "amount"),
                List.of(new ReportCondition("status", "等于", "已完成"),
                        new ReportCondition("status", "等于", "待审核")), true, "", false, "", false, false, Map.of());
        var union = ReportEngine.run(repo, either);
        assertTrue(union.rows().stream().allMatch(row -> List.of("已完成", "待审核").contains(row.get("status"))));
        assertTrue(union.matched() >= result.matched());
        var contains = new ReportPlan("sales-orders", List.of("id"),
                List.of(new ReportCondition("id", "包含", "SO-1")), false, "", false, "", false, false, Map.of());
        assertTrue(ReportEngine.run(repo, contains).rows().stream()
                .allMatch(row -> String.valueOf(row.get("id")).contains("SO-1")));
    }

    @Test void sortingGroupingSubtotalsAndTotalsAreConsistent() {
        var grouped = new ReportPlan("sales-orders", List.of("id", "party", "warehouse", "amount"),
                List.of(), false, "amount", true, "warehouse", true, true, Map.of());
        var result = ReportEngine.run(repo, grouped);
        assertTrue(result.matched() > 0);
        for (int i = 1; i < result.rows().size(); i++) {
            BigDecimal previous = (BigDecimal) result.rows().get(i - 1).get("amount");
            BigDecimal current = (BigDecimal) result.rows().get(i).get("amount");
            assertTrue(previous.compareTo(current) >= 0);
        }
        BigDecimal sum = result.rows().stream().map(row -> (BigDecimal) row.get("amount"))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, sum.compareTo(result.totals().get("amount")));
        for (var group : result.groups()) {
            BigDecimal groupSum = group.rows().stream().map(row -> (BigDecimal) row.get("amount"))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(0, groupSum.compareTo(group.subtotals().get("amount")));
        }
        var display = result.displayRows(true, true);
        assertTrue(display.getLast().summary());
        assertTrue(display.getLast().values().getFirst().startsWith("合计 · "));
        assertTrue(display.stream().filter(ReportEngine.DisplayRow::summary).count() > 1);
    }

    @Test void savedPlanAndExportPermissions() {
        assertTrue(repo.exportable());
        var readOnly = open(Role.READ_ONLY);
        assertFalse(readOnly.exportable());
        assertThrows(SecurityException.class, () -> readOnly.saveReport("只读方案",
                plan("sales-orders", List.of("id"))));
        session.switchTo(Role.ADMIN);
        var saved = repo.saveReport("月度销售", plan("sales-orders", List.of("id", "amount")));
        assertEquals("月度销售", saved.name());
        assertEquals(1, repo.reports().size());
        var renamed = repo.renameReport(saved.id(), "月度销售 · 修订");
        assertEquals("月度销售 · 修订", renamed.name());
        session.switchTo(Role.A);
        assertTrue(repo.exportable());
        assertTrue(repo.writable(Center.REPORTS));
        var warehouseSaved = repo.saveReport("仓管方案", plan("inventory-balance", List.of("sku")));
        assertEquals(2, repo.reports().size());
        session.switchTo(Role.READ_ONLY);
        assertFalse(repo.exportable());
        assertThrows(SecurityException.class, () -> repo.saveReport("只读方案",
                plan("sales-orders", List.of("id"))));
        session.switchTo(Role.ADMIN);
        repo.deleteReport(saved.id());
        repo.deleteReport(warehouseSaved.id());
        assertTrue(repo.reports().isEmpty());
    }

    @Test void tenThousandRowsQueryGroupAndPageWithinBounds() {
        var fields = List.of(new ReportDatasets.Field("id", "单号", ReportDatasets.Type.TEXT, 130),
                new ReportDatasets.Field("warehouse", "仓库", ReportDatasets.Type.TEXT, 120),
                new ReportDatasets.Field("amount", "金额", ReportDatasets.Type.MONEY, 110));
        var rows = new ArrayList<LinkedHashMap<String, Object>>();
        for (int i = 0; i < 10_000; i++) {
            var row = new LinkedHashMap<String, Object>();
            row.put("id", "VOL-SO-" + String.format("%05d", i));
            row.put("warehouse", i % 2 == 0 ? "A 仓" : "B 仓");
            row.put("amount", BigDecimal.valueOf(100 + i % 900));
            rows.add(row);
        }
        var plan = new ReportPlan("sales-orders", List.of("id", "warehouse", "amount"),
                List.of(new ReportCondition("amount", "大于", "250")), false, "amount", true, "warehouse", true, true, Map.of());
        long start = System.nanoTime();
        var result = ReportEngine.run(fields, rows, plan);
        var display = result.displayRows(true, true);
        int pages = 0;
        for (int page = 0; page * 20 < display.size(); page++) {
            int from = Math.min(page * 20, display.size());
            int to = Math.min(from + 20, display.size());
            assertEquals(to - from, display.subList(from, to).size());
            pages++;
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        System.out.println("PERF report-10k " + ms + " ms · matched=" + result.matched()
                + " display=" + display.size() + " pages=" + pages);
        assertTrue(result.matched() > 8_000);
        assertTrue(ms < 2_000, "万级报表查询超过 2 秒：" + ms);
    }
}

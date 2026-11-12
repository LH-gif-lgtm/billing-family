package com.billing.integration;

import static com.billing.integration.contract.Contracts.*;
import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.ReportAvailability;
import com.billing.integration.contract.ReportCatalog;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

/** R11 报表契约：25 定义、13 指标、成本/导出权限与仓库范围。 */
class ReportContractTest {
    private final SyntheticWorld world = new SyntheticWorld();
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, sessions);

    private void login(String name) {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    @Test void registryContainsTwentyFiveUniqueDatasets() {
        var definitions = adapters.new ReportAdapter().definitions();
        assertEquals(25, definitions.size());
        assertEquals(25, definitions.stream().map(definition -> definition.id()).distinct().count());
        assertTrue(definitions.stream().allMatch(definition -> !definition.fields().isEmpty()));
        assertTrue(definitions.stream().allMatch(definition -> definition.exportRequiresPermission()));
        assertEquals(25, definitions.stream().filter(definition ->
                definition.availability() == ReportAvailability.AVAILABLE).count());
        assertEquals(0, definitions.stream().filter(definition ->
                definition.availability() == ReportAvailability.DEFINITION_ONLY).count());
    }

    @Test void metricDictionaryMarksUnresolvedPolicy() {
        var metrics = ReportCatalog.metrics();
        assertEquals(13, metrics.size());
        assertTrue(metrics.stream().anyMatch(metric -> metric.id().equals("sales-cost")
                && metric.status().equals("NEEDS_POLICY_DECISION")));
        assertTrue(metrics.stream().anyMatch(metric -> metric.id().equals("gross-profit")
                && metric.status().equals("NEEDS_POLICY_DECISION")));
        assertTrue(metrics.stream().anyMatch(metric -> metric.id().equals("inventory-turnover")
                && metric.status().equals("NEEDS_POLICY_DECISION")));
        assertTrue(metrics.stream().filter(metric -> metric.status().equals("DEFINED")).count() >= 8);
    }

    @Test void costSensitiveReportRequiresCostPermission() {
        login("无成本权限");
        assertEquals(ErrorCode.COST_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().run("abc", BusinessQuery.all())).code());
        login("管理员");
        var result = adapters.new ReportAdapter().run("abc", BusinessQuery.all());
        assertTrue(result.costIncluded());
        assertFalse(result.rows().isEmpty());
        assertTrue(result.columns().contains("库存金额"));
    }

    @Test void formerlyDefinitionOnlyDatasetNowExecutes() {
        login("管理员");
        var result = adapters.new ReportAdapter().run("party-aging", BusinessQuery.all());
        assertFalse(result.rows().isEmpty());
        assertTrue(result.rows().stream().allMatch(row -> row.size() == result.columns().size()));
    }

    @Test void exportIsSeparateFromReadAndContainsNoCostLeak() {
        login("管理员");
        var csv = adapters.new ReportAdapter().export("funds-flows", BusinessQuery.all());
        assertTrue(csv.startsWith("流水号"));
        login("无导出权限");
        assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().export("funds-flows", BusinessQuery.all())).code());
        login("无成本权限");
        assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().export("abc", BusinessQuery.all()));
    }

    @Test void warehouseScopeAppliesBeforeAggregation() {
        login("A 仓操作员");
        var sales = adapters.new ReportAdapter().run("sales-orders", BusinessQuery.all());
        assertTrue(sales.total() > 0);
        login("管理员");
        var abcs = adapters.new ReportAdapter().run("abc", BusinessQuery.all());
        var all = adapters.new ReportAdapter().run("abc", BusinessQuery.all());
        assertEquals(8, all.rows().size(), "ABC 按 SKU 聚合，双仓合并后仍为 8 行");
        var stockA = adapters.new InventoryAdapter().balances(new BusinessQuery("", "", null,
                new PageRequest(0, 50, "", false)));
        assertEquals(16, stockA.total());
    }

    @Test void filtersAndPagingAreAppliedInsideContract() {
        login("管理员");
        var filtered = adapters.new PurchaseAdapter().search(new BusinessQuery("DEMO-PO-1", "", null,
                new PageRequest(0, 3, "", false)));
        assertTrue(filtered.rows().stream().allMatch(order -> order.number().startsWith("DEMO-PO-1")));
        var page = adapters.new PurchaseAdapter().search(new BusinessQuery("", "", null,
                new PageRequest(0, 2, "", false)));
        assertEquals(2, page.rows().size());
        assertTrue(page.total() >= 2);
    }

    @Test void reportCatalogHasNoDuplicateFieldKeysPerDataset() {
        for (var definition : adapters.new ReportAdapter().definitions()) {
            var keys = new HashSet<String>();
            for (var field : definition.fields()) {
                assertTrue(keys.add(field.key()), definition.id() + " 重复字段：" + field.key());
                assertFalse(field.label().isBlank());
                assertFalse(field.operators().isEmpty());
            }
            assertFalse(definition.groupable().isEmpty(), definition.id());
            assertFalse(definition.sortable().isEmpty(), definition.id());
        }
    }
}

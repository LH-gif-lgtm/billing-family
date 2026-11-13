package com.billing.integration;

import static com.billing.integration.contract.Contracts.*;
import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.contract.Contracts.ReportDefinition;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import org.junit.jupiter.api.Test;

/** R12-01：25 个数据集全部可执行、行宽一致、分页/权限/仓库范围有效。 */
class AllDatasetsTest {
    private final SyntheticWorld world = new SyntheticWorld();
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, sessions);

    private void login(String name) {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    @Test void everyDatasetExecutesWithRealRowsAndAlignedColumns() {
        login("管理员");
        var definitions = adapters.new ReportAdapter().definitions();
        assertEquals(25, definitions.size());
        for (ReportDefinition definition : definitions) {
            var result = adapters.new ReportAdapter().run(definition.id(),
                    new BusinessQuery("", "", null, PageRequest.first(200)));
            assertEquals("AVAILABLE", result.availability(), definition.id());
            assertEquals(definition.fields().size(), result.columns().size(), definition.id());
            assertFalse(result.rows().isEmpty(), definition.id() + " 不应为空壳");
            for (var row : result.rows()) {
                assertEquals(result.columns().size(), row.size(), definition.id() + " 行宽不一致");
            }
            assertEquals(result.rows().size(), result.total(), definition.id() + " 未分页时 total 应等于行数");
        }
    }

    @Test void pagingKeepsAuthorizedTotal() {
        login("管理员");
        var all = adapters.new ReportAdapter().run("inventory-ledger",
                new BusinessQuery("", "", null, PageRequest.first(200)));
        assertTrue(all.total() > 2);
        var page = adapters.new ReportAdapter().run("inventory-ledger",
                new BusinessQuery("", "", null, new PageRequest(0, 2, "", false)));
        assertEquals(all.total(), page.total());
        assertEquals(2, page.rows().size());
    }

    @Test void warehouseRoleOnlySeesOwnWarehouseInEveryInventoryDataset() {
        login("A 仓操作员");
        for (String id : java.util.List.of("inventory-flow", "inventory-ledger", "inventory-turnover",
                "inventory-anomaly", "safety-stock")) {
            var result = adapters.new ReportAdapter().run(id, BusinessQuery.all());
            assertFalse(result.rows().isEmpty(), id);
            for (var row : result.rows()) {
                assertTrue(row.stream().anyMatch(value -> value.contains("A · 星港主仓")), id + " 泄露他仓：" + row);
                assertTrue(row.stream().noneMatch(value -> value.contains("B · 云桥分仓")), id + " 泄露他仓：" + row);
            }
        }
        assertThrows(AccessDeniedException.class, () -> adapters.new ReportAdapter().run("inventory-balance",
                BusinessQuery.all()));
    }

    @Test void costAndExportRemainSeparateGates() {
        login("无成本权限");
        for (String id : java.util.List.of("inventory-balance", "inventory-valuation", "inventory-capital",
                "abc", "funds-accounts", "party-ar", "funds-writeoff")) {
            assertEquals(ErrorCode.COST_DENIED, assertThrows(AccessDeniedException.class,
                    () -> adapters.new ReportAdapter().run(id, BusinessQuery.all())).code(), id);
        }
        login("无导出权限");
        assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().export("sales-orders", BusinessQuery.all())).code());
    }

    @Test void everyDatasetExportsWithExportPermissionAndDeniesWithoutIt() {
        login("管理员");
        var definitions = adapters.new ReportAdapter().definitions();
        for (ReportDefinition definition : definitions) {
            var csv = adapters.new ReportAdapter().export(definition.id(),
                    new BusinessQuery("", "", null, PageRequest.first(200)));
            assertFalse(csv.isBlank(), definition.id());
            assertTrue(csv.startsWith(definition.fields().getFirst().label()), definition.id() + " CSV 表头");
        }
        login("无导出权限");
        for (ReportDefinition definition : definitions) {
            assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                    () -> adapters.new ReportAdapter().export(definition.id(),
                            new BusinessQuery("", "", null, PageRequest.first(20)))).code(), definition.id());
        }
    }

    @Test void derivedValuesMatchUnderlyingBusinessState() {
        login("管理员");
        var flows = adapters.new ReportAdapter().run("inventory-flow", BusinessQuery.all());
        var ledger = adapters.new ReportAdapter().run("inventory-ledger", BusinessQuery.all());
        assertTrue(flows.total() > 0);
        assertTrue(ledger.total() > 0);
        var writeoff = adapters.new ReportAdapter().run("funds-writeoff", BusinessQuery.all());
        for (var row : writeoff.rows()) {
            var original = new java.math.BigDecimal(row.get(3));
            var settled = new java.math.BigDecimal(row.get(4));
            var remaining = new java.math.BigDecimal(row.get(5));
            assertEquals(0, settled.add(remaining).compareTo(original), "核销恒等式");
        }
        var accounts = adapters.new ReportAdapter().run("funds-accounts", BusinessQuery.all());
        assertEquals(1, accounts.rows().size());
        assertEquals(4, accounts.rows().getFirst().size());
    }
}

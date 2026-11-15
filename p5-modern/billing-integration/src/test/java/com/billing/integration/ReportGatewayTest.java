package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts;
import com.billing.integration.contract.ReportCatalog;
import com.billing.integration.report.ReportGateway;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import org.junit.jupiter.api.Test;

/** R14 报表网关：默认拒绝、25 映射、合成执行、COST/EXPORT/撤权。 */
class ReportGatewayTest {
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(new SyntheticWorld(), sessions);

    private void login(String name) {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    @Test void unconfiguredFormalGatewayDeniesEverythingWithoutFallback() {
        var gateway = ReportGateway.formalUnconfigured();
        assertEquals(ReportGateway.Mode.FORMAL_UNCONFIGURED, gateway.mode());
        assertThrows(Contracts.AccessDeniedException.class, gateway::requireAvailable);
        assertEquals(Contracts.ErrorCode.NOT_SUPPORTED, assertThrows(Contracts.AccessDeniedException.class,
                () -> gateway.run("sales-orders", Contracts.BusinessQuery.all())).code());
        assertThrows(Contracts.AccessDeniedException.class,
                () -> gateway.export("sales-orders", Contracts.BusinessQuery.all()));
    }

    /** D5：FORMAL_UNCONFIGURED 下 25 个数据集逐一 run/export 全部失败关闭，无任何旁路。 */
    @Test void unconfiguredGatewayDeniesAllTwentyFiveDatasetsIndividually() {
        var gateway = ReportGateway.formalUnconfigured();
        for (var plan : gateway.plans()) {
            assertEquals(Contracts.ErrorCode.NOT_SUPPORTED,
                    assertThrows(Contracts.AccessDeniedException.class,
                            () -> gateway.run(plan.reportId(), Contracts.BusinessQuery.all())).code(),
                    "run 应失败关闭：" + plan.reportId());
            assertEquals(Contracts.ErrorCode.NOT_SUPPORTED,
                    assertThrows(Contracts.AccessDeniedException.class,
                            () -> gateway.export(plan.reportId(), Contracts.BusinessQuery.all())).code(),
                    "export 应失败关闭：" + plan.reportId());
        }
        // 查询计划元数据不得改变网关状态或开启任何可用性。
        assertThrows(Contracts.AccessDeniedException.class, gateway::requireAvailable);
    }

    @Test void allTwentyFiveDatasetsHaveFormalSourceMapping() {
        var gateway = ReportGateway.synthetic(sessions, adapters);
        assertEquals(25, gateway.plans().size());
        assertEquals(25, gateway.plans().stream().map(ReportGateway.DatasetPlan::reportId).distinct().count());
        // D-08..D-11 政策已获批并有正式实现；正式适配仍待 Gate 0，状态如实反映。
        assertEquals(ReportGateway.FormalSource.POLICY_APPROVED,
                gateway.plan("inventory-turnover").source());
        assertEquals(ReportGateway.FormalSource.COST_LEDGER, gateway.plan("abc").source());
        assertEquals("POLICY_APPROVED_FORMAL_ADAPTER_REQUIRED",
                gateway.plan("party-aging").status());
        assertTrue(gateway.plan("sales-orders").status().contains("FORMAL_ADAPTER_REQUIRED"));
    }

    @Test void gatewayPlansExactlyMatchCatalog() {
        var gateway = ReportGateway.synthetic(sessions, adapters);
        var catalog = ReportCatalog.definitions().stream().map(definition -> definition.id())
                .collect(java.util.stream.Collectors.toSet());
        var plans = gateway.plans().stream().map(ReportGateway.DatasetPlan::reportId)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(catalog, plans, "报表目录与正式来源映射必须一一对应");
        assertEquals(25, catalog.size());
        for (String id : catalog) {
            assertEquals(ReportCatalog.definitions().stream()
                            .filter(definition -> definition.id().equals(id)).findFirst().orElseThrow()
                            .costSensitive(),
                    gateway.requiresCost(id), id);
        }
    }

    @Test void syntheticGatewayRunsWithAuthorizedSessionAndRevocation() {
        var gateway = ReportGateway.synthetic(sessions, adapters);
        assertEquals(Contracts.ErrorCode.NO_SESSION, assertThrows(Contracts.AccessDeniedException.class,
                () -> gateway.run("sales-orders", Contracts.BusinessQuery.all())).code());
        login("管理员");
        var result = gateway.run("sales-orders", Contracts.BusinessQuery.all());
        assertFalse(result.rows().isEmpty());
        sessions.revokeModule(Contracts.Module.REPORTS);
        assertEquals(Contracts.ErrorCode.MODULE_DENIED, assertThrows(Contracts.AccessDeniedException.class,
                () -> gateway.run("sales-orders", Contracts.BusinessQuery.all())).code());
    }

    @Test void costAndExportGatesStayIndependent() {
        login("无成本权限");
        var gateway = ReportGateway.synthetic(sessions, adapters);
        assertEquals(Contracts.ErrorCode.COST_DENIED, assertThrows(Contracts.AccessDeniedException.class,
                () -> gateway.run("abc", Contracts.BusinessQuery.all())).code());
        login("无导出权限");
        assertEquals(Contracts.ErrorCode.EXPORT_DENIED, assertThrows(Contracts.AccessDeniedException.class,
                () -> gateway.export("sales-orders", Contracts.BusinessQuery.all())).code());
        login("管理员");
        assertTrue(gateway.export("sales-orders", Contracts.BusinessQuery.all()).startsWith("单号"));
    }

    @Test void gatewayEnforcesCostAtBoundaryForEveryCostDataset() {
        var gateway = ReportGateway.synthetic(sessions, adapters);
        var definitions = ReportCatalog.definitions();
        var costDatasets = definitions.stream().filter(definition -> definition.costSensitive())
                .map(definition -> definition.id()).toList();
        assertTrue(costDatasets.containsAll(java.util.List.of("inventory-valuation", "inventory-capital",
                "abc", "party-aging")), "成本敏感数据集必须包含成本台账与金额类报表");
        for (String id : costDatasets) {
            assertTrue(gateway.requiresCost(id), id);
        }
        assertFalse(gateway.requiresCost("inventory-flow"), "非成本数据集不应被误伤");
        login("无成本权限");
        for (String id : costDatasets) {
            assertEquals(Contracts.ErrorCode.COST_DENIED, assertThrows(Contracts.AccessDeniedException.class,
                    () -> gateway.run(id, Contracts.BusinessQuery.all())).code(), id + " run");
            assertEquals(Contracts.ErrorCode.COST_DENIED, assertThrows(Contracts.AccessDeniedException.class,
                    () -> gateway.export(id, Contracts.BusinessQuery.all())).code(), id + " export");
        }
        login("管理员");
        for (String id : costDatasets) {
            assertFalse(gateway.run(id, Contracts.BusinessQuery.all()).rows().isEmpty(), id);
        }
    }
}

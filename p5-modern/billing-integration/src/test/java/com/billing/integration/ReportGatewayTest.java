package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts;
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

    @Test void allTwentyFiveDatasetsHaveFormalSourceMapping() {
        var gateway = ReportGateway.synthetic(sessions, adapters);
        assertEquals(25, gateway.plans().size());
        assertEquals(25, gateway.plans().stream().map(ReportGateway.DatasetPlan::reportId).distinct().count());
        assertEquals(ReportGateway.FormalSource.POLICY_PENDING,
                gateway.plan("inventory-turnover").source());
        assertEquals(ReportGateway.FormalSource.COST_LEDGER, gateway.plan("abc").source());
        assertEquals("POLICY_PENDING", gateway.plan("party-aging").status());
        assertTrue(gateway.plan("sales-orders").status().contains("FORMAL_ADAPTER_REQUIRED"));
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
        var costDatasets = gateway.plans().stream()
                .filter(plan -> plan.source() == ReportGateway.FormalSource.COST_LEDGER)
                .map(ReportGateway.DatasetPlan::reportId).toList();
        assertEquals(java.util.List.of("inventory-valuation", "inventory-capital", "abc"), costDatasets);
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

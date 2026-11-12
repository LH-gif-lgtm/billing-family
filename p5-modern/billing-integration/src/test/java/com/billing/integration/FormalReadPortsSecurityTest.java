package com.billing.integration;

import static com.billing.integration.contract.Contracts.*;
import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.bridge.FormalReadPorts;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import org.junit.jupiter.api.Test;

/** R14-04：五个正式读端口统一失败关闭与安全矩阵。 */
class FormalReadPortsSecurityTest {
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(new SyntheticWorld(), sessions);
    private final FormalReadPorts ports = FormalReadPorts.synthetic(adapters);

    private void login(String name) {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    @Test void unconfiguredPortsDenyAllFiveAccessors() {
        var closed = FormalReadPorts.unconfigured();
        assertEquals(FormalReadPorts.Mode.UNCONFIGURED, closed.mode());
        for (var action : java.util.List.<Runnable>of(
                () -> closed.purchase(), () -> closed.sales(), () -> closed.inventory(),
                () -> closed.settlement(), () -> closed.vouchers(), () -> closed.decisions())) {
            assertEquals(ErrorCode.NOT_SUPPORTED,
                    assertThrows(AccessDeniedException.class, action::run).code());
        }
    }

    @Test void allFivePortsRejectWithoutSessionAndWithForgedOperator() {
        for (var call : java.util.List.<Runnable>of(
                () -> ports.purchase().search(BusinessQuery.all()),
                () -> ports.sales().search(BusinessQuery.all()),
                () -> ports.inventory().balances(BusinessQuery.all()),
                () -> ports.settlement().account(),
                () -> ports.vouchers().search(BusinessQuery.all()),
                () -> ports.decisions().snapshot(0.95, 30))) {
            assertEquals(ErrorCode.NO_SESSION, assertThrows(AccessDeniedException.class, call::run).code());
        }
        var forged = new SessionContext(9, 0, "伪造", java.util.Set.of(Module.values()), java.util.Set.of(1L, 2L),
                true, true, false, 1);
        sessions.switchTo(forged);
        assertEquals(ErrorCode.MODULE_DENIED,
                assertThrows(AccessDeniedException.class, () -> ports.purchase().search(BusinessQuery.all())).code());
    }

    @Test void moduleWarehouseAndPaginationBoundariesApply() {
        login("无授权成员");
        assertEquals(ErrorCode.MODULE_DENIED,
                assertThrows(AccessDeniedException.class, () -> ports.inventory().balances(BusinessQuery.all())).code());
        login("A 仓操作员");
        var visible = ports.inventory().balances(new BusinessQuery("", "", null, PageRequest.first(2)));
        assertEquals(8, visible.total(), "total 必须是授权后的数量");
        assertEquals(2, visible.rows().size());
        assertTrue(visible.rows().stream().allMatch(row -> row.warehouseId() == 1));
        assertEquals(ErrorCode.WAREHOUSE_DENIED, assertThrows(AccessDeniedException.class,
                () -> ports.inventory().balances(new BusinessQuery("", "", 2L, PageRequest.first(20)))).code());
        login("管理员");
        var all = ports.inventory().balances(new BusinessQuery("", "", null, PageRequest.first(50)));
        assertEquals(16, all.total());
    }

    @Test void costAggregationAndRelatedDocumentsAreMasked() {
        login("无成本权限");
        assertTrue(ports.inventory().balances(BusinessQuery.all()).rows().stream()
                .allMatch(row -> row.unitCost() == null));
        var vouchers = ports.vouchers().search(BusinessQuery.all());
        assertTrue(vouchers.rows().stream().allMatch(voucher -> voucher.debitTotal() == null
                && voucher.creditTotal() == null && voucher.amountsMasked()));
        var snapshot = ports.decisions().snapshot(0.95, 30);
        assertTrue(snapshot.suggestions().stream().allMatch(item -> item.capital() == null));
        var detail = ports.vouchers().detail(vouchers.rows().getFirst().id());
        assertEquals("受限业务单据", detail.summary().sourceRef());
        assertTrue(detail.lines().stream().allMatch(line -> line.debit() == null));
        var csv = ports.vouchers().export(BusinessQuery.all());
        assertTrue(csv.contains("-"), "无 COST 导出不得包含金额");
    }

    @Test void revocationAndExportAreEnforcedAtDataBoundary() {
        login("管理员");
        assertFalse(ports.settlement().openItems(BusinessQuery.all()).rows().isEmpty());
        sessions.revokeModule(Module.SETTLEMENT);
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> ports.settlement().account()).code());
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> ports.vouchers().search(BusinessQuery.all())).code());
        login("无导出权限");
        assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                () -> ports.vouchers().export(BusinessQuery.all())).code());
        assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().export("sales-orders", BusinessQuery.all())).code());
    }
}

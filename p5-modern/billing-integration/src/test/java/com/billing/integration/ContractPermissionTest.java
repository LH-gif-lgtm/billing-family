package com.billing.integration;

import static com.billing.integration.contract.Contracts.*;
import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.*;
import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R11 契约与权限负向测试：默认拒绝、无身份冒用、仓库与成本不外泄。 */
class ContractPermissionTest {
    private final SyntheticWorld world = new SyntheticWorld();
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, sessions);

    private void login(String name) {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    @Test void defaultDeniesWithoutSession() {
        var error = assertThrows(AccessDeniedException.class,
                () -> adapters.new PurchaseAdapter().search(BusinessQuery.all()));
        assertEquals(ErrorCode.NO_SESSION, error.code());
        assertThrows(AccessDeniedException.class, () -> adapters.new InventoryAdapter().balances(BusinessQuery.all()));
        assertThrows(AccessDeniedException.class, () -> adapters.new SettlementAdapter().account());
    }

    @Test void moduleDeniedForUnprivilegedIdentity() {
        login("无授权成员");
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new SalesAdapter().search(BusinessQuery.all())).code());
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().run("missing-report", BusinessQuery.all())).code());
    }

    @Test void singleWarehouseIdentityCannotSeeOrQueryOtherWarehouse() {
        login("A 仓操作员");
        var rows = adapters.new InventoryAdapter().balances(BusinessQuery.all());
        assertEquals(8, rows.total(), "A 仓 8 个 SKU");
        assertTrue(rows.rows().stream().allMatch(row -> row.warehouseId() == 1));
        assertEquals(ErrorCode.WAREHOUSE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new InventoryAdapter().balances(new BusinessQuery("", "", 2L,
                        PageRequest.first(20)))).code());
        var purchase = adapters.new PurchaseAdapter().search(BusinessQuery.all());
        assertTrue(purchase.rows().stream().allMatch(order -> order.warehouseId() == 1));
        var otherOrder = world.orders().stream().filter(order -> order.warehouseId() == 2).findFirst().orElseThrow();
        assertEquals(ErrorCode.WAREHOUSE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new PurchaseAdapter().detail(otherOrder.id())).code());
    }

    @Test void costFieldsNeverEnterDtoWithoutPermission() {
        login("无成本权限");
        var balances = adapters.new InventoryAdapter().balances(BusinessQuery.all());
        assertTrue(balances.rows().stream().allMatch(row -> row.unitCost() == null));
        assertEquals(ErrorCode.COST_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().run("inventory-balance", BusinessQuery.all())).code());
        var snapshot = adapters.new DecisionAdapter().snapshot(0.95, 30);
        assertTrue(snapshot.inputs().stream().allMatch(input -> input.unitCost() == null));
        assertTrue(snapshot.suggestions().stream().allMatch(item -> item.capital() == null));
    }

    @Test void exportRequiresSeparatePermission() {
        login("无导出权限");
        var error = assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().export("sales-orders", BusinessQuery.all()));
        assertEquals(ErrorCode.EXPORT_DENIED, error.code());
        login("管理员");
        var csv = adapters.new ReportAdapter().export("sales-orders", BusinessQuery.all());
        assertTrue(csv.startsWith("单号"));
        assertTrue(csv.lines().count() > 1);
    }

    @Test void revocationsTakeEffectOnNextCall() {
        login("管理员");
        assertFalse(adapters.new ReportAdapter().definitions().isEmpty());
        adapters.new ReportAdapter().run("sales-orders", BusinessQuery.all());
        sessions.revokeModule(Module.REPORTS);
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().run("sales-orders", BusinessQuery.all())).code());

        login("管理员");
        assertEquals(16, adapters.new InventoryAdapter().balances(BusinessQuery.all()).total());
        sessions.revokeWarehouse(2);
        var remaining = adapters.new InventoryAdapter().balances(BusinessQuery.all());
        assertEquals(8, remaining.total());
        assertTrue(remaining.rows().stream().allMatch(row -> row.warehouseId() == 1));

        login("管理员");
        sessions.revokeCost();
        assertNull(adapters.new InventoryAdapter().balances(BusinessQuery.all()).rows().getFirst().unitCost());
        sessions.revokeExport();
        assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().export("sales-orders", BusinessQuery.all())).code());
    }

    @Test void revokingFromEmptyModuleSetDoesNotCrash() {
        login("无授权成员");
        assertDoesNotThrow(() -> sessions.revokeModule(Module.REPORTS));
        assertEquals(0, sessions.current().modules().size());
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new ReportAdapter().run("sales-orders", BusinessQuery.all())).code());
    }

    @Test void portsDoNotAcceptCallerSuppliedIdentity() {
        for (var type : List.of(OrderReadPort.class, InventoryReadPort.class, SettlementReadPort.class,
                ReportReadPort.class, InventoryDecisionReadPort.class)) {
            for (var method : type.getMethods()) {
                for (var parameter : method.getParameterTypes()) {
                    assertNotEquals(SessionContext.class, parameter,
                            type.getSimpleName() + " 不应接受调用方传入会话");
                }
            }
        }
        for (var adapterClass : List.of(SyntheticAdapters.PurchaseAdapter.class,
                SyntheticAdapters.SalesAdapter.class, SyntheticAdapters.InventoryAdapter.class,
                SyntheticAdapters.SettlementAdapter.class, SyntheticAdapters.ReportAdapter.class,
                SyntheticAdapters.DecisionAdapter.class)) {
            for (var method : adapterClass.getDeclaredMethods()) {
                if (Modifier.isPrivate(method.getModifiers())) continue;
                for (var parameter : method.getParameterTypes()) {
                    assertNotEquals(SessionContext.class, parameter);
                }
            }
        }
    }

    @Test void paginationAndTotalsRespectAuthorization() {
        login("A 仓操作员");
        var first = adapters.new InventoryAdapter().balances(new BusinessQuery("", "", null,
                new PageRequest(0, 3, "", false)));
        assertEquals(8, first.total());
        assertEquals(3, first.rows().size());
        var third = adapters.new InventoryAdapter().balances(new BusinessQuery("", "", null,
                new PageRequest(2, 3, "", false)));
        assertEquals(8, third.total());
        assertEquals(2, third.rows().size());
        login("管理员");
        var all = adapters.new InventoryAdapter().balances(new BusinessQuery("", "", null,
                new PageRequest(0, 50, "", false)));
        assertEquals(16, all.total());
    }

    @Test void dtoIsImmutableAndMoneyKeepsScale() {
        login("管理员");
        var order = world.orders().getFirst();
        assertThrows(UnsupportedOperationException.class, () -> order.lines().add(null));
        var summary = adapters.new PurchaseAdapter().search(BusinessQuery.all()).rows().getFirst();
        assertEquals(2, summary.amount().scale());
        var input = adapters.new DecisionAdapter().snapshot(0.95, 30).inputs().getFirst();
        var copy = input.historyCopy();
        copy[0] = 999999;
        assertNotEquals(999999, input.historyCopy()[0], "DTO 必须隔离内部数组");
        var page = adapters.new SalesAdapter().search(BusinessQuery.all());
        assertThrows(UnsupportedOperationException.class, () -> page.rows().add(null));
    }
}

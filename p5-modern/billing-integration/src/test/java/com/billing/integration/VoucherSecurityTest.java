package com.billing.integration;

import static com.billing.integration.contract.Contracts.*;
import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.contract.Contracts.SessionContext;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** R12-04 凭证读取的 12 类安全负例与真实边界。 */
class VoucherSecurityTest {
    private final com.billing.integration.synthetic.SyntheticWorld world =
            new com.billing.integration.synthetic.SyntheticWorld();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, new SyntheticSessions.Store());

    private void login(String name) {
        var store = adapters.sessions();
        store.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    @Test void noSessionAndForgedIdentityAreDenied() {
        assertEquals(ErrorCode.NO_SESSION, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().search(BusinessQuery.all())).code());
        var forged = new SessionContext(99, 0, "伪造", Set.of(Module.SETTLEMENT), Set.of(1L, 2L),
                true, true, false, 1);
        adapters.sessions().switchTo(forged);
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().search(BusinessQuery.all())).code());
    }

    @Test void moduleAndWarehouseBoundariesHold() {
        login("无授权成员");
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().search(BusinessQuery.all())).code());
        login("无成本权限");
        adapters.sessions().revokeWarehouse(2);
        var own = adapters.new VoucherAdapter().search(BusinessQuery.all());
        assertEquals(2, own.total());
        assertTrue(own.rows().stream().allMatch(voucher -> voucher.warehouseId() == 1));
        assertEquals(ErrorCode.WAREHOUSE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().search(new BusinessQuery("", "", 2L,
                        PageRequest.first(20)))).code());
        long otherWarehouseVoucher = world.vouchers().stream()
                .filter(voucher -> voucher.warehouseId() == 2).findFirst().orElseThrow().id();
        assertEquals(ErrorCode.WAREHOUSE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().detail(otherWarehouseVoucher)).code());
    }

    @Test void costPermissionMasksAmountsAndSources() {
        login("无成本权限");
        var result = adapters.new VoucherAdapter().search(BusinessQuery.all());
        assertFalse(result.rows().isEmpty());
        for (var voucher : result.rows()) {
            assertNull(voucher.debitTotal());
            assertNull(voucher.creditTotal());
            assertEquals("受限业务单据", voucher.sourceRef());
            assertTrue(voucher.amountsMasked());
        }
        var detail = adapters.new VoucherAdapter().detail(result.rows().getFirst().id());
        assertTrue(detail.lines().stream().allMatch(line -> line.debit() == null && line.credit() == null));
        assertEquals("受限业务单据", detail.summary().sourceRef());
    }

    @Test void exportRequiresExportPermission() {
        login("无导出权限");
        assertEquals(ErrorCode.EXPORT_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().export(BusinessQuery.all())).code());
        login("管理员");
        var csv = adapters.new VoucherAdapter().export(BusinessQuery.all());
        assertTrue(csv.startsWith("凭证号"));
        assertEquals(5, csv.lines().count());
    }

    @Test void revocationTakesEffectImmediately() {
        login("管理员");
        assertFalse(adapters.new VoucherAdapter().search(BusinessQuery.all()).rows().isEmpty());
        adapters.sessions().revokeModule(Module.SETTLEMENT);
        assertEquals(ErrorCode.MODULE_DENIED, assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().search(BusinessQuery.all())).code());
        long anyVoucher = world.vouchers().getFirst().id();
        assertThrows(AccessDeniedException.class, () -> adapters.new VoucherAdapter().detail(anyVoucher));
    }

    @Test void adminPaginationAndBalancesAreConsistentWithoutLeaks() {
        login("管理员");
        var all = adapters.new VoucherAdapter().search(BusinessQuery.all());
        assertEquals(4, all.total());
        for (var voucher : all.rows()) {
            assertEquals(0, voucher.debitTotal().compareTo(voucher.creditTotal()), voucher.number());
        }
        var page = adapters.new VoucherAdapter().search(new BusinessQuery("", "", null,
                new PageRequest(0, 2, "", false)));
        assertEquals(4, page.total());
        assertEquals(2, page.rows().size());
        adapters.sessions().revokeWarehouse(2);
        assertEquals(2, adapters.new VoucherAdapter().search(BusinessQuery.all()).total());
        long otherWarehouseVoucher = world.vouchers().stream()
                .filter(voucher -> voucher.warehouseId() == 2).findFirst().orElseThrow().id();
        var denied = assertThrows(AccessDeniedException.class,
                () -> adapters.new VoucherAdapter().detail(otherWarehouseVoucher));
        assertFalse(denied.getMessage().contains("VCH-2026"), "错误信息不得泄露凭证号");
    }
}

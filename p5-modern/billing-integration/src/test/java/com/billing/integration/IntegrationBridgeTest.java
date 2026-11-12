package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.bridge.IntegrationBridge;
import com.billing.integration.contract.Contracts;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import org.junit.jupiter.api.Test;

/** R13 桥接：默认无生产数据源、无回退、页面权限与撤权。 */
class IntegrationBridgeTest {
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(new SyntheticWorld(), sessions);

    @Test void productionUnconfiguredFailsClosedWithoutFallback() {
        var bridge = IntegrationBridge.productionUnconfigured();
        assertEquals(IntegrationBridge.Mode.PRODUCTION_UNCONFIGURED, bridge.mode());
        assertEquals(Contracts.ErrorCode.NOT_SUPPORTED,
                assertThrows(Contracts.AccessDeniedException.class, () -> bridge.requirePage("reports")).code());
        assertThrows(Contracts.AccessDeniedException.class, bridge::adapters);
        assertThrows(Contracts.AccessDeniedException.class, () -> bridge.data("dashboard"));
    }

    @Test void syntheticModeRequiresSessionAndKnownPage() {
        var bridge = IntegrationBridge.synthetic(sessions, adapters);
        assertEquals(Contracts.ErrorCode.NO_SESSION,
                assertThrows(Contracts.AccessDeniedException.class, () -> bridge.requirePage("reports")).code());
        sessions.switchTo(SyntheticSessions.identities().getFirst());
        assertEquals("reports", bridge.requirePage("reports").id());
        assertEquals(Contracts.ErrorCode.NOT_FOUND,
                assertThrows(Contracts.AccessDeniedException.class, () -> bridge.requirePage("missing")).code());
    }

    @Test void moduleAndRevocationApplyToBridgePages() {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals("无导出权限")).findFirst().orElseThrow());
        var bridge = IntegrationBridge.synthetic(sessions, adapters);
        assertNotNull(bridge.requirePage("vouchers"));
        sessions.revokeModule(Contracts.Module.SETTLEMENT);
        assertEquals(Contracts.ErrorCode.MODULE_DENIED,
                assertThrows(Contracts.AccessDeniedException.class, () -> bridge.requirePage("vouchers")).code());
    }

    @Test void syntheticModeNeverAvailableWithoutExplicitAdapters() {
        assertThrows(Contracts.AccessDeniedException.class, () -> IntegrationBridge.synthetic(null, adapters));
        assertThrows(Contracts.AccessDeniedException.class, () -> IntegrationBridge.synthetic(sessions, null));
    }
}

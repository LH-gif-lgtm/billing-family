package com.billing.trade;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeIdentityService;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Binding and upgrade defaults must not invent warehouse scope or cost/export rights. */
class InventoryDefaultPermissionTest {
    @TempDir Path temp;

    @Test void adminBindingSeedsFunctionsButNoWarehouseOrCostExport() throws Exception {
        try (Database db = TempDb.freshDatabase(temp)) {
            AppServices family = AppServices.create(db, TempDb.paths(temp), AppVersion.VERSION);
            var auth = family.authenticationService();
            long identity = auth.identities().get(0).id();
            char[] secret = UUID.randomUUID().toString().toCharArray();
            auth.initializeCredential(identity, "PASSWORD", secret);
            family.securitySession().switchTo(auth.authenticate(identity, secret));
            java.util.Arrays.fill(secret, '\0');
            TradeServices trade = TradeServices.create(db, family);
            TradeIdentityService service = new TradeIdentityService(trade.operators(),
                    trade.authorization(), db.transactions(), trade.audit(),
                    family.securitySession()::requireCurrent, trade.inventoryAccessService());
            var operator = service.bindCurrent("DEFAULT-ADMIN", "默认管理员", true);
            var permissions = new TradeInventoryPermissionRepository(db.connections());
            for (InventoryAction action : new InventoryAction[]{
                    InventoryAction.OVERVIEW, InventoryAction.DETAIL, InventoryAction.LEDGER}) {
                assertTrue(permissions.hasAction(operator.id(), action), action.name());
            }
            for (InventoryAction action : new InventoryAction[]{
                    InventoryAction.COST, InventoryAction.EXPORT}) {
                assertFalse(permissions.hasAction(operator.id(), action), action.name());
            }
            assertTrue(permissions.warehouses(operator.id(), InventoryAction.DETAIL).isEmpty(),
                    "绑定不得自动授予任何仓库范围");
        }
    }
}

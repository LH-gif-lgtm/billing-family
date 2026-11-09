package com.billing.trade;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A separate, authenticated reader of the same isolated ledger. */
final class LedgerReadFixture {
    private LedgerReadFixture() {}

    static TradeServices connect(Database database, Path path) {
        var family = AppServices.create(database, TempDb.paths(path), AppVersion.VERSION);
        var auth = family.authenticationService();
        long identity = auth.identities().getFirst().id();
        char[] fixtureSecret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(identity, "PASSWORD", fixtureSecret);
            family.securitySession().switchTo(auth.authenticate(identity, fixtureSecret));
        } finally {
            Arrays.fill(fixtureSecret, '\0');
        }
        var trade = TradeServices.create(database, family);
        long operator = trade.operators().insert("LEDGER-READ", "测试复核", identity);
        for (var module : List.of(TradeModule.REPORT_FINANCE, TradeModule.FUND,
                TradeModule.RECEIVABLE_PAYABLE, TradeModule.INVENTORY)) {
            trade.operators().grant(operator, module, TradeOperation.BROWSE, true);
        }
        var grants = new TradeInventoryPermissionRepository(database.connections());
        grants.setAction(operator, InventoryAction.COST, true);
        for (var warehouse : trade.masterData().listWarehouses()) {
            if (!"SYS-TRANSIT".equals(warehouse.code())) {
                grants.setWarehouse(operator, warehouse.id(), InventoryAction.COST, true);
            }
        }
        return trade;
    }
}

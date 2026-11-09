package com.billing.support;

import com.billing.db.Database;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.service.TradeCostService;

/** Raw cost engine assertions on isolated fixture databases. */
public final class CostEngineFixture {
    private CostEngineFixture() {}

    public static TradeCostService from(Database database) {
        return new TradeCostService(new TradeCostRepository(database.connections()), database.transactions());
    }
}

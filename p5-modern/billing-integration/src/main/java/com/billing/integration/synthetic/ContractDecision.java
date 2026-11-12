package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;

import com.billingmodern.inventory.InventoryIntelligence;
import java.math.BigDecimal;

/**
 * R12-02：R11 侧唯一算法入口，全部委托共享 InventoryIntelligence；
 * 本类只做契约 DTO 与共享 DTO 的映射，不再包含任何独立公式。
 */
public final class ContractDecision {
    private ContractDecision() {}

    public static InventoryIntelligence.Input shared(DecisionInput input) {
        return new InventoryIntelligence.Input(input.sku(), input.warehouse(), input.historyCopy(),
                input.onHand(), input.incoming(), input.leadDays(), input.leadSigma(), input.moq(),
                input.pack(), input.unitCost(), input.supplier());
    }

    public static double averageDaily(int[] history) {
        return InventoryIntelligence.mean(history);
    }

    public static int safetyStock(DecisionInput input, double level) {
        return InventoryIntelligence.safety(shared(input), level).suggested();
    }

    public static ReplenishmentSuggestion replenish(DecisionInput input, boolean costVisible) {
        var shared = InventoryIntelligence.replenish(shared(input), 0.95, 2000);
        BigDecimal capital = costVisible ? shared.capital() : null;
        return new ReplenishmentSuggestion(shared.sku(), shared.warehouse(), shared.position(),
                shared.safety(), shared.quantity(), capital, shared.supplier(), shared.priority());
    }

    public static ForecastView forecast(DecisionInput input, int horizon) {
        var shared = InventoryIntelligence.forecast(shared(input), horizon, "自动选择");
        return new ForecastView(input.sku(), input.warehouse(), shared.horizon(), shared.total(),
                shared.model(), shared.backtest().mae(), shared.sufficiency());
    }
}

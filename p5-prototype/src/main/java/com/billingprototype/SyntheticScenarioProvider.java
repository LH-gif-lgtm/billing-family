package com.billingprototype;

import java.util.Objects;

/** Holds the active demo scenario only in memory. It never writes files or external systems. */
final class SyntheticScenarioProvider {
    private DemoScenario scenario = DemoScenario.NORMAL;

    DemoScenario current() { return scenario; }

    void switchTo(DemoScenario next) {
        scenario = Objects.requireNonNull(next);
    }
}

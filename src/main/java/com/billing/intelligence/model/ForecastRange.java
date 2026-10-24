package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.util.Objects;

/** Inclusive estimate interval; neither endpoint is an actual ledger mutation. */
public record ForecastRange(Money lower, Money upper) {
    public ForecastRange {
        Objects.requireNonNull(lower);
        Objects.requireNonNull(upper);
        if (lower.compareTo(upper) > 0) {
            throw new IllegalArgumentException("预测下界不能大于上界");
        }
    }
}

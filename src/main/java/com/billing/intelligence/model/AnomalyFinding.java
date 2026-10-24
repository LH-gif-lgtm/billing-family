package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.util.Objects;

public record AnomalyFinding(String findingKey, long transactionId, Money amount,
                             Money baselineMedian, Money upperQuartile, Money threshold,
                             int deviationMultipleHundredths, int robustZHundredths,
                             int sampleCount, int coveredMonths, Confidence confidence,
                             String reason, String suggestedAction) {
    public AnomalyFinding {
        Objects.requireNonNull(findingKey);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(baselineMedian);
        Objects.requireNonNull(upperQuartile);
        Objects.requireNonNull(threshold);
        Objects.requireNonNull(confidence);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(suggestedAction);
    }
}

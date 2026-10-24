package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

public record DuplicateFinding(String findingKey, long firstTransactionId,
                               long secondTransactionId, Money amount, Duration timeDifference,
                               int remarkSimilarityPercent, int score, Confidence confidence,
                               List<String> matchingReasons, String reason,
                               String suggestedAction) {
    public DuplicateFinding {
        Objects.requireNonNull(findingKey);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(timeDifference);
        matchingReasons = List.copyOf(Objects.requireNonNull(matchingReasons));
        Objects.requireNonNull(confidence);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(suggestedAction);
    }
}

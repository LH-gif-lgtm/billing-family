package com.billing.intelligence.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One selectable category with local, authorized supporting examples and an explainable score. */
public record CategorySuggestion(long categoryId, String categoryName, int score,
                                 Confidence confidence, String reason, int sampleCount,
                                 List<Long> evidenceTransactionIds, Map<String, Integer> scoreDetails) {
    public CategorySuggestion {
        Objects.requireNonNull(categoryName);
        Objects.requireNonNull(confidence);
        Objects.requireNonNull(reason);
        evidenceTransactionIds = List.copyOf(Objects.requireNonNull(evidenceTransactionIds));
        scoreDetails = Map.copyOf(Objects.requireNonNull(scoreDetails));
    }
}

package com.billing.intelligence.model;

import com.billing.domain.Category;
import java.util.List;
import java.util.Objects;

/** Current category validity belongs to the same revocable snapshot as training history. */
public record CategoryDataset(AnalysisDataset history, List<Category> categories) {
    public CategoryDataset {
        Objects.requireNonNull(history);
        categories = List.copyOf(categories);
    }
}

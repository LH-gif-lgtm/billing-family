package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record RecurringExpenseFinding(String findingKey, RecurringCadence cadence,
                                      long ownerMemberId, long accountId, Long rootCategoryId,
                                      Money typicalAmount, int amountVariationBasisPoints,
                                      List<Long> transactionIds, List<LocalDate> occurrenceDates,
                                      Confidence confidence, String reason,
                                      String suggestedAction) {
    public RecurringExpenseFinding {
        Objects.requireNonNull(findingKey);
        Objects.requireNonNull(cadence);
        Objects.requireNonNull(typicalAmount);
        transactionIds = List.copyOf(Objects.requireNonNull(transactionIds));
        occurrenceDates = List.copyOf(Objects.requireNonNull(occurrenceDates));
        Objects.requireNonNull(confidence);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(suggestedAction);
    }
}

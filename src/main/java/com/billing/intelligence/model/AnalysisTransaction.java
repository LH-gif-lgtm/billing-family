package com.billing.intelligence.model;

import com.billing.domain.Money;
import com.billing.domain.DataVisibility;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import java.time.LocalDateTime;
import java.util.Objects;

/** Minimal immutable transaction projection accepted by the pure analysis engines. */
public record AnalysisTransaction(long transactionId, long ownerMemberId, TxnType transactionType,
                                  Money amount, long accountId, Long categoryId,
                                  Long rootCategoryId, LocalDateTime transactionTime,
                                  String normalizedRemark, TxnSource source,
                                  boolean countsInStatistics, DataVisibility visibility) {
    public AnalysisTransaction {
        Objects.requireNonNull(transactionType);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(transactionTime);
        normalizedRemark = normalizedRemark == null ? "" : normalizedRemark;
        Objects.requireNonNull(source);
        Objects.requireNonNull(visibility);
    }

    public AnalysisTransaction(long transactionId, long ownerMemberId, TxnType transactionType,
            Money amount, long accountId, Long categoryId, Long rootCategoryId,
            LocalDateTime transactionTime, String normalizedRemark, TxnSource source,
            boolean countsInStatistics) {
        this(transactionId, ownerMemberId, transactionType, amount, accountId, categoryId,
                rootCategoryId, transactionTime, normalizedRemark, source, countsInStatistics,
                DataVisibility.PRIVATE);
    }

    public boolean isAnalyzableExpense() {
        return transactionType == TxnType.EXPENSE && countsInStatistics;
    }
}

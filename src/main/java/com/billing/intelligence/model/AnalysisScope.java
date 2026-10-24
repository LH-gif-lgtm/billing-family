package com.billing.intelligence.model;

import com.billing.domain.DateRange;
import com.billing.domain.TxnType;
import java.util.Objects;
import java.util.Set;

/** Identity and time scope used to produce an analysis result; never contains a session id. */
public record AnalysisScope(long identityId, long householdId, long memberId, DateRange range,
                            Set<TxnType> transactionTypes) {
    public AnalysisScope {
        Objects.requireNonNull(range, "分析日期范围不能为空");
        transactionTypes = Set.copyOf(Objects.requireNonNull(transactionTypes, "账单类型不能为空"));
    }
}

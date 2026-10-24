package com.billing.intelligence.model;

import com.billing.domain.DateRange;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Explainable evidence without credentials, names, or complete transaction remarks. */
public record Evidence(int sampleCount, DateRange range, Map<String, String> facts,
                       List<Long> transactionIds, List<Long> recurringRuleIds) {
    public Evidence {
        if (sampleCount < 0) {
            throw new IllegalArgumentException("样本数不能为负数");
        }
        Objects.requireNonNull(range, "证据日期范围不能为空");
        facts = Map.copyOf(Objects.requireNonNull(facts, "证据事实不能为空"));
        transactionIds = List.copyOf(Objects.requireNonNull(transactionIds, "账单编号不能为空"));
        recurringRuleIds = List.copyOf(Objects.requireNonNull(recurringRuleIds, "规则编号不能为空"));
    }

    public static Evidence empty(DateRange range) {
        return new Evidence(0, range, Map.of(), List.of(), List.of());
    }
}

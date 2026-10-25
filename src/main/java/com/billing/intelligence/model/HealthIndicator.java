package com.billing.intelligence.model;

import java.util.Objects;
import java.util.Optional;

/**
 * 单项财务健康指标（health-v1，算法规范 §9）。
 *
 * <p>每个指标自带：名称、公式、统计范围、数据来源、数值结果（基点，万分之一）、
 * 数据充足度与可解释的评级依据。数据不足时 value 为空、sufficiency 为
 * {@link DataSufficiency#INSUFFICIENT}——绝不强行给分。
 */
public record HealthIndicator(String key, String name, String formula, String scope, String source,
                              Optional<Integer> valueBasisPoints, DataSufficiency sufficiency,
                              String sufficiencyNote, String ratingBasis) {
    public enum DataSufficiency { SUFFICIENT, INSUFFICIENT }

    public HealthIndicator {
        Objects.requireNonNull(key, "指标键不能为空");
        Objects.requireNonNull(name, "指标名称不能为空");
        Objects.requireNonNull(formula, "公式不能为空");
        Objects.requireNonNull(scope, "统计范围不能为空");
        Objects.requireNonNull(source, "数据来源不能为空");
        valueBasisPoints = Objects.requireNonNull(valueBasisPoints, "数值不能为空");
        Objects.requireNonNull(sufficiency, "数据充足度不能为空");
        Objects.requireNonNull(sufficiencyNote, "充足度说明不能为空");
        Objects.requireNonNull(ratingBasis, "评级依据不能为空");
    }

    /** 数据不足的指标：无数值，说明为什么不给分。 */
    public static HealthIndicator insufficient(String key, String name, String formula,
            String scope, String source, String reason) {
        return new HealthIndicator(key, name, formula, scope, source, Optional.empty(),
                DataSufficiency.INSUFFICIENT, reason, "数据不足时不评级，避免编造分数。");
    }
}

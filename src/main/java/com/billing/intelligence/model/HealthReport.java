package com.billing.intelligence.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 财务健康指标报告（health-v1）。
 *
 * <p>第一版<b>不合成综合健康分</b>（算法规范 §9：避免用任意权重给家庭贴标签）；
 * explanations 必须携带免责说明：这些指标只反映本系统定义的收支管理情况，
 * 不代表家庭真实财富状况或个人信用。
 */
public record HealthReport(PlanningTarget target, YearMonth month, LocalDate asOf,
                           List<HealthIndicator> indicators, List<String> explanations) {
    public HealthReport {
        Objects.requireNonNull(target, "口径不能为空");
        Objects.requireNonNull(month, "报告月份不能为空");
        Objects.requireNonNull(asOf, "截止日不能为空");
        indicators = List.copyOf(Objects.requireNonNull(indicators, "指标列表不能为空"));
        explanations = List.copyOf(Objects.requireNonNull(explanations, "说明不能为空"));
    }
}

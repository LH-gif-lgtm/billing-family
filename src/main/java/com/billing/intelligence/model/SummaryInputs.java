package com.billing.intelligence.model;

import java.util.List;
import java.util.Objects;

/**
 * summary-v1 的引擎输入：同一次授权读取得到的规划快照与风险窗口，
 * 以及复用既有引擎产出的预测与风险结果。全部为不可变记录，可整体做相等性比对
 * （快照复检：分析期间数据或授权变化则整份作废）。
 */
public record SummaryInputs(PlanningDataset planning, AnalysisDataset riskWindow,
                            AnalysisResult<MonthForecast> forecast,
                            AnalysisResult<AnomalyFinding> anomalies,
                            AnalysisResult<DuplicateFinding> duplicates) {
    public SummaryInputs {
        Objects.requireNonNull(planning, "规划快照不能为空");
        Objects.requireNonNull(riskWindow, "风险窗口不能为空");
        Objects.requireNonNull(forecast, "预测结果不能为空");
        Objects.requireNonNull(anomalies, "异常结果不能为空");
        Objects.requireNonNull(duplicates, "重复结果不能为空");
    }
}

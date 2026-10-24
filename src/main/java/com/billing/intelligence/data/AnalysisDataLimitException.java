package com.billing.intelligence.data;

import com.billing.infra.BusinessException;

/** Prevents a partial history from being mistaken for a complete analysis. */
public final class AnalysisDataLimitException extends BusinessException {
    private static final long serialVersionUID = 1L;

    public AnalysisDataLimitException(long rows, int maximum) {
        super(String.format("分析范围包含 %,d 笔可见账单，超过本次安全上限 %,d 笔。", rows, maximum),
                "请缩短分析日期范围后重试；系统不会基于被截断的数据给出结论。");
    }
}

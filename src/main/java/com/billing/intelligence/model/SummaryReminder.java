package com.billing.intelligence.model;

import java.util.List;
import java.util.Objects;

/**
 * 总结里的异常/重复提醒（summary-v1，算法规范 §8.6：最多 3 条）。
 *
 * <p>文本直接复用 B 引擎已经生成的可解释原因（不含原始备注之外的敏感信息），
 * 交易编号仅限当前身份在该总结口径下有权看到的账单。
 */
public record SummaryReminder(String kindLabel, String findingKey, String text,
                              Confidence confidence, List<Long> transactionIds) {
    public SummaryReminder {
        Objects.requireNonNull(kindLabel, "提醒类型不能为空");
        Objects.requireNonNull(findingKey, "finding 键不能为空");
        Objects.requireNonNull(text, "提醒文本不能为空");
        Objects.requireNonNull(confidence, "置信度不能为空");
        transactionIds = List.copyOf(Objects.requireNonNull(transactionIds, "交易编号不能为空"));
    }
}

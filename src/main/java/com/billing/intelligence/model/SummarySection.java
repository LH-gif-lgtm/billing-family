package com.billing.intelligence.model;

import java.util.List;
import java.util.Objects;

/**
 * 总结的一句话（summary-v1，算法规范 §8：每个句子携带 evidence key，可下钻）。
 *
 * <p>聚合类句子（收支合计、分类占比）不携带交易编号——下钻走授权聚合；
 * 提醒类句子携带其 finding 涉及的交易编号，供授权复核。文本只包含当前身份
 * 有权看到的内容，不出现未授权成员姓名。
 */
public record SummarySection(String key, String text, List<Long> transactionIds,
                             List<Long> recurringRuleIds) {
    public SummarySection {
        Objects.requireNonNull(key, "证据键不能为空");
        Objects.requireNonNull(text, "句子文本不能为空");
        transactionIds = List.copyOf(Objects.requireNonNull(transactionIds, "交易编号不能为空"));
        recurringRuleIds = List.copyOf(Objects.requireNonNull(recurringRuleIds, "规则编号不能为空"));
    }

    /** 聚合类句子：不带交易明细。 */
    public static SummarySection aggregate(String key, String text) {
        return new SummarySection(key, text, List.of(), List.of());
    }
}

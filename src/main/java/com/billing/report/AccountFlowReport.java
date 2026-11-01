package com.billing.report;

import com.billing.domain.Money;
import java.util.List;

/**
 * 账户资金流报表。
 *
 * <p>金额只来自当前 actor 有权查看的交易；{@code periodComplete=false} 表示该期间存在不可见
 * 交易，不能把当前余额与可见流水做完整对账，界面不得用减法反推隐藏金额。
 * {@code currentBalance} 是当前授权账户余额，不是该期间的期末余额；本模型不提供
 * 期初/期末反推字段。
 */
public record AccountFlowReport(List<Row> rows) {

    public record Row(
            long accountId,
            String accountName,
            String typeLabel,
            Money income,
            Money expense,
            Money transferIn,
            Money transferOut,
            Money adjustment,
            long txnCount,
            Money currentBalance,
            boolean periodComplete,
            boolean truncated,
            String note) {
    }
}

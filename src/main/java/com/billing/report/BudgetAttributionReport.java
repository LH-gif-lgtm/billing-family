package com.billing.report;

import com.billing.domain.BudgetPeriod;
import com.billing.domain.Money;
import java.util.List;

/**
 * 预算超支归因。
 *
 * <p>“归因”限定为“超支预算范围内的支出构成”：分类/成员金额来自同一批授权可见支出，
 * 占比按已用金额计算。它是解释性视图，不是因果证明，也不改变预算判定。
 */
public record BudgetAttributionReport(
        boolean available,
        BudgetPeriod period,
        String periodKey,
        Money totalOverrun,
        List<Overrun> rows,
        boolean truncated,
        String note) {

    public record Overrun(
            long budgetId,
            String name,
            Money budget,
            Money used,
            Money overrun,
            List<Contribution> categories,
            List<Contribution> members) {
    }

    public record Contribution(String name, Money spent, long shareBasisPoints) {
    }
}

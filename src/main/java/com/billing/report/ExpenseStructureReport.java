package com.billing.report;

import com.billing.domain.Money;
import java.util.List;

/**
 * 固定支出 / 弹性支出结构。
 *
 * <p>“固定”只认已确认的固定账单期次（{@code recurring_occurrence.confirmed_txn_id}），
 * 不按分类名猜、不按备注猜。其余计入统计的支出归入弹性支出；没有关联固定账单规则的手工
 * 房租等支出也属于弹性支出，界面必须把这条口径说清楚。
 */
public record ExpenseStructureReport(
        Money totalExpense,
        Money fixedExpense,
        Money variableExpense,
        long fixedCount,
        long variableCount,
        long fixedShareBasisPoints,
        List<FixedItem> fixedItems,
        boolean truncated,
        String note) {

    public record FixedItem(
            long ruleId,
            String ruleName,
            String categoryPath,
            Money amount,
            long count) {
    }
}

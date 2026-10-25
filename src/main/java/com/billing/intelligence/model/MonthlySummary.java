package com.billing.intelligence.model;

import com.billing.domain.Money;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 月度财务总结（summary-v1，算法规范 §8）。
 *
 * <p>{@code income}/{@code expense}/{@code net} 与预算、固定支出均为<b>实际账单金额</b>；
 * 月底预测只在 {@code forecast} 中携带，并明确标注为预测值——预测绝不计入实际收支。
 * 空月份是真实事实（收支为 0），总结状态为 READY 并由句子说明，不伪装成数据不足。
 */
public record MonthlySummary(YearMonth month, PlanningTarget target,
                             Money income, Money expense, Money net,
                             MonthDelta incomeDelta, MonthDelta expenseDelta,
                             List<CategoryShare> topExpenseCategories,
                             MonthDelta fixedExpenseDelta, int fixedExpenseCount,
                             Optional<BudgetExecution> budget,
                             List<SummaryReminder> reminders,
                             Optional<MonthForecast> forecast,
                             List<SummarySection> sections) {
    public MonthlySummary {
        Objects.requireNonNull(month, "总结月份不能为空");
        Objects.requireNonNull(target, "总结口径不能为空");
        Objects.requireNonNull(income, "收入不能为空");
        Objects.requireNonNull(expense, "支出不能为空");
        Objects.requireNonNull(net, "结余不能为空");
        Objects.requireNonNull(incomeDelta, "收入环比不能为空");
        Objects.requireNonNull(expenseDelta, "支出环比不能为空");
        topExpenseCategories = List.copyOf(Objects.requireNonNull(topExpenseCategories, "分类占比不能为空"));
        Objects.requireNonNull(fixedExpenseDelta, "固定支出环比不能为空");
        budget = Objects.requireNonNull(budget, "预算执行不能为空");
        reminders = List.copyOf(Objects.requireNonNull(reminders, "提醒不能为空"));
        forecast = Objects.requireNonNull(forecast, "月底预测不能为空");
        sections = List.copyOf(Objects.requireNonNull(sections, "总结句子不能为空"));
    }
}

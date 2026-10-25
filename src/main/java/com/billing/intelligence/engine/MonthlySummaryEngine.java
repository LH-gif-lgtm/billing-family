package com.billing.intelligence.engine;

import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisOccurrence;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.AnomalyFinding;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.CategoryShare;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.DuplicateFinding;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.ForecastRange;
import com.billing.intelligence.model.MonthDelta;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.MonthlySummary;
import com.billing.intelligence.model.PlanningBudget;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningRule;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.intelligence.model.SummaryInputs;
import com.billing.intelligence.model.SummaryReminder;
import com.billing.intelligence.model.SummarySection;
import com.billing.intelligence.support.BudgetExecutionCalculator;
import com.billing.intelligence.support.MonthFlow;
import com.billing.intelligence.support.RobustStatistics;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 月度财务总结（summary-v1，算法规范 §8）。固定模板片段 + 证据键；确定性规则生成，
 * 不调用任何模型、不编造原因。实际账单金额与月底预测严格分开：预测只出现在
 * forecast 字段与预测句子里，绝不并入实际收支。
 *
 * <p>口径复用：异常/重复提醒直接引用 B 引擎的 finding（按总结口径过滤）；
 * 月底预测直接引用 forecast-v1 的结果；预算执行沿用预算自身提醒线。
 */
public final class MonthlySummaryEngine {
    public static final String VERSION = "summary-v1";
    /** 提醒上限（算法规范 §8.6：最多 3 条）。 */
    private static final int MAX_REMINDERS = 3;
    private static final int TOP_CATEGORIES = 3;

    public AnalysisResult<MonthlySummary> analyze(SummaryInputs input, AnalysisScope scope,
            LocalDateTime generatedAt) {
        Objects.requireNonNull(input);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(generatedAt);
        return calculate(input, scope, generatedAt);
    }

    private AnalysisResult<MonthlySummary> calculate(SummaryInputs input, AnalysisScope scope,
            LocalDateTime generatedAt) {
        PlanningDataset planning = input.planning();
        PlanningTarget target = planning.target();
        YearMonth month = YearMonth.from(planning.asOf());
        LocalDate asOf = planning.asOf();
        String monthLabel = month.getMonthValue() + "月";

        List<AnalysisTransaction> flow = planning.history().transactions().stream()
                .filter(MonthFlow.flow())
                .sorted(Comparator.comparing(AnalysisTransaction::transactionTime)
                        .thenComparingLong(AnalysisTransaction::transactionId))
                .toList();
        List<AnalysisTransaction> monthTxns = flow.stream()
                .filter(txn -> MonthFlow.inMonth(txn, month, asOf))
                .toList();
        Money income = MonthFlow.sum(monthTxns, TxnType.INCOME);
        Money expense = MonthFlow.sum(monthTxns, TxnType.EXPENSE);
        Money net = income.subtract(expense);

        YearMonth previousMonth = month.minusMonths(1);
        List<AnalysisTransaction> previousTxns = flow.stream()
                .filter(txn -> MonthFlow.inMonth(txn, previousMonth, previousMonth.atEndOfMonth()))
                .toList();
        MonthDelta incomeDelta = delta(income, MonthFlow.sum(previousTxns, TxnType.INCOME));
        MonthDelta expenseDelta = delta(expense, MonthFlow.sum(previousTxns, TxnType.EXPENSE));

        List<CategoryShare> topCategories = topExpenseCategories(planning, monthTxns, expense);

        FixedExpenses fixed = confirmedFixedExpenses(planning, month, asOf);
        FixedExpenses previousFixed = confirmedFixedExpenses(planning, previousMonth,
                previousMonth.atEndOfMonth());
        MonthDelta fixedDelta = delta(fixed.total(), previousFixed.total());

        Optional<BudgetExecution> budget = buildBudget(planning.budgets(), month, expense, monthTxns,
                planning.categories());

        List<SummaryReminder> reminders = reminders(input, planning.target(), scope, month, asOf);

        Optional<MonthForecast> forecast = input.forecast().findings().isEmpty()
                ? Optional.empty() : Optional.of(input.forecast().findings().getFirst());

        List<SummarySection> sections = new ArrayList<>();
        sections.add(SummarySection.aggregate("summary.month.totals", totalsSentence(monthLabel, income, expense, net, monthTxns.isEmpty())));
        sections.add(SummarySection.aggregate("summary.month.deltas", deltasSentence(monthLabel, monthTxns.isEmpty(), incomeDelta, expenseDelta)));
        sections.add(SummarySection.aggregate("summary.month.top-categories", categoriesSentence(monthLabel, topCategories, expense)));
        sections.add(fixedSentence(monthLabel, fixed, previousFixed, fixedDelta));
        sections.add(budgetSentence(monthLabel, budget));
        if (!reminders.isEmpty()) {
            sections.add(remindersSentence(reminders));
        }
        sections.add(SummarySection.aggregate("summary.month.forecast", forecastSentence(monthLabel, forecast, expense)));
        sections.add(suggestionsSentence(monthLabel, budget, forecast, fixed, previousFixed));

        Map<String, String> facts = new TreeMap<>();
        facts.put("总结月份", month.toString());
        facts.put("统计口径", target == PlanningTarget.FAMILY ? "家庭公开" : "个人");
        facts.put("本月计入收支的账单数", Integer.toString(monthTxns.size()));
        facts.put("已确认固定支出笔数", Integer.toString(fixed.count()));
        facts.put("提醒条数", Integer.toString(reminders.size()));
        facts.put("月底预测", forecast.map(item -> item.totalExpenseRange().isPresent()
                ? "可用（预测值，不计入实际收支）" : "历史不足，未提供").orElse("历史不足，未提供"));
        Evidence evidence = new Evidence(monthTxns.size(), new DateRange(month.atDay(1), asOf),
                facts, monthTxns.stream().map(AnalysisTransaction::transactionId).toList(),
                fixed.ruleIds());

        return new AnalysisResult<>(AnalysisType.MONTHLY_SUMMARY, scope, generatedAt, VERSION,
                AnalysisStatus.READY,
                monthLabel + "总结已生成：实际收支与月底预测严格分开；空月份按真实情况呈现为零。",
                evidence, Optional.empty(), FeedbackState.UNREVIEWED,
                "如需完整异常与重复清单，请运行风险分析；预算调整请走预算页的确认流程。",
                List.of(new MonthlySummary(month, target, income, expense, net, incomeDelta,
                        expenseDelta, topCategories, fixedDelta, fixed.count(), budget,
                        reminders, forecast, sections)));
    }

    // ================= 收支与环比 =================

    private MonthDelta delta(Money current, Money previous) {
        if (previous.isZero()) {
            return new MonthDelta(current, Optional.of(previous), current, Optional.empty());
        }
        Money change = current.subtract(previous);
        int percent = RobustStatistics.signedScaledRatio(change.toMinor(),
                Math.abs(previous.toMinor()), 10_000);
        return new MonthDelta(current, Optional.of(previous), change, Optional.of(percent));
    }

    private String totalsSentence(String monthLabel, Money income, Money expense, Money net,
            boolean emptyMonth) {
        if (emptyMonth) {
            return monthLabel + "没有任何计入统计的收入或支出记录（转账、余额调整与作废账单不计入）。";
        }
        String netMeaning = net.isNegative() ? "支大于收" : "收大于支";
        if (net.isZero()) {
            netMeaning = "收支相抵";
        }
        return monthLabel + "实际收入 " + income.format() + "，实际支出 " + expense.format()
                + "，结余 " + net.format() + "（" + netMeaning + "）。";
    }

    private String deltasSentence(String monthLabel, boolean emptyMonth, MonthDelta incomeDelta,
            MonthDelta expenseDelta) {
        if (emptyMonth) {
            return "本月没有收支记录，与上月的对比无从谈起。";
        }
        List<String> parts = new ArrayList<>();
        parts.add(deltaPart("收入", incomeDelta));
        parts.add(deltaPart("支出", expenseDelta));
        return monthLabel + String.join("；", parts);
    }

    private String deltaPart(String label, MonthDelta delta) {
        if (delta.previous().orElseThrow().isZero()) {
            return label + "：上月为 0，只显示绝对变化——本月 " + delta.current().format() + "。";
        }
        if (delta.absoluteChange().isZero()) {
            return label + "与上月持平。";
        }
        boolean increased = delta.absoluteChange().isPositive();
        String percent = delta.percentBasisPoints()
                .map(bp -> "（" + (increased ? "+" : "-") + percent(Math.abs(bp)) + "）")
                .orElse("");
        return label + "比上月" + (increased ? "增加" : "减少") + " "
                + delta.absoluteChange().abs().format() + percent;
    }

    // ================= 分类占比 =================

    private List<CategoryShare> topExpenseCategories(PlanningDataset planning,
            List<AnalysisTransaction> monthTxns, Money expense) {
        if (expense.isZero()) {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (var category : planning.categories()) {
            if (category.id() != null) {
                names.put(category.id(), category.name());
            }
        }
        Map<Long, List<AnalysisTransaction>> byRoot = monthTxns.stream()
                .filter(txn -> txn.transactionType() == TxnType.EXPENSE)
                .collect(Collectors.groupingBy(txn ->
                        txn.rootCategoryId() == null ? Long.valueOf(-1) : txn.rootCategoryId(),
                        TreeMap::new, Collectors.toList()));
        List<CategoryShare> shares = new ArrayList<>();
        for (var entry : byRoot.entrySet()) {
            Long rootId = entry.getKey() == -1L ? null : entry.getKey();
            Money amount = MonthFlow.sum(entry.getValue(), TxnType.EXPENSE);
            String name = rootId == null ? "未分类"
                    : names.getOrDefault(rootId, "未知分类");
            shares.add(new CategoryShare(rootId, name, amount,
                    RobustStatistics.scaledRatio(amount.toMinor(), expense.toMinor(), 10_000),
                    (int) entry.getValue().stream()
                            .filter(txn -> txn.transactionType() == TxnType.EXPENSE).count()));
        }
        shares.sort(Comparator.comparing((CategoryShare share) -> share.amount().toMinor()).reversed()
                .thenComparing(share -> share.categoryId() == null
                        ? Long.MAX_VALUE : share.categoryId()));
        return List.copyOf(shares.subList(0, Math.min(TOP_CATEGORIES, shares.size())));
    }

    private String categoriesSentence(String monthLabel, List<CategoryShare> topCategories,
            Money expense) {
        if (topCategories.isEmpty() || expense.isZero()) {
            return monthLabel + "没有支出记录，没有分类占比可展示。";
        }
        List<String> parts = new ArrayList<>();
        for (CategoryShare share : topCategories) {
            parts.add(share.categoryName() + "（" + share.amount().format()
                    + "，占 " + percent(share.shareBasisPoints()) + "）");
        }
        return monthLabel + "支出最多的分类：" + String.join("、", parts) + "。";
    }

    // ================= 固定支出 =================

    private record FixedExpenses(Money total, int count, List<Long> ruleIds) {
        static final FixedExpenses EMPTY = new FixedExpenses(Money.ofMinor(0), 0, List.of());
    }

    /**
     * 已确认固定支出：按真实统计支出的入账日期归属月份，金额取确认入账的真实账单；
     * 未确认的待确认草稿与识别候选一律不计入（算法规范 §9 固定支出率口径）。
     */
    private FixedExpenses confirmedFixedExpenses(PlanningDataset planning, YearMonth month,
            LocalDate asOf) {
        java.util.Set<Long> visibleRuleIds = planning.rules().stream()
                .filter(rule -> planning.target().includes(rule.ownerMemberId(), rule.visibility(),
                        planning.memberId()))
                .map(rule -> rule.rule().id()).filter(Objects::nonNull).collect(Collectors.toSet());
        if (visibleRuleIds.isEmpty()) {
            return FixedExpenses.EMPTY;
        }
        Map<Long, AnalysisTransaction> txnById = planning.history().transactions().stream()
                .filter(txn -> planning.target().includes(txn.ownerMemberId(), txn.visibility(),
                        planning.memberId()))
                .collect(Collectors.toMap(AnalysisTransaction::transactionId,
                        Function.identity(), (first, second) -> first));
        List<AnalysisOccurrence> confirmed = planning.occurrences().stream()
                .filter(occurrence -> occurrence.status() == OccurrenceStatus.CONFIRMED)
                .filter(occurrence -> visibleRuleIds.contains(occurrence.ruleId()))
                .toList();
        if (confirmed.isEmpty()) {
            return FixedExpenses.EMPTY;
        }
        long minor = 0;
        java.util.Set<Long> countedTransactions = new java.util.HashSet<>();
        List<Long> ruleIds = new ArrayList<>();
        for (AnalysisOccurrence occurrence : confirmed) {
            AnalysisTransaction booked = occurrence.confirmedTransactionId() == null
                    ? null : txnById.get(occurrence.confirmedTransactionId());
            if (booked == null || !booked.isAnalyzableExpense()
                    || !MonthFlow.inMonth(booked, month, asOf)
                    || !countedTransactions.add(booked.transactionId())) {
                continue;
            }
            minor = Math.addExact(minor, booked.amount().toMinor());
            if (!ruleIds.contains(occurrence.ruleId())) {
                ruleIds.add(occurrence.ruleId());
            }
        }
        return new FixedExpenses(Money.ofMinor(minor), countedTransactions.size(), List.copyOf(ruleIds));
    }

    private SummarySection fixedSentence(String monthLabel, FixedExpenses fixed,
            FixedExpenses previous, MonthDelta delta) {
        String text;
        if (fixed.count() == 0) {
            text = monthLabel + "没有已确认的固定支出（待确认草稿与识别候选不计入）。";
        } else {
            String change;
            if (previous.total().isZero()) {
                change = "上月没有已确认的固定支出。";
            } else if (delta.absoluteChange().isZero()) {
                change = "与上月持平。";
            } else {
                boolean increased = delta.absoluteChange().isPositive();
                String percent = delta.percentBasisPoints()
                        .map(bp -> "（" + (increased ? "+" : "-") + percent(Math.abs(bp)) + "）")
                        .orElse("");
                change = "比上月" + (increased ? "增加" : "减少") + " "
                        + delta.absoluteChange().abs().format() + percent + "。";
            }
            text = monthLabel + "已确认固定支出 " + fixed.count() + " 笔、合计 "
                    + fixed.total().format() + "，" + change;
        }
        return new SummarySection("summary.month.fixed", text, List.of(), fixed.ruleIds());
    }

    // ================= 预算执行 =================

    /** 预算执行口径唯一实现见 {@link BudgetExecutionCalculator}（与 health-v1 共用）。 */
    private Optional<BudgetExecution> buildBudget(List<PlanningBudget> budgets, YearMonth month,
            Money monthExpense, List<AnalysisTransaction> monthTxns, List<Category> categories) {
        return BudgetExecutionCalculator.forMonth(budgets, month, monthExpense, monthTxns, categories);
    }

    private SummarySection budgetSentence(String monthLabel, Optional<BudgetExecution> budget) {
        if (budget.isEmpty()) {
            return SummarySection.aggregate("summary.month.budget",
                    monthLabel + "没有适用的预算记录，预算执行情况无法展示。");
        }
        BudgetExecution execution = budget.get();
        String prefix = execution.totalBudget()
                ? monthLabel + "总预算 " + execution.budgetAmount().format()
                : monthLabel + (execution.budgetId() == 0 ? "分类预算合计 " : "单项分类预算 ")
                        + execution.budgetAmount().format();
        BudgetExecution risk = execution.mostSevereComponent();
        String riskText = execution.components().isEmpty() ? ""
                : "；总额仅计算互不重叠范围，最严重预算分项使用率 "
                        + percent(risk.utilizationBasisPoints()) + "，自身提醒线 "
                        + risk.warnPercent() + "/" + risk.alertPercent() + "/" + risk.severePercent()
                        + "%，分项风险不与汇总使用率混为一谈";
        return SummarySection.aggregate("summary.month.budget", prefix + "，已使用 "
                + percent(execution.utilizationBasisPoints()) + "（"
                + execution.countedExpense().format() + "），状态：" + levelLabel(execution.level())
                + riskText + "。");
    }

    private String levelLabel(ForecastBudgetRisk.Level level) {
        return switch (level) {
            case WITHIN_BUDGET -> "在提醒线以内";
            case WARNING -> "已到提醒线，注意控制";
            case OVER_BUDGET -> "已超支";
            case SEVERE -> "严重超支";
        };
    }

    // ================= 提醒 =================

    private List<SummaryReminder> reminders(SummaryInputs input, PlanningTarget target,
            AnalysisScope scope, YearMonth month, LocalDate asOf) {
        Map<Long, AnalysisTransaction> riskTxns = input.riskWindow().transactions().stream()
                .collect(Collectors.toMap(AnalysisTransaction::transactionId,
                        Function.identity(), (first, second) -> first));
        Predicate<AnalysisTransaction> inScope = txn -> target.includes(txn.ownerMemberId(),
                txn.visibility(), scope.memberId())
                && MonthFlow.inMonth(txn, month, asOf);
        List<SummaryReminder> reminders = new ArrayList<>();
        if (input.anomalies().status() == AnalysisStatus.READY) {
            for (AnomalyFinding finding : input.anomalies().findings()) {
                AnalysisTransaction txn = riskTxns.get(finding.transactionId());
                if (txn != null && inScope.test(txn)) {
                    reminders.add(new SummaryReminder("异常消费", finding.findingKey(),
                            finding.reason(), finding.confidence(),
                            List.of(finding.transactionId())));
                }
            }
        }
        if (input.duplicates().status() == AnalysisStatus.READY) {
            for (DuplicateFinding finding : input.duplicates().findings()) {
                AnalysisTransaction first = riskTxns.get(finding.firstTransactionId());
                AnalysisTransaction second = riskTxns.get(finding.secondTransactionId());
                if (first != null && inScope.test(first)) {
                    List<Long> ids = second != null && inScope.test(second)
                            ? List.of(finding.firstTransactionId(), finding.secondTransactionId())
                            : List.of(finding.firstTransactionId());
                    reminders.add(new SummaryReminder("疑似重复扣款", finding.findingKey(),
                            finding.reason(), finding.confidence(), ids));
                }
            }
        }
        reminders.sort(Comparator
                .comparing((SummaryReminder reminder) -> reminder.confidence().ordinal())
                .reversed()
                .thenComparing(SummaryReminder::kindLabel)
                .thenComparing(SummaryReminder::findingKey));
        return List.copyOf(reminders.subList(0, Math.min(MAX_REMINDERS, reminders.size())));
    }

    private SummarySection remindersSentence(List<SummaryReminder> reminders) {
        List<String> lines = new ArrayList<>();
        for (int index = 0; index < reminders.size(); index++) {
            SummaryReminder reminder = reminders.get(index);
            lines.add((index + 1) + ". [" + reminder.kindLabel() + "] " + reminder.text());
        }
        return SummarySection.aggregate("summary.month.reminders",
                "需要留意的记录 " + reminders.size() + " 条：" + String.join(" ", lines));
    }

    // ================= 预测与建议 =================

    private String forecastSentence(String monthLabel, Optional<MonthForecast> forecast,
            Money actualExpense) {
        if (forecast.isEmpty() || forecast.get().totalExpenseRange().isEmpty()) {
            return monthLabel + "月底预测暂不可用（完整历史月不足 3 个或本月不足 3 天），"
                    + "仅展示已发生金额；预测不会计入实际收支。";
        }
        MonthForecast item = forecast.get();
        return monthLabel + "月底预测（预测值，非实际）：总支出预计 "
                + item.totalExpenseRange().get().lower().format() + " 至 "
                + item.totalExpenseRange().get().upper().format() + "，其中已实际支出 "
                + actualExpense.format() + "；结余预测 "
                + rangeText(item.netRange()) + "。";
    }

    private String rangeText(Optional<ForecastRange> range) {
        if (range.isEmpty()) {
            return "暂不可用";
        }
        return range.get().lower().format() + " 至 " + range.get().upper().format();
    }

    private SummarySection suggestionsSentence(String monthLabel, Optional<BudgetExecution> budget,
            Optional<MonthForecast> forecast, FixedExpenses fixed, FixedExpenses previous) {
        List<String> suggestions = new ArrayList<>();
        budget.ifPresent(execution -> {
            if (execution.level() != ForecastBudgetRisk.Level.WITHIN_BUDGET) {
                BudgetExecution risk = execution.mostSevereComponent();
                suggestions.add("预算" + levelLabel(execution.level()) + "（已用 "
                        + percent(risk.utilizationBasisPoints())
                        + (execution.components().isEmpty() ? "" : "，为最严重分项自身使用率") + "），"
                        + "建议在月末前复核支出节奏，调整请走预算页确认流程。");
            }
        });
        forecast.ifPresent(item -> {
            if (item.remainingRecurringExpense().isPositive()) {
                suggestions.add("月底前还有 " + item.remainingRecurringExpense().format()
                        + " 的固定支出等待确认，请留意「待确认账单」。");
            }
        });
        if (!previous.total().isZero() && fixed.total().subtract(previous.total()).isPositive()) {
            suggestions.add("固定支出比上月增加 " + fixed.total().subtract(previous.total()).format()
                    + "，如属长期变化建议同步更新固定规则或预算。");
        }
        if (suggestions.isEmpty()) {
            suggestions.add("本月收支与预算状态平稳，无特别建议。");
        }
        List<String> numbered = new ArrayList<>();
        for (int index = 0; index < suggestions.size(); index++) {
            numbered.add((index + 1) + ". " + suggestions.get(index));
        }
        return SummarySection.aggregate("summary.month.suggestions",
                monthLabel + "建议：" + String.join(" ", numbered));
    }

    private String percent(int basisPoints) {
        return String.format("%.2f%%", basisPoints / 100.0);
    }
}

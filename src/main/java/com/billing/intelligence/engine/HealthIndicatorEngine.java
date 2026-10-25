package com.billing.intelligence.engine;

import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.BudgetExecution;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.model.HealthIndicator;
import com.billing.intelligence.model.HealthIndicator.DataSufficiency;
import com.billing.intelligence.model.HealthReport;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.intelligence.model.SummarySection;
import com.billing.intelligence.support.BudgetExecutionCalculator;
import com.billing.intelligence.support.MonthFlow;
import com.billing.intelligence.support.RobustStatistics;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 财务健康指标（health-v1，算法规范 §9）。公式与不适用条件严格按规范：
 * 每个指标自带名称、公式、统计范围、数据来源、数值（基点）、数据充足度与评级依据；
 * 数据不足返回 INSUFFICIENT，绝不强行给分。第一版<b>不合成综合健康分</b>。
 *
 * <p>统计范围约定：收支类指标按「本月月初至分析日」计算；趋势与波动使用最近
 * 完整自然月（至少需要账本覆盖 6 个完整月）。支出波动与消费集中度为 v1 增补指标，
 * 公式在验收报告中写明，不覆盖规范既有口径。
 */
public final class HealthIndicatorEngine {
    public static final String VERSION = "health-v1";
    private static final int TREND_MONTHS_REQUIRED = 6;
    private static final int VOLATILITY_MONTHS_REQUIRED = 3;
    private static final int VOLATILITY_MONTHS_USED = 6;

    public AnalysisResult<HealthReport> analyze(PlanningDataset data, AnalysisScope scope,
            LocalDateTime generatedAt) {
        Objects.requireNonNull(data);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(generatedAt);
        return calculate(data, scope, generatedAt);
    }

    private AnalysisResult<HealthReport> calculate(PlanningDataset data, AnalysisScope scope,
            LocalDateTime generatedAt) {
        YearMonth month = YearMonth.from(data.asOf());
        LocalDate asOf = data.asOf();
        PlanningTarget target = data.target();

        List<AnalysisTransaction> flow = data.history().transactions().stream()
                .filter(MonthFlow.flow())
                .sorted(java.util.Comparator.comparing(AnalysisTransaction::transactionTime)
                        .thenComparingLong(AnalysisTransaction::transactionId))
                .toList();
        List<AnalysisTransaction> monthTxns = flow.stream()
                .filter(txn -> MonthFlow.inMonth(txn, month, asOf)).toList();
        Money income = MonthFlow.sum(monthTxns, TxnType.INCOME);
        Money expense = MonthFlow.sum(monthTxns, TxnType.EXPENSE);

        FixedBasis fixed = confirmedFixed(data, month, asOf);
        Optional<BudgetExecution> budget = BudgetExecutionCalculator.forMonth(data.budgets(),
                month, expense, monthTxns, data.categories());
        List<YearMonth> completeMonths = completeMonths(data, month);
        Map<YearMonth, Money> monthlyExpense = monthlyExpense(flow, completeMonths, month);

        List<HealthIndicator> indicators = new ArrayList<>();
        indicators.add(savingsRate(income, expense));
        indicators.add(surplusRate(income, expense));
        indicators.add(fixedExpenseRate(expense, fixed));
        indicators.add(budgetExecutionRate(expense, budget));
        indicators.add(trendChange(completeMonths, monthlyExpense, data));
        indicators.add(expenseVolatility(completeMonths, monthlyExpense));
        indicators.add(concentration(expense, monthTxns));
        indicators.add(goalCompletion());

        List<String> explanations = new ArrayList<>();
        explanations.add("以下指标只反映本系统定义的收支管理情况，不代表家庭真实财富状况或个人信用。");
        explanations.add("每个指标用固定公式计算；数据不足的指标明确标注「数据不足」，不给虚假分数。");
        explanations.add("第一版不合成综合健康分（算法规范 §9：避免用任意权重给家庭贴标签）。");
        explanations.add("收支类指标统计本月月初至分析日；趋势与波动使用最近完整自然月；"
                + "转账、余额调整、作废账单不计入收支。");

        boolean anySufficient = indicators.stream()
                .anyMatch(indicator -> indicator.sufficiency() == DataSufficiency.SUFFICIENT);
        Map<String, String> facts = new TreeMap<>();
        facts.put("统计口径", target == PlanningTarget.FAMILY ? "家庭公开" : "个人");
        facts.put("报告月份", month.toString());
        facts.put("本月计入收支的账单数", Integer.toString(monthTxns.size()));
        facts.put("账本覆盖的完整月数", Integer.toString(completeMonths.size()));
        facts.put("可用指标数", Long.toString(indicators.stream()
                .filter(item -> item.sufficiency() == DataSufficiency.SUFFICIENT).count()));
        AnalysisStatus status = anySufficient ? AnalysisStatus.READY
                : AnalysisStatus.INSUFFICIENT_DATA;
        Evidence evidence = new Evidence(monthTxns.size(), new DateRange(month.atDay(1), asOf),
                facts, monthTxns.stream().map(AnalysisTransaction::transactionId).toList(),
                fixed.ruleIds());
        if (!anySufficient) {
            return new AnalysisResult<>(AnalysisType.HEALTH_INDICATOR, scope, generatedAt,
                    VERSION, AnalysisStatus.INSUFFICIENT_DATA,
                    "数据不足：本月没有收支记录或账本尚未覆盖必需的时间范围，不提供任何指标数值。",
                    evidence, java.util.Optional.empty(), FeedbackState.UNREVIEWED,
                    "先记录几笔账单，或等待账本覆盖更多月份后再查看健康指标。", List.of());
        }
        return new AnalysisResult<>(AnalysisType.HEALTH_INDICATOR, scope, generatedAt, VERSION,
                AnalysisStatus.READY,
                month.getMonthValue() + "月健康指标已生成："
                        + facts.get("可用指标数") + "/" + indicators.size() + " 项可用；"
                        + "数据不足的指标不评级。",
                evidence, java.util.Optional.empty(), FeedbackState.UNREVIEWED,
                "指标只描述收支管理情况；如需原始明细请到账单页按月份查看。",
                List.of(new HealthReport(target, month, asOf, List.copyOf(indicators),
                        List.copyOf(explanations))));
    }

    // ================= 收支类指标（本月月初至分析日） =================

    private HealthIndicator savingsRate(Money income, Money expense) {
        String key = "health.savings-rate";
        String name = "储蓄率";
        String formula = "(本月收入 − 本月支出) ÷ 本月收入 × 100%";
        String scopeText = "本月月初至分析日；转账、余额调整、作废账单不计入";
        String source = "授权账单（正常状态、计入统计）";
        if (!income.isPositive()) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "本月收入为零或为负，储蓄率不适用（规范 §9）。");
        }
        long changeMinor = Math.subtractExact(income.toMinor(), expense.toMinor());
        int value = RobustStatistics.signedScaledRatio(changeMinor, income.toMinor(), 10_000);
        String rating;
        if (value >= 2_000) {
            rating = "储蓄率 " + percent(value) + "，储蓄能力充足。";
        } else if (value >= 0) {
            rating = "储蓄率 " + percent(value) + "，收支大体平衡、略有结余。";
        } else {
            rating = "储蓄率 " + percent(value) + "，入不敷出（负储蓄），建议核对大额支出。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(value), DataSufficiency.SUFFICIENT,
                "本月收入 " + income.format() + "、支出 " + expense.format() + "，样本充足。", rating);
    }

    private HealthIndicator surplusRate(Money income, Money expense) {
        String key = "health.surplus-rate";
        String name = "收支结余率";
        String formula = "(本月收入 − 本月支出) ÷ 本月支出 × 100%";
        String scopeText = "本月月初至分析日；与储蓄率分母不同（规范 §9）";
        String source = "授权账单（正常状态、计入统计）";
        if (!expense.isPositive()) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "本月支出为零，结余率不适用（规范 §9）。");
        }
        long changeMinor = Math.subtractExact(income.toMinor(), expense.toMinor());
        int value = RobustStatistics.signedScaledRatio(changeMinor, expense.toMinor(), 10_000);
        String rating;
        if (value >= 2_000) {
            rating = "结余率 " + percent(value) + "，结余充足。";
        } else if (value >= 0) {
            rating = "结余率 " + percent(value) + "，略有结余。";
        } else {
            rating = "结余率 " + percent(value) + "，支出大于收入。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(value), DataSufficiency.SUFFICIENT,
                "本月支出 " + expense.format() + "，样本充足。", rating);
    }

    private HealthIndicator fixedExpenseRate(Money expense, FixedBasis fixed) {
        String key = "health.fixed-expense-rate";
        String name = "固定支出率";
        String formula = "已确认固定支出 ÷ 本月总支出 × 100%";
        String scopeText = "本月月初至分析日；按真实入账日期归属，未确认草稿与识别候选不计入";
        String source = "授权固定规则期次（CONFIRMED）+ 授权账单";
        if (!expense.isPositive()) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "本月支出为零，固定支出率不适用（规范 §9）。");
        }
        int value = RobustStatistics.scaledRatio(fixed.total().toMinor(), expense.toMinor(), 10_000);
        String rating;
        if (value <= 5_000) {
            rating = "固定支出率 " + percent(value) + "，占比适中，弹性空间较大。";
        } else if (value <= 8_000) {
            rating = "固定支出率 " + percent(value) + "，固定支出偏高，弹性有限。";
        } else {
            rating = "固定支出率 " + percent(value) + "，固定支出占比过高，抗变动能力弱。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(value), DataSufficiency.SUFFICIENT,
                "本月支出 " + expense.format() + "，其中已确认固定支出 "
                        + fixed.total().format() + "（" + fixed.count() + " 笔）。", rating);
    }

    private HealthIndicator budgetExecutionRate(Money expense, Optional<BudgetExecution> budget) {
        String key = "health.budget-execution";
        String name = "预算执行率";
        String formula = "计入预算的支出 ÷ 预算额 × 100%（优先总预算，否则汇总分类预算，不双重计数）";
        String scopeText = "本月月初至分析日";
        String source = "授权预算 + 授权账单";
        if (budget.isEmpty()) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "本月没有适用的预算（规范 §9：无预算时不适用）。");
        }
        BudgetExecution execution = budget.get();
        BudgetExecution risk = execution.mostSevereComponent();
        String basis = execution.totalBudget() ? "总预算"
                : execution.budgetId() == 0 ? "互不重叠的分类预算汇总" : "单项分类预算";
        String riskPrefix = execution.components().isEmpty() ? "已用 " : "最严重预算分项已用 ";
        String rating;
        if (risk.level() == com.billing.intelligence.model.ForecastBudgetRisk.Level.SEVERE) {
            rating = riskPrefix + percent(risk.utilizationBasisPoints()) + "，严重超支（达到该预算 "
                    + risk.severePercent() + "% 提醒线）。";
        } else if (risk.level()
                == com.billing.intelligence.model.ForecastBudgetRisk.Level.OVER_BUDGET) {
            rating = riskPrefix + percent(risk.utilizationBasisPoints()) + "，已超支（达到该预算 "
                    + risk.alertPercent() + "% 提醒线）。";
        } else if (risk.level()
                == com.billing.intelligence.model.ForecastBudgetRisk.Level.WARNING) {
            rating = riskPrefix + percent(risk.utilizationBasisPoints()) + "，已达自身提醒线（"
                    + risk.warnPercent() + "%），注意控制。";
        } else {
            rating = riskPrefix + percent(risk.utilizationBasisPoints()) + "，在自身提醒线以内。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(execution.utilizationBasisPoints()),
                DataSufficiency.SUFFICIENT,
                basis + " " + execution.budgetAmount().format() + "，已计入支出 "
                        + execution.countedExpense().format() + "。"
                        + (execution.components().isEmpty() ? "" : "汇总使用率与分项风险分别展示，风险取各预算自身阈值下最严重分项。"), rating);
    }

    // ================= 趋势与波动（完整自然月） =================

    private HealthIndicator trendChange(List<YearMonth> completeMonths,
            Map<YearMonth, Money> monthlyExpense, PlanningDataset data) {
        String key = "health.expense-trend";
        String name = "支出趋势变化";
        String formula = "最近 3 个完整月支出中位数 ÷ 前 3 个完整月支出中位数 − 1";
        String scopeText = "最近 6 个完整自然月（按月聚合支出，零支出月计入）";
        String source = "授权账单（正常状态、计入统计）";
        if (completeMonths.size() < TREND_MONTHS_REQUIRED) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "账本完整月不足 6 个（当前 " + completeMonths.size() + " 个），趋势不适用（规范 §9）。");
        }
        List<Long> recent = lastMonths(monthlyExpense, completeMonths, 3);
        List<Long> prior = priorMonths(monthlyExpense, completeMonths, 3);
        long recentMedian = RobustStatistics.median(recent);
        long priorMedian = RobustStatistics.median(prior);
        if (priorMedian <= 0) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "前 3 个月支出中位数为 0，趋势变化不适用（规范 §9）。");
        }
        int value = RobustStatistics.signedScaledRatio(recentMedian - priorMedian, priorMedian,
                10_000);
        String rating;
        if (value <= 0) {
            rating = "支出趋势 " + percent(value) + "，平稳或下降。";
        } else if (value <= 2_000) {
            rating = "支出趋势 " + percent(value) + "，温和上升。";
        } else {
            rating = "支出趋势 " + percent(value) + "，明显上升，建议核对大额分类。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(value), DataSufficiency.SUFFICIENT,
                "近 3 月中位数 " + Money.ofMinor(recentMedian).format() + "，前 3 月中位数 "
                        + Money.ofMinor(priorMedian).format() + "。", rating);
    }

    private HealthIndicator expenseVolatility(List<YearMonth> completeMonths,
            Map<YearMonth, Money> monthlyExpense) {
        String key = "health.expense-volatility";
        String name = "支出波动程度";
        String formula = "最近完整月支出序列的 MAD ÷ 中位数 × 100%";
        String scopeText = "最近 " + VOLATILITY_MONTHS_USED + " 个完整自然月（不足时用全部完整月）";
        String source = "授权账单（正常状态、计入统计）";
        List<YearMonth> usable = completeMonths.size() > VOLATILITY_MONTHS_USED
                ? completeMonths.subList(completeMonths.size() - VOLATILITY_MONTHS_USED,
                        completeMonths.size())
                : completeMonths;
        if (usable.size() < VOLATILITY_MONTHS_REQUIRED) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "完整月不足 " + VOLATILITY_MONTHS_REQUIRED + " 个（当前 " + usable.size()
                            + " 个），波动不可靠，不给分。");
        }
        List<Long> values = usable.stream().map(item -> monthlyExpense.getOrDefault(item,
                Money.ofMinor(0)).toMinor()).toList();
        long median = RobustStatistics.median(values);
        if (median <= 0) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "完整月支出中位数为 0，波动无法定义，不给分。");
        }
        long mad = RobustStatistics.medianAbsoluteDeviation(values, median);
        int value = RobustStatistics.scaledRatio(mad, median, 10_000);
        String rating;
        if (value <= 1_500) {
            rating = "波动 " + percent(value) + "，月度支出稳定。";
        } else if (value <= 3_000) {
            rating = "波动 " + percent(value) + "，支出波动明显。";
        } else {
            rating = "波动 " + percent(value) + "，支出波动较大，建议关注是否有大额非日常消费。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(value), DataSufficiency.SUFFICIENT,
                "完整月 " + usable.size() + " 个，支出中位数 " + Money.ofMinor(median).format()
                        + "。", rating);
    }

    private HealthIndicator concentration(Money expense, List<AnalysisTransaction> monthTxns) {
        String key = "health.expense-concentration";
        String name = "消费集中程度";
        String formula = "本月支出前三分类合计 ÷ 本月总支出 × 100%";
        String scopeText = "本月月初至分析日，按一级分类聚合";
        String source = "授权账单（正常状态、计入统计）";
        if (!expense.isPositive()) {
            return HealthIndicator.insufficient(key, name, formula, scopeText, source,
                    "本月支出为零，集中度不适用。");
        }
        Map<Long, Long> byRoot = monthTxns.stream()
                .filter(txn -> txn.transactionType() == TxnType.EXPENSE)
                .collect(Collectors.groupingBy(txn -> txn.rootCategoryId() == null
                        ? Long.valueOf(-1) : txn.rootCategoryId(), Collectors.summingLong(
                                txn -> txn.amount().toMinor())));
        List<Long> topAmounts = byRoot.values().stream()
                .sorted(java.util.Comparator.reverseOrder())
                .limit(3).toList();
        long topSum = topAmounts.stream().mapToLong(Long::longValue).sum();
        int value = RobustStatistics.scaledRatio(topSum, expense.toMinor(), 10_000);
        String rating;
        if (value <= 6_000) {
            rating = "前三分类占 " + percent(value) + "，消费分散。";
        } else if (value <= 8_500) {
            rating = "前三分类占 " + percent(value) + "，消费较为集中。";
        } else {
            rating = "前三分类占 " + percent(value) + "，高度集中，少数分类主导支出。";
        }
        return new HealthIndicator(key, name, formula, scopeText, source,
                java.util.Optional.of(value), DataSufficiency.SUFFICIENT,
                "本月支出 " + expense.format() + "，覆盖 " + byRoot.size() + " 个一级分类。", rating);
    }

    private HealthIndicator goalCompletion() {
        return HealthIndicator.insufficient("health.goal-completion", "目标完成率",
                "已储蓄金额 ÷ 目标金额 × 100%",
                "储蓄目标（按目标可见性）",
                "授权储蓄目标查询（v1 未接入）",
                "储蓄目标尚未接入授权分析数据源，v1 暂不计算（规范 §9：无目标时不适用）。");
    }

    // ================= 夹具与口径辅助 =================

    private record FixedBasis(Money total, int count, List<Long> ruleIds) {
        static final FixedBasis EMPTY = new FixedBasis(Money.ofMinor(0), 0, List.of());
    }

    /** 已确认固定支出使用真实统计支出与入账日期，与分母及 summary-v1 同口径。 */
    private FixedBasis confirmedFixed(PlanningDataset data, YearMonth month, LocalDate asOf) {
        java.util.Set<Long> visibleRuleIds = data.rules().stream()
                .filter(rule -> data.target().includes(rule.ownerMemberId(), rule.visibility(),
                        data.memberId()))
                .map(rule -> rule.rule().id()).filter(Objects::nonNull).collect(Collectors.toSet());
        if (visibleRuleIds.isEmpty()) {
            return FixedBasis.EMPTY;
        }
        Map<Long, AnalysisTransaction> txnById = data.history().transactions().stream()
                .filter(txn -> data.target().includes(txn.ownerMemberId(), txn.visibility(), data.memberId()))
                .collect(Collectors.toMap(AnalysisTransaction::transactionId,
                        java.util.function.Function.identity(), (first, second) -> first));
        List<com.billing.intelligence.model.AnalysisOccurrence> confirmed =
                data.occurrences().stream()
                        .filter(occurrence -> occurrence.status()
                                == com.billing.domain.OccurrenceStatus.CONFIRMED)
                        .filter(occurrence -> visibleRuleIds.contains(occurrence.ruleId()))
                        .toList();
        if (confirmed.isEmpty()) {
            return FixedBasis.EMPTY;
        }
        long minor = 0;
        java.util.Set<Long> countedTransactions = new java.util.HashSet<>();
        List<Long> ruleIds = new ArrayList<>();
        for (com.billing.intelligence.model.AnalysisOccurrence occurrence : confirmed) {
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
        return new FixedBasis(Money.ofMinor(minor), countedTransactions.size(), List.copyOf(ruleIds));
    }

    /** 账本覆盖的完整自然月：从首笔账单所在月到上一个完整月。 */
    private List<YearMonth> completeMonths(PlanningDataset data, YearMonth currentMonth) {
        List<AnalysisTransaction> flow = data.history().transactions().stream()
                .filter(MonthFlow.flow()).toList();
        if (flow.isEmpty()) {
            return List.of();
        }
        YearMonth first = flow.stream()
                .map(txn -> YearMonth.from(txn.transactionTime()))
                .min(java.util.Comparator.naturalOrder())
                .orElseThrow();
        YearMonth lastComplete = currentMonth.minusMonths(1);
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth item = first; !item.isAfter(lastComplete); item = item.plusMonths(1)) {
            months.add(item);
        }
        return List.copyOf(months);
    }

    private Map<YearMonth, Money> monthlyExpense(List<AnalysisTransaction> flow,
            List<YearMonth> completeMonths, YearMonth currentMonth) {
        Map<YearMonth, Money> result = new TreeMap<>();
        for (YearMonth item : completeMonths) {
            result.put(item, Money.ofMinor(0));
        }
        for (AnalysisTransaction txn : flow) {
            YearMonth item = YearMonth.from(txn.transactionTime());
            if (result.containsKey(item) && txn.transactionType() == TxnType.EXPENSE) {
                result.put(item, result.get(item).add(txn.amount()));
            }
        }
        return result;
    }

    private List<Long> lastMonths(Map<YearMonth, Money> monthlyExpense,
            List<YearMonth> completeMonths, int count) {
        return completeMonths.subList(completeMonths.size() - count, completeMonths.size())
                .stream().map(item -> monthlyExpense.getOrDefault(item, Money.ofMinor(0)).toMinor())
                .toList();
    }

    private List<Long> priorMonths(Map<YearMonth, Money> monthlyExpense,
            List<YearMonth> completeMonths, int count) {
        return completeMonths.subList(completeMonths.size() - count * 2,
                completeMonths.size() - count).stream()
                .map(item -> monthlyExpense.getOrDefault(item, Money.ofMinor(0)).toMinor())
                .toList();
    }

    private String percent(int basisPoints) {
        return String.format("%.2f%%", basisPoints / 100.0);
    }
}

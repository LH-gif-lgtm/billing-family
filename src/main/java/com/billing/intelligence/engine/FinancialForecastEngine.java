package com.billing.intelligence.engine;

import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurringRule;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisOccurrence;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.model.ForecastBudgetRisk;
import com.billing.intelligence.model.ForecastRange;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningRule;
import com.billing.intelligence.support.RemarkNormalizer;
import com.billing.intelligence.support.RobustStatistics;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/** Local month-end projection using authorized actuals and robust historical remainder samples. */
public final class FinancialForecastEngine {
    public static final String VERSION = "forecast-v1";
    private static final int HISTORY_MONTHS = 6;
    private static final int MIN_HISTORY_MONTHS = 3;
    private static final int MIN_ELAPSED_DAYS = 3;

    public AnalysisResult<MonthForecast> analyze(PlanningDataset input, AnalysisScope scope,
            LocalDateTime generatedAt) {
        PlanningDataset data = scoped(Objects.requireNonNull(input));
        LocalDate today = data.asOf();
        YearMonth month = YearMonth.from(today);
        List<AnalysisTransaction> transactions = data.history().transactions().stream()
                .filter(txn -> txn.countsInStatistics() && txn.transactionType().isIncomeOrExpense())
                .filter(txn -> !txn.transactionTime().toLocalDate().isAfter(today)).toList();
        Map<YearMonth, List<AnalysisTransaction>> byMonth = groupByMonth(transactions);
        List<AnalysisTransaction> current = byMonth.getOrDefault(month, List.of());
        Money actualIncome = sum(current, txn -> txn.transactionType() == TxnType.INCOME);
        Money actualExpense = sum(current, AnalysisTransaction::isAnalyzableExpense);
        Set<Long> confirmedIds = new HashSet<>();
        for (AnalysisOccurrence occurrence : data.occurrences()) {
            if (occurrence.confirmedTransactionId() != null) {
                confirmedIds.add(occurrence.confirmedTransactionId());
            }
        }
        List<YearMonth> historyMonths = historicalMonths(data, month, byMonth);
        List<String> explanations = new ArrayList<>();
        explanations.add("实际收支仅统计截至分析日的正常授权账单；转账和余额调整不计入。");
        explanations.add("收入仅含已发生收入与可见的未来固定收入；退款按现有收入口径保留，不抵扣支出。");
        List<Upcoming> upcoming = upcoming(data, current, explanations);
        Money fixedIncome = sumUpcoming(upcoming, TxnType.INCOME, item -> true);
        Money fixedExpense = sumUpcoming(upcoming, TxnType.EXPENSE, item -> true);
        boolean reliable = historyMonths.size() >= MIN_HISTORY_MONTHS
                && today.getDayOfMonth() >= MIN_ELAPSED_DAYS;
        Optional<ForecastRange> future = Optional.empty();
        Optional<ForecastRange> total = Optional.empty();
        Optional<ForecastRange> income = Optional.empty();
        Optional<ForecastRange> net = Optional.empty();
        List<ForecastBudgetRisk> risks = List.of();
        if (reliable) {
            ForecastRange variable = historicalRange(historyMonths, byMonth, confirmedIds, today,
                    txn -> true);
            ForecastRange futureValue = add(variable, fixedExpense);
            ForecastRange totalValue = add(futureValue, actualExpense);
            Money expectedIncome = actualIncome.add(fixedIncome);
            future = Optional.of(futureValue);
            total = Optional.of(totalValue);
            income = Optional.of(new ForecastRange(expectedIncome, expectedIncome));
            net = Optional.of(new ForecastRange(expectedIncome.subtract(totalValue.upper()),
                    expectedIncome.subtract(totalValue.lower())));
            risks = budgetRisks(data, transactions, current, upcoming, historyMonths, byMonth,
                    confirmedIds, today);
            explanations.add("取最近六个自然月中至少三个完整且有支出记录的月份，比较相同月内进度后的非固定支出。");
            explanations.add(historyMonths.size() >= 4
                    ? "预测范围取历史剩余支出的 P25～P75；这是经验范围，不是保证或统计置信区间。"
                    : "三个历史样本使用中位数±1.4826×MAD，下界不低于零；这是经验范围，不是保证。");
        } else {
            explanations.add("可靠预测要求至少三个完整且有支出记录的历史月，且本月已过至少三天；当前仅展示实际收支与已知固定待发生金额。");
        }
        MonthForecast forecast = new MonthForecast(month, today, month.lengthOfMonth()
                - today.getDayOfMonth(), actualIncome, actualExpense, fixedIncome, fixedExpense,
                future, total, income, net, historyMonths.size(), risks, explanations);
        Evidence evidence = new Evidence(transactions.size(), data.history().loadedRange(),
                Map.of("completeHistoryMonths", Integer.toString(historyMonths.size()),
                        "elapsedDays", Integer.toString(today.getDayOfMonth()),
                        "remainingDays", Integer.toString(forecast.remainingDays()),
                        "target", data.target().name(),
                        "method", "自然月进度后的非固定支出稳健区间+未来固定收支"),
                transactions.stream().map(AnalysisTransaction::transactionId).sorted().toList(),
                upcoming.stream().map(Upcoming::ruleId).distinct().sorted().toList());
        return new AnalysisResult<>(AnalysisType.MONTH_END_FORECAST, scope, generatedAt, VERSION,
                reliable ? AnalysisStatus.READY : AnalysisStatus.INSUFFICIENT_DATA,
                reliable ? "已生成月末支出、结余范围及预算风险。" : "历史或月内样本不足，暂不能可靠预测。",
                evidence, reliable ? Optional.of(historyMonths.size() >= 6
                        ? Confidence.HIGH : Confidence.MEDIUM) : Optional.empty(),
                FeedbackState.UNREVIEWED, "请核对未来固定收支，预测不会修改实际账单、余额或预算。",
                List.of(forecast));
    }

    private PlanningDataset scoped(PlanningDataset input) {
        List<AnalysisTransaction> transactions = input.history().transactions().stream()
                .filter(txn -> input.target().includes(txn.ownerMemberId(), txn.visibility(),
                        input.memberId())).toList();
        List<PlanningRule> rules = input.rules().stream()
                .filter(rule -> input.target().includes(rule.ownerMemberId(), rule.visibility(),
                        input.memberId())).toList();
        Set<Long> ruleIds = new HashSet<>();
        for (PlanningRule rule : rules) {
            if (rule.rule().id() != null) {
                ruleIds.add(rule.rule().id());
            }
        }
        return new PlanningDataset(new AnalysisDataset(input.history().requestedRange(),
                input.history().loadedRange(), transactions, List.of()), input.categories(),
                input.budgets().stream().filter(budget -> input.target().includes(
                        budget.ownerMemberId(), budget.visibility(), input.memberId())).toList(),
                rules, input.occurrences().stream().filter(occurrence -> ruleIds.contains(
                        occurrence.ruleId())).toList(), input.asOf(), input.target(), input.memberId());
    }

    private Map<YearMonth, List<AnalysisTransaction>> groupByMonth(List<AnalysisTransaction> txns) {
        Map<YearMonth, List<AnalysisTransaction>> result = new HashMap<>();
        for (AnalysisTransaction txn : txns) {
            result.computeIfAbsent(YearMonth.from(txn.transactionTime()), key -> new ArrayList<>())
                    .add(txn);
        }
        return result;
    }

    private List<YearMonth> historicalMonths(PlanningDataset data, YearMonth current,
            Map<YearMonth, List<AnalysisTransaction>> byMonth) {
        List<YearMonth> result = new ArrayList<>();
        DateRange loaded = data.history().loadedRange();
        for (int offset = HISTORY_MONTHS; offset >= 1; offset--) {
            YearMonth candidate = current.minusMonths(offset);
            if (loaded.contains(candidate.atDay(1)) && loaded.contains(candidate.atEndOfMonth())
                    && byMonth.getOrDefault(candidate, List.of()).stream()
                            .anyMatch(AnalysisTransaction::isAnalyzableExpense)) {
                result.add(candidate);
            }
        }
        return result;
    }

    private ForecastRange historicalRange(List<YearMonth> months,
            Map<YearMonth, List<AnalysisTransaction>> byMonth, Set<Long> confirmedIds,
            LocalDate today, Predicate<AnalysisTransaction> category) {
        List<Long> samples = new ArrayList<>();
        for (YearMonth month : months) {
            int elapsed = (today.getDayOfMonth() * month.lengthOfMonth()
                    + today.lengthOfMonth() - 1) / today.lengthOfMonth();
            long sample = 0;
            for (AnalysisTransaction txn : byMonth.getOrDefault(month, List.of())) {
                if (txn.isAnalyzableExpense() && category.test(txn)
                        && txn.transactionTime().getDayOfMonth() > elapsed
                        && txn.source() != TxnSource.RECURRING
                        && !confirmedIds.contains(txn.transactionId())) {
                    sample = Math.addExact(sample, txn.amount().toMinor());
                }
            }
            samples.add(sample);
        }
        long lower;
        long upper;
        if (samples.size() >= 4) {
            lower = RobustStatistics.percentile(samples, 25);
            upper = RobustStatistics.percentile(samples, 75);
        } else {
            long median = RobustStatistics.median(samples);
            long mad = RobustStatistics.medianAbsoluteDeviation(samples, median);
            long spread = BigInteger.valueOf(mad).multiply(BigInteger.valueOf(14_826L))
                    .divide(BigInteger.valueOf(10_000L)).longValueExact();
            lower = Math.max(0, median - spread);
            upper = Math.addExact(median, spread);
        }
        return new ForecastRange(Money.ofMinor(lower), Money.ofMinor(upper));
    }

    private List<Upcoming> upcoming(PlanningDataset data, List<AnalysisTransaction> current,
            List<String> explanations) {
        Map<OccurrenceKey, AnalysisOccurrence> occurrences = new HashMap<>();
        for (AnalysisOccurrence occurrence : data.occurrences()) {
            occurrences.put(new OccurrenceKey(occurrence.ruleId(), occurrence.dueDate()), occurrence);
        }
        Map<ManualKey, List<LocalDate>> possiblePrepayments = new HashMap<>();
        for (AnalysisTransaction txn : current) {
            if (txn.source() != TxnSource.RECURRING && !txn.normalizedRemark().isBlank()) {
                possiblePrepayments.computeIfAbsent(new ManualKey(txn.accountId(), txn.transactionType(),
                        txn.categoryId(), txn.amount(), txn.normalizedRemark()), ignored -> new ArrayList<>())
                        .add(txn.transactionTime().toLocalDate());
            }
        }
        List<Upcoming> result = new ArrayList<>();
        int suppressed = 0;
        LocalDate end = YearMonth.from(data.asOf()).atEndOfMonth();
        List<PlanningRule> ordered = data.rules().stream()
                .sorted(Comparator.comparing(planning -> planning.rule().id(),
                        Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        for (PlanningRule planning : ordered) {
            RecurringRule rule = planning.rule();
            if (!rule.canGenerate() || rule.id() == null) {
                continue;
            }
            int index = rule.indexAtOrAfter(data.asOf().plusDays(1));
            LocalDate due = rule.occurrenceAt(index);
            while (!due.isAfter(end) && (rule.endDate() == null || !due.isAfter(rule.endDate()))) {
                AnalysisOccurrence occurrence = occurrences.get(new OccurrenceKey(rule.id(), due));
                boolean terminal = occurrence != null && occurrence.status() != OccurrenceStatus.PENDING;
                boolean processedWithoutVisibleOccurrence = occurrence == null
                        && rule.nextDueDate() != null && due.isBefore(rule.nextDueDate());
                Money expected = occurrence == null ? rule.amount() : occurrence.amount();
                String description = RemarkNormalizer.normalize(rule.remark() == null
                        || rule.remark().isBlank() ? rule.name() : rule.remark());
                ManualKey manual = new ManualKey(rule.accountId(), rule.txnType(), rule.categoryId(),
                        expected, description);
                List<LocalDate> matchingDates = description.isBlank() ? List.of()
                        : possiblePrepayments.getOrDefault(manual, List.of());
                LocalDate previousDue = index == 0 ? LocalDate.MIN
                        : rule.occurrenceAt(index - 1);
                LocalDate occurrenceDate = due;
                Optional<LocalDate> prepaymentDate = matchingDates.stream()
                        .filter(day -> day.isAfter(previousDue)
                                && ChronoUnit.DAYS.between(day, occurrenceDate) <= 3)
                        .min(Comparator.naturalOrder());
                if (terminal || processedWithoutVisibleOccurrence) {
                    suppressed++;
                } else if (prepaymentDate.isPresent()) {
                    matchingDates.remove(prepaymentDate.get());
                    suppressed++;
                } else {
                    result.add(new Upcoming(rule.id(), rule.txnType(), rule.categoryId(), expected));
                }
                due = rule.occurrenceAt(++index);
            }
        }
        explanations.add("未来固定收支只纳入分析日之后至月底的启用规则；已确认、跳过、过期及暂停/结束规则不追加。");
        if (suppressed > 0) {
            explanations.add("有" + suppressed + "个期次已处理，或在上期到期日之后且本期到期前三天内存在同账户、分类、金额和描述的疑似预付款，保守排除并需人工核对；较早期次付款不会抵扣未来期次。");
        }
        return result;
    }

    private List<ForecastBudgetRisk> budgetRisks(PlanningDataset data,
            List<AnalysisTransaction> transactions, List<AnalysisTransaction> current,
            List<Upcoming> upcoming, List<YearMonth> historyMonths,
            Map<YearMonth, List<AnalysisTransaction>> byMonth, Set<Long> confirmedIds, LocalDate today) {
        Map<Long, Long> categoryRoots = new HashMap<>();
        for (Category category : data.categories()) {
            if (category.id() != null) {
                categoryRoots.put(category.id(), category.isRoot() ? category.id() : category.parentId());
            }
        }
        List<ForecastBudgetRisk> result = new ArrayList<>();
        for (var planning : data.budgets()) {
            Budget budget = planning.budget();
            if (!budget.isActive() || budget.id() == null
                    || !budget.periodType().keyOf(today).equals(budget.periodKey())) {
                continue;
            }
            Predicate<AnalysisTransaction> matches = txn -> budget.categoryId() == null
                    || Objects.equals(budget.categoryId(), txn.categoryId())
                    || Objects.equals(budget.categoryId(), txn.rootCategoryId());
            Money actual = budget.periodType() == BudgetPeriod.MONTH
                    ? sum(current, txn -> txn.isAnalyzableExpense() && matches.test(txn))
                    : sum(transactions, txn -> txn.isAnalyzableExpense() && matches.test(txn)
                            && txn.transactionTime().getYear() == today.getYear());
            Money fixed = sumUpcoming(upcoming, TxnType.EXPENSE, item -> budget.categoryId() == null
                    || Objects.equals(budget.categoryId(), item.categoryId())
                    || Objects.equals(budget.categoryId(), categoryRoots.get(item.categoryId())));
            ForecastRange projection = add(add(historicalRange(historyMonths, byMonth,
                    confirmedIds, today, matches), fixed), actual);
            ForecastBudgetRisk.Level level = riskLevel(projection.upper(), budget);
            String explanation = budget.periodType() == BudgetPeriod.YEAR
                    ? "年度预算仅比较年初至本月末的预计累计支出，不代表全年预测。"
                    : "本月预计支出上界与该预算自身提醒/超支/严重阈值逐项比较。";
            result.add(new ForecastBudgetRisk(budget.id(), budget.periodType(), budget.periodKey(),
                    budget.categoryId(), budget.amount(), projection, level, explanation));
        }
        result.sort(Comparator.comparingLong(ForecastBudgetRisk::budgetId));
        return result;
    }

    private ForecastBudgetRisk.Level riskLevel(Money upper, Budget budget) {
        if (reaches(upper, budget.amount(), budget.severePercent())) {
            return ForecastBudgetRisk.Level.SEVERE;
        }
        if (reaches(upper, budget.amount(), budget.alertPercent())) {
            return ForecastBudgetRisk.Level.OVER_BUDGET;
        }
        if (reaches(upper, budget.amount(), budget.warnPercent())) {
            return ForecastBudgetRisk.Level.WARNING;
        }
        return ForecastBudgetRisk.Level.WITHIN_BUDGET;
    }

    private boolean reaches(Money value, Money limit, int threshold) {
        return BigInteger.valueOf(value.toMinor()).multiply(BigInteger.valueOf(100L))
                .compareTo(BigInteger.valueOf(limit.toMinor()).multiply(BigInteger.valueOf(threshold))) >= 0;
    }

    private Money sum(List<AnalysisTransaction> transactions, Predicate<AnalysisTransaction> predicate) {
        Money result = Money.ZERO;
        for (AnalysisTransaction txn : transactions) {
            if (predicate.test(txn)) {
                result = result.add(txn.amount());
            }
        }
        return result;
    }

    private Money sumUpcoming(List<Upcoming> upcoming, TxnType type, Predicate<Upcoming> predicate) {
        Money result = Money.ZERO;
        for (Upcoming item : upcoming) {
            if (item.type() == type && predicate.test(item)) {
                result = result.add(item.amount());
            }
        }
        return result;
    }

    private ForecastRange add(ForecastRange range, Money value) {
        return new ForecastRange(range.lower().add(value), range.upper().add(value));
    }

    private record OccurrenceKey(long ruleId, LocalDate dueDate) { }
    private record ManualKey(long accountId, TxnType type, Long categoryId, Money amount,
                             String description) { }
    private record Upcoming(long ruleId, TxnType type, Long categoryId, Money amount) { }
}

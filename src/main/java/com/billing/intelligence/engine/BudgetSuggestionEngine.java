package com.billing.intelligence.engine;

import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurringRule;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisOccurrence;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.BudgetSuggestion;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.model.PlanningBudget;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningRule;
import com.billing.intelligence.support.FindingKeys;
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

/** Integer-only, scope-specific next-month budget estimates from recent complete months. */
public final class BudgetSuggestionEngine {
    public static final String VERSION = "budget-v1";
    private static final int MIN_MONTHS = 3;
    private static final int MAX_MONTHS = 6;

    public AnalysisResult<BudgetSuggestion> analyze(PlanningDataset data, AnalysisScope scope,
            LocalDateTime generatedAt) {
        Objects.requireNonNull(data);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(generatedAt);
        try {
            return calculate(data, scope, generatedAt);
        } catch (ArithmeticException e) {
            return AnalysisResult.unavailable(AnalysisType.BUDGET_SUGGESTION, scope, generatedAt,
                    VERSION, AnalysisStatus.FAILED,
                    "历史汇总或建议金额超过现有预算允许的金额范围，请缩小分析范围后人工制定预算。");
        }
    }

    private AnalysisResult<BudgetSuggestion> calculate(PlanningDataset data, AnalysisScope scope,
            LocalDateTime generatedAt) {
        YearMonth lastMonth = YearMonth.from(data.asOf()).minusMonths(1);
        LocalDate earliest = lastMonth.minusMonths(MAX_MONTHS - 1L).atDay(1);
        List<AnalysisTransaction> history = data.history().transactions().stream()
                .filter(row -> data.target().includes(row.ownerMemberId(), row.visibility(),
                        data.memberId()))
                .filter(AnalysisTransaction::isAnalyzableExpense)
                .filter(row -> !row.transactionTime().toLocalDate().isBefore(earliest)
                        && !row.transactionTime().toLocalDate().isAfter(lastMonth.atEndOfMonth()))
                .sorted(Comparator.comparing(AnalysisTransaction::transactionTime)
                        .thenComparingLong(AnalysisTransaction::transactionId))
                .toList();
        int observedMonths = (int) history.stream().map(row -> YearMonth.from(row.transactionTime()))
                .distinct().count();
        if (observedMonths < MIN_MONTHS) {
            return new AnalysisResult<>(AnalysisType.BUDGET_SUGGESTION, scope, generatedAt, VERSION,
                    AnalysisStatus.INSUFFICIENT_DATA,
                    "最近 6 个完整月中实际有支出记录的月份不足 3 个，暂不提供精确预算建议。",
                    new Evidence(history.size(), new DateRange(earliest, lastMonth.atEndOfMonth()),
                            Map.of("实际记录月份", Integer.toString(observedMonths),
                                    "最低要求", "至少 3 个完整自然月有有效支出记录"),
                            history.stream().map(AnalysisTransaction::transactionId).toList(), List.of()),
                    Optional.empty(), FeedbackState.UNREVIEWED,
                    "继续记账；尚未观察的历史空白月份不会被假定为零支出。", List.of());
        }

        YearMonth firstMonth = YearMonth.from(history.getFirst().transactionTime());
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth month = firstMonth; !month.isAfter(lastMonth); month = month.plusMonths(1)) {
            months.add(month);
        }
        Map<Long, Category> categoryById = new HashMap<>();
        data.categories().stream().filter(category -> category.id() != null)
                .forEach(category -> categoryById.put(category.id(), category));
        Map<Long, Map<YearMonth, Long>> buckets = new TreeMap<>();
        Map<YearMonth, Long> totalMonthly = new TreeMap<>();
        long historyAmount = 0;
        for (AnalysisTransaction row : history) {
            long root = row.rootCategoryId() == null ? 0L : row.rootCategoryId();
            YearMonth month = YearMonth.from(row.transactionTime());
            buckets.computeIfAbsent(root, ignored -> new TreeMap<>())
                    .merge(month, row.amount().toMinor(), Math::addExact);
            totalMonthly.merge(month, row.amount().toMinor(), Math::addExact);
            historyAmount = Math.addExact(historyAmount, row.amount().toMinor());
        }

        YearMonth targetMonth = YearMonth.from(data.asOf()).plusMonths(1);
        Map<Long, Long> fixedByRoot = fixedExpenseBasis(data, targetMonth, categoryById);
        fixedByRoot.keySet().forEach(root -> buckets.putIfAbsent(root, new TreeMap<>()));
        List<BudgetSuggestion> suggestions = new ArrayList<>();
        long partitionSuggestion = 0;
        long recommendedCoverage = 0;
        int suppressedBucketMonths = 0;
        int incompleteBuckets = 0;
        boolean unsupportedSparseBucket = false;
        for (Map.Entry<Long, Map<YearMonth, Long>> entry : buckets.entrySet()) {
            Stats stats = statistics(months, entry.getValue());
            long rootId = entry.getKey();
            long fixedBasis = fixedByRoot.getOrDefault(rootId, 0L);
            long suggested = Math.max(stats.suggested(), fixedBasis);
            partitionSuggestion = Math.addExact(partitionSuggestion, suggested);
            suppressedBucketMonths += stats.suppressed();
            Category root = categoryById.get(rootId);
            boolean eligible = root != null && root.isRoot() && root.isSelectable()
                    && !root.excludeFromStats() && root.type() == CategoryType.EXPENSE
                    && entry.getValue().size() >= MIN_MONTHS && suggested > 0;
            if (!eligible) {
                incompleteBuckets++;
                unsupportedSparseBucket |= !entry.getValue().isEmpty() && suggested == 0;
                continue;
            }
            long covered = entry.getValue().values().stream().reduce(0L, Math::addExact);
            recommendedCoverage = Math.addExact(recommendedCoverage, covered);
            suggestions.add(suggestion(data, targetMonth, rootId, root.name(), stats, suggested,
                    fixedBasis, entry.getValue().size(), 10_000,
                    "按互不重叠的一级分类汇总，包含该分类的二级分类。"));
        }

        long fixedTotal = fixedByRoot.values().stream().reduce(0L, Math::addExact);
        Optional<Budget> existingTotal = existingBudget(data, targetMonth, null);
        if (existingTotal.isEmpty() && unsupportedSparseBucket) {
            return new AnalysisResult<>(AnalysisType.BUDGET_SUGGESTION, scope, generatedAt,
                    VERSION, AnalysisStatus.INSUFFICIENT_DATA,
                    "部分分类支出过于稀疏，无法将分类基准可靠汇总为新总预算，暂不提供精确金额。",
                    new Evidence(history.size(), new DateRange(firstMonth.atDay(1), lastMonth.atEndOfMonth()),
                            Map.of("实际记录月份", Integer.toString(observedMonths),
                                    "分类限制", "低频分类的零分位数不等同于未来无需预算"),
                            history.stream().map(AnalysisTransaction::transactionId).toList(), List.of()),
                    Optional.empty(), FeedbackState.UNREVIEWED,
                    "人工评估低频或季节性支出；有足够分类历史后重新分析。", List.of());
        }
        Stats totalStats = statistics(months, totalMonthly);
        long totalSuggested = existingTotal.isPresent()
                ? Math.max(totalStats.suggested(), fixedTotal)
                : Math.max(partitionSuggestion, fixedTotal);
        int coverage = RobustStatistics.scaledRatio(recommendedCoverage, historyAmount, 10_000);
        String totalBasis = existingTotal.isPresent()
                ? "已有总预算：独立比较历史总支出基准，不累加任何分类预算金额。"
                : "尚无总预算：采用互不重叠的一级分类桶建议之和；未分类、停用分类或样本不足分类的历史基准仍保留在总额内。";
        totalBasis += "可单独推荐分类的历史金额覆盖率为 " + coverage + "/10000。";
        if (incompleteBuckets > 0) {
            totalBasis += "其中 " + incompleteBuckets + " 个分类桶尚不能生成可采纳的分类建议，请人工分配。";
        }
        Stats chosenTotalStats = existingTotal.isPresent() ? totalStats
                : new Stats(totalStats.median(), totalStats.p60(), partitionSuggestion,
                        suppressedBucketMonths, totalStats.highVariation());
        BudgetSuggestion total = suggestion(data, targetMonth, null, "总预算", chosenTotalStats,
                totalSuggested, fixedTotal, observedMonths, coverage, totalBasis);
        suggestions.addFirst(total);

        boolean possibleRefund = data.history().transactions().stream()
                .filter(row -> data.target().includes(row.ownerMemberId(), row.visibility(),
                        data.memberId()))
                .anyMatch(row -> row.transactionType() == TxnType.INCOME
                        && row.countsInStatistics()
                        && !row.transactionTime().toLocalDate().isBefore(firstMonth.atDay(1))
                        && !row.transactionTime().toLocalDate().isAfter(lastMonth.atEndOfMonth())
                        && (row.normalizedRemark().contains("退款")
                            || row.normalizedRemark().contains("退货")
                            || row.normalizedRemark().contains("冲销")
                            || row.normalizedRemark().contains("refund")));
        Map<String, String> facts = new TreeMap<>();
        facts.put("预算范围", data.target().name());
        facts.put("建议月份", targetMonth.toString());
        facts.put("历史窗口", firstMonth + " 至 " + lastMonth);
        facts.put("观察月份", observedMonths + " 个有记录月 / " + months.size() + " 个窗口月");
        facts.put("统计方法", "分类月支出 P60；高波动采用中位数与 MAD；单个极端高月降权");
        facts.put("固定支出", "下月可见固定支出仅作建议下限，不在历史建议之上重复累加");
        facts.put("季节性边界", "仅有 3 至 6 月样本，不推断可靠年度季节性");
        if (possibleRefund) {
            facts.put("退款限制", "存在疑似退款或冲销收入，模型没有退款关联，请人工核对；未从支出中静默抵扣");
        }
        String conclusion = "已生成 " + targetMonth + " 的"
                + (data.target().name().equals("FAMILY") ? "家庭" : "个人")
                + "预算建议，所有金额仍需人工确认。";
        if (possibleRefund) {
            conclusion += "存在疑似退款收入，请先核对历史支出口径。";
        }
        return new AnalysisResult<>(AnalysisType.BUDGET_SUGGESTION, scope, generatedAt, VERSION,
                AnalysisStatus.READY, conclusion,
                new Evidence(history.size(), new DateRange(firstMonth.atDay(1), lastMonth.atEndOfMonth()),
                        facts, history.stream().map(AnalysisTransaction::transactionId).toList(),
                        data.rules().stream().filter(row -> row.rule().id() != null
                                && row.rule().txnType() == TxnType.EXPENSE
                                && data.target().includes(row.ownerMemberId(), row.visibility(), data.memberId()))
                                .map(row -> row.rule().id()).sorted().toList()),
                Optional.of(total.confidence()), FeedbackState.UNREVIEWED,
                "核对建议与现有预算，选择可见性并确认后，通过现有预算服务保存；不会自动覆盖预算。",
                suggestions);
    }

    private BudgetSuggestion suggestion(PlanningDataset data, YearMonth targetMonth, Long rootId,
            String name, Stats stats, long suggested, long fixedBasis, int observedMonths,
            int coverage, String explanation) {
        if (suggested <= 0 || suggested > Money.MAX_TXN_MINOR) {
            throw new ArithmeticException("建议金额不在现有预算服务合法范围");
        }
        Optional<Money> existing = existingBudget(data, targetMonth, rootId).map(Budget::amount);
        Money amount = Money.ofMinor(suggested);
        Optional<Money> difference = existing.map(amount::subtract);
        Confidence confidence = observedMonths >= MAX_MONTHS && stats.suppressed() == 0
                && !stats.highVariation() ? Confidence.HIGH : Confidence.MEDIUM;
        if (coverage < 10_000 || stats.suppressed() > 0) {
            confidence = Confidence.LOW;
        }
        String reason = "基于 " + observedMonths + " 个有记录的完整自然月；月支出中位数 "
                + Money.ofMinor(stats.median()).format() + "，P60 "
                + Money.ofMinor(stats.p60()).format() + "。" + explanation;
        if (stats.highVariation()) {
            reason += "历史波动较大，使用中位数加 MAD 并保留 P60 下限。";
        }
        if (stats.suppressed() > 0) {
            reason += "有 " + stats.suppressed() + " 个单独极端高月降权为中位数，未直接抬高建议。";
        }
        if (fixedBasis > 0) {
            reason += "下月固定支出计划为 " + Money.ofMinor(fixedBasis).format()
                    + "，仅作为建议下限；实际金额和是否发生仍需确认。";
        }
        if (existing.isPresent()) {
            reason += "与相同目标月份现有预算 " + existing.get().format() + " 比较。";
        }
        return new BudgetSuggestion(FindingKeys.of(VERSION + ":" + data.target() + ":"
                + targetMonth + ":" + rootId, data.memberId()), data.target(), targetMonth,
                rootId, name, amount, Money.ofMinor(stats.median()), Money.ofMinor(stats.p60()),
                Money.ofMinor(fixedBasis), existing, difference, observedMonths, stats.suppressed(),
                coverage, confidence, reason, "人工核对后通过现有预算服务采纳；建议本身不会修改账本。");
    }

    private Optional<Budget> existingBudget(PlanningDataset data, YearMonth month, Long rootId) {
        return data.budgets().stream()
                .filter(row -> data.target().includes(row.ownerMemberId(), row.visibility(), data.memberId()))
                .map(PlanningBudget::budget)
                .filter(Budget::isActive)
                .filter(budget -> budget.periodType() == BudgetPeriod.MONTH
                        && budget.periodKey().equals(month.toString())
                        && Objects.equals(budget.categoryId(), rootId))
                .sorted(Comparator.comparing(budget -> budget.id() == null ? Long.MAX_VALUE : budget.id()))
                .findFirst();
    }

    private Map<Long, Long> fixedExpenseBasis(PlanningDataset data, YearMonth targetMonth,
            Map<Long, Category> categories) {
        Map<Long, Long> totals = new TreeMap<>();
        Map<String, AnalysisOccurrence> occurrences = new HashMap<>();
        data.occurrences().forEach(row -> occurrences.put(row.ruleId() + ":" + row.dueDate(), row));
        for (PlanningRule projected : data.rules()) {
            RecurringRule rule = projected.rule();
            if (!data.target().includes(projected.ownerMemberId(), projected.visibility(), data.memberId())
                    || !rule.isActive() || rule.txnType() != TxnType.EXPENSE) {
                continue;
            }
            Category category = categories.get(rule.categoryId());
            if (category == null || category.excludeFromStats() || category.type() != CategoryType.EXPENSE) {
                continue;
            }
            long root = category.isRoot() ? category.id() : category.parentId();
            int index = rule.indexAtOrAfter(targetMonth.atDay(1));
            for (LocalDate due = rule.occurrenceAt(index); !due.isAfter(targetMonth.atEndOfMonth());
                    due = rule.occurrenceAt(++index)) {
                if (rule.endDate() != null && due.isAfter(rule.endDate())) {
                    break;
                }
                AnalysisOccurrence occurrence = occurrences.get(rule.id() + ":" + due);
                if (occurrence != null && (occurrence.status() == OccurrenceStatus.SKIPPED
                        || occurrence.status() == OccurrenceStatus.EXPIRED)) {
                    continue;
                }
                Money amount = occurrence == null ? rule.amount() : occurrence.amount();
                totals.merge(root, amount.toMinor(), Math::addExact);
            }
        }
        return totals;
    }

    private Stats statistics(List<YearMonth> months, Map<YearMonth, Long> monthly) {
        List<Long> values = new ArrayList<>(months.stream()
                .map(month -> monthly.getOrDefault(month, 0L)).toList());
        long median = RobustStatistics.median(values);
        long mad = RobustStatistics.medianAbsoluteDeviation(values, median);
        long limit = Math.max(RobustStatistics.safeMultiply(median, 3),
                Math.addExact(median, RobustStatistics.safeMultiply(mad, 6)));
        long extremeCount = values.stream().filter(value -> value > limit).count();
        int suppressed = 0;
        if (extremeCount == 1) {
            for (int i = 0; i < values.size(); i++) {
                if (values.get(i) > limit) {
                    values.set(i, median);
                    suppressed = 1;
                }
            }
            median = RobustStatistics.median(values);
            mad = RobustStatistics.medianAbsoluteDeviation(values, median);
        }
        long p60 = RobustStatistics.percentile(values, 60);
        boolean highVariation = median == 0 ? mad > 0
                : RobustStatistics.scaledRatio(mad, median, 10_000) >= 2_500;
        long suggested = highVariation ? Math.max(p60, Math.addExact(median, mad)) : p60;
        return new Stats(median, p60, suggested, suppressed, highVariation);
    }

    private record Stats(long median, long p60, long suggested, int suppressed,
                         boolean highVariation) { }
}

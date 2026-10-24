package com.billing.intelligence.engine;

import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisRecurringRule;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.model.RecurringCadence;
import com.billing.intelligence.model.RecurringExpenseFinding;
import com.billing.intelligence.support.FindingKeys;
import com.billing.intelligence.support.RemarkNormalizer;
import com.billing.intelligence.support.RobustStatistics;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Weekly, monthly, quarterly and yearly expense-pattern detection ({@code recurring-v1}). */
public final class RecurringExpenseDetectionEngine {
    public static final String VERSION = "recurring-v1";

    public AnalysisResult<RecurringExpenseFinding> analyze(AnalysisDataset dataset,
            AnalysisScope scope, LocalDateTime generatedAt) {
        List<AnalysisTransaction> expenses = dataset.transactions().stream()
                .filter(AnalysisTransaction::isAnalyzableExpense)
                .sorted(Comparator.comparing(AnalysisTransaction::transactionTime)
                        .thenComparingLong(AnalysisTransaction::transactionId))
                .toList();
        if (expenses.size() < 2) {
            return AnalysisResult.unavailable(AnalysisType.RECURRING_EXPENSE, scope, generatedAt,
                    VERSION, AnalysisStatus.INSUFFICIENT_DATA,
                    "至少需要两笔有效支出才能识别固定周期。");
        }

        Map<ClusterKey, List<AnalysisTransaction>> groups = new LinkedHashMap<>();
        for (AnalysisTransaction transaction : expenses) {
            if (transaction.rootCategoryId() == null) {
                continue;
            }
            long blankRemarkAmount = transaction.normalizedRemark().isBlank()
                    ? transaction.amount().toMinor() : 0L;
            ClusterKey key = new ClusterKey(transaction.ownerMemberId(), transaction.accountId(),
                    transaction.rootCategoryId(), transaction.normalizedRemark(), blankRemarkAmount);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(transaction);
        }

        List<RecurringExpenseFinding> findings = new ArrayList<>();
        int largestCluster = 0;
        int coveredByExistingRules = 0;
        int unstableAmountClusters = 0;
        boolean hasTestableCluster = false;
        for (Map.Entry<ClusterKey, List<AnalysisTransaction>> entry : groups.entrySet()) {
            List<AnalysisTransaction> rows = entry.getValue();
            largestCluster = Math.max(largestCluster, rows.size());
            if (rows.size() < 2) {
                continue;
            }
            Optional<RecurringCadence> cadence = detectCadence(rows);
            if (cadence.isEmpty()) {
                continue;
            }
            hasTestableCluster = true;
            List<Long> values = rows.stream().map(row -> row.amount().toMinor()).toList();
            long median = RobustStatistics.median(values);
            long deviation = RobustStatistics.medianAbsoluteDeviation(values, median);
            if (RobustStatistics.scaledRatio(deviation, median, 10_000) > 1_500) {
                unstableAmountClusters++;
                continue;
            }
            if (existingRuleMatches(entry.getKey(), median, cadence.get(), dataset.recurringRules())) {
                coveredByExistingRules++;
                continue;
            }
            RecurringExpenseFinding finding = buildFinding(entry.getKey(), rows, cadence.get(),
                    median, deviation);
            findings.add(finding);
        }

        if (!hasTestableCluster) {
            return new AnalysisResult<>(AnalysisType.RECURRING_EXPENSE, scope, generatedAt, VERSION,
                    AnalysisStatus.INSUFFICIENT_DATA,
                    "尚未形成满足周、月、季或年周期要求的连续样本。",
                    new Evidence(largestCluster, dataset.loadedRange(),
                            Map.of("最低次数", "周/月 3 次；季/年 2 次（仅低置信）"),
                            List.of(), List.of()), Optional.empty(), FeedbackState.UNREVIEWED,
                    "继续正常记账，系统只会提示，不会自动创建固定账单。", List.of());
        }

        findings.sort(Comparator.comparing(RecurringExpenseFinding::confidence).reversed()
                .thenComparing(RecurringExpenseFinding::findingKey));
        Optional<Confidence> confidence = findings.stream().map(RecurringExpenseFinding::confidence)
                .max(Enum::compareTo);
        List<Long> ids = findings.stream().flatMap(item -> item.transactionIds().stream())
                .distinct().toList();
        String conclusion = findings.isEmpty()
                ? unstableAmountClusters > 0
                        ? "未发现同时满足日期与金额稳定条件的新周期支出；部分日期规律因金额波动过大已排除。"
                        : "识别到的周期均已有可见固定账单规则，无需重复创建。"
                : "发现 " + findings.size() + " 个固定周期支出候选。";
        return new AnalysisResult<>(AnalysisType.RECURRING_EXPENSE, scope, generatedAt, VERSION,
                AnalysisStatus.READY, conclusion,
                new Evidence(expenses.size(), dataset.loadedRange(),
                        Map.of("支持周期", "每周、每月、每季度、每年",
                                "金额容差", "MAD / 中位数不超过 15%",
                                "已有规则排除", String.valueOf(coveredByExistingRules),
                                "金额不稳定排除", String.valueOf(unstableAmountClusters)), ids, List.of()),
                confidence, FeedbackState.UNREVIEWED,
                findings.isEmpty() ? "无需处理。" : "核对候选后再通过现有固定账单流程手动创建规则。",
                findings);
    }

    private Optional<RecurringCadence> detectCadence(List<AnalysisTransaction> rows) {
        if (rows.size() >= 2 && cadenceMatches(rows, RecurringCadence.YEARLY)) {
            return Optional.of(RecurringCadence.YEARLY);
        }
        if (rows.size() >= 2 && cadenceMatches(rows, RecurringCadence.QUARTERLY)) {
            return Optional.of(RecurringCadence.QUARTERLY);
        }
        if (rows.size() >= 3 && cadenceMatches(rows, RecurringCadence.MONTHLY)) {
            return Optional.of(RecurringCadence.MONTHLY);
        }
        if (rows.size() >= 3 && cadenceMatches(rows, RecurringCadence.WEEKLY)) {
            return Optional.of(RecurringCadence.WEEKLY);
        }
        return Optional.empty();
    }

    private boolean cadenceMatches(List<AnalysisTransaction> rows, RecurringCadence cadence) {
        LocalDate anchor = rows.getFirst().transactionTime().toLocalDate();
        for (int i = 1; i < rows.size(); i++) {
            LocalDate previous = rows.get(i - 1).transactionTime().toLocalDate();
            LocalDate current = rows.get(i).transactionTime().toLocalDate();
            boolean matches = switch (cadence) {
                case WEEKLY -> {
                    long days = ChronoUnit.DAYS.between(previous, current);
                    yield days >= 5 && days <= 9;
                }
                case MONTHLY -> calendarStepMatches(anchor, current, i, 5);
                case QUARTERLY -> calendarStepMatches(anchor, current, i * 3L, 5);
                case YEARLY -> Math.abs(ChronoUnit.DAYS.between(anchor.plusYears(i), current)) <= 7;
            };
            if (!matches) {
                return false;
            }
        }
        return true;
    }

    private boolean calendarStepMatches(LocalDate anchor, LocalDate current, long months,
            int toleranceDays) {
        LocalDate expected = anchor.plusMonths(months);
        if (isMonthEnd(anchor)) {
            expected = expected.withDayOfMonth(expected.lengthOfMonth());
        }
        return Math.abs(ChronoUnit.DAYS.between(expected, current)) <= toleranceDays;
    }

    private boolean isMonthEnd(LocalDate day) {
        return day.getDayOfMonth() == day.lengthOfMonth();
    }

    private RecurringExpenseFinding buildFinding(ClusterKey key,
            List<AnalysisTransaction> rows, RecurringCadence cadence,
            long median, long deviation) {
        int variation = RobustStatistics.scaledRatio(deviation, median, 10_000);
        boolean stable = variation <= 500;
        boolean blankRemark = key.remark().isBlank();
        Confidence confidence;
        if (cadence == RecurringCadence.QUARTERLY || cadence == RecurringCadence.YEARLY) {
            confidence = rows.size() == 2 ? Confidence.LOW
                    : stable && !blankRemark ? Confidence.HIGH : Confidence.MEDIUM;
        } else {
            confidence = rows.size() >= 4 && stable && !blankRemark
                    ? Confidence.HIGH : Confidence.MEDIUM;
        }
        List<Long> ids = rows.stream().map(AnalysisTransaction::transactionId).toList();
        List<LocalDate> dates = rows.stream()
                .map(row -> row.transactionTime().toLocalDate()).toList();
        String amountDescription = stable ? "金额稳定" : "金额存在合理浮动";
        String reason = String.format("连续 %d 次支出符合%s规律，典型金额 %s，%s（MAD/中位数 %.1f%%）。",
                rows.size(), cadence.label(), Money.ofMinor(median).format(), amountDescription,
                variation / 100.0);
        return new RecurringExpenseFinding(FindingKeys.of(VERSION,
                ids.stream().mapToLong(Long::longValue).toArray()), cadence, key.ownerMemberId(),
                key.accountId(), key.rootCategoryId(), Money.ofMinor(median), variation, ids, dates,
                confidence, reason, "核对后可进入现有固定账单确认流程；本分析不会自动建规则。");
    }

    private boolean existingRuleMatches(ClusterKey key, long median, RecurringCadence cadence,
            List<AnalysisRecurringRule> rules) {
        return rules.stream().anyMatch(rule -> {
            if (rule.transactionType() != TxnType.EXPENSE
                    || rule.ownerMemberId() != key.ownerMemberId()
                    || rule.accountId() != key.accountId()
                    || !Objects.equals(rule.rootCategoryId(), key.rootCategoryId())
                    || rule.frequency() != cadence.frequency()
                    || rule.intervalCount() != cadence.intervalCount()) {
                return false;
            }
            long difference = Math.abs(rule.amount().toMinor() - median);
            if (RobustStatistics.scaledRatio(difference, median, 10_000) > 1_500) {
                return false;
            }
            if (key.remark().isBlank() || rule.normalizedRemark().isBlank()) {
                return true;
            }
            return RemarkNormalizer.similarityPercent(key.remark(), rule.normalizedRemark()) >= 70;
        });
    }

    private record ClusterKey(long ownerMemberId, long accountId, Long rootCategoryId,
                              String remark, long blankRemarkMinor) { }

}

package com.billing.intelligence.engine;

import com.billing.domain.Money;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.AnomalyFinding;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.support.FindingKeys;
import com.billing.intelligence.support.RemarkNormalizer;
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
import java.util.stream.Collectors;

/** Robust category-relative anomaly detection defined by {@code anomaly-v1}. */
public final class AnomalyDetectionEngine {
    public static final String VERSION = "anomaly-v1";
    private static final int MIN_SAMPLES = 8;
    private static final int MIN_MONTHS = 3;

    public record Config(long absoluteThresholdMinor, int baselineMultiple) {
        public Config {
            if (absoluteThresholdMinor < 0) {
                throw new IllegalArgumentException("异常提醒线不能为负数");
            }
            if (baselineMultiple < 2) {
                throw new IllegalArgumentException("异常倍数至少为 2");
            }
        }
    }

    public AnalysisResult<AnomalyFinding> analyze(AnalysisDataset dataset, AnalysisScope scope,
            LocalDateTime generatedAt, Config config) {
        Objects.requireNonNull(dataset);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(generatedAt);
        Objects.requireNonNull(config);

        List<AnalysisTransaction> expenses = dataset.transactions().stream()
                .filter(AnalysisTransaction::isAnalyzableExpense)
                .sorted(Comparator.comparing(AnalysisTransaction::transactionTime)
                        .thenComparingLong(AnalysisTransaction::transactionId))
                .toList();
        List<AnalysisTransaction> candidates = expenses.stream()
                .filter(transaction -> scope.range().contains(transaction.transactionTime().toLocalDate()))
                .toList();
        if (candidates.isEmpty()) {
            return AnalysisResult.unavailable(AnalysisType.ANOMALY_CONSUMPTION, scope, generatedAt,
                    VERSION, AnalysisStatus.INSUFFICIENT_DATA,
                    "当前范围没有可用于异常消费识别的有效支出。");
        }

        List<AnomalyFinding> findings = new ArrayList<>();
        Map<GroupKey, List<AnalysisTransaction>> historyByGroup = expenses.stream()
                .filter(row -> row.rootCategoryId() != null)
                .collect(Collectors.groupingBy(row -> new GroupKey(row.ownerMemberId(),
                        row.rootCategoryId())));
        Map<BaselineKey, BaselineStats> baselineCache = new HashMap<>();
        int strongestSample = 0;
        int strongestMonths = 0;
        int evaluatedCandidates = 0;
        boolean hasUsableBaseline = false;
        for (AnalysisTransaction candidate : candidates) {
            if (candidate.rootCategoryId() == null) {
                continue;
            }
            GroupKey groupKey = new GroupKey(candidate.ownerMemberId(), candidate.rootCategoryId());
            BaselineKey baselineKey = new BaselineKey(groupKey,
                    YearMonth.from(candidate.transactionTime()));
            BaselineStats baseline = baselineCache.computeIfAbsent(baselineKey,
                    ignored -> baselineFor(historyByGroup.getOrDefault(groupKey, List.of()),
                            baselineKey.candidateMonth()));
            if (baseline.coveredMonths() > strongestMonths
                    || baseline.coveredMonths() == strongestMonths
                    && baseline.sampleCount() > strongestSample) {
                strongestSample = baseline.sampleCount();
                strongestMonths = baseline.coveredMonths();
            }
            if (!baseline.usable()) {
                continue;
            }
            hasUsableBaseline = true;
            evaluatedCandidates++;
            AnomalyFinding finding = detect(candidate, baseline, config, dataset);
            if (finding != null) {
                findings.add(finding);
            }
        }

        if (!hasUsableBaseline) {
            Map<String, String> facts = Map.of(
                    "最低样本", MIN_SAMPLES + " 笔且覆盖 " + MIN_MONTHS + " 个自然月",
                    "当前最佳样本", strongestSample + " 笔 / " + strongestMonths + " 个自然月");
            return new AnalysisResult<>(AnalysisType.ANOMALY_CONSUMPTION, scope, generatedAt,
                    VERSION, AnalysisStatus.INSUFFICIENT_DATA,
                    "同成员、同一级分类的历史样本不足，暂不判断消费是否异常。",
                    new Evidence(strongestSample, dataset.loadedRange(), facts, List.of(), List.of()),
                    Optional.empty(), FeedbackState.UNREVIEWED,
                    "继续正常记账，达到至少 8 笔且覆盖 3 个完整月后再分析。", List.of());
        }

        Optional<Confidence> confidence = findings.stream().map(AnomalyFinding::confidence)
                .max(Enum::compareTo);
        List<Long> ids = findings.stream().map(AnomalyFinding::transactionId).toList();
        int unevaluatedCandidates = candidates.size() - evaluatedCandidates;
        String conclusion = findings.isEmpty()
                ? "已评估的支出未发现同时超过稳健统计阈值的明显异常消费。"
                : "发现 " + findings.size() + " 笔需要人工核对的异常消费。";
        if (unevaluatedCandidates > 0) {
            conclusion += "另有 " + unevaluatedCandidates + " 笔因历史不足或未分类暂未判断。";
        }
        return new AnalysisResult<>(AnalysisType.ANOMALY_CONSUMPTION, scope, generatedAt, VERSION,
                AnalysisStatus.READY, conclusion,
                new Evidence(strongestSample, dataset.loadedRange(),
                        Map.of("比较窗口", "候选交易前 6 个完整月", "统计方法", "中位数、MAD 与 IQR",
                                "已评估候选", String.valueOf(evaluatedCandidates),
                                "暂未判断候选", String.valueOf(unevaluatedCandidates)),
                        ids, List.of()), confidence, FeedbackState.UNREVIEWED,
                findings.isEmpty() ? "无需处理。" : "逐笔核对金额、分类和日期；系统不会自动修改账单。",
                findings);
    }

    private AnomalyFinding detect(AnalysisTransaction candidate,
            BaselineStats baseline, Config config, AnalysisDataset dataset) {
        long median = baseline.median();
        long lowerQuartile = baseline.lowerQuartile();
        long upperQuartile = baseline.upperQuartile();
        long interquartileRange = Math.max(0L, upperQuartile - lowerQuartile);
        long deviation = baseline.deviation();
        long threshold = Math.max(config.absoluteThresholdMinor(), Math.max(
                RobustStatistics.safeIqrFence(upperQuartile, interquartileRange),
                RobustStatistics.safeMultiply(median, config.baselineMultiple())));
        long value = candidate.amount().toMinor();
        int robustZ = RobustStatistics.robustZHundredths(value, median, deviation);
        boolean statisticallyExtreme = deviation > 0 ? robustZ >= 350
                : value >= RobustStatistics.safeMultiply(median, 2);
        if (value <= threshold || !statisticallyExtreme || matchesFixedRule(candidate, dataset)) {
            return null;
        }

        int multiple = RobustStatistics.scaledRatio(value, median, 100);
        Confidence confidence;
        boolean exceptionallyFar = deviation > 0 && robustZ >= 500;
        if (baseline.sampleCount() >= 20 && baseline.coveredMonths() >= 6 && exceptionallyFar) {
            confidence = Confidence.HIGH;
        } else if (baseline.sampleCount() >= 12 && baseline.coveredMonths() >= 4) {
            confidence = Confidence.MEDIUM;
        } else {
            confidence = Confidence.LOW;
        }
        String reason = String.format(
                "本笔 %s；过去 6 个完整月同类 %d 笔，中位数 %s，75%% 的交易不超过 %s，本笔约为中位数 %s 倍。",
                candidate.amount().format(), baseline.sampleCount(), Money.ofMinor(median).format(),
                Money.ofMinor(upperQuartile).format(), formatHundredths(multiple));
        if (confidence == Confidence.LOW) {
            reason += "当前历史样本有限，请谨慎判断并人工核对。";
        }
        return new AnomalyFinding(FindingKeys.of(VERSION, candidate.transactionId()),
                candidate.transactionId(), candidate.amount(), Money.ofMinor(median),
                Money.ofMinor(upperQuartile), Money.ofMinor(threshold), multiple, robustZ,
                baseline.sampleCount(), baseline.coveredMonths(), confidence, reason,
                "核对金额、分类与日期；确认无误后可保留，系统不会自动作废。");
    }

    private boolean matchesFixedRule(AnalysisTransaction transaction, AnalysisDataset dataset) {
        if (transaction.source() != TxnSource.RECURRING) {
            return false;
        }
        return dataset.recurringRules().stream().anyMatch(rule -> {
            if (rule.transactionType() != TxnType.EXPENSE
                    || rule.ownerMemberId() != transaction.ownerMemberId()
                    || rule.accountId() != transaction.accountId()
                    || !Objects.equals(rule.rootCategoryId(), transaction.rootCategoryId())) {
                return false;
            }
            long difference = Math.abs(rule.amount().toMinor() - transaction.amount().toMinor());
            if (RobustStatistics.scaledRatio(difference, rule.amount().toMinor(), 10_000) > 1_500) {
                return false;
            }
            if (rule.normalizedRemark().isBlank() || transaction.normalizedRemark().isBlank()) {
                return true;
            }
            return RemarkNormalizer.similarityPercent(rule.normalizedRemark(),
                    transaction.normalizedRemark()) >= 50;
        });
    }

    private BaselineStats baselineFor(List<AnalysisTransaction> group, YearMonth candidateMonth) {
        LocalDate from = candidateMonth.minusMonths(6).atDay(1);
        LocalDate to = candidateMonth.atDay(1).minusDays(1);
        List<AnalysisTransaction> rows = group.stream().filter(row -> {
            LocalDate day = row.transactionTime().toLocalDate();
            return !day.isBefore(from) && !day.isAfter(to);
        }).toList();
        int months = (int) rows.stream().map(row -> YearMonth.from(row.transactionTime()))
                .distinct().count();
        if (rows.isEmpty()) {
            return new BaselineStats(0, months, 0L, 0L, 0L, 0L);
        }
        List<Long> values = rows.stream().map(row -> row.amount().toMinor()).toList();
        long median = RobustStatistics.median(values);
        long lowerQuartile = RobustStatistics.percentile(values, 25);
        long upperQuartile = RobustStatistics.percentile(values, 75);
        long deviation = RobustStatistics.medianAbsoluteDeviation(values, median);
        return new BaselineStats(rows.size(), months, median, lowerQuartile, upperQuartile,
                deviation);
    }

    private String formatHundredths(int value) {
        int whole = value / 100;
        int fraction = Math.abs(value % 100);
        return String.format("%d.%02d", whole, fraction);
    }

    private record GroupKey(long ownerMemberId, Long rootCategoryId) { }
    private record BaselineKey(GroupKey group, YearMonth candidateMonth) { }
    private record BaselineStats(int sampleCount, int coveredMonths, long median,
                                 long lowerQuartile, long upperQuartile, long deviation) {
        private boolean usable() {
            return sampleCount >= MIN_SAMPLES && coveredMonths >= MIN_MONTHS;
        }
    }
}

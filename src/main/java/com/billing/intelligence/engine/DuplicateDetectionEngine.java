package com.billing.intelligence.engine;

import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.DuplicateFinding;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.support.FindingKeys;
import com.billing.intelligence.support.RemarkNormalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Explainable sliding-window duplicate charge scan defined by {@code duplicate-v1}. */
public final class DuplicateDetectionEngine {
    public static final String VERSION = "duplicate-v1";
    private static final int MAX_NEIGHBORS_PER_TRANSACTION = 5;
    private static final int MAX_FINDINGS = 1_000;

    public record Config(int windowHours) {
        public Config {
            if (windowHours < 1 || windowHours > 72) {
                throw new IllegalArgumentException("重复检测窗口必须在 1 到 72 小时之间");
            }
        }
    }

    public AnalysisResult<DuplicateFinding> analyze(AnalysisDataset dataset, AnalysisScope scope,
            LocalDateTime generatedAt, Config config) {
        List<AnalysisTransaction> expenses = dataset.transactions().stream()
                .filter(AnalysisTransaction::isAnalyzableExpense)
                .sorted(Comparator.comparing(AnalysisTransaction::transactionTime)
                        .thenComparingLong(AnalysisTransaction::transactionId))
                .toList();
        if (expenses.size() < 2) {
            return AnalysisResult.unavailable(AnalysisType.SUSPECTED_DUPLICATE, scope, generatedAt,
                    VERSION, AnalysisStatus.INSUFFICIENT_DATA,
                    "至少需要两笔有效支出才能检测疑似重复扣款。");
        }

        Map<GroupKey, List<AnalysisTransaction>> groups = new LinkedHashMap<>();
        for (AnalysisTransaction transaction : expenses) {
            GroupKey key = new GroupKey(transaction.accountId(), transaction.transactionType().name(),
                    transaction.amount().toMinor());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(transaction);
        }

        List<DuplicateFinding> findings = new ArrayList<>();
        Duration window = Duration.ofHours(config.windowHours());
        boolean capped = false;
        outer:
        for (List<AnalysisTransaction> group : groups.values()) {
            Map<DailyPatternKey, Integer> repeatedDayPatterns = repeatedDayPatterns(group);
            for (int i = 0; i < group.size(); i++) {
                AnalysisTransaction first = group.get(i);
                int lastNeighbor = Math.min(group.size(), i + 1 + MAX_NEIGHBORS_PER_TRANSACTION);
                for (int j = i + 1; j < lastNeighbor; j++) {
                    AnalysisTransaction second = group.get(j);
                    Duration gap = Duration.between(first.transactionTime(), second.transactionTime());
                    if (gap.compareTo(window) > 0) {
                        break;
                    }
                    if (!scope.range().contains(first.transactionTime().toLocalDate())
                            && !scope.range().contains(second.transactionTime().toLocalDate())) {
                        continue;
                    }
                    DuplicateFinding finding = score(first, second, gap, repeatedDayPatterns);
                    if (finding != null) {
                        findings.add(finding);
                        if (findings.size() >= MAX_FINDINGS) {
                            capped = true;
                            break outer;
                        }
                    }
                }
            }
        }
        findings.sort(Comparator.comparingInt(DuplicateFinding::score).reversed()
                .thenComparing(DuplicateFinding::findingKey));
        Optional<Confidence> confidence = findings.stream().map(DuplicateFinding::confidence)
                .max(Enum::compareTo);
        List<Long> ids = findings.stream()
                .flatMap(finding -> java.util.stream.Stream.of(finding.firstTransactionId(),
                        finding.secondTransactionId())).distinct().toList();
        String conclusion = findings.isEmpty()
                ? "未发现得分达到提示阈值的疑似重复扣款。"
                : capped ? "疑似重复扣款较多，已返回前 " + MAX_FINDINGS + " 组供人工核对。"
                : "发现 " + findings.size() + " 组疑似重复扣款，请人工核对。";
        return new AnalysisResult<>(AnalysisType.SUSPECTED_DUPLICATE, scope, generatedAt, VERSION,
                AnalysisStatus.READY, conclusion,
                new Evidence(expenses.size(), dataset.loadedRange(),
                        Map.of("候选窗口", config.windowHours() + " 小时",
                                "匹配维度", "金额、账户、类型、时间与备注",
                                "每笔比较上限", MAX_NEIGHBORS_PER_TRANSACTION + " 个相邻候选",
                                "结果上限", String.valueOf(MAX_FINDINGS)),
                        ids, List.of()), confidence, FeedbackState.UNREVIEWED,
                findings.isEmpty() ? "无需处理。" : "对照两笔账单；系统不会自动删除、合并或作废。",
                findings);
    }

    private DuplicateFinding score(AnalysisTransaction first, AnalysisTransaction second,
            Duration gap, Map<DailyPatternKey, Integer> repeatedDayPatterns) {
        boolean missingRemark = first.normalizedRemark().isBlank()
                || second.normalizedRemark().isBlank();
        int similarity = RemarkNormalizer.similarityPercent(first.normalizedRemark(),
                second.normalizedRemark());
        if (missingRemark ? gap.compareTo(Duration.ofMinutes(2)) > 0 : similarity < 50) {
            return null;
        }
        int score = 65;
        List<String> reasons = new ArrayList<>(List.of("金额完全相同", "账户相同", "交易类型相同"));
        long minutes = gap.toMinutes();
        if (minutes <= 10) {
            score += 20;
            reasons.add("相隔不超过 10 分钟");
        } else if (gap.compareTo(Duration.ofHours(24)) <= 0) {
            score += 15;
            reasons.add("相隔不超过 24 小时");
        } else {
            score += 8;
            reasons.add("相隔不超过 72 小时");
        }
        if (similarity >= 90) {
            score += 15;
            reasons.add("备注高度相似");
        } else if (similarity >= 70) {
            score += 10;
            reasons.add("备注较相似");
        } else if (similarity >= 50) {
            score += 5;
            reasons.add("备注存在相似内容");
        }

        String patternRemark = first.normalizedRemark().equals(second.normalizedRemark())
                ? first.normalizedRemark() : "";
        DailyPatternKey pattern = new DailyPatternKey(patternRemark, first.accountId(),
                first.amount().toMinor());
        int repeatedDays = repeatedDayPatterns.getOrDefault(pattern, 0);
        if (repeatedDays >= 2) {
            score -= 30;
            reasons.add("历史上相同内容经常在同日多次发生，已降级");
        }
        if (first.source() == com.billing.domain.TxnSource.RECURRING
                && second.source() == com.billing.domain.TxnSource.RECURRING
                && gap.compareTo(Duration.ofHours(24)) > 0) {
            score -= 25;
            reasons.add("两笔均来自固定账单的不同时间，已降级");
        }
        if (missingRemark) {
            score = Math.min(score, 69);
            reasons.add("备注缺失，仅因两分钟内同额形成低置信候选");
        }
        score = Math.max(0, Math.min(100, score));
        if (score < 60) {
            return null;
        }
        Confidence confidence = score >= 85 ? Confidence.HIGH
                : score >= 70 ? Confidence.MEDIUM : Confidence.LOW;
        String reason = "两笔支出得分 " + score + "/100；" + String.join("、", reasons) + "。";
        return new DuplicateFinding(FindingKeys.of(VERSION, first.transactionId(),
                second.transactionId()), first.transactionId(), second.transactionId(),
                first.amount(), gap, similarity, score, confidence, reasons, reason,
                "人工核对两笔记录；如确为重复，请使用现有账单操作处理。");
    }

    private Map<DailyPatternKey, Integer> repeatedDayPatterns(List<AnalysisTransaction> group) {
        Map<DailyPatternKey, Map<LocalDate, Integer>> counts = new HashMap<>();
        for (AnalysisTransaction transaction : group) {
            DailyPatternKey key = new DailyPatternKey(transaction.normalizedRemark(),
                    transaction.accountId(), transaction.amount().toMinor());
            counts.computeIfAbsent(key, ignored -> new HashMap<>())
                    .merge(transaction.transactionTime().toLocalDate(), 1, Integer::sum);
        }
        Map<DailyPatternKey, Integer> repeatedDays = new HashMap<>();
        counts.forEach((key, daily) -> repeatedDays.put(key,
                (int) daily.values().stream().filter(value -> value >= 2).count()));
        return repeatedDays;
    }

    private record GroupKey(long accountId, String type, long minor) { }
    private record DailyPatternKey(String remark, long accountId, long minor) { }
}

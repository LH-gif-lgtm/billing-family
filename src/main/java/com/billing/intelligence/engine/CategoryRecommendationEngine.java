package com.billing.intelligence.engine;

import com.billing.domain.Category;
import com.billing.domain.DataVisibility;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.CategoryRequest;
import com.billing.intelligence.model.CategorySuggestion;
import com.billing.intelligence.model.Confidence;
import com.billing.intelligence.model.Evidence;
import com.billing.intelligence.model.FeedbackState;
import com.billing.intelligence.support.RemarkNormalizer;
import com.billing.intelligence.support.RobustStatistics;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** Pure, deterministic category recommendations from the current member and family dictionary. */
public final class CategoryRecommendationEngine {
    public static final String VERSION = "category-v1";
    private static final int MIN_SUPPORT = 3;
    private static final int RULE_SIMILARITY = 70;
    private static final int MIN_SCORE = 55;
    private static final int MIN_LEAD = 10;

    public AnalysisResult<CategorySuggestion> recommend(AnalysisDataset history, List<Category> categories,
            CategoryRequest request, AnalysisScope scope, LocalDateTime generatedAt) {
        Objects.requireNonNull(history);
        Objects.requireNonNull(categories);
        Objects.requireNonNull(request);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(generatedAt);
        List<Description> descriptions = descriptions(request);
        if (request.transactionType() == TxnType.TRANSFER || !request.amount().isPositive()
                || descriptions.isEmpty()) {
            return insufficient(history, scope, generatedAt, List.of(),
                    "暂无可靠推荐：请先填写合法收支类型、金额及备注或交易描述。");
        }

        Map<Long, Category> selectable = selectableCategories(categories, request.transactionType());
        List<AnalysisTransaction> usable = history.transactions().stream()
                .filter(row -> row.countsInStatistics() && row.transactionType() == request.transactionType())
                .filter(row -> row.amount().isPositive() && row.categoryId() != null)
                .filter(row -> selectable.containsKey(row.categoryId()))
                .filter(row -> !row.transactionTime().isAfter(generatedAt))
                .filter(row -> !row.transactionTime().toLocalDate().isBefore(history.loadedRange().from()))
                .filter(row -> !row.transactionTime().toLocalDate().isAfter(history.loadedRange().to()))
                .filter(row -> row.ownerMemberId() == scope.memberId()
                        || row.visibility() == DataVisibility.FAMILY)
                .sorted(Comparator.comparingLong(AnalysisTransaction::transactionId)).toList();
        if (usable.size() < MIN_SUPPORT) {
            return insufficient(history, scope, generatedAt, usable,
                    "暂无可靠推荐：至少需要 3 笔当前成员或家庭公开的同类型有效历史账单。");
        }

        Map<Long, List<AnalysisTransaction>> groups = new TreeMap<>();
        usable.forEach(row -> groups.computeIfAbsent(row.categoryId(), ignored -> new ArrayList<>()).add(row));
        long ownTotal = usable.stream().filter(row -> row.ownerMemberId() == scope.memberId()).count();
        List<Candidate> candidates = new ArrayList<>();
        Map<String, Match> matchingCache = new HashMap<>();
        groups.forEach((id, rows) -> {
            if (rows.size() >= MIN_SUPPORT) {
                Candidate candidate = score(selectable.get(id), rows, descriptions, request, scope,
                        generatedAt, ownTotal, matchingCache);
                if (candidate != null) {
                    candidates.add(candidate);
                }
            }
        });
        candidates.sort(Comparator.comparingInt((Candidate item) -> item.suggestion().score()).reversed()
                .thenComparingLong(item -> item.suggestion().categoryId()));
        long exactCategories = candidates.stream().filter(Candidate::exact).count();
        if (exactCategories > 1) {
            return insufficient(history, scope, generatedAt, usable,
                    "暂无可靠推荐：备注或交易描述在多个分类中存在重复匹配，请自行选择分类。");
        }
        if (candidates.isEmpty() || candidates.getFirst().suggestion().score() < MIN_SCORE) {
            return insufficient(history, scope, generatedAt, usable,
                    "暂无可靠推荐：描述匹配或历史样本不足，请自行选择分类。");
        }
        if (candidates.size() > 1 && candidates.getFirst().suggestion().score()
                - candidates.get(1).suggestion().score() < MIN_LEAD) {
            return insufficient(history, scope, generatedAt, usable,
                    "暂无可靠推荐：候选分类得分接近，暂不能可靠区分。");
        }
        List<CategorySuggestion> suggestions = candidates.stream().map(Candidate::suggestion)
                .filter(item -> item.score() >= MIN_SCORE).limit(3).toList();
        Evidence evidence = evidence(history, usable, Map.of("训练范围", "当前成员拥有及家庭公开账单",
                "文本来源", "本次交易描述与历史备注匹配；历史无独立商户字段",
                "最低支持笔数", String.valueOf(MIN_SUPPORT), "推荐阈值", "55 分且领先至少 10 分"));
        return new AnalysisResult<>(AnalysisType.CATEGORY_RECOMMENDATION, scope, generatedAt, VERSION,
                AnalysisStatus.READY, "根据已授权历史，推荐分类「" + suggestions.getFirst().categoryName() + "」。",
                evidence, Optional.of(suggestions.getFirst().confidence()), FeedbackState.UNREVIEWED,
                "可选择建议分类或其他分类；保存仍需经过原有账单校验。", suggestions);
    }

    private Candidate score(Category category, List<AnalysisTransaction> rows, List<Description> descriptions,
            CategoryRequest request, AnalysisScope scope, LocalDateTime generatedAt, long ownTotal,
            Map<String, Match> matchingCache) {
        List<Long> supportingIds = new ArrayList<>();
        int exactCount = 0;
        int maxSimilarity = 0;
        String matchedSource = "备注/交易描述";
        for (AnalysisTransaction row : rows) {
            Match match = matchingCache.computeIfAbsent(row.normalizedRemark(),
                    value -> match(descriptions, value));
            if (match.exact()) {
                exactCount++;
            }
            if (match.similarity() >= RULE_SIMILARITY) {
                supportingIds.add(row.transactionId());
            }
            if (match.similarity() > maxSimilarity) {
                maxSimilarity = match.similarity();
                matchedSource = match.source();
            }
        }
        if (supportingIds.size() < MIN_SUPPORT) {
            return null;
        }
        boolean exact = exactCount >= MIN_SUPPORT;
        int textScore = exact ? 50 : 35;
        int similarityScore = maxSimilarity / 4;
        List<Long> amounts = rows.stream().map(row -> row.amount().toMinor()).toList();
        long amount = request.amount().toMinor();
        long p10 = RobustStatistics.percentile(amounts, 10);
        long p90 = RobustStatistics.percentile(amounts, 90);
        int amountScore = amount >= p10 && amount <= p90 ? 10 : 0;
        long ownCount = rows.stream().filter(row -> row.ownerMemberId() == scope.memberId()).count();
        int frequencyScore = ownTotal == 0 ? 0 : RobustStatistics.scaledRatio(ownCount, ownTotal, 10);
        boolean recentlyUsed = rows.stream().anyMatch(row -> row.ownerMemberId() == scope.memberId()
                && !row.transactionTime().isBefore(generatedAt.minusDays(90)));
        int recentScore = recentlyUsed ? 5 : 0;
        int total = textScore + similarityScore + amountScore + frequencyScore + recentScore;
        Confidence confidence = total >= 85 && exact && exactCount >= 8 ? Confidence.HIGH
                : total >= 70 ? Confidence.MEDIUM : Confidence.LOW;
        Map<String, Integer> details = new LinkedHashMap<>();
        details.put(exact ? "历史描述精确匹配" : "历史描述规则匹配", textScore);
        details.put("描述相似度", similarityScore);
        details.put("金额历史区间", amountScore);
        details.put("本人使用频率", frequencyScore);
        details.put("本人近期使用", recentScore);
        String reason = matchedSource + "与历史备注" + (exact ? "精确匹配" : "相似规则匹配")
                + "，有 " + supportingIds.size() + " 笔支持；金额"
                + (amountScore > 0 ? "处于" : "不在") + "该分类历史 P10～P90 范围。"
                + (ownCount > 0 ? "已结合本人使用习惯。" : "仅使用家庭公开词典，不计入他人个人习惯。")
                + (exact ? "" : "规则匹配为参考建议，置信度最高为中等。")
                + "历史账单没有独立商户字段。";
        return new Candidate(new CategorySuggestion(category.id(), category.name(), total, confidence,
                reason, rows.size(), supportingIds.stream().limit(20).toList(), details), exact);
    }

    private Match match(List<Description> descriptions, String value) {
        String normalized = RemarkNormalizer.normalize(value);
        int best = 0;
        boolean exact = false;
        String source = "备注/交易描述";
        for (Description description : descriptions) {
            int similarity = RemarkNormalizer.similarityPercent(description.text(), normalized);
            boolean same = description.text().equals(normalized);
            if (similarity > best || (same && !exact)) {
                best = similarity;
                source = description.source();
            }
            exact |= same;
        }
        return new Match(best, exact, source);
    }

    private Map<Long, Category> selectableCategories(List<Category> categories, TxnType type) {
        Map<Long, Category> all = new HashMap<>();
        categories.stream().filter(item -> item.id() != null).forEach(item -> all.put(item.id(), item));
        Map<Long, Category> selected = new HashMap<>();
        for (Category category : categories) {
            if (category.id() == null || !category.isSelectable() || category.excludeFromStats()
                    || !category.type().matches(type)) {
                continue;
            }
            if (category.parentId() != null) {
                Category parent = all.get(category.parentId());
                if (parent == null || !parent.isSelectable() || parent.excludeFromStats()
                        || !parent.type().matches(type)) {
                    continue;
                }
            }
            selected.put(category.id(), category);
        }
        return selected;
    }

    private List<Description> descriptions(CategoryRequest request) {
        Map<String, Description> values = new LinkedHashMap<>();
        addDescription(values, request.merchant() + " " + request.remark(), "本次合并交易描述");
        addDescription(values, request.merchant(), "本次商户输入");
        addDescription(values, request.remark(), "本次备注输入");
        return List.copyOf(values.values());
    }

    private void addDescription(Map<String, Description> values, String value, String source) {
        String normalized = RemarkNormalizer.normalize(value);
        if (!normalized.isEmpty()) {
            values.putIfAbsent(normalized, new Description(normalized, source));
        }
    }

    private AnalysisResult<CategorySuggestion> insufficient(AnalysisDataset history, AnalysisScope scope,
            LocalDateTime generatedAt, List<AnalysisTransaction> rows, String conclusion) {
        return new AnalysisResult<>(AnalysisType.CATEGORY_RECOMMENDATION, scope, generatedAt, VERSION,
                AnalysisStatus.INSUFFICIENT_DATA, conclusion,
                evidence(history, rows, Map.of("最低支持笔数", String.valueOf(MIN_SUPPORT))),
                Optional.empty(), FeedbackState.UNREVIEWED, "请自行选择分类，不会自动保存账单。", List.of());
    }

    private Evidence evidence(AnalysisDataset history, List<AnalysisTransaction> rows, Map<String, String> facts) {
        return new Evidence(rows.size(), history.loadedRange(), facts,
                rows.stream().map(AnalysisTransaction::transactionId).limit(20).toList(), List.of());
    }

    private record Description(String text, String source) { }
    private record Match(int similarity, boolean exact, String source) { }
    private record Candidate(CategorySuggestion suggestion, boolean exact) { }
}

package com.billing.intelligence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.ActiveStatus;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.engine.CategoryRecommendationEngine;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.model.CategoryRequest;
import com.billing.intelligence.model.CategorySuggestion;
import com.billing.intelligence.model.Confidence;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CategoryRecommendationEngineTest {
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 10, 20, 12, 0);
    private static final DateRange RANGE = DateRange.ofMonth(GENERATED.toLocalDate());
    private static final AnalysisScope SCOPE = new AnalysisScope(1, 1, 10, RANGE,
            Set.of(TxnType.INCOME, TxnType.EXPENSE));
    private static final List<Category> CATEGORIES = List.of(
            category(30, "餐饮", CategoryType.EXPENSE, null, ActiveStatus.ACTIVE, false, false),
            category(31, "咖啡", CategoryType.EXPENSE, 30L, ActiveStatus.ACTIVE, false, false),
            category(32, "日常餐食", CategoryType.EXPENSE, 30L, ActiveStatus.ACTIVE, false, false),
            category(40, "收入", CategoryType.INCOME, null, ActiveStatus.ACTIVE, false, false),
            category(41, "工资", CategoryType.INCOME, 40L, ActiveStatus.ACTIVE, false, false));
    private final CategoryRecommendationEngine engine = new CategoryRecommendationEngine();

    @Test
    void emptySingleAndTwoHistoricalExamplesDoNotInventARecommendation() {
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, recommend(List.of(), "咖啡").status());
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, recommend(examples(1, 31, 1, "咖啡"), "咖啡").status());
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, recommend(examples(1, 31, 2, "咖啡"), "咖啡").status());
    }

    @Test
    void exactDescriptionReturnsCategoryReasonsAndTheDocumentedScore() {
        var result = recommend(examples(1, 31, 8, "星巴克 咖啡"), "星巴克 咖啡");
        assertEquals(AnalysisStatus.READY, result.status());
        CategorySuggestion suggestion = result.findings().getFirst();
        assertEquals(31, suggestion.categoryId());
        assertEquals(100, suggestion.score());
        assertEquals(Confidence.HIGH, suggestion.confidence());
        assertEquals(8, suggestion.sampleCount());
        assertEquals(50, suggestion.scoreDetails().get("历史描述精确匹配"));
        assertTrue(suggestion.reason().contains("精确匹配"));
        assertTrue(suggestion.reason().contains("没有独立商户字段"));
        assertEquals("category-v1", result.algorithmVersion());
    }

    @Test
    void supportedSimilarDescriptionsCanOfferAnExplainableRuleSuggestion() {
        var result = recommend(examples(1, 31, 4, "星巴克咖啡早餐"), "星巴克咖啡早餐店");
        assertEquals(AnalysisStatus.READY, result.status());
        CategorySuggestion suggestion = result.findings().getFirst();
        assertEquals(31, suggestion.categoryId());
        assertEquals(35, suggestion.scoreDetails().get("历史描述规则匹配"));
        assertFalse(suggestion.scoreDetails().containsKey("历史描述精确匹配"));
        assertEquals(Confidence.MEDIUM, suggestion.confidence());
        assertTrue(suggestion.reason().contains("相似规则匹配"));
    }

    @Test
    void contradictoryKeywordsAndTiedClassificationDoNotForceAChoice() {
        List<AnalysisTransaction> rows = new ArrayList<>(examples(1, 31, 9, "咖啡"));
        rows.addAll(examples(20, 32, 3, "午饭"));
        var split = engine.recommend(dataset(rows), CATEGORIES,
                new CategoryRequest(TxnType.EXPENSE, Money.ofMinor(1_000), "咖啡", "午饭"), SCOPE, GENERATED);
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, split.status());
        assertTrue(split.conclusion().contains("多个分类"));
        assertTrue(split.findings().isEmpty());

        rows = new ArrayList<>(examples(1, 31, 4, "早餐"));
        rows.addAll(examples(20, 32, 4, "早餐"));
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, recommend(rows, "早餐").status());
    }

    @Test
    void disabledHiddenExcludedAndDisabledParentCategoriesCannotBeSuggested() {
        for (List<Category> categories : List.of(
                List.of(CATEGORIES.get(0), category(31, "咖啡", CategoryType.EXPENSE, 30L,
                        ActiveStatus.INACTIVE, false, false)),
                List.of(CATEGORIES.get(0), category(31, "咖啡", CategoryType.EXPENSE, 30L,
                        ActiveStatus.ACTIVE, true, false)),
                List.of(CATEGORIES.get(0), category(31, "咖啡", CategoryType.EXPENSE, 30L,
                        ActiveStatus.ACTIVE, false, true)),
                List.of(category(30, "餐饮", CategoryType.EXPENSE, null, ActiveStatus.INACTIVE, false, false),
                        CATEGORIES.get(1)),
                List.of(CATEGORIES.get(1)))) {
            var result = engine.recommend(dataset(examples(1, 31, 4, "咖啡")), categories,
                    request("咖啡"), SCOPE, GENERATED);
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
            assertTrue(result.findings().isEmpty());
        }
    }

    @Test
    void incomeAndExpenseAreSeparateAndTransfersOrExcludedRowsAreNeverTrainingData() {
        List<AnalysisTransaction> rows = examples(1, 41, 4, "工资").stream()
                .map(row -> transaction(row.transactionId(), 10, 41, "工资", TxnType.INCOME,
                        DataVisibility.PRIVATE, true, GENERATED.minusDays(10), 1_000)).toList();
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, recommend(rows, "工资").status());
        var income = engine.recommend(dataset(rows), CATEGORIES,
                new CategoryRequest(TxnType.INCOME, Money.ofMinor(1_000), "", "工资"), SCOPE, GENERATED);
        assertEquals(41L, income.findings().getFirst().categoryId());
        var transfer = engine.recommend(dataset(rows), CATEGORIES,
                new CategoryRequest(TxnType.TRANSFER, Money.ofMinor(1_000), "", "工资"), SCOPE, GENERATED);
        assertTrue(transfer.findings().isEmpty());
        List<AnalysisTransaction> excluded = examples(1, 31, 5, "咖啡").stream()
                .map(row -> transaction(row.transactionId(), 10, 31, "咖啡", TxnType.EXPENSE,
                        DataVisibility.PRIVATE, false, GENERATED.minusDays(10), 1_000)).toList();
        assertTrue(recommend(excluded, "咖啡").findings().isEmpty());
    }

    @Test
    void otherMembersPrivateAndPersonalSharedExamplesDoNotEnterTrainingEvenWhenSuppliedAuthorized() {
        for (DataVisibility visibility : List.of(DataVisibility.PRIVATE, DataVisibility.PERSONAL_SHARED)) {
            List<AnalysisTransaction> rows = examples(1, 31, 10, "咖啡").stream()
                    .map(row -> transaction(row.transactionId(), 99, 31, "咖啡", TxnType.EXPENSE,
                            visibility, true, GENERATED.minusDays(10), 1_000)).toList();
            var result = recommend(rows, "咖啡");
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
            assertEquals(0, result.evidence().sampleCount());
            assertTrue(result.evidence().transactionIds().isEmpty());
        }
    }

    @Test
    void familyPublicDictionarySupportsRecommendationsWithoutBorrowingPersonalHabits() {
        List<AnalysisTransaction> rows = examples(1, 31, 10, "咖啡").stream()
                .map(row -> transaction(row.transactionId(), 99, 31, "咖啡", TxnType.EXPENSE,
                        DataVisibility.FAMILY, true, GENERATED.minusDays(10), 1_000)).toList();
        var result = recommend(rows, "咖啡");
        var suggestion = result.findings().getFirst();
        assertEquals(85, suggestion.score());
        assertEquals(0, suggestion.scoreDetails().get("本人使用频率"));
        assertEquals(0, suggestion.scoreDetails().get("本人近期使用"));
        assertTrue(suggestion.reason().contains("仅使用家庭公开词典"));
    }

    @Test
    void futureAndOutOfRangeRowsCannotProvideSupportingEvidence() {
        List<AnalysisTransaction> rows = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            rows.add(transaction(index + 1, 10, 31, "咖啡", TxnType.EXPENSE, DataVisibility.PRIVATE,
                    true, GENERATED.plusDays(1), 1_000));
            rows.add(transaction(index + 10, 10, 31, "咖啡", TxnType.EXPENSE, DataVisibility.PRIVATE,
                    true, GENERATED.minusYears(4), 1_000));
        }
        assertEquals(0, recommend(rows, "咖啡").evidence().sampleCount());
    }

    @Test
    void anExtremeAmountDoesNotReplaceHistoricalDescriptionEvidence() {
        var result = engine.recommend(dataset(examples(1, 31, 4, "咖啡")), CATEGORIES,
                new CategoryRequest(TxnType.EXPENSE, Money.ofMinor(Money.MAX_TXN_MINOR), "", "咖啡"),
                SCOPE, GENERATED);
        assertEquals(AnalysisStatus.READY, result.status());
        assertEquals(0, result.findings().getFirst().scoreDetails().get("金额历史区间"));
        var unrelated = recommend(examples(1, 31, 20, "咖啡"), "维修费用");
        assertEquals(AnalysisStatus.INSUFFICIENT_DATA, unrelated.status());
    }

    @Test
    void sameFixedTimeAndInputProduceIdenticalOutputRegardlessOfRowOrder() {
        List<AnalysisTransaction> rows = new ArrayList<>(examples(1, 31, 8, "咖啡"));
        rows.addAll(examples(20, 32, 3, "午饭"));
        var expected = recommend(rows, "咖啡");
        Collections.reverse(rows);
        var actual = recommend(rows, "咖啡");
        assertEquals(expected, actual);
        assertEquals(GENERATED, actual.generatedAt());
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L),
                actual.findings().getFirst().evidenceTransactionIds());
    }

    @Test
    void blankDescriptionAndInvalidDraftAmountReturnHelpfulInsufficientState() {
        var rows = dataset(examples(1, 31, 4, "咖啡"));
        for (CategoryRequest request : List.of(new CategoryRequest(TxnType.EXPENSE, Money.ZERO, "", "咖啡"),
                new CategoryRequest(TxnType.EXPENSE, Money.ofMinor(1_000), null, "  "))) {
            var result = engine.recommend(rows, CATEGORIES, request, SCOPE, GENERATED);
            assertEquals(AnalysisStatus.INSUFFICIENT_DATA, result.status());
            assertTrue(result.findings().isEmpty());
        }
    }

    private AnalysisResult<CategorySuggestion> recommend(List<AnalysisTransaction> rows, String text) {
        return engine.recommend(dataset(rows), CATEGORIES, request(text), SCOPE, GENERATED);
    }

    private CategoryRequest request(String text) {
        return new CategoryRequest(TxnType.EXPENSE, Money.ofMinor(1_000), "", text);
    }

    private AnalysisDataset dataset(List<AnalysisTransaction> rows) {
        return new AnalysisDataset(RANGE, new DateRange(LocalDate.of(2025, 1, 1), RANGE.to()), rows, List.of());
    }

    private List<AnalysisTransaction> examples(long startId, long category, int count, String remark) {
        List<AnalysisTransaction> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            result.add(transaction(startId + index, 10, category, remark, TxnType.EXPENSE,
                    DataVisibility.PRIVATE, true, GENERATED.minusDays(index + 1), 1_000));
        }
        return result;
    }

    private AnalysisTransaction transaction(long id, long owner, long category, String remark, TxnType type,
            DataVisibility visibility, boolean counts, LocalDateTime date, long amount) {
        return new AnalysisTransaction(id, owner, type, Money.ofMinor(amount), 20, category,
                category == 41 ? 40L : 30L, date, remark, TxnSource.MANUAL, counts, visibility);
    }

    private static Category category(long id, String name, CategoryType type, Long parent,
            ActiveStatus status, boolean hidden, boolean excluded) {
        return new Category(id, name, type, parent, parent == null ? 1 : 2, status, excluded,
                false, hidden, 0, null, null, null);
    }
}

package com.billing.intelligence.data;

import com.billing.domain.AuthorizedTxnView;
import com.billing.domain.AuthorizedRecurringRuleView;
import com.billing.domain.Category;
import com.billing.domain.DateRange;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnStatus;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisRecurringRule;
import com.billing.intelligence.model.AnalysisTransaction;
import com.billing.intelligence.support.RemarkNormalizer;
import com.billing.security.AccessContext;
import com.billing.service.AuthorizedFinanceQueryService;
import com.billing.service.CategoryService;
import com.billing.service.FamilyFinanceService;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds immutable algorithm input exclusively from the existing SQL authorization boundary.
 * No unscoped transaction or recurring-rule repository is reachable from this class.
 */
public final class AuthorizedAnalysisDataSource {
    public static final int DEFAULT_MAX_ROWS = 100_000;

    private final AuthorizedFinanceQueryService transactionQueries;
    private final FamilyFinanceService familyFinance;
    private final CategoryService categories;

    public AuthorizedAnalysisDataSource(AuthorizedFinanceQueryService transactionQueries,
            FamilyFinanceService familyFinance, CategoryService categories) {
        this.transactionQueries = Objects.requireNonNull(transactionQueries);
        this.familyFinance = Objects.requireNonNull(familyFinance);
        this.categories = Objects.requireNonNull(categories);
    }

    public AnalysisDataset load(AccessContext actor, DateRange requestedRange,
            DateRange loadedRange, Set<TxnType> types, int maxRows) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(requestedRange);
        Objects.requireNonNull(loadedRange);
        Objects.requireNonNull(types);
        int safeLimit = Math.max(1, Math.min(DEFAULT_MAX_ROWS, maxRows));
        TxnQuery query = TxnQuery.builder()
                .dateRange(loadedRange.from(), loadedRange.to())
                .statuses(EnumSet.of(TxnStatus.NORMAL))
                .types(types.isEmpty() ? EnumSet.noneOf(TxnType.class) : EnumSet.copyOf(types))
                .sort(TxnQuery.SortField.TIME, false)
                .build();
        long rows = transactionQueries.countTransactions(actor, query);
        if (rows > safeLimit) {
            throw new AnalysisDataLimitException(rows, safeLimit);
        }

        Map<Long, Long> roots = rootCategories();
        List<AnalysisTransaction> transactions = transactionQueries
                .analysisTransactions(actor, query, safeLimit + 1).stream()
                .map(row -> toAnalysisTransaction(row, roots))
                .toList();
        if (transactions.size() > safeLimit) {
            throw new AnalysisDataLimitException(transactions.size(), safeLimit);
        }
        List<AnalysisRecurringRule> recurringRules = familyFinance.analysisRecurringRules(actor).stream()
                .map(rule -> toAnalysisRule(rule, roots))
                .toList();
        return new AnalysisDataset(requestedRange, loadedRange, transactions, recurringRules);
    }

    private Map<Long, Long> rootCategories() {
        Map<Long, Long> roots = new HashMap<>();
        for (Category category : categories.listAll()) {
            if (category.id() != null) {
                roots.put(category.id(), category.parentId() == null
                        ? category.id() : category.parentId());
            }
        }
        return roots;
    }

    private AnalysisTransaction toAnalysisTransaction(AuthorizedTxnView authorized,
            Map<Long, Long> roots) {
        var view = authorized.view();
        var transaction = view.txn();
        Long root = transaction.categoryId() == null ? null : roots.get(transaction.categoryId());
        return new AnalysisTransaction(transaction.id(), authorized.ownerMemberId(),
                transaction.txnType(), transaction.amountMinor(), transaction.accountId(),
                transaction.categoryId(), root, transaction.txnTime(),
                RemarkNormalizer.normalize(transaction.remark()), transaction.source(),
                view.countsInStats());
    }

    private AnalysisRecurringRule toAnalysisRule(AuthorizedRecurringRuleView authorized,
            Map<Long, Long> roots) {
        var rule = authorized.rule();
        Long root = rule.categoryId() == null ? null : roots.get(rule.categoryId());
        return new AnalysisRecurringRule(rule.id(), authorized.ownerMemberId(), rule.txnType(), rule.amount(),
                rule.accountId(), rule.categoryId(), root, rule.frequency(), rule.intervalCount(),
                rule.startDate(), rule.status(), RemarkNormalizer.normalize(rule.remark()));
    }
}

package com.billing.ui.viewmodel;

import com.billing.domain.AnalysisRevision;
import com.billing.domain.CategoryType;
import com.billing.domain.DateRange;
import com.billing.domain.FamilyRole;
import com.billing.report.AccountFlowReport;
import com.billing.report.AnnualReport;
import com.billing.report.BudgetVarianceReport;
import com.billing.report.CategoryReport;
import com.billing.report.ComparisonMode;
import com.billing.report.MemberCategoryReport;
import com.billing.report.MemberReport;
import com.billing.report.ReportDetailReport;
import com.billing.report.ReportPackage;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.report.StructuralReport;
import com.billing.security.AccessContext;
import com.billing.service.ReportQueryService;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 报表工作台的数据装载与页签级缓存。
 *
 * <p>缓存键包含：身份、成员、家庭、角色、会话、数据库分析版本、当天日期、报表类型、
 * 分类方向、期间、比较方式与 TOP N。身份切换、权限/数据变化（分析版本变化）或跨日都会
 * 自然失效，不会把上一身份/上一版本的报表复用给当前用户。
 */
public final class ReportCenterViewModel {
    private static final int CACHE_LIMIT = 32;

    private final ReportQueryService reports;
    private final Map<CacheKey, ReportResult<?>> cache =
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<CacheKey, ReportResult<?>> eldest) {
                    return size() > CACHE_LIMIT;
                }
            };

    public ReportCenterViewModel(ReportQueryService reports) {
        this.reports = reports;
    }

    /** 完整结果包；导出/打印或旧调用方使用。工作台首屏不要调用它。 */
    public ReportPackage load(AccessContext actor, ReportPeriod period, DateRange customRange,
            ComparisonMode comparison, int topN) {
        return new ReportPackage(
                loadSummary(actor, period, customRange, comparison, topN),
                loadCategories(actor, period, customRange, comparison, CategoryType.EXPENSE, topN),
                loadCategories(actor, period, customRange, comparison, CategoryType.INCOME, topN),
                loadMembers(actor, period, customRange, comparison, topN),
                loadMemberCategories(actor, period, customRange, comparison, topN),
                loadStructural(actor, period, customRange, topN),
                loadAccounts(actor, period, customRange, topN),
                loadBudget(actor, period, customRange, topN),
                loadAnnual(actor, period, customRange, comparison, topN));
    }

    public ReportResult<ReportSummary> loadSummary(AccessContext actor, ReportPeriod period,
            DateRange customRange, ComparisonMode comparison, int topN) {
        return cached(actor, ReportType.SUMMARY, null, period, customRange, comparison, topN,
                () -> reports.summary(actor, request(ReportType.SUMMARY, period, customRange,
                        comparison, null, topN)));
    }

    public ReportResult<CategoryReport> loadCategories(AccessContext actor, ReportPeriod period,
            DateRange customRange, ComparisonMode comparison, CategoryType categoryType, int topN) {
        return cached(actor, ReportType.CATEGORY, categoryType, period, customRange, comparison,
                topN, () -> reports.categories(actor, request(ReportType.CATEGORY, period,
                        customRange, comparison, categoryType, topN)));
    }

    public ReportResult<MemberReport> loadMembers(AccessContext actor, ReportPeriod period,
            DateRange customRange, ComparisonMode comparison, int topN) {
        return cached(actor, ReportType.MEMBER, null, period, customRange, comparison, topN,
                () -> reports.members(actor, request(ReportType.MEMBER, period, customRange,
                        comparison, null, topN)));
    }

    public ReportResult<MemberCategoryReport> loadMemberCategories(AccessContext actor,
            ReportPeriod period, DateRange customRange, ComparisonMode comparison, int topN) {
        return cached(actor, ReportType.MEMBER, "memberCategories", null, period, customRange,
                comparison, topN,
                () -> reports.memberCategories(actor, request(ReportType.MEMBER, period,
                        customRange, comparison, null, topN)));
    }

    public ReportResult<StructuralReport> loadStructural(AccessContext actor, ReportPeriod period,
            DateRange customRange, int topN) {
        return cached(actor, ReportType.STRUCTURE, null, period, customRange,
                ComparisonMode.NONE, topN, () -> reports.structural(actor,
                        request(ReportType.STRUCTURE, period, customRange, ComparisonMode.NONE,
                                null, topN)));
    }

    public ReportResult<AccountFlowReport> loadAccounts(AccessContext actor, ReportPeriod period,
            DateRange customRange, int topN) {
        return cached(actor, ReportType.ACCOUNT_FLOW, null, period, customRange,
                ComparisonMode.NONE, topN, () -> reports.accountFlows(actor,
                        request(ReportType.ACCOUNT_FLOW, period, customRange, ComparisonMode.NONE,
                                null, topN)));
    }

    public ReportResult<BudgetVarianceReport> loadBudget(AccessContext actor,
            ReportPeriod period, DateRange customRange, int topN) {
        return cached(actor, ReportType.BUDGET_VARIANCE, null, period, customRange,
                ComparisonMode.NONE, topN, () -> reports.budgetVariance(actor,
                        request(ReportType.BUDGET_VARIANCE, period, customRange,
                                ComparisonMode.NONE, null, topN)));
    }

    public ReportResult<AnnualReport> loadAnnual(AccessContext actor, ReportPeriod period,
            DateRange customRange, ComparisonMode comparison, int topN) {
        return cached(actor, ReportType.ANNUAL, null, period, customRange, comparison, topN,
                () -> reports.annual(actor, request(ReportType.ANNUAL, period, customRange,
                        comparison, null, topN)));
    }

    public ReportResult<ReportDetailReport> loadDetails(AccessContext actor, ReportPeriod period,
            DateRange customRange, int topN) {
        return cached(actor, ReportType.DETAIL, null, period, customRange, ComparisonMode.NONE,
                topN, () -> reports.details(actor, request(ReportType.DETAIL, period, customRange,
                        ComparisonMode.NONE, null, topN)));
    }

    /** 测试与诊断用：当前缓存条目数，不返回报表内容。 */
    public int cachedEntryCount() {
        return cache.size();
    }

    /** 当前分析版本；权限/数据变化后递增，用于判断页面级缓存是否过期。 */
    public AnalysisRevision analysisRevision(AccessContext actor) {
        return reports.analysisRevision(actor);
    }

    private <T> ReportResult<T> cached(AccessContext actor, ReportType type,
            CategoryType categoryType, ReportPeriod period, DateRange customRange,
            ComparisonMode comparison, int topN, Supplier<ReportResult<T>> query) {
        return cached(actor, type, type.name(), categoryType, period, customRange, comparison,
                topN, query);
    }

    private <T> ReportResult<T> cached(AccessContext actor, ReportType type, String facet,
            CategoryType categoryType, ReportPeriod period, DateRange customRange,
            ComparisonMode comparison, int topN, Supplier<ReportResult<T>> query) {
        ensureActive();
        AnalysisRevision revision = reports.analysisRevision(actor);
        CacheKey key = new CacheKey(actor.identityId(), actor.memberId(),
                actor.householdId(), actor.role(), actor.sessionId(), revision,
                LocalDate.now(), type, facet, categoryType, period, customRange, comparison, topN);
        ReportResult<?> hit = cache.get(key);
        if (hit != null) {
            @SuppressWarnings("unchecked")
            ReportResult<T> typed = (ReportResult<T>) hit;
            return typed;
        }
        ReportResult<T> result = query.get();
        if (result.status() != ReportStatus.FAILED) {
            cache.put(key, result);
        }
        return result;
    }

    private static ReportRequest request(ReportType type, ReportPeriod period,
            DateRange customRange, ComparisonMode comparison, CategoryType categoryType,
            int topN) {
        return new ReportRequest(type, period, customRange, comparison, categoryType, topN);
    }

    private static void ensureActive() {
        if (Thread.currentThread().isInterrupted()) {
            throw new java.util.concurrent.CancellationException("报表查询已取消");
        }
    }

    private record CacheKey(
            long identityId,
            long memberId,
            long householdId,
            FamilyRole role,
            String sessionId,
            AnalysisRevision revision,
            LocalDate day,
            ReportType type,
            String facet,
            CategoryType categoryType,
            ReportPeriod period,
            DateRange customRange,
            ComparisonMode comparison,
            int topN) {
    }
}

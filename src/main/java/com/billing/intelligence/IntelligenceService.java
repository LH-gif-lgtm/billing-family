package com.billing.intelligence;

import com.billing.domain.DateRange;
import com.billing.domain.AnalysisRevision;
import com.billing.domain.TxnType;
import com.billing.infra.AppException;
import com.billing.intelligence.data.AnalysisDataLimitException;
import com.billing.intelligence.data.AuthorizedAnalysisDataSource;
import com.billing.intelligence.engine.AnomalyDetectionEngine;
import com.billing.intelligence.engine.DuplicateDetectionEngine;
import com.billing.intelligence.engine.RecurringExpenseDetectionEngine;
import com.billing.intelligence.engine.CategoryRecommendationEngine;
import com.billing.intelligence.engine.FinancialForecastEngine;
import com.billing.intelligence.engine.BudgetSuggestionEngine;
import com.billing.intelligence.engine.HealthIndicatorEngine;
import com.billing.intelligence.engine.MonthlySummaryEngine;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.Phase4BRiskAnalysis;
import com.billing.intelligence.model.CategoryRequest;
import com.billing.intelligence.model.CategorySuggestion;
import com.billing.intelligence.model.HealthReport;
import com.billing.intelligence.model.MonthForecast;
import com.billing.intelligence.model.BudgetSuggestion;
import com.billing.intelligence.model.MonthlySummary;
import com.billing.intelligence.model.PlanningDataset;
import com.billing.intelligence.model.PlanningTarget;
import com.billing.intelligence.model.SummaryInputs;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import com.billing.security.SecuritySession;
import com.billing.service.SettingService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumSet;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Synchronous phase 4B/C facade. Callers may run it in a JavaFX {@code Task}; this class has no UI,
 * cache, persistence, network, or write-side dependency.
 */
public final class IntelligenceService {
    private static final Logger log = LoggerFactory.getLogger(IntelligenceService.class);
    private static final String AMOUNT_THRESHOLD_KEY = "txn.amount.warn.minor";
    private static final String AMOUNT_MULTIPLE_KEY = "txn.amount.warn.multiple";
    private static final String DUPLICATE_WINDOW_KEY = "txn.duplicate.window.hours";

    private final AuthorizedAnalysisDataSource dataSource;
    private final SettingService settings;
    private final Clock clock;
    private final SecuritySession securitySession;
    private final Runnable afterCompute;
    private final AnomalyDetectionEngine anomalyEngine;
    private final DuplicateDetectionEngine duplicateEngine;
    private final RecurringExpenseDetectionEngine recurringEngine;
    private final CategoryRecommendationEngine categoryEngine = new CategoryRecommendationEngine();
    private final FinancialForecastEngine forecastEngine = new FinancialForecastEngine();
    private final BudgetSuggestionEngine budgetEngine = new BudgetSuggestionEngine();
    private final MonthlySummaryEngine summaryEngine = new MonthlySummaryEngine();
    private final HealthIndicatorEngine healthEngine = new HealthIndicatorEngine();

    public IntelligenceService(AuthorizedAnalysisDataSource dataSource, SettingService settings,
            Clock clock, SecuritySession securitySession) {
        this(dataSource, settings, clock, securitySession, () -> { });
    }

    IntelligenceService(AuthorizedAnalysisDataSource dataSource, SettingService settings, Clock clock,
            SecuritySession securitySession, Runnable afterCompute) {
        this.dataSource = Objects.requireNonNull(dataSource);
        this.settings = Objects.requireNonNull(settings);
        this.clock = Objects.requireNonNull(clock);
        this.securitySession = Objects.requireNonNull(securitySession);
        this.afterCompute = Objects.requireNonNull(afterCompute);
        this.anomalyEngine = new AnomalyDetectionEngine();
        this.duplicateEngine = new DuplicateDetectionEngine();
        this.recurringEngine = new RecurringExpenseDetectionEngine();
    }

    /** Lightweight presentation guard; validates the session and never reads a transaction count. */
    public AnalysisRevision currentRevision(AccessContext actor) {
        return dataSource.currentRevision(actor);
    }

    /** Runs B1, B2 and B3 against a freshly authorized immutable snapshot. */
    public Phase4BRiskAnalysis analyzeRisks(AccessContext actor, DateRange requestedRange) {
        return analyzeRisksForScope(actor, requestedRange, null);
    }

    /** Explicit personal/family scope for the intelligence center; the original B API stays compatible. */
    public Phase4BRiskAnalysis analyzeRisks(AccessContext actor, DateRange requestedRange,
            PlanningTarget target) {
        return analyzeRisksForScope(actor, requestedRange, Objects.requireNonNull(target));
    }

    private Phase4BRiskAnalysis analyzeRisksForScope(AccessContext actor, DateRange requestedRange,
            PlanningTarget target) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(requestedRange);
        LocalDateTime generatedAt = LocalDateTime.now(clock).withNano(0);
        AnalysisScope scope = new AnalysisScope(actor.identityId(), actor.householdId(),
                actor.memberId(), requestedRange, EnumSet.of(TxnType.EXPENSE));
        long started = System.nanoTime();
        try {
            long sessionGeneration = securitySession.generation();
            AccessContext desktopActor = securitySession.currentOrNull();
            if (desktopActor != null && !desktopActor.equals(actor)) {
                throw new AccessDeniedException();
            }
            DateRange loadedRange = new DateRange(requestedRange.from().minusYears(3),
                    requestedRange.to());
            AnalysisRevision revision = currentRevision(actor);
            var dataset = riskSnapshot(actor, requestedRange, loadedRange, target);
            int threshold = Math.max(0, settings.getInt(AMOUNT_THRESHOLD_KEY, 100_000_000));
            int multiple = Math.max(2, settings.getInt(AMOUNT_MULTIPLE_KEY, 10));
            int duplicateHours = Math.max(1, Math.min(72,
                    settings.getInt(DUPLICATE_WINDOW_KEY, 72)));
            var anomalies = anomalyEngine.analyze(dataset, scope, generatedAt,
                    new AnomalyDetectionEngine.Config(threshold, multiple));
            var duplicates = duplicateEngine.analyze(dataset, scope, generatedAt,
                    new DuplicateDetectionEngine.Config(duplicateHours));
            var recurring = recurringEngine.analyze(dataset, scope, generatedAt);
            afterCompute.run();
            if (sessionGeneration != securitySession.generation()
                    || !Objects.equals(desktopActor, securitySession.currentOrNull())) {
                return unavailable(scope, generatedAt, AnalysisStatus.STALE,
                        "分析期间身份发生变化，请以当前身份重新分析。");
            }
            // Re-query through the same authorization boundary before releasing any result or count.
            var currentDataset = riskSnapshot(actor, requestedRange, loadedRange, target);
            if (!dataset.equals(currentDataset)
                    || !revision.equals(currentRevision(actor))
                    || sessionGeneration != securitySession.generation()
                    || !Objects.equals(desktopActor, securitySession.currentOrNull())) {
                return unavailable(scope, generatedAt, AnalysisStatus.STALE,
                        "分析期间数据或授权发生变化，请重新分析。");
            }
            long elapsedMillis = (System.nanoTime() - started) / 1_000_000L;
            log.info("本地智能风险分析完成：版本={}/{}/{}，读取行数={}，结果数={}/{}/{}，耗时={}ms",
                    AnomalyDetectionEngine.VERSION, DuplicateDetectionEngine.VERSION,
                    RecurringExpenseDetectionEngine.VERSION, dataset.transactions().size(),
                    anomalies.findings().size(), duplicates.findings().size(),
                    recurring.findings().size(), elapsedMillis);
            return new Phase4BRiskAnalysis(anomalies, duplicates, recurring);
        } catch (AccessDeniedException e) {
            return unavailable(scope, generatedAt, AnalysisStatus.NO_PERMISSION,
                    "当前身份无权执行这项分析。");
        } catch (AnalysisDataLimitException e) {
            return unavailable(scope, generatedAt, AnalysisStatus.FAILED,
                    "分析范围超过本次安全上限，请缩短日期范围后重试。");
        } catch (AppException e) {
            log.warn("本地智能风险分析未完成：类型={}，错误编号={}",
                    e.getClass().getSimpleName(), e.errorCode() == null ? "无" : e.errorCode());
            return unavailable(scope, generatedAt, AnalysisStatus.FAILED,
                    "本地分析暂未完成，请稍后重试。");
        }
    }

    private AnalysisDataset riskSnapshot(AccessContext actor, DateRange requestedRange,
            DateRange loadedRange, PlanningTarget target) {
        return target == null ? dataSource.load(actor, requestedRange, loadedRange,
                EnumSet.of(TxnType.EXPENSE), AuthorizedAnalysisDataSource.DEFAULT_MAX_ROWS)
                : dataSource.loadScopedRisks(actor, requestedRange, loadedRange,
                        EnumSet.of(TxnType.EXPENSE), AuthorizedAnalysisDataSource.DEFAULT_MAX_ROWS, target);
    }

    /** Unsaved form recommendation; never creates or edits a transaction. */
    public AnalysisResult<CategorySuggestion> recommendCategories(AccessContext actor,
            CategoryRequest request) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(request);
        LocalDateTime generatedAt = LocalDateTime.now(clock).withNano(0);
        LocalDate today = generatedAt.toLocalDate();
        AnalysisScope scope = new AnalysisScope(actor.identityId(), actor.householdId(),
                actor.memberId(), new DateRange(today.minusYears(1), today),
                EnumSet.of(request.transactionType()));
        return runAuthorized(actor, scope, generatedAt, AnalysisType.CATEGORY_RECOMMENDATION,
                CategoryRecommendationEngine.VERSION,
                () -> dataSource.loadCategoryCorpus(actor, today, request.transactionType()),
                data -> categoryEngine.recommend(data.history(), data.categories(), request,
                        scope, generatedAt));
    }

    /** Current-month projection for an explicit personal or family-public scope. */
    public AnalysisResult<MonthForecast> forecastMonth(AccessContext actor, PlanningTarget target) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(target);
        LocalDateTime generatedAt = LocalDateTime.now(clock).withNano(0);
        LocalDate today = generatedAt.toLocalDate();
        AnalysisScope scope = planningScope(actor, today);
        return runAuthorized(actor, scope, generatedAt, AnalysisType.MONTH_END_FORECAST,
                FinancialForecastEngine.VERSION, () -> dataSource.loadPlanning(actor, today, target),
                data -> forecastEngine.analyze(data, scope, generatedAt));
    }

    /** Next-month budget drafts only; adoption still belongs to the existing authorized service. */
    public AnalysisResult<BudgetSuggestion> suggestBudgets(AccessContext actor,
            PlanningTarget target) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(target);
        LocalDateTime generatedAt = LocalDateTime.now(clock).withNano(0);
        LocalDate today = generatedAt.toLocalDate();
        AnalysisScope scope = planningScope(actor, today);
        return runAuthorized(actor, scope, generatedAt, AnalysisType.BUDGET_SUGGESTION,
                BudgetSuggestionEngine.VERSION, () -> dataSource.loadPlanning(actor, today, target),
                data -> budgetEngine.analyze(data, scope, generatedAt));
    }

    /** 本月总结（summary-v1）：实际收支与月底预测严格分开；家庭/个人口径互不混合。 */
    public AnalysisResult<MonthlySummary> monthlySummary(AccessContext actor,
            PlanningTarget target) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(target);
        LocalDateTime generatedAt = LocalDateTime.now(clock).withNano(0);
        LocalDate today = generatedAt.toLocalDate();
        AnalysisScope scope = planningScope(actor, today);
        return runAuthorized(actor, scope, generatedAt, AnalysisType.MONTHLY_SUMMARY,
                MonthlySummaryEngine.VERSION, () -> loadSummarySnapshot(actor, today, target),
                snapshot -> {
                    int threshold = Math.max(0, settings.getInt(AMOUNT_THRESHOLD_KEY, 100_000_000));
                    int multiple = Math.max(2, settings.getInt(AMOUNT_MULTIPLE_KEY, 10));
                    int duplicateHours = Math.max(1, Math.min(72,
                            settings.getInt(DUPLICATE_WINDOW_KEY, 72)));
                    var forecast = forecastEngine.analyze(snapshot.planning(), scope, generatedAt);
                    var anomalies = anomalyEngine.analyze(snapshot.riskWindow(), scope,
                            generatedAt, new AnomalyDetectionEngine.Config(threshold, multiple));
                    var duplicates = duplicateEngine.analyze(snapshot.riskWindow(), scope,
                            generatedAt, new DuplicateDetectionEngine.Config(duplicateHours));
                    return summaryEngine.analyze(new SummaryInputs(snapshot.planning(),
                            snapshot.riskWindow(), forecast, anomalies, duplicates), scope,
                            generatedAt);
                });
    }

    /** 财务健康指标（health-v1）：透明公式 + 数据不足策略；不合成综合分。 */
    public AnalysisResult<HealthReport> healthIndicators(AccessContext actor,
            PlanningTarget target) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(target);
        LocalDateTime generatedAt = LocalDateTime.now(clock).withNano(0);
        LocalDate today = generatedAt.toLocalDate();
        AnalysisScope scope = planningScope(actor, today);
        return runAuthorized(actor, scope, generatedAt, AnalysisType.HEALTH_INDICATOR,
                HealthIndicatorEngine.VERSION, () -> dataSource.loadPlanning(actor, today, target),
                data -> healthEngine.analyze(data, scope, generatedAt));
    }

    /** 总结的一次授权读取：规划快照（12 个月窗口）+ 异常/重复所需的支出风险窗口。 */
    private SummarySnapshot loadSummarySnapshot(AccessContext actor, LocalDate today,
            PlanningTarget target) {
        YearMonth month = YearMonth.from(today);
        DateRange requested = new DateRange(month.atDay(1), month.atEndOfMonth());
        DateRange riskLoaded = new DateRange(requested.from().minusYears(3), requested.to());
        return new SummarySnapshot(dataSource.loadPlanning(actor, today, target),
                riskSnapshot(actor, requested, riskLoaded, target));
    }

    /** 两个不可变快照组成的复合读取单位；重读比对时整体判等。 */
    private record SummarySnapshot(PlanningDataset planning, AnalysisDataset riskWindow) { }

    private AnalysisScope planningScope(AccessContext actor, LocalDate asOf) {
        YearMonth month = YearMonth.from(asOf);
        return new AnalysisScope(actor.identityId(), actor.householdId(), actor.memberId(),
                new DateRange(month.atDay(1), month.atEndOfMonth()),
                EnumSet.of(TxnType.INCOME, TxnType.EXPENSE));
    }

    private <D, T> AnalysisResult<T> runAuthorized(AccessContext actor, AnalysisScope scope,
            LocalDateTime generatedAt, AnalysisType type, String version, Supplier<D> read,
            Function<D, AnalysisResult<T>> compute) {
        long generation = securitySession.generation();
        AccessContext desktopActor = securitySession.currentOrNull();
        long started = System.nanoTime();
        try {
            if (desktopActor != null && !desktopActor.equals(actor)) {
                throw new AccessDeniedException();
            }
            AnalysisRevision revision = currentRevision(actor);
            D snapshot = read.get();
            AnalysisResult<T> result = compute.apply(snapshot);
            afterCompute.run();
            if (identityChanged(generation, desktopActor)) {
                return AnalysisResult.unavailable(type, scope, generatedAt, version,
                        AnalysisStatus.STALE, "分析期间身份发生变化，请以当前身份重新分析。");
            }
            D current = read.get();
            if (!snapshot.equals(current) || !revision.equals(currentRevision(actor))
                    || identityChanged(generation, desktopActor)) {
                return AnalysisResult.unavailable(type, scope, generatedAt, version,
                        AnalysisStatus.STALE, "分析期间数据或授权发生变化，请重新分析。");
            }
            log.info("本地预测建议完成：版本={}，状态={}，样本数={}，耗时={}ms", version,
                    result.status(), result.evidence().sampleCount(),
                    (System.nanoTime() - started) / 1_000_000L);
            return result;
        } catch (AccessDeniedException e) {
            return AnalysisResult.unavailable(type, scope, generatedAt, version,
                    AnalysisStatus.NO_PERMISSION, "当前身份无权执行这项分析。");
        } catch (AnalysisDataLimitException e) {
            return AnalysisResult.unavailable(type, scope, generatedAt, version,
                    AnalysisStatus.FAILED, "分析范围超过本次安全上限，请缩短历史范围后重试。");
        } catch (AppException | ArithmeticException e) {
            log.warn("本地预测建议未完成：版本={}，错误类型={}", version,
                    e.getClass().getSimpleName());
            return AnalysisResult.unavailable(type, scope, generatedAt, version,
                    AnalysisStatus.FAILED, "本地分析暂未完成，请检查数据范围或稍后重试。");
        }
    }

    private boolean identityChanged(long generation, AccessContext desktopActor) {
        return generation != securitySession.generation()
                || !Objects.equals(desktopActor, securitySession.currentOrNull());
    }

    private Phase4BRiskAnalysis unavailable(AnalysisScope scope, LocalDateTime generatedAt,
            AnalysisStatus status, String conclusion) {
        return new Phase4BRiskAnalysis(
                AnalysisResult.unavailable(AnalysisType.ANOMALY_CONSUMPTION, scope, generatedAt,
                        AnomalyDetectionEngine.VERSION, status, conclusion),
                AnalysisResult.unavailable(AnalysisType.SUSPECTED_DUPLICATE, scope, generatedAt,
                        DuplicateDetectionEngine.VERSION, status, conclusion),
                AnalysisResult.unavailable(AnalysisType.RECURRING_EXPENSE, scope, generatedAt,
                        RecurringExpenseDetectionEngine.VERSION, status, conclusion));
    }
}

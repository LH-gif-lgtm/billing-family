package com.billing.intelligence;

import com.billing.domain.DateRange;
import com.billing.domain.TxnType;
import com.billing.infra.AppException;
import com.billing.intelligence.data.AnalysisDataLimitException;
import com.billing.intelligence.data.AuthorizedAnalysisDataSource;
import com.billing.intelligence.engine.AnomalyDetectionEngine;
import com.billing.intelligence.engine.DuplicateDetectionEngine;
import com.billing.intelligence.engine.RecurringExpenseDetectionEngine;
import com.billing.intelligence.model.AnalysisResult;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisStatus;
import com.billing.intelligence.model.AnalysisType;
import com.billing.intelligence.model.Phase4BRiskAnalysis;
import com.billing.security.AccessContext;
import com.billing.security.AccessDeniedException;
import com.billing.security.SecuritySession;
import com.billing.service.SettingService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Synchronous phase 4B facade. Callers may run it in a JavaFX {@code Task}; this class has no UI,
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

    /** Runs B1, B2 and B3 against a freshly authorized immutable snapshot. */
    public Phase4BRiskAnalysis analyzeRisks(AccessContext actor, DateRange requestedRange) {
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
            var dataset = dataSource.load(actor, requestedRange, loadedRange,
                    EnumSet.of(TxnType.EXPENSE), AuthorizedAnalysisDataSource.DEFAULT_MAX_ROWS);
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
            var currentDataset = dataSource.load(actor, requestedRange, loadedRange,
                    EnumSet.of(TxnType.EXPENSE), AuthorizedAnalysisDataSource.DEFAULT_MAX_ROWS);
            if (!dataset.equals(currentDataset)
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

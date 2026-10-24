package com.billing.intelligence.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Immutable, explainable output shared by all phase 4B engines. */
public record AnalysisResult<T>(AnalysisType analysisType, AnalysisScope scope,
                                LocalDateTime generatedAt, String algorithmVersion,
                                AnalysisStatus status, String conclusion, Evidence evidence,
                                Optional<Confidence> confidence, FeedbackState feedbackState,
                                String suggestedAction, List<T> findings) {
    public AnalysisResult {
        Objects.requireNonNull(analysisType);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(generatedAt);
        Objects.requireNonNull(algorithmVersion);
        Objects.requireNonNull(status);
        Objects.requireNonNull(conclusion);
        Objects.requireNonNull(evidence);
        confidence = Objects.requireNonNull(confidence);
        Objects.requireNonNull(feedbackState);
        Objects.requireNonNull(suggestedAction);
        findings = List.copyOf(Objects.requireNonNull(findings));
    }

    public static <T> AnalysisResult<T> unavailable(AnalysisType type, AnalysisScope scope,
            LocalDateTime generatedAt, String version, AnalysisStatus status, String conclusion) {
        return new AnalysisResult<>(type, scope, generatedAt, version, status, conclusion,
                Evidence.empty(scope.range()), Optional.empty(), FeedbackState.UNREVIEWED,
                "请检查当前身份、数据范围或稍后重新分析。", List.of());
    }
}

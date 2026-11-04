package com.billing.platform.error;

import com.billing.app.AppPathsException;
import com.billing.db.DbException;
import com.billing.domain.DomainException;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import com.billing.intelligence.data.AnalysisDataLimitException;
import com.billing.security.AccessDeniedException;
import com.billing.security.LedgerOwnershipException;
import com.billing.security.windows.IsolationException;
import com.billing.security.windows.WindowsSecurityException;

/**
 * 把现有异常层次映射为稳定错误分类。
 *
 * <p>只做只读分类，不改变异常、不吞异常。未识别异常归为 {@link ErrorCategory#UNEXPECTED}，
 * 调用方仍必须记录原始异常。
 */
public final class ErrorClassifier {

    private ErrorClassifier() {
    }

    public static ErrorCategory classify(Throwable failure) {
        if (failure == null) {
            return ErrorCategory.UNEXPECTED;
        }
        if (failure instanceof AccessDeniedException) {
            return ErrorCategory.AUTHORIZATION;
        }
        if (failure instanceof ValidationException) {
            return ErrorCategory.VALIDATION;
        }
        if (failure instanceof AnalysisDataLimitException) {
            return ErrorCategory.LIMIT;
        }
        if (failure instanceof DomainException || failure instanceof BusinessException) {
            return ErrorCategory.BUSINESS_RULE;
        }
        if (failure instanceof LedgerOwnershipException || failure instanceof IsolationException
                || failure instanceof WindowsSecurityException) {
            return ErrorCategory.SECURITY;
        }
        if (failure instanceof DbException) {
            return ErrorCategory.PERSISTENCE;
        }
        if (failure instanceof AppPathsException) {
            return ErrorCategory.CONFIGURATION;
        }
        return ErrorCategory.UNEXPECTED;
    }
}

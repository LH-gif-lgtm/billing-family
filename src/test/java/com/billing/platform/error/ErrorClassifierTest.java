package com.billing.platform.error;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.billing.db.DbException;
import com.billing.domain.DomainException;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import com.billing.security.AccessDeniedException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ErrorClassifierTest {

    @Test
    @DisplayName("已知异常映射到稳定分类")
    void classifiesKnownFailures() {
        assertEquals(ErrorCategory.VALIDATION,
                ErrorClassifier.classify(new ValidationException(
                        List.of(new ValidationException.FieldError("amount", "金额不合法")))));
        assertEquals(ErrorCategory.BUSINESS_RULE,
                ErrorClassifier.classify(new DomainException("业务规则不允许")));
        assertEquals(ErrorCategory.BUSINESS_RULE,
                ErrorClassifier.classify(new BusinessException("业务冲突")));
        assertEquals(ErrorCategory.AUTHORIZATION,
                ErrorClassifier.classify(new AccessDeniedException()));
        assertEquals(ErrorCategory.PERSISTENCE,
                ErrorClassifier.classify(new DbException("写库失败")));
    }

    @Test
    @DisplayName("未知异常归为 UNEXPECTED，空值也不抛二次异常")
    void unknownIsUnexpected() {
        assertEquals(ErrorCategory.UNEXPECTED,
                ErrorClassifier.classify(new IllegalStateException("boom")));
        assertEquals(ErrorCategory.UNEXPECTED, ErrorClassifier.classify(null));
    }
}

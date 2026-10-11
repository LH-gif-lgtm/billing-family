package com.billing.service.validation;

import com.billing.infra.ValidationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 字段级校验结果收集器。
 *
 * <p>刻意<b>收集全部错误再一次性抛出</b>，而不是遇到第一个错误就中断：用户填了 5 个字段、
 * 其中 3 个有问题时，一次告诉他 3 处比让他改一处、再发现一处、再改一处要好得多。
 *
 * <p>用法：{@code ValidationResult result = new ValidationResult(); result.reject("name", "…");
 * result.throwIfInvalid();}
 */
public final class ValidationResult {

    private final List<ValidationException.FieldError> errors = new ArrayList<>();

    /** 记录一个字段错误。 */
    public void reject(String field, String message) {
        errors.add(new ValidationException.FieldError(field, message));
    }

    /** 条件成立时记录错误（让调用点读起来像一句规则）。 */
    public void rejectIf(boolean condition, String field, String message) {
        if (condition) {
            reject(field, message);
        }
    }

    public boolean isValid() {
        return errors.isEmpty();
    }

    public List<ValidationException.FieldError> errors() {
        return List.copyOf(errors);
    }

    /** 取某个字段的错误说明（界面用于在输入框下方显示提示）。 */
    public Optional<String> errorOf(String field) {
        return errors.stream().filter(e -> e.field().equals(field))
                .map(ValidationException.FieldError::message).findFirst();
    }

    /** 校验未通过时抛出异常，界面据此高亮字段并显示说明。 */
    public void throwIfInvalid() {
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }
}

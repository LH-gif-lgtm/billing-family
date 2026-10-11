package com.billing.infra;

import java.util.List;

/**
 * 输入校验失败（字段级错误）。
 *
 * <p>与 {@link BusinessException} 的分工：本异常表示"用户填的内容不合法"（名称为空、金额超限、
 * 日期顺序颠倒），界面应当把 {@link #fieldErrors()} 高亮到对应输入框；
 * 后者表示"输入合法但业务不允许"（分类已停用、账户被引用），界面应给出解释与出路。
 *
 * <p>这条区分直接决定用户体验：前者需要用户改输入，后者需要用户改变做法或接受提示。
 */
public class ValidationException extends AppException {

    private static final long serialVersionUID = 1L;

    /** 字段名 → 错误说明。字段名对应界面上的输入项（如 {@code name}、{@code amount}）。 */
    private final List<FieldError> fieldErrors;

    public ValidationException(List<FieldError> fieldErrors) {
        super(buildMessage(fieldErrors), List.of(), null, null);
        this.fieldErrors = List.copyOf(fieldErrors);
    }

    public List<FieldError> fieldErrors() {
        return fieldErrors;
    }

    /** 单字段错误。 */
    public record FieldError(String field, String message) {
    }

    private static String buildMessage(List<FieldError> errors) {
        if (errors.isEmpty()) {
            return "输入的内容不符合要求。";
        }
        if (errors.size() == 1) {
            return errors.get(0).message();
        }
        StringBuilder builder = new StringBuilder("有 ").append(errors.size()).append(" 处需要修改：");
        for (FieldError error : errors) {
            builder.append('\n').append("· ").append(error.message());
        }
        return builder.toString();
    }
}

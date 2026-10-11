package com.billing.ui.control;

import java.time.LocalDate;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Tooltip;
import javafx.util.StringConverter;

/**
 * 日期输入框（G-48）：非法输入<b>不会被静默忽略</b>。
 *
 * <h2>为什么必须自己做这件事</h2>
 * JavaFX 的 {@code DatePicker} 在用户手输一个无法解析的日期时（例如 {@code 2026-02-30}），
 * 会<b>保留旧的值</b>而不报错：输入框里显示着 2026-02-30，{@code getValue()} 却还是上一次的日期。
 * 于是一笔账单会以"用户以为改了、其实是旧日期"的方式被保存下来——
 * 这类"静默沿用旧值"正是防呆规则最需要拦住的一类问题。
 *
 * <p>解析规则在 {@link DateInput} 里（纯逻辑、有测试），本控件只负责把它接到界面上：
 * 非法时清空值并标记非法（红框 + 提示），让"保存"必然被校验拦住。
 */
public final class DateField extends DatePicker {

    private final ReadOnlyBooleanWrapper invalid = new ReadOnlyBooleanWrapper(false);
    private final Tooltip errorTip = new Tooltip();

    public DateField() {
        getStyleClass().add("date-field");
        setConverter(new StrictConverter());
        setTooltip(errorTip);
        setPromptText("yyyy-MM-dd");
        setEditable(true);
    }

    /** 是否处于"有内容但日期非法"的状态（界面据此加红框并阻止提交）。 */
    public ReadOnlyBooleanProperty invalidProperty() {
        return invalid.getReadOnlyProperty();
    }

    public boolean isInvalid() {
        return invalid.get();
    }

    /** 非法时的原文（错误提示里带出来，便于用户看出自己写错了什么）。 */
    public String invalidText() {
        String text = getEditor().getText();
        return text == null ? "" : text.strip();
    }

    private void markInvalid(String message) {
        invalid.set(true);
        errorTip.setText(message);
        if (!getStyleClass().contains("field-error")) {
            getStyleClass().add("field-error");
        }
    }

    private void clearInvalid() {
        invalid.set(false);
        errorTip.setText(null);
        getStyleClass().remove("field-error");
    }

    /**
     * 严格转换器：解析失败时返回 null（而不是保留旧值）。
     *
     * <p>保留旧值就是"静默改数据"的来源；返回 null 会让上层校验必然拦住这次保存。
     * 编辑器里的文本不动——清空用户输入等于替用户做决定。
     */
    private final class StrictConverter extends StringConverter<LocalDate> {

        @Override
        public String toString(LocalDate date) {
            return DateInput.format(date);
        }

        @Override
        public LocalDate fromString(String text) {
            DateInput.Result result = DateInput.parse(text);
            if (result.isOk()) {
                clearInvalid();
                return result.value();
            }
            if (result.error() == null) {
                // 空文本：视为"未填写"，由上层给出"请选择日期"
                clearInvalid();
                return null;
            }
            markInvalid(result.error());
            return null;
        }
    }
}

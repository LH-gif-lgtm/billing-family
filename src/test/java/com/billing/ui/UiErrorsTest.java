package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.DbException;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 错误文案测试（G-45）。
 *
 * <p>这条测试守的是一条**用户永远不该看到的东西**：堆栈、SQL、异常类名。
 * 它们一旦出现在界面上，用户既看不懂、也无法据此求助；因此必须由测试而不是人工检查来保证。
 */
class UiErrorsTest {

    @Test
    @DisplayName("业务异常：给出原因、数据状态、建议与错误编号")
    void businessFailureFormat() {
        BusinessException failure = new BusinessException("该账户已被 12 笔账单使用，不能删除。",
                "可以改为停用：历史记录会完整保留。");

        String text = UiErrors.describe(failure, "BILL-2026-000123");

        assertTrue(text.contains("该账户已被 12 笔账单使用"), text);
        assertTrue(text.contains("数据没有被修改"), text);
        assertTrue(text.contains("建议："), text);
        assertTrue(text.contains("改为停用"), text);
        assertTrue(text.contains("BILL-2026-000123"), text);
    }

    @Test
    @DisplayName("校验失败：逐字段列出需要修改的地方，字段名已翻译成界面说法")
    void validationFailureListsFields() {
        ValidationException failure = new ValidationException(List.of(
                new ValidationException.FieldError("name", "请填写账户名称"),
                new ValidationException.FieldError("amount", "金额必须大于 0")));

        String text = UiErrors.describe(failure, null);

        assertTrue(text.contains("名称：请填写账户名称"), text);
        assertTrue(text.contains("金额：金额必须大于 0"), text);
        assertTrue(text.contains("数据没有被修改"), text);
    }

    @Test
    @DisplayName("数据库异常：不泄露 SQL 与异常类名")
    void databaseFailureHidesTechnicalDetails() {
        DbException failure = new DbException("操作失败，数据没有被修改。",
                new java.sql.SQLException("CHECK constraint failed: amount_minor > 0"));

        String text = UiErrors.describe(failure, "BILL-2026-000200");

        assertTrue(text.contains("数据没有被修改"), text);
        assertFalse(text.contains("CHECK constraint"), "不得出现数据库约束原文：" + text);
        assertFalse(text.contains("SQLException"), "不得出现异常类名：" + text);
        assertFalse(text.contains("java.sql"), "不得出现包名：" + text);
    }

    @Test
    @DisplayName("未预期异常：不谎称「数据没有被修改」，而是建议做一次检查")
    void unexpectedFailureIsHonest() {
        NullPointerException failure = new NullPointerException("some internal detail");

        String text = UiErrors.describe(failure, "BILL-2026-000300");

        assertTrue(text.contains("未预期的问题"), text);
        assertFalse(text.contains("some internal detail"), "不得把内部信息直接展示给用户：" + text);
        assertTrue(text.contains("数据库检查"), text);
        assertFalse(text.contains("NullPointerException"), text);
    }

    @Test
    @DisplayName("任何文案都不包含堆栈样式的片段")
    void noStackTraceFragments() {
        Throwable failure = new IllegalStateException("boom");

        String text = UiErrors.describe(failure, null);

        for (String forbidden : List.of("\tat ", "Exception in thread", ".java:", "Caused by:")) {
            assertFalse(text.contains(forbidden), "不得出现堆栈片段「" + forbidden + "」：" + text);
        }
    }

    @Test
    @DisplayName("字段名翻译覆盖常用字段；未知字段回退为「该字段」而不是显示内部名")
    void fieldLabelsAreFriendly() {
        assertTrue(UiErrors.fieldLabel("amount").contains("金额"));
        assertTrue(UiErrors.fieldLabel("targetAccount").contains("转入账户"));
        assertTrue(UiErrors.fieldLabel("voidReason").contains("作废原因"));
        assertFalse(UiErrors.fieldLabel("someInternalField").contains("someInternalField"));
    }
}

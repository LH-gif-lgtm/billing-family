package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DomainException;
import com.billing.domain.Money;
import com.billing.ui.control.MoneyInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 金额输入逻辑测试（G-01~G-05 的界面侧）。
 *
 * <p>这些断言原本打算针对 JavaFX 控件写，但控件的行为依赖界面事件（失焦、鼠标），无法在无界面环境
 * 稳定测试。因此把"解析与校验"抽成 {@link MoneyInput}——它是界面上最该被测的一段逻辑：
 * 用户输入的金额到底会不会变成正确的数字。
 */
class MoneyInputTest {

    @Test
    @DisplayName("空输入不算错误（用户还在输入，不该立刻红字）")
    void blankInputIsNotAnError() {
        for (String raw : new String[] {null, "", "   "}) {
            MoneyInput.Result result = MoneyInput.parse(raw);
            assertFalse(result.hasValue());
            assertFalse(result.hasError(), "空白输入不应报错：" + raw);
        }
    }

    @Test
    @DisplayName("常见写法都能解析：¥、千分位、全角数字、元、会计负数")
    void parsesCommonForms() {
        assertEquals(6800L, MoneyInput.parse("68").value().orElseThrow().toMinor());
        assertEquals(6850L, MoneyInput.parse("68.5").value().orElseThrow().toMinor());
        assertEquals(123_456L, MoneyInput.parse("￥1,234.56").value().orElseThrow().toMinor());
        assertEquals(6800L, MoneyInput.parse(" 68 元 ").value().orElseThrow().toMinor());
        assertEquals(123_400L, MoneyInput.parse("１２３４").value().orElseThrow().toMinor());
        assertEquals(-123_450L, MoneyInput.parse("(1234.5)").value().orElseThrow().toMinor());
    }

    @Test
    @DisplayName("非法输入给出带原文的具体原因，而不是笼统的「输入有误」")
    void invalidInputExplainsItself() {
        MoneyInput.Result result = MoneyInput.parse("abc");

        assertTrue(result.hasError());
        assertTrue(result.error().orElseThrow().contains("abc"), result.error().orElseThrow());
    }

    @Test
    @DisplayName("三位小数被拒绝并说明是精度问题（绝不静默舍入）")
    void tooManyDecimalsIsRejected() {
        MoneyInput.Result result = MoneyInput.parse("1.234");

        assertTrue(result.hasError());
        assertTrue(result.error().orElseThrow().contains("两位小数"), result.error().orElseThrow());
    }

    @Test
    @DisplayName("超过单笔上限时提示上限值")
    void overLimitExplainsLimit() {
        MoneyInput.Result result = MoneyInput.parse("999999999.99");

        assertTrue(result.hasError());
        assertTrue(result.error().orElseThrow().contains("99,999,999.99"),
                result.error().orElseThrow());
    }

    @Test
    @DisplayName("记账用金额：空/非法/非正都会抛出，且文案已是人话")
    void requirePositiveAmountRules() {
        assertEquals(6800L, MoneyInput.requirePositiveAmount("68").toMinor());

        DomainException blank = org.junit.jupiter.api.Assertions.assertThrows(DomainException.class,
                () -> MoneyInput.requirePositiveAmount("   "));
        assertTrue(blank.userMessage().contains("请填写金额"), blank.userMessage());

        DomainException zero = org.junit.jupiter.api.Assertions.assertThrows(DomainException.class,
                () -> MoneyInput.requirePositiveAmount("0"));
        assertTrue(zero.userMessage().contains("大于 0"), zero.userMessage());

        DomainException bad = org.junit.jupiter.api.Assertions.assertThrows(DomainException.class,
                () -> MoneyInput.requirePositiveAmount("68元5角"));
        assertTrue(bad.userMessage().contains("68元5角"), "报错要带出原文：" + bad.userMessage());
    }

    @Test
    @DisplayName("回填与规范化判断：只在写法不规范时才改写输入框")
    void normalizationRules() {
        Money value = Money.parse("68");
        assertEquals("68.00", MoneyInput.formatForInput(value));
        assertEquals("", MoneyInput.formatForInput(null));

        assertFalse(MoneyInput.isNormalized("68", value), "68 应被补齐为 68.00");
        assertTrue(MoneyInput.isNormalized("68.00", value));
        assertFalse(MoneyInput.isNormalized("68.", value));
    }
}

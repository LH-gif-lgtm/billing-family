package com.billing.ui.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 日期输入解析测试（G-48 / T-Date-04）。
 *
 * <p>本类守的是一个很容易被"容错"错掉的地方：<b>不存在的日期必须被拒绝，而不是被悄悄调整</b>。
 * Java 默认的 SMART 解析会把 2026-02-30 变成 2026-02-28——看起来"更友好"，
 * 实际上是替用户改了数据，而且不吭声。月底对账时没人能解释那两天去哪了。
 */
class DateInputTest {

    @Test
    @DisplayName("T-Date-04（G-48）：不存在的日期被拒绝，而不是被调整成最近的有效日期")
    void impossibleDatesAreRejectedNotAdjusted() {
        for (String text : new String[] {"2026-02-30", "2026-04-31", "2026-13-01",
                "2025-02-29", "2026-00-10", "2026-01-00"}) {
            DateInput.Result result = DateInput.parse(text);

            assertFalse(result.isOk(), text + " 不该被当成有效日期");
            assertNull(result.value());
            assertTrue(result.error().contains(text), "错误里要带出原文：" + result.error());
        }
    }

    @Test
    @DisplayName("不存在的日期给出针对性提示（说的是「这个日期不存在」而不是「写法不对」）")
    void impossibleDateGetsASpecificMessage() {
        DateInput.Result result = DateInput.parse("2026-02-30");

        assertTrue(result.error().contains("不存在"), result.error());
        assertTrue(result.error().contains("2026-09-15"), "提示里要给出正确写法：" + result.error());
    }

    @Test
    @DisplayName("闰年 2 月 29 日：闰年接受、非闰年拒绝")
    void leapYearIsHandledStrictly() {
        assertEquals(LocalDate.of(2028, 2, 29), DateInput.parse("2028-02-29").value(),
                "2028 是闰年");
        assertFalse(DateInput.parse("2027-02-29").isOk(), "2027 不是闰年");
    }

    @Test
    @DisplayName("常见写法都能识别：短横线 / 斜杠 / 点 / 紧凑 / 中文年月日 / 全角数字")
    void commonFormatsAreAccepted() {
        LocalDate expected = LocalDate.of(2026, 9, 15);

        assertEquals(expected, DateInput.parse("2026-09-15").value());
        assertEquals(expected, DateInput.parse("2026/9/15").value());
        assertEquals(expected, DateInput.parse("2026.9.15").value());
        assertEquals(expected, DateInput.parse("20260915").value());
        assertEquals(expected, DateInput.parse("2026年9月15日").value());
        assertEquals(expected, DateInput.parse("２０２６－０９－１５").value(),
                "全角数字与全角连字符都要认（中文输入法下很常见）");
        assertEquals(expected, DateInput.parse("  2026-09-15  ").value(), "首尾空白不算错");
    }

    @Test
    @DisplayName("认不出来的文本被拒绝，并带出原文与正确写法")
    void unparsableTextIsRejected() {
        DateInput.Result result = DateInput.parse("九月十五");

        assertFalse(result.isOk());
        assertTrue(result.error().contains("九月十五"), result.error());
        assertTrue(result.error().contains("yyyy-MM-dd"), result.error());
    }

    @Test
    @DisplayName("空文本视为「未填写」：不报错，由上层给出「请选择日期」")
    void blankMeansNotFilledYet() {
        for (String text : new String[] {null, "", "   "}) {
            DateInput.Result result = DateInput.parse(text);
            assertNull(result.value());
            assertNull(result.error(), "空文本不该产生格式错误：" + text);
        }
    }

    @Test
    @DisplayName("展示格式统一为 yyyy-MM-dd（G-13，与全库一致）")
    void formatsUseIsoStyle() {
        assertEquals("2026-09-15", DateInput.format(LocalDate.of(2026, 9, 15)));
        assertEquals("2026-01-05", DateInput.format(LocalDate.of(2026, 1, 5)));
        assertEquals("", DateInput.format(null));
    }
}

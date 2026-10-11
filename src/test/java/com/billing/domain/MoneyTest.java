package com.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 金额值对象测试（TEST_PLAN §3.1 的 T-Money-01 ~ T-Money-08）。
 *
 * <p>这是全系统最不能出错的一处：金额一旦不精确，对账就永远对不上，而且不会立刻暴露。
 * 因此这里逐条覆盖"拒绝什么、接受什么、怎么显示"，而不是只测几个正常值。
 */
class MoneyTest {

    // ================= T-Money-01：范围与正负 =================

    @Test
    @DisplayName("T-Money-01：0 与负数可以表示，但记账入口必须拒绝（方向由类型表达）")
    void requirePositiveRejectsZeroAndNegative() {
        assertEquals(0L, Money.ofMinor(0).toMinor());
        assertEquals(-100L, Money.ofMinor(-100).toMinor());

        assertThrows(DomainException.class, () -> Money.ofMinor(0).requirePositive());
        assertThrows(DomainException.class, () -> Money.ofMinor(-1).requirePositive());
        assertTrue(Money.ofMinor(1).requirePositive().isPositive());
        assertEquals("金额必须大于 0",
                assertThrows(DomainException.class, () -> Money.ofMinor(0).requirePositive()).userMessage());
    }

    @Test
    @DisplayName("T-Money-02：单笔上限单独校验（等于上限通过，超过拒绝，提示带出上限值）")
    void singleTransactionLimitIsEnforced() {
        assertEquals(Money.MAX_TXN_MINOR,
                Money.ofMinor(Money.MAX_TXN_MINOR).requireWithinTxnLimit().toMinor(), "等于上限应通过");

        DomainException failure = assertThrows(DomainException.class,
                () -> Money.ofMinor(Money.MAX_TXN_MINOR + 1).requireWithinTxnLimit());
        assertTrue(failure.userMessage().contains("单笔金额不能超过"), failure.userMessage());
        assertTrue(failure.userMessage().contains("99,999,999.99"), "提示要写明上限：" + failure.userMessage());
    }

    @Test
    @DisplayName("T-Money-02：余额上限比单笔上限大，构造时不因单笔上限拒绝（否则余额无法表示）")
    void balanceRangeIsWiderThanSingleTransactionLimit() {
        assertTrue(Money.MAX_BALANCE_MINOR > Money.MAX_TXN_MINOR);

        Money bigBalance = Money.ofMinor(Money.MAX_BALANCE_MINOR);
        assertEquals(Money.MAX_BALANCE_MINOR, bigBalance.toMinor(),
                "余额允许超出单笔上限，否则累计余额无法表示");
        assertThrows(DomainException.class, () -> Money.ofMinor(Money.MAX_BALANCE_MINOR + 1),
                "超出可表示范围必须拒绝，防止溢出");
    }

    @Test
    @DisplayName("T-Money-03：最多两位小数，绝不静默四舍五入")
    void moreThanTwoDecimalsIsRejectedNotRounded() {
        DomainException failure = assertThrows(DomainException.class,
                () -> Money.ofYuan(new BigDecimal("1.234")));
        assertTrue(failure.userMessage().contains("两位小数"), failure.userMessage());
        assertTrue(failure.userMessage().contains("1.234"), "提示里要带上原值，用户才知道改哪里");

        assertThrows(DomainException.class, () -> Money.parse("1.005"));
        assertEquals(Money.ofMinor(120), Money.parse("1.2"), "一位小数应被接受");
        assertEquals(Money.ofMinor(120), Money.parse("1.20"));
        assertEquals(Money.ofMinor(120), Money.parse("1.2000"), "末尾多余的 0 不算精度");
    }

    // ================= T-Money-04：输入解析 =================

    @ParameterizedTest
    @DisplayName("T-Money-04：接受用户常见的合理写法")
    @CsvSource({
            "68,           6800",
            "68.5,         6850",
            "68.50,        6850",
            "¥68,          6800",
            "'￥1,234.56', 123456",
            "1234.56,      123456",
            "' 68 元 ',    6800",
            "１２３４,      123400",
            "0.01,         1"
    })
    void parsesReasonableInputs(String input, long expectedMinor) {
        assertEquals(expectedMinor, Money.parse(input).toMinor(), "输入：" + input);
    }

    @Test
    @DisplayName("T-Money-04：会计负数写法 (1234.5) 与前置负号都能识别")
    void parsesNegativeForms() {
        assertEquals(-123450L, Money.parse("(1234.5)").toMinor());
        assertEquals(-123450L, Money.parse("-1234.5").toMinor());
        assertEquals(-123450L, Money.parse("-¥1,234.50").toMinor());
    }

    @ParameterizedTest
    @DisplayName("T-Money-04：无法识别时明确报错并带出原文，绝不猜一个数字")
    @ValueSource(strings = {"", "   ", "abc", "68元5角", "1.2.3", "--1", "¥¥", "１２.３.４"})
    void rejectsUnparsableInput(String input) {
        DomainException failure = assertThrows(DomainException.class, () -> Money.parse(input));
        assertFalse(failure.userMessage().isBlank());
    }

    // ================= T-Money-05：显示 =================

    @Test
    @DisplayName("T-Money-05：界面显示带千分位与两位小数，负数为 -¥")
    void formatsForDisplay() {
        assertEquals("¥68.00", Money.ofMinor(6800).format());
        assertEquals("¥0.01", Money.ofMinor(1).format());
        assertEquals("¥0.00", Money.ZERO.format());
        assertEquals("¥1,234,567.89", Money.ofMinor(123_456_789L).format());
        assertEquals("-¥68.00", Money.ofMinor(-6800).format());
        assertEquals("-¥1,234.56", Money.ofMinor(-123_456L).format());
    }

    @Test
    @DisplayName("T-Money-05：输入框回填用不带符号的数字形式")
    void plainStringHasNoCurrencySymbol() {
        assertEquals("68.00", Money.ofMinor(6800).toPlainString());
        assertEquals("1234.56", Money.ofMinor(123_456L).toPlainString());
    }

    // ================= T-Money-06：精确性 =================

    @Test
    @DisplayName("T-Money-06：0.1 + 0.2 恰好等于 0.3（浮点做不到的事）")
    void decimalArithmeticIsExact() {
        Money oneJiao = Money.parse("0.1");
        Money twoJiao = Money.parse("0.2");
        Money threeJiao = Money.parse("0.3");

        assertEquals(threeJiao, oneJiao.add(twoJiao));
        assertEquals(30L, oneJiao.add(twoJiao).toMinor(), "0.1 元 + 0.2 元 = 30 分");
        assertEquals("¥0.30", oneJiao.add(twoJiao).format());
        assertNotEquals(0.1 + 0.2, 0.3, "这正是不能使用 double 的原因");
    }

    @Test
    @DisplayName("T-Money-06：元↔分往返无损；加减乘不丢精度")
    void conversionsAndArithmeticAreLossless() {
        for (long minor : new long[] {0, 1, 99, 100, 6800, 123_456_789L, Money.MAX_TXN_MINOR,
                Money.MAX_BALANCE_MINOR}) {
            assertEquals(minor, Money.ofYuan(Money.ofMinor(minor).toYuan()).toMinor(),
                    "分 → 元 → 分 必须无损：" + minor);
        }
        assertEquals(Money.ofMinor(6800), Money.ofMinor(6000).add(Money.ofMinor(800)));
        assertEquals(Money.ofMinor(5200), Money.ofMinor(6000).subtract(Money.ofMinor(800)));
        assertEquals(Money.ofMinor(20400), Money.ofMinor(6800).multiply(3));
        assertEquals(Money.ofMinor(-6800), Money.ofMinor(6800).negate());
        assertEquals(Money.ofMinor(6800), Money.ofMinor(-6800).abs());
    }

    @Test
    @DisplayName("T-Money-07：比较按分进行，不受 scale 写法影响")
    void comparisonIsByMinorUnit() {
        Money a = Money.parse("68");
        Money b = Money.parse("68.00");
        Money c = Money.parse("68.01");

        assertEquals(a, b, "68 与 68.00 必须相等");
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(0, a.compareTo(b));
        assertTrue(a.compareTo(c) < 0);
        assertTrue(c.compareTo(a) > 0);
        assertTrue(Money.ofMinor(-1).compareTo(Money.ZERO) < 0);
    }

    @Test
    @DisplayName("T-Money-07：同一符号判断（用于差额方向一致性）")
    void sameSignDetection() {
        assertTrue(Money.ofMinor(1).hasSameSign(Money.ofMinor(999)));
        assertTrue(Money.ofMinor(-1).hasSameSign(Money.ofMinor(-999)));
        assertFalse(Money.ofMinor(1).hasSameSign(Money.ofMinor(-1)));
        assertFalse(Money.ZERO.hasSameSign(Money.ofMinor(1)));
    }

    // ================= T-Money-08：聚合精确性 =================

    @Test
    @DisplayName("T-Money-08：大量小额相加后仍然精确（模拟账单合计）")
    void aggregationOfManySmallAmountsStaysExact() {
        Money sum = Money.ZERO;
        for (int i = 0; i < 10_000; i++) {
            sum = sum.add(Money.parse("0.01"));
        }
        assertEquals(10_000L, sum.toMinor());
        assertEquals("¥100.00", sum.format(), "1 万笔 0.01 元必须正好等于 100 元");
    }

    @Test
    @DisplayName("余额上限单独校验（与单笔上限不同，两者都有实际可达的触发路径）")
    void balanceLimitIsEnforced() {
        assertThrows(DomainException.class,
                () -> Money.ofMinor(Money.MAX_BALANCE_MINOR + 1),
                "超出可表示范围必须拒绝");
        Money normalBalance = Money.parse("12345.67");
        assertEquals(normalBalance, normalBalance.requireWithinBalanceLimit());
        assertEquals(Money.ofMinor(Money.MAX_BALANCE_MINOR),
                Money.ofMinor(Money.MAX_BALANCE_MINOR).requireWithinBalanceLimit());
    }

    @Test
    @DisplayName("非负校验用于余额调整方向等场景")
    void nonNegativeRequirement() {
        assertEquals(Money.ZERO, Money.ZERO.requireNonNegative());
        assertThrows(DomainException.class, () -> Money.ofMinor(-1).requireNonNegative());
    }
}

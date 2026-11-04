package com.billing.trade.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TradeValueTypesTest {

    @Test
    @DisplayName("金额：两位小数、允许负数、拒绝静默舍入")
    void amountKeepsTwoDecimalsAndAllowsNegative() {
        assertEquals(12_345L, TradeAmount.ofYuan("123.45").toMinor());
        assertEquals(-12_345L, TradeAmount.ofYuan("-123.45").toMinor());
        assertEquals("123.45", TradeAmount.ofYuan("123.45").toPlainString());
        assertEquals(TradeAmount.ofYuan("1.2"), TradeAmount.ofYuan("1.20"));

        DomainException failure = assertThrows(DomainException.class,
                () -> TradeAmount.ofYuan("1.234"));
        assertTrue(failure.userMessage().contains("两位小数"), failure.userMessage());
    }

    @Test
    @DisplayName("金额：整数分保存，加减与溢出检查")
    void amountArithmeticIsExactAndChecked() {
        TradeAmount amount = TradeAmount.ofYuan("0.10").add(TradeAmount.ofYuan("0.20"));
        assertEquals(TradeAmount.ofYuan("0.30"), amount);
        assertEquals(TradeAmount.ofYuan("-1.00"), TradeAmount.ofYuan("2.00").subtract(
                TradeAmount.ofYuan("3.00")));

        assertThrows(DomainException.class,
                () -> TradeAmount.ofMinor(TradeAmount.MAX_MINOR).add(TradeAmount.ofMinor(1)));
        assertThrows(DomainException.class,
                () -> TradeAmount.ofMinor(TradeAmount.MAX_MINOR + 1));
    }

    @Test
    @DisplayName("数量：四位小数、可正可负、拒绝五位小数")
    void quantityKeepsFourDecimalsAndAllowsNegative() {
        assertEquals("1.2345", Quantity.of("1.2345").toString());
        assertEquals("-2.5", Quantity.of("-2.5000").toString());
        assertEquals(Quantity.of("1.23"), Quantity.of("1.2300"));

        DomainException failure = assertThrows(DomainException.class, () -> Quantity.of("1.23456"));
        assertTrue(failure.userMessage().contains("四位小数"), failure.userMessage());
    }

    @Test
    @DisplayName("单价：六位小数、不允许负数、拒绝七位小数")
    void unitPriceKeepsSixDecimalsAndRejectsNegative() {
        assertEquals("44.8946", UnitPrice.of("44.8946").toString());
        assertEquals("0.000001", UnitPrice.of("0.000001").toString());

        assertThrows(DomainException.class, () -> UnitPrice.of("-0.01"));
        DomainException failure = assertThrows(DomainException.class,
                () -> UnitPrice.of("1.2345678"));
        assertTrue(failure.userMessage().contains("六位小数"), failure.userMessage());
    }

    @ParameterizedTest
    @DisplayName("行金额：单价×数量，舍入方式必须显式指定")
    @ValueSource(strings = {"HALF_UP", "DOWN"})
    void lineAmountRequiresExplicitRounding(String mode) {
        RoundingMode rounding = RoundingMode.valueOf(mode);
        TradeAmount amount = UnitPrice.of("0.005").multiply(Quantity.of("1"), rounding);
        assertEquals(rounding == RoundingMode.HALF_UP
                ? TradeAmount.ofYuan("0.01") : TradeAmount.ZERO, amount);
    }

    @Test
    @DisplayName("行金额：44.8946 × 3.5 按 HALF_UP 得到 157.13")
    void lineAmountUsesUnitPricePrecision() {
        TradeAmount amount = UnitPrice.of("44.8946")
                .multiply(Quantity.of("3.5"), RoundingMode.HALF_UP);
        assertEquals(TradeAmount.ofYuan("157.13"), amount);
    }

    @Test
    @DisplayName("空值与非法文本给出领域异常，而不是 NumberFormatException")
    void invalidInputIsWrapped() {
        assertThrows(DomainException.class, () -> TradeAmount.ofYuan((String) null));
        assertThrows(DomainException.class, () -> Quantity.of("abc"));
        assertThrows(DomainException.class, () -> UnitPrice.of(""));
        assertThrows(DomainException.class, () -> UnitPrice.of(new BigDecimal("1E+20")));
    }
}

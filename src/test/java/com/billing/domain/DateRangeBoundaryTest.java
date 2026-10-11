package com.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DateRangeBoundaryTest {

    @Test
    void monthStartAndEndAreInclusive() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 4, 1));
        assertEquals(LocalDate.of(2026, 4, 1), range.from());
        assertEquals(LocalDate.of(2026, 4, 30), range.to());
        assertEquals(LocalDate.of(2026, 5, 1), range.toExclusive());
    }

    @Test
    void decemberRollsOverToNextYearWithoutLosingADay() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2026, 12, 31));
        assertEquals(LocalDate.of(2026, 12, 1), range.from());
        assertEquals(LocalDate.of(2026, 12, 31), range.to());
        assertEquals(LocalDate.of(2027, 1, 1), range.toExclusive());
    }

    @Test
    void leapYearFebruaryContainsTwentyNineDays() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2024, 2, 29));
        assertEquals(LocalDate.of(2024, 2, 1), range.from());
        assertEquals(LocalDate.of(2024, 2, 29), range.to());
        assertEquals(29, range.days());
    }

    @Test
    void nonLeapYearFebruaryContainsTwentyEightDays() {
        DateRange range = DateRange.ofMonth(LocalDate.of(2025, 2, 28));
        assertEquals(LocalDate.of(2025, 2, 28), range.to());
        assertEquals(28, range.days());
    }
}

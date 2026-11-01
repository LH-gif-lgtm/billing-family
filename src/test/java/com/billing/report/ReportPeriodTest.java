package com.billing.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.billing.domain.DateRange;
import com.billing.domain.DomainException;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReportPeriodTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 6);

    @Test
    @DisplayName("P5-1 期间：本月/上月/本季度/上季度/本年/上年边界")
    void resolvesStandardRanges() {
        assertEquals(new DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
                ReportPeriod.THIS_MONTH.range(TODAY, null));
        assertEquals(new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
                ReportPeriod.LAST_MONTH.range(TODAY, null));
        assertEquals(new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31)),
                ReportPeriod.THIS_QUARTER.range(TODAY, null));
        assertEquals(new DateRange(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 9, 30)),
                ReportPeriod.LAST_QUARTER.range(TODAY, null));
        assertEquals(new DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
                ReportPeriod.THIS_YEAR.range(TODAY, null));
        assertEquals(new DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)),
                ReportPeriod.LAST_YEAR.range(TODAY, null));
    }

    @Test
    @DisplayName("P5-1 期间：自定义范围必填，前一期按月/季度/年/等长区间计算")
    void resolvesCustomAndPreviousRanges() {
        DateRange custom = new DateRange(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 20));
        assertEquals(custom, ReportPeriod.CUSTOM.range(TODAY, custom));
        assertThrows(DomainException.class, () -> ReportPeriod.CUSTOM.range(TODAY, null));

        assertEquals(new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
                ReportPeriod.THIS_MONTH.previousRange(
                        ReportPeriod.THIS_MONTH.range(TODAY, null)));
        assertEquals(new DateRange(LocalDate.of(2026, 2, 27), LocalDate.of(2026, 3, 9)),
                ReportPeriod.CUSTOM.previousRange(custom));
        assertEquals(new DateRange(LocalDate.of(2025, 11, 1), LocalDate.of(2025, 11, 30)),
                ReportPeriod.THIS_MONTH.yearOverYearRange(
                        ReportPeriod.THIS_MONTH.range(TODAY, null)));
    }

    @Test
    @DisplayName("P5-1 期间：闰年 2 月末不越界")
    void handlesLeapYear() {
        LocalDate leap = LocalDate.of(2024, 2, 29);
        DateRange month = ReportPeriod.THIS_MONTH.range(leap, null);
        assertEquals(LocalDate.of(2024, 2, 1), month.from());
        assertEquals(LocalDate.of(2024, 2, 29), month.to());
        assertEquals(new DateRange(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 3, 31)),
                ReportPeriod.THIS_QUARTER.range(leap, null));
    }
}

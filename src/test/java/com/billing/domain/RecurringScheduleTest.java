package com.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 固定账单到期日推算（TEST_PLAN §3.3 的 T-Rec-01 ~ T-Rec-05、T-Rec-07 的日期部分）。
 *
 * <p>本类不碰数据库，只验算日期——因为它守的是<b>最容易写错、也最难在事后发现</b>的一条规则：
 * 月租从 1 月 31 日开始，第二期是 2/28，第三期必须回到 3/31 而不是 3/28。
 * 这类"锚点漂移"如果漏了，用户要等到下个月才会发现，而且会以为是别处出了问题。
 */
class RecurringScheduleTest {

    @Test
    @DisplayName("T-Rec-01（BR-807）：1/31 起按月 → 2/28、3/31，锚点不随中间月份被裁剪而漂移")
    void monthlyAnchorDoesNotDrift() {
        RecurringRule rule = monthly(LocalDate.of(2026, 1, 31), null);

        assertEquals(LocalDate.of(2026, 1, 31), rule.occurrenceAt(0));
        assertEquals(LocalDate.of(2026, 2, 28), rule.occurrenceAt(1), "2 月没有 31 号，取月末");
        assertEquals(LocalDate.of(2026, 3, 31), rule.occurrenceAt(2), "3 月必须回到 31 号，而不是 28 号");
        assertEquals(LocalDate.of(2026, 4, 30), rule.occurrenceAt(3));

        // 逐期推进（生成逻辑走的就是这条路）也必须得到同样的结果
        LocalDate due = rule.nextDueDate();
        due = rule.nextDueAfter(due);
        assertEquals(LocalDate.of(2026, 2, 28), due);
        due = rule.nextDueAfter(due);
        assertEquals(LocalDate.of(2026, 3, 31), due, "从 2/28 推下一期也必须是 3/31");
    }

    @Test
    @DisplayName("T-Rec-02（BR-808）：2/29 起按年 → 非闰年 2/28，闰年回到 2/29")
    void yearlyLeapDayAnchor() {
        RecurringRule rule = yearly(LocalDate.of(2024, 2, 29), null);

        assertEquals(LocalDate.of(2025, 2, 28), rule.occurrenceAt(1), "2025 不是闰年");
        assertEquals(LocalDate.of(2026, 2, 28), rule.occurrenceAt(2));
        assertEquals(LocalDate.of(2027, 2, 28), rule.occurrenceAt(3));
        assertEquals(LocalDate.of(2028, 2, 29), rule.occurrenceAt(4), "2028 是闰年，回到 2/29");

        LocalDate due = LocalDate.of(2024, 2, 29);
        for (int i = 0; i < 4; i++) {
            due = rule.nextDueAfter(due);
        }
        assertEquals(LocalDate.of(2028, 2, 29), due);
    }

    @Test
    @DisplayName("T-Rec-03：每 2 周跨月跨年正确")
    void biweeklyAcrossMonthsAndYears() {
        RecurringRule rule = rule(RecurrenceFrequency.WEEKLY, 2, LocalDate.of(2026, 12, 21), null);

        assertEquals(LocalDate.of(2027, 1, 4), rule.occurrenceAt(1), "跨年");
        assertEquals(LocalDate.of(2027, 1, 18), rule.occurrenceAt(2));
        assertEquals(LocalDate.of(2027, 2, 1), rule.occurrenceAt(3), "跨月");
    }

    @Test
    @DisplayName("T-Rec-04：每 3 个月 → 1/15、4/15、7/15")
    void quarterly() {
        RecurringRule rule = rule(RecurrenceFrequency.MONTHLY, 3, LocalDate.of(2026, 1, 15), null);

        assertEquals(LocalDate.of(2026, 4, 15), rule.occurrenceAt(1));
        assertEquals(LocalDate.of(2026, 7, 15), rule.occurrenceAt(2));
        assertEquals(LocalDate.of(2026, 10, 15), rule.occurrenceAt(3));
    }

    @Test
    @DisplayName("T-Rec-05：结束日期到达后不再产生下一期")
    void endDateStopsTheSeries() {
        RecurringRule rule = monthly(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 3, 31));

        List<LocalDate> dates = rule.dueDatesUntil(LocalDate.of(2026, 12, 31), 12);
        assertEquals(List.of(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 31)), dates, "结束日期之后不应再有到期日");

        assertTrue(rule.hasNoFurtherDueDates() == false, "3/31 本身仍然在结束日期之内");
        assertTrue(rule.withNextDueDate(LocalDate.of(2026, 4, 30)).hasNoFurtherDueDates(),
                "越过结束日期后应当判定为已排完");
    }

    @Test
    @DisplayName("到期日区间（BR-810）：只取到指定日期为止，且受条数上限约束")
    void dueDatesRespectUpperBoundAndLimit() {
        RecurringRule daily = rule(RecurrenceFrequency.DAILY, 1, LocalDate.of(2026, 1, 1), null);

        assertEquals(3, daily.dueDatesUntil(LocalDate.of(2026, 1, 3), 12).size());
        assertEquals(12, daily.dueDatesUntil(LocalDate.of(2026, 6, 30), 12).size(),
                "上限 12 条：再多的期次也只生成 12 条（BR-810）");
        assertTrue(daily.dueDatesUntil(LocalDate.of(2025, 12, 31), 12).isEmpty(),
                "还没到期时不应生成任何草稿");

        assertEquals(181, daily.countDueUntil(LocalDate.of(2026, 6, 30)),
                "1/1 ~ 6/30 共 181 天，用于提示「还有 N 期未生成」");
    }

    @Test
    @DisplayName("期次定位：indexAtOrAfter 对任意日期给出正确的期次，不依赖逐期累加")
    void indexLookupIsExact() {
        RecurringRule rule = monthly(LocalDate.of(2026, 1, 31), null);

        assertEquals(0, rule.indexAtOrAfter(LocalDate.of(2026, 1, 1)));
        assertEquals(0, rule.indexAtOrAfter(LocalDate.of(2026, 1, 31)));
        assertEquals(1, rule.indexAtOrAfter(LocalDate.of(2026, 2, 1)));
        assertEquals(1, rule.indexAtOrAfter(LocalDate.of(2026, 2, 28)));
        assertEquals(2, rule.indexAtOrAfter(LocalDate.of(2026, 3, 1)));
        assertEquals(2, rule.indexAtOrAfter(LocalDate.of(2026, 3, 31)));
        assertEquals(3, rule.indexAtOrAfter(LocalDate.of(2026, 4, 1)));
    }

    @Test
    @DisplayName("前 12 期预览（P-16）从下次到期日开始，遇到结束日期即停止")
    void upcomingPreviewStopsAtEndDate() {
        RecurringRule rule = monthly(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28));

        assertEquals(List.of(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28)),
                rule.upcomingDates(12));
    }

    @Test
    @DisplayName("只有生效中的规则才生成草稿（BR-809 的一半：暂停与结束都不生成）")
    void onlyActiveRulesGenerate() {
        RecurringRule rule = monthly(LocalDate.of(2026, 1, 31), null);

        assertTrue(rule.canGenerate());
        assertFalse(rule.withStatus(RecurringStatus.PAUSED).canGenerate());
        assertFalse(rule.withStatus(RecurringStatus.ENDED).canGenerate());
    }

    // ================= 夹具 =================

    private static RecurringRule monthly(LocalDate start, LocalDate end) {
        return rule(RecurrenceFrequency.MONTHLY, 1, start, end);
    }

    private static RecurringRule yearly(LocalDate start, LocalDate end) {
        return rule(RecurrenceFrequency.YEARLY, 1, start, end);
    }

    private static RecurringRule rule(RecurrenceFrequency frequency, int interval, LocalDate start,
                                      LocalDate end) {
        return RecurringRule.create("房租", TxnType.EXPENSE, Money.parse("3000"), 1L, 2L, null,
                frequency, interval, start, end, null);
    }

    @Test
    @DisplayName("未生成期数：until 不是到期日时不能多算一期（每月 5 号到期、今天 24 号 → 只有 1 期）")
    void countDueUntilDoesNotOvercountWhenUntilIsNotADueDate() {
        RecurringRule rule = monthly(LocalDate.of(2026, 9, 5), null);

        assertEquals(1, rule.countDueUntil(LocalDate.of(2026, 9, 5)), "到期日当天：1 期");
        // 9/6~10/4 之间都只有 9/5 这一期。
        // 原实现用 indexAtOrAfter(until) 相减，落在两期之间时会指向"下一期"，
        // 于是算成 2 期，界面永远显示"还有 1 期未生成"——而其实已经生成完了。
        assertEquals(1, rule.countDueUntil(LocalDate.of(2026, 9, 6)));
        assertEquals(1, rule.countDueUntil(LocalDate.of(2026, 9, 24)));
        assertEquals(1, rule.countDueUntil(LocalDate.of(2026, 10, 4)));
        assertEquals(2, rule.countDueUntil(LocalDate.of(2026, 10, 5)), "10/5 是第二期");
        assertEquals(2, rule.countDueUntil(LocalDate.of(2026, 10, 20)), "10/5 之后、11/5 之前仍是 2 期");
    }

    @Test
    @DisplayName("未生成期数：结束日期之后的不算（避免「还有 N 期」里有永远不会生成的期数）")
    void countDueUntilRespectsEndDate() {
        RecurringRule rule = monthly(LocalDate.of(2026, 9, 5), LocalDate.of(2026, 10, 31));

        assertEquals(2, rule.countDueUntil(LocalDate.of(2026, 12, 31)),
                "结束日期是 10/31：只有 9/5 与 10/5 两期，不能把 11/5、12/5 也算进去");
    }
}

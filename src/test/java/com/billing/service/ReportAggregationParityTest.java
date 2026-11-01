package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DataVisibility;
import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.PeriodTotals;
import com.billing.domain.TxnType;
import com.billing.repository.AuthorizedFamilyFinanceRepository;
import com.billing.repository.StatsQueries;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P5-0 统计口径 parity：同一份“当前身份可见”的数据，旧聚合实现与新授权聚合必须逐分一致。
 *
 * <p>本测试不是为了保留旧实现，而是为了让第五阶段新报表在替换实现时有一个可执行的对账基线。
 * 新报表仍只允许走 {@code FamilyFinanceService}/{@code AuthorizedFamilyFinanceRepository}。
 */
class ReportAggregationParityTest extends ServiceTestBase {

    @Test
    @DisplayName("P5-0 parity：totals / 分类 / 日趋势 / 成员聚合与旧 StatsQueries 一致")
    void authorizedAggregatesMatchLegacyForTheSameVisibleData() {
        LocalDate day = LocalDate.of(2026, 9, 15);
        createIncome("1000", day.atTime(9, 0));
        createExpense("300", day.atTime(12, 0));
        createExpense("200", day.plusDays(1).atTime(12, 0));

        DateRange range = DateRange.ofMonth(day);
        PeriodTotals legacyTotals = stats.periodTotals(range);
        PeriodTotals authorizedTotals = familyFinanceService.totals(adminActor(), range);
        assertEquals(legacyTotals, authorizedTotals, "收支合计必须一致");

        Map<Long, StatsQueries.CategoryAmount> legacyCategories = new LinkedHashMap<>();
        stats.expenseCategoryTotals(range).forEach(row -> legacyCategories.put(row.categoryId(), row));
        Map<Long, AuthorizedFamilyFinanceRepository.AggregateRow> authorizedCategories =
                new LinkedHashMap<>();
        familyFinanceService.categoryTotals(adminActor(), range, TxnType.EXPENSE)
                .forEach(row -> authorizedCategories.put(Long.parseLong(row.key()), row));
        assertEquals(legacyCategories.keySet(), authorizedCategories.keySet(),
                "分类键集合必须一致");
        for (Long key : legacyCategories.keySet()) {
            assertEquals(legacyCategories.get(key).amount().toMinor(),
                    authorizedCategories.get(key).firstMinor(), "分类金额：" + key);
            assertEquals(legacyCategories.get(key).count(),
                    authorizedCategories.get(key).secondOrCount(), "分类笔数：" + key);
        }

        Map<String, long[]> legacyDaily = new LinkedHashMap<>();
        for (StatsQueries.BucketAmount row : stats.dailyTotals(range)) {
            long[] values = legacyDaily.computeIfAbsent(row.bucket(), key -> new long[2]);
            if (row.type() == TxnType.INCOME) {
                values[0] += row.amount().toMinor();
            } else if (row.type() == TxnType.EXPENSE) {
                values[1] += row.amount().toMinor();
            }
        }
        Map<String, AuthorizedFamilyFinanceRepository.AggregateRow> authorizedDaily =
                byKey(familyFinanceService.dailyTotals(adminActor(), range));
        assertEquals(legacyDaily.keySet(), authorizedDaily.keySet(), "日趋势键集合必须一致");
        for (String key : legacyDaily.keySet()) {
            assertEquals(legacyDaily.get(key)[0],
                    authorizedDaily.get(key).firstMinor(), "日收入：" + key);
            assertEquals(legacyDaily.get(key)[1],
                    authorizedDaily.get(key).secondOrCount(), "日支出：" + key);
        }

        Map<Long, StatsQueries.MemberAmount> legacyMembers = new LinkedHashMap<>();
        stats.memberTotals(range).forEach(row -> legacyMembers.put(row.memberId(), row));
        Map<Long, AuthorizedFamilyFinanceRepository.MemberAggregateRow> authorizedMembers =
                new LinkedHashMap<>();
        familyFinanceService.memberTotals(adminActor(), range)
                .forEach(row -> authorizedMembers.put(row.memberId(), row));
        assertEquals(legacyMembers.keySet(), authorizedMembers.keySet(), "成员键集合必须一致");
        for (Long memberId : legacyMembers.keySet()) {
            StatsQueries.MemberAmount legacy = legacyMembers.get(memberId);
            AuthorizedFamilyFinanceRepository.MemberAggregateRow authorized =
                    authorizedMembers.get(memberId);
            assertEquals(legacy.income(), Money.ofMinor(authorized.incomeMinor()),
                    "成员收入：" + memberId);
            assertEquals(legacy.expense(), Money.ofMinor(authorized.expenseMinor()),
                    "成员支出：" + memberId);
            assertEquals(legacy.count(), authorized.count(), "成员笔数：" + memberId);
        }
        assertTrue(authorizedTotals.income().equals(Money.parse("1000")));
        assertTrue(authorizedTotals.expense().equals(Money.parse("500")));
    }

    private void createIncome(String amount, java.time.LocalDateTime when) {
        familyFinanceService.createTransaction(adminActor(),
                TransactionCommand.income(Money.parse(amount), cashAccountId, salaryCategoryId, when)
                        .confirmedByUser(), DataVisibility.PRIVATE);
    }

    private void createExpense(String amount, java.time.LocalDateTime when) {
        familyFinanceService.createTransaction(adminActor(),
                TransactionCommand.expense(Money.parse(amount), cashAccountId, foodCategoryId, when)
                        .confirmedByUser(), DataVisibility.PRIVATE);
    }

    private static Map<String, AuthorizedFamilyFinanceRepository.AggregateRow> byKey(
            List<AuthorizedFamilyFinanceRepository.AggregateRow> rows) {
        Map<String, AuthorizedFamilyFinanceRepository.AggregateRow> map = new LinkedHashMap<>();
        rows.forEach(row -> map.put(row.key(), row));
        return map;
    }
}

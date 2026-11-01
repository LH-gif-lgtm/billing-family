package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.BudgetPeriod;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.SecuredResourceType;
import com.billing.domain.Txn;
import com.billing.domain.TxnType;
import com.billing.report.AccountFlowReport;
import com.billing.report.BudgetAttributionReport;
import com.billing.report.ComparisonMode;
import com.billing.report.ExpenseStructureReport;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportType;
import com.billing.report.StructuralReport;
import com.billing.report.TimeDistributionReport;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** H2：固定/弹性、储蓄率、时间分布、预算归因与账户期间完整性。 */
class ReportStructuralTest extends ServiceTestBase {

    @Test
    @DisplayName("H2-01：固定支出按已确认固定账单期次，储蓄率/时间分布/预算归因来自同一可见集合")
    void structuralReportUsesEvidenceBackedExpenses() {
        createIncome("10000.00", LocalDateTime.of(2026, 9, 5, 9, 0));
        long fixedTxnId = createConfirmedRent();
        createExpense("200.00", foodCategoryId, LocalDateTime.of(2026, 9, 12, 20, 15), "周末聚餐");
        createExpense("500.00", rentCategoryId, LocalDateTime.of(2026, 9, 14, 0, 0), "手工房租补充");

        familyFinanceService.saveBudget(adminActor(), BudgetPeriod.MONTH, "2026-09", null,
                Money.parse("3000.00"), 80, 100, 120, "月度总预算", DataVisibility.FAMILY);

        var result = reportQueryService.structural(adminActor(), new ReportRequest(
                ReportType.STRUCTURE, ReportPeriod.THIS_MONTH, null, ComparisonMode.NONE, null, 10));
        assertTrue(result.isReady());
        StructuralReport report = result.data();
        ExpenseStructureReport structure = report.expenseStructure();

        assertEquals(Money.parse("3800.00"), structure.totalExpense());
        var summary = reportQueryService.summary(adminActor(), new ReportRequest(
                ReportType.SUMMARY, ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, null, 10)).data();
        assertEquals(summary.totals().expense(), structure.totalExpense(),
                "结构分析总支出必须与总览使用同一统计口径");
        assertEquals(Money.parse("3100.00"), structure.fixedExpense());
        assertEquals(Money.parse("700.00"), structure.variableExpense());
        assertEquals(structure.totalExpense(), structure.fixedExpense().add(structure.variableExpense()),
                "固定支出 + 非固定支出必须与可见支出总额一致；"
                        + "当前产品没有独立未识别桶，未关联固定规则的手工支出明确归入非固定支出");
        assertEquals(1, structure.fixedCount());
        assertEquals(2, structure.variableCount());
        assertEquals(8157, structure.fixedShareBasisPoints());
        assertEquals(1, structure.fixedItems().size());
        ExpenseStructureReport.FixedItem fixedItem = structure.fixedItems().getFirst();
        assertEquals("房租", fixedItem.ruleName());
        assertEquals("居住 / 房租", fixedItem.categoryPath());
        assertEquals(Money.parse("3100.00"), fixedItem.amount());
        assertTrue(fixedTxnId > 0);

        assertTrue(report.savings().available());
        assertEquals(Money.parse("6200.00"), report.savings().savings());
        assertEquals(6200, report.savings().savingsRateBasisPoints());

        TimeDistributionReport time = report.timeDistribution();
        assertEquals(3, time.sampleCount());
        assertTrue(time.timeOfDayReliable());
        assertEquals(Money.parse("200.00"), time.weekendExpense());
        assertEquals(Money.parse("3600.00"), time.weekdayExpense());
        assertEquals(Money.parse("200.00"), bucket(time.byHour(), "20:00").amount());
        assertEquals(Money.parse("200.00"), bucket(time.byWeekday(), "周六").amount());
        assertEquals(Money.parse("200.00"), bucket(time.byMonthDay(), "12 日").amount());

        BudgetAttributionReport attribution = report.budgetAttribution();
        assertTrue(attribution.available());
        assertEquals(1, attribution.rows().size());
        BudgetAttributionReport.Overrun overrun = attribution.rows().getFirst();
        assertEquals(Money.parse("3000.00"), overrun.budget());
        assertEquals(Money.parse("3800.00"), overrun.used());
        assertEquals(Money.parse("800.00"), overrun.overrun());
        assertTrue(overrun.categories().stream()
                .anyMatch(row -> row.name().equals("居住")
                        && row.spent().equals(Money.parse("3600.00"))));
        assertTrue(overrun.members().stream()
                .anyMatch(row -> row.name().equals("我")
                        && row.spent().equals(Money.parse("3800.00"))));
        assertEquals(Money.parse("800.00"), attribution.totalOverrun());
    }

    @Test
    @DisplayName("H2-05：账户 periodComplete 只有在可见流水覆盖全部正常交易时才为 true")
    void accountPeriodCompletenessUsesCountsNotBalanceSubtraction() {
        createIncome("1000.00", LocalDateTime.of(2026, 9, 5, 9, 0));

        var complete = reportQueryService.accountFlows(adminActor(), new ReportRequest(
                ReportType.ACCOUNT_FLOW, ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, null, 0)).data().rows().stream()
                .filter(row -> row.accountId() == cashAccountId).findFirst().orElseThrow();
        assertTrue(complete.periodComplete(), "没有隐藏交易时期间可见流水应完整");
        assertFalse(complete.truncated());

        long otherMember = memberService.create("隐私成员", null);
        transactions.inTransaction(() -> {
            Txn hidden = Txn.expense(Money.parse("77.00"), cashAccountId, foodCategoryId,
                    LocalDateTime.of(2026, 9, 18, 12, 0)).withMember(otherMember);
            long id = txns.insert(hidden);
            familySecurity.saveAccess(SecuredResourceType.TXN, id, adminContext.householdId(),
                    otherMember, DataVisibility.PRIVATE, LocalDateTime.now(TEST_CLOCK));
            return id;
        });

        AccountFlowReport.Row incomplete = reportQueryService.accountFlows(adminActor(),
                new ReportRequest(ReportType.ACCOUNT_FLOW, ReportPeriod.THIS_MONTH, null,
                        ComparisonMode.NONE, null, 0)).data().rows().stream()
                .filter(row -> row.accountId() == cashAccountId).findFirst().orElseThrow();
        assertFalse(incomplete.periodComplete());
        assertTrue(incomplete.note().contains("不可见"));
        assertEquals(1, incomplete.txnCount(), "只暴露可见笔数，不泄露隐藏金额");
    }

    @Test
    @DisplayName("H2-06：没有收入时储蓄率不可用，不伪造 0%")
    void savingsRateIsUnavailableWithoutIncome() {
        createExpense("50.00", foodCategoryId, LocalDateTime.of(2026, 9, 8, 12, 0), "午餐");
        var summary = reportQueryService.summary(adminActor(), new ReportRequest(
                ReportType.SUMMARY, ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, null, 0)).data();
        assertFalse(summary.savings().available());
        assertEquals(0, summary.savings().savingsRateBasisPoints());
        assertTrue(summary.savings().note().contains("没有收入"));
    }

    private long createConfirmedRent() {
        long ruleId = familyFinanceService.createRecurringRule(adminActor(), "房租",
                TxnType.EXPENSE, Money.parse("3100.00"), cashAccountId, rentCategoryId,
                RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 9, 1), null, null,
                DataVisibility.FAMILY);
        familyFinanceService.generateDueRecurring(adminActor(), LocalDate.of(2026, 9, 23));
        RecurringOccurrence occurrence = recurringService.occurrencesOf(ruleId).stream()
                .filter(RecurringOccurrence::isPending).findFirst().orElseThrow();
        return familyFinanceService.confirmRecurring(adminActor(), occurrence.id(),
                new TransactionCommand(TxnType.EXPENSE, Money.parse("3100.00"), cashAccountId,
                        null, rentCategoryId, meId, LocalDateTime.of(2026, 9, 1, 9, 0),
                        "房租", null, true));
    }

    private void createExpense(String amount, long categoryId, LocalDateTime time, String remark) {
        familyFinanceService.createTransaction(adminActor(), new TransactionCommand(
                TxnType.EXPENSE, Money.parse(amount), cashAccountId, null, categoryId, meId,
                time, remark, null, true), DataVisibility.FAMILY);
    }

    private void createIncome(String amount, LocalDateTime time) {
        familyFinanceService.createTransaction(adminActor(), new TransactionCommand(
                TxnType.INCOME, Money.parse(amount), cashAccountId, null, salaryCategoryId, meId,
                time, "工资", null, true), DataVisibility.FAMILY);
    }

    private static TimeDistributionReport.Bucket bucket(
            List<TimeDistributionReport.Bucket> buckets, String label) {
        return buckets.stream().filter(row -> row.label().equals(label)).findFirst().orElseThrow();
    }
}

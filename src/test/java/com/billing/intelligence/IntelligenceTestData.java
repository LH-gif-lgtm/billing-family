package com.billing.intelligence;

import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringStatus;
import com.billing.domain.TxnSource;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisDataset;
import com.billing.intelligence.model.AnalysisRecurringRule;
import com.billing.intelligence.model.AnalysisScope;
import com.billing.intelligence.model.AnalysisTransaction;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

final class IntelligenceTestData {
    private IntelligenceTestData() { }

    static AnalysisTransaction expense(long id, long minor, LocalDate date, String remark) {
        return expense(id, 10L, 20L, 30L, minor, date, remark, TxnSource.MANUAL, true);
    }

    static AnalysisTransaction expense(long id, long owner, long account, long rootCategory,
            long minor, LocalDate date, String remark, TxnSource source, boolean counts) {
        return new AnalysisTransaction(id, owner, TxnType.EXPENSE, Money.ofMinor(minor), account,
                rootCategory + 1, rootCategory, date.atTime(9, 0), remark == null ? "" : remark,
                source, counts);
    }

    static AnalysisTransaction expenseAt(long id, long minor, LocalDateTime time, String remark) {
        return new AnalysisTransaction(id, 10L, TxnType.EXPENSE, Money.ofMinor(minor), 20L,
                31L, 30L, time, remark == null ? "" : remark, TxnSource.MANUAL, true);
    }

    static AnalysisTransaction transfer(long id, long minor, LocalDate date) {
        return new AnalysisTransaction(id, 10L, TxnType.TRANSFER, Money.ofMinor(minor), 20L,
                null, null, date.atTime(9, 0), "转账", TxnSource.MANUAL, false);
    }

    static AnalysisTransaction income(long id, long minor, LocalDate date) {
        return new AnalysisTransaction(id, 10L, TxnType.INCOME, Money.ofMinor(minor), 20L,
                41L, 40L, date.atTime(9, 0), "退款", TxnSource.MANUAL, true);
    }

    static AnalysisRecurringRule monthlyRule(long id, long minor, String remark) {
        return new AnalysisRecurringRule(id, 10L, TxnType.EXPENSE, Money.ofMinor(minor), 20L,
                31L, 30L, RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 1, 31),
                RecurringStatus.ACTIVE, remark);
    }

    static AnalysisDataset dataset(DateRange requested, List<AnalysisTransaction> transactions) {
        return dataset(requested, transactions, List.of());
    }

    static AnalysisDataset dataset(DateRange requested, List<AnalysisTransaction> transactions,
            List<AnalysisRecurringRule> rules) {
        return new AnalysisDataset(requested,
                new DateRange(requested.from().minusYears(3), requested.to()), transactions, rules);
    }

    static AnalysisScope scope(DateRange range) {
        return new AnalysisScope(1L, 1L, 10L, range, Set.of(TxnType.EXPENSE));
    }
}

package com.billing.intelligence.support;

import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.intelligence.model.AnalysisTransaction;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.function.Predicate;

/**
 * D1/D2 共用的月度收支口径（算法规范 §1）：
 * 只统计 {@code countsInStatistics} 且类型为收入/支出的正常账单；
 * 转账、余额调整、作废账单一律不进收支。月份按自然月归属，
 * 截止日钳制在分析日（本月为"月初至今天"）。
 */
public final class MonthFlow {
    private MonthFlow() { }

    /** 计入收支统计的账单谓词（转账与不计统计的账单被排除）。 */
    public static Predicate<AnalysisTransaction> flow() {
        return txn -> txn.countsInStatistics() && txn.transactionType().isIncomeOrExpense();
    }

    /** 账单是否落在 [month 月初, min(月末, asOf)] 区间内。 */
    public static boolean inMonth(AnalysisTransaction txn, YearMonth month, LocalDate asOf) {
        LocalDate day = txn.transactionTime().toLocalDate();
        LocalDate end = month.atEndOfMonth();
        if (asOf.isBefore(end)) {
            end = asOf;
        }
        return !day.isBefore(month.atDay(1)) && !day.isAfter(end);
    }

    /** 指定类型金额合计（空列表返回 0，不抛异常——0 是真实事实）。 */
    public static Money sum(List<AnalysisTransaction> transactions, TxnType type) {
        long minor = 0;
        for (AnalysisTransaction txn : transactions) {
            if (txn.transactionType() == type) {
                minor = Math.addExact(minor, txn.amount().toMinor());
            }
        }
        return Money.ofMinor(minor);
    }
}

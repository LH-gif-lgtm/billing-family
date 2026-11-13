package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.finance.FinanceMetrics;
import com.billing.integration.finance.FinanceMetrics.CostEntry;
import com.billing.integration.finance.FinanceMetrics.CostType;
import com.billing.integration.finance.FinanceMetrics.Receivable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * R12-03b 政策选项数字示例：只证明现有契约能表达各候选口径，
 * 不代表任一政策已批准或成为生产默认。
 */
class FinancePolicyScenarioTest {
    private static final LocalDate JAN31 = LocalDate.of(2026, 1, 31);
    private static final LocalDate FEB02 = LocalDate.of(2026, 2, 2);

    @Test void crossPeriodReturnUsesPostingPeriodUnderRecommendedOption() {
        var entries = List.of(
                new CostEntry("SALE-1", "SKU-1", 4, new BigDecimal("10.00"), CostType.SALE, JAN31),
                new CostEntry("RETURN-1", "SKU-1", 1, new BigDecimal("10.00"), CostType.RETURN, FEB02));
        var january = FinanceMetrics.salesCost(entries, LocalDate.of(2026, 1, 1), JAN31);
        var february = FinanceMetrics.salesCost(entries, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertEquals(0, new BigDecimal("40.00").compareTo(january.salesCost()));
        assertEquals(0, new BigDecimal("-10.00").compareTo(february.salesCost()),
                "推荐选项：退货在退货过账期冲减，不追溯已结期间");
        assertEquals(1, february.returnedQuantity());
    }

    @Test void grossProfitOptionsDifferOnlyByDeclaredDeductions() {
        var netSales = new BigDecimal("850.00");   // 1000 − 折扣 50 − 退货 100
        var cost = new BigDecimal("600.00");
        var freight = new BigDecimal("20.00");
        var optionA = FinanceMetrics.grossProfit(netSales, cost);
        var optionB = FinanceMetrics.grossProfit(netSales, cost.add(freight));
        assertEquals(0, new BigDecimal("250.00").compareTo(optionA.grossProfit()));
        assertEquals(0, new BigDecimal("230.00").compareTo(optionB.grossProfit()));
        assertEquals(optionA.status(), FinanceMetrics.Status.FORMULA_TESTED);
    }

    @Test void turnoverAverageMethodChangesResult() {
        var openingClosing = FinanceMetrics.inventoryTurnover(new BigDecimal("1200.00"),
                new BigDecimal("100.00"), new BigDecimal("300.00"), 365);
        var monthlyAverage = FinanceMetrics.inventoryTurnover(new BigDecimal("1200.00"),
                new BigDecimal("180.00"), new BigDecimal("180.00"), 365);
        assertEquals(0, new BigDecimal("200.00").compareTo(openingClosing.averageInventory()));
        assertEquals(0, new BigDecimal("6.0000").compareTo(openingClosing.turnover()));
        assertEquals(0, new BigDecimal("60.83").compareTo(openingClosing.daysInPeriod()));
        assertEquals(0, new BigDecimal("6.6667").compareTo(monthlyAverage.turnover()),
                "月度平均法需要月结库存快照，结果不同于期初期末法");
        assertEquals(0, new BigDecimal("54.75").compareTo(monthlyAverage.daysInPeriod()));
    }

    @Test void agingStartDateChangesBucketAndBadDebtIsNotAutomatic() {
        var cutoff = LocalDate.of(2026, 4, 15);
        var byInvoice = List.of(new Receivable(1, "客户甲", LocalDate.of(2026, 1, 15),
                new BigDecimal("100.00"), new BigDecimal("100.00")));
        var byDelivery = List.of(new Receivable(1, "客户甲", LocalDate.of(2026, 1, 10),
                new BigDecimal("100.00"), new BigDecimal("100.00")));
        var invoiceAging = FinanceMetrics.arAging(byInvoice, cutoff);
        var deliveryAging = FinanceMetrics.arAging(byDelivery, cutoff);
        assertEquals(0, new BigDecimal("100.00").compareTo(bucket(invoiceAging, "61-90 天")),
                "开票日起算：90 天落在 61-90");
        assertEquals(0, new BigDecimal("100.00").compareTo(bucket(deliveryAging, "90 天以上")),
                "发货日起算：95 天落入 90 天以上");
        assertEquals(0, BigDecimal.ZERO.compareTo(bucket(invoiceAging, "0-30 天")),
                "账龄只分桶，不自动核销或标记坏账");
    }

    private static BigDecimal bucket(FinanceMetrics.AgingResult result, String label) {
        return result.buckets().stream().filter(item -> item.label().equals(label)).findFirst().orElseThrow()
                .amount();
    }
}

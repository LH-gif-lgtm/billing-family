package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.finance.FinanceMetrics;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R12-03 财务金标准：成本台账、退货、毛利、周转、账龄与异常。 */
class FinanceMetricsTest {
    private static final LocalDate OCT1 = LocalDate.of(2026, 10, 1);
    private static final LocalDate NOV12 = LocalDate.of(2026, 11, 12);

    private static FinanceMetrics.CostEntry sale(int qty, String price, LocalDate date) {
        return new FinanceMetrics.CostEntry("DOC", "SKU-01", qty, new BigDecimal(price),
                FinanceMetrics.CostType.SALE, date);
    }

    @Test void salesCostComesFromCostEntriesAcrossPartialAndMultipleShipments() {
        var entries = List.of(sale(10, "5.00", OCT1), sale(5, "5.00", NOV12),
                sale(99, "5.00", LocalDate.of(2027, 1, 1)));
        var result = FinanceMetrics.salesCost(entries, OCT1, NOV12);
        assertEquals(new BigDecimal("75.00"), result.salesCost());
        assertEquals(15, result.soldQuantity());
        assertEquals(FinanceMetrics.Status.FORMULA_TESTED, result.status());
    }

    @Test void salesReturnAndReversalRestoreCost() {
        var entries = List.of(sale(20, "5.00", OCT1),
                new FinanceMetrics.CostEntry("RET", "SKU-01", 4, new BigDecimal("5.00"),
                        FinanceMetrics.CostType.RETURN, NOV12),
                new FinanceMetrics.CostEntry("REV", "SKU-01", 1, new BigDecimal("5.00"),
                        FinanceMetrics.CostType.REVERSAL, NOV12));
        var result = FinanceMetrics.salesCost(entries, OCT1, NOV12);
        assertEquals(new BigDecimal("75.00"), result.salesCost());
        assertEquals(20, result.soldQuantity());
        assertEquals(5, result.returnedQuantity());
    }

    @Test void grossProfitUsesSalesAmountNotReceipts() {
        var result = FinanceMetrics.grossProfit(new BigDecimal("1000.00"), new BigDecimal("600.00"));
        assertEquals(new BigDecimal("400.00"), result.grossProfit());
        assertTrue(result.note().contains("收款额不参与"));
        assertThrows(IllegalArgumentException.class,
                () -> FinanceMetrics.grossProfit(new BigDecimal("-1"), BigDecimal.ZERO));
    }

    @Test void turnoverUsesExplicitAverageInventoryAndPeriod() {
        var result = FinanceMetrics.inventoryTurnover(new BigDecimal("1200.00"),
                new BigDecimal("800.00"), new BigDecimal("400.00"), 365);
        assertEquals(new BigDecimal("600.00"), result.averageInventory());
        assertEquals(new BigDecimal("2.0000"), result.turnover());
        assertEquals(new BigDecimal("182.50"), result.daysInPeriod());
        assertTrue(result.defined());
        var zero = FinanceMetrics.inventoryTurnover(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 30);
        assertFalse(zero.defined());
        assertEquals(0, zero.turnover().signum());
        assertThrows(IllegalArgumentException.class,
                () -> FinanceMetrics.inventoryTurnover(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, 0));
    }

    @Test void agingExcludesSettledItemsAndRejectsFutureInvoices() {
        var items = List.of(
                new FinanceMetrics.Receivable(1, "客户甲", LocalDate.of(2026, 10, 1),
                        new BigDecimal("1000.00"), new BigDecimal("600.00")),
                new FinanceMetrics.Receivable(2, "客户乙", LocalDate.of(2026, 8, 1),
                        new BigDecimal("900.00"), new BigDecimal("900.00")),
                new FinanceMetrics.Receivable(3, "客户丙", LocalDate.of(2026, 10, 1),
                        new BigDecimal("500.00"), BigDecimal.ZERO));
        var result = FinanceMetrics.arAging(items, NOV12);
        assertEquals(new BigDecimal("1500.00"), result.totalRemaining());
        assertEquals(2, result.openItems());
        var buckets = result.buckets().stream().filter(b -> b.amount().signum() > 0).toList();
        assertEquals("31-60 天", buckets.get(0).label());
        assertEquals("90 天以上", buckets.get(1).label());
        assertThrows(IllegalArgumentException.class, () -> FinanceMetrics.arAging(
                List.of(new FinanceMetrics.Receivable(4, "未来", LocalDate.of(2026, 12, 1),
                        BigDecimal.TEN, BigDecimal.TEN)), NOV12));
    }

    @Test void invalidInputsAreRejectedAndMoneyRoundsHalfUp() {
        assertThrows(IllegalArgumentException.class, () -> sale(0, "5.00", OCT1));
        assertThrows(IllegalArgumentException.class, () -> sale(1, "-1", OCT1));
        assertThrows(IllegalArgumentException.class, () -> FinanceMetrics.salesCost(
                List.of(sale(1, "5.00", OCT1)), NOV12, OCT1));
        var rounding = FinanceMetrics.salesCost(List.of(
                new FinanceMetrics.CostEntry("DOC", "SKU", 3, new BigDecimal("3.3333"),
                        FinanceMetrics.CostType.SALE, OCT1)), OCT1, NOV12);
        assertEquals(new BigDecimal("10.00"), rounding.salesCost());
        assertThrows(IllegalArgumentException.class, () -> new FinanceMetrics.Receivable(
                9, "超结", OCT1, new BigDecimal("10.00"), new BigDecimal("11.00")));
    }
}
